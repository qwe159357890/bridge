package my.bridge.com.game.gomoku

import android.content.Context
import java.util.concurrent.Executors

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import my.bridge.com.core.common.DiagLog
import my.bridge.com.game.GameOrientation
import my.bridge.com.game.GameUiState

/**
 * 五子棋对局控制器（状态机 + 异步 AI 调度）。
 *
 * 职责：
 * - 维护棋盘、落子历史、阶段、计时、战绩与设置；
 * - 玩家落子后同步判胜，轮到电脑时切到后台单线程执行 AI 搜索；
 * - 采用代次令牌（[gameToken]）丢弃过期 AI 结果，支持思考中悔棋/重开/离页立即取消；
 * - 通过不可变 [GomokuUiState] 快照驱动 Compose 界面。
 */
object GomokuController {

    private const val TAG = "五子棋"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 专用 AI 后台单线程执行器（daemon，不阻塞进程退出）。 */
    private val aiExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "GomokuAI").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }

    /** AI 后台调度器。 */
    private val aiDispatcher = aiExecutor.asCoroutineDispatcher()

    /** 对局规则棋盘（主线程独占读写）。 */
    private val board = GomokuBoard()

    private val _state = MutableStateFlow(GomokuUiState())

    /** 界面状态流。 */
    val state: StateFlow<GomokuUiState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var initialized = false
    private var hasSession = false
    private var pageVisible = false

    /** 代次令牌：任何重开/悔棋/离页都会自增，用于丢弃过期 AI 结果。 */
    @Volatile
    private var gameToken = 0L
    private var aiJob: Job? = null
    private var tickerJob: Job? = null

    private val moves = ArrayList<GomokuMove>(GomokuConstants.CELL_COUNT)

    private var difficulty: GomokuDifficulty = GomokuDifficulty.NORMAL
    private var humanPlayer: GomokuPlayer = GomokuPlayer.BLACK
    private var currentPlayer: GomokuPlayer = GomokuPlayer.BLACK
    private var phase: GomokuPhase = GomokuPhase.PLAYING
    private var result: GomokuResult = GomokuResult.NONE
    private var winLine: List<GomokuPoint> = emptyList()
    private var lastMove: GomokuMove? = null
    private var humanSeconds: Int = 0
    private var aiSeconds: Int = 0
    private var stats: GomokuStats = GomokuStats()
    private var soundEnabled: Boolean = true
    private var boardVersion: Int = 0
    private var lastAiDepth: Int = 0
    private var lastAiNodes: Long = 0L
    private var lastAiElapsedMs: Long = 0L
    private var lastAiSource: String = ""
    private var resigned: Boolean = false

    // 初始化持久化配置
    /**
     * 初始化持久化配置（幂等）
     *
     * 读取难度、玩家执子、音效开关与累计战绩。
     *
     * @param context 任意上下文，内部使用 applicationContext
     */
    private fun ensureInitialized(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        appContext = app
        difficulty = GomokuPrefs.loadDifficulty(app)
        humanPlayer = GomokuPrefs.loadHumanPlayer(app)
        soundEnabled = GomokuPrefs.loadSoundEnabled(app)
        stats = GomokuPrefs.loadStats(app)
        initialized = true
    }

    // 进入对局页
    /**
     * 进入五子棋对局页
     *
     * 首次进入或上次已退页时自动开启新局；旋转等页面重建场景保留当前棋局，
     * 若正处于 AI 思考则重新调度搜索。
     *
     * @param context 应用上下文
     */
    fun enter(context: Context) {
        ensureInitialized(context)
        pageVisible = true
        GomokuSound.init(context)
        if (!hasSession) {
            // 屏幕方向仅对当前进入的五子棋对局页有效，每次重新进入恢复跟随系统
            GameUiState.orientation = GameOrientation.SYSTEM
            startNewGameInternal()
        } else {
            if (phase == GomokuPhase.AI_THINKING) scheduleAi()
            startTicker()
        }
        DiagLog.i(TAG, "进入五子棋对局页 难度=${difficulty.label} 玩家执${humanPlayer.label}")
        // 后台预热棋形查表，避免首次思考才构建
        scope.launch(aiDispatcher) {
            runCatching { GomokuAiEngine.warmup() }
        }
    }

    // 页面组合销毁回调
    /**
     * 页面组合销毁时停止计时并取消 AI 思考
     *
     * 旋转重建场景保留棋局状态（[hasSession] 不清除），重新进入会恢复思考；
     * 主动返回由 [leavePage] 清理会话。
     */
    fun onPageDispose() {
        pageVisible = false
        stopTicker()
        gameToken++
        cancelAi()
    }

    // 主动返回游戏中心
    /**
     * 主动返回游戏中心：取消 AI、停止计时并结束当前会话
     *
     * 下次再进入五子棋将自动开启新局。
     */
    fun leavePage() {
        pageVisible = false
        stopTicker()
        gameToken++
        cancelAi()
        hasSession = false
        GomokuSound.release()
        DiagLog.i(TAG, "退出五子棋对局页")
    }

    // 开始新一局
    /**
     * 开始新一局对局
     *
     * 重置棋盘、计时、结果与 AI 会话，读取最新设置并发布界面状态；
     * 若玩家执白则由电脑先行。
     */
    fun startNewGame() {
        playClickSound()
        startNewGameInternal()
    }

    // 内部开新局
    /**
     * 内部开新局实现
     *
     * 清理上一局状态、取消进行中的 AI 搜索、清空置换表并启动计时。
     */
    private fun startNewGameInternal() {
        val context = appContext ?: return
        gameToken++
        cancelAi()
        stopTicker()
        hasSession = true
        board.reset()
        moves.clear()
        phase = GomokuPhase.PLAYING
        result = GomokuResult.NONE
        winLine = emptyList()
        lastMove = null
        humanSeconds = 0
        aiSeconds = 0
        lastAiDepth = 0
        lastAiNodes = 0L
        lastAiElapsedMs = 0L
        lastAiSource = ""
        resigned = false
        difficulty = GomokuPrefs.loadDifficulty(context)
        humanPlayer = GomokuPrefs.loadHumanPlayer(context)
        soundEnabled = GomokuPrefs.loadSoundEnabled(context)
        stats = GomokuPrefs.loadStats(context)
        currentPlayer = GomokuPlayer.BLACK
        // 后台串行清空置换表，避免在主线程序列化等待搜索线程
        scope.launch(aiDispatcher) {
            runCatching { GomokuAiEngine.newSession() }
        }
        publish()
        DiagLog.i(TAG, "开始新局 玩家执${humanPlayer.label} 难度=${difficulty.label}")
        startTicker()
        if (currentPlayer != humanPlayer) {
            phase = GomokuPhase.AI_THINKING
            publish()
            scheduleAi()
        }
    }

    // 玩家点击棋盘落子
    /**
     * 处理玩家点击交叉点落子
     *
     * 仅当轮玩家、点为空且对局进行中生效；落子后立即判胜/判和，
     * 未终局则切换到电脑回合并异步启动 AI 思考。
     *
     * @param r 行（0~14）
     * @param c 列（0~14）
     */
    fun onCellTapped(r: Int, c: Int) {
        if (!initialized || !pageVisible) return
        if (phase != GomokuPhase.PLAYING || currentPlayer != humanPlayer) return
        if (!board.inBoard(r, c) || board.valueAt(r, c) != GomokuConstants.EMPTY) return
        val player = humanPlayer
        if (!board.place(r, c, player.value)) return
        moves.add(GomokuMove(r, c, player))
        lastMove = GomokuMove(r, c, player)
        playStoneSound()
        DiagLog.i(TAG, "玩家落子 执${player.label} 坐标=${formatGomokuPoint(r, c)} 手数=${moves.size}")

        val line = board.findWinLine(r, c, player.value)
        if (line != null) {
            finishWith(GomokuResult.HUMAN_WIN, line)
            return
        }
        if (board.isFull()) {
            finishWith(GomokuResult.DRAW, emptyList())
            return
        }
        currentPlayer = player.opposite()
        phase = GomokuPhase.AI_THINKING
        publish()
        scheduleAi()
    }

    // 调度 AI 后台思考
    /**
     * 调度 AI 在后台单线程思考并回填落子
     *
     * 通过代次令牌与取消回调保证：新局/悔棋/离页后旧结果不会落地。
     */
    private fun scheduleAi() {
        cancelAi()
        val token = gameToken
        val snapshot = board.snapshot()
        val aiColor = humanPlayer.opposite().value
        val configDifficulty = difficulty
        val job = scope.launch {
            val parentJob = coroutineContext[Job]
            val thinkResult = try {
                withContext(aiDispatcher) {
                    GomokuAiEngine.think(snapshot, aiColor, configDifficulty) {
                        parentJob?.isActive == true && token == gameToken
                    }
                }
            } catch (e: CancellationException) {
                return@launch
            } catch (e: Throwable) {
                DiagLog.e(TAG, "AI 思考异常，使用兜底落子", e)
                if (token == gameToken && hasSession) {
                    applyAiResult(token, buildExceptionFallback(token))
                }
                return@launch
            }
            if (token != gameToken || !hasSession) {
                DiagLog.i(TAG, "AI 结果已过期，丢弃")
                return@launch
            }
            applyAiResult(token, thinkResult)
        }
        aiJob = job
    }

    // 应用 AI 思考结果
    /**
     * 将 AI 思考结果落到主棋盘并推进对局状态
     *
     * @param token 发起思考时的代次令牌
     * @param thinkResult AI 思考结果
     */
    private fun applyAiResult(token: Long, thinkResult: GomokuAiEngine.AiThinkResult) {
        if (token != gameToken || !hasSession) return
        aiJob = null
        var move = thinkResult.move
        if (move < 0 || move >= GomokuConstants.CELL_COUNT ||
            board.valueAtIndex(move) != GomokuConstants.EMPTY
        ) {
            amendFallbackMove(token, thinkResult)
            return
        }
        val aiPlayer = humanPlayer.opposite()
        var r = move / GomokuConstants.SIZE
        var c = move % GomokuConstants.SIZE
        if (!board.place(r, c, aiPlayer.value)) {
            amendFallbackMove(token, thinkResult)
            return
        }
        moves.add(GomokuMove(r, c, aiPlayer))
        lastMove = GomokuMove(r, c, aiPlayer)
        lastAiDepth = thinkResult.depth
        lastAiNodes = thinkResult.nodes
        lastAiElapsedMs = thinkResult.elapsedMs
        lastAiSource = thinkResult.source
        playStoneSound()
        DiagLog.i(TAG, "电脑落子 执${aiPlayer.label} 坐标=${formatGomokuPoint(r, c)} 手数=${moves.size}")
        GomokuAiEngine.logResult(difficulty, aiPlayer.value, thinkResult)

        val line = board.findWinLine(r, c, aiPlayer.value)
        if (line != null) {
            finishWith(GomokuResult.AI_WIN, line)
            return
        }
        if (board.isFull()) {
            finishWith(GomokuResult.DRAW, emptyList())
            return
        }
        currentPlayer = humanPlayer
        phase = GomokuPhase.PLAYING
        publish()
    }

    // 异常情况改用兜底落子
    /**
     * AI 结果异常时改选当前局面任意合法候选空点落子
     *
     * @param token 当前代次令牌
     * @param original 原始思考结果（用于保留耗时统计）
     */
    private fun amendFallbackMove(token: Long, original: GomokuAiEngine.AiThinkResult) {
        var fallback = -1
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            if (board.neighbor[idx] > 0 && board.valueAtIndex(idx) == GomokuConstants.EMPTY) {
                fallback = idx
                break
            }
        }
        if (fallback < 0) {
            for (idx in 0 until GomokuConstants.CELL_COUNT) {
                if (board.valueAtIndex(idx) == GomokuConstants.EMPTY) {
                    fallback = idx
                    break
                }
            }
        }
        val fixed = GomokuAiEngine.AiThinkResult(
            move = fallback,
            depth = original.depth,
            nodes = original.nodes,
            score = original.score,
            source = "异常兜底",
            elapsedMs = original.elapsedMs,
            completed = false,
        )
        applyAiResult(token, fixed)
    }

    // 构造异常兜底结果
    /**
     * 构造 AI 异常时的兜底思考结果
     *
     * @param token 当前代次令牌
     * @return 兜底结果（落子为任意合法空点）
     */
    private fun buildExceptionFallback(token: Long): GomokuAiEngine.AiThinkResult {
        var fallback = -1
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            if (board.neighbor[idx] > 0 && board.valueAtIndex(idx) == GomokuConstants.EMPTY) {
                fallback = idx
                break
            }
        }
        if (fallback < 0) {
            for (idx in 0 until GomokuConstants.CELL_COUNT) {
                if (board.valueAtIndex(idx) == GomokuConstants.EMPTY) {
                    fallback = idx
                    break
                }
            }
        }
        return GomokuAiEngine.AiThinkResult(
            move = fallback,
            depth = 0,
            nodes = 0L,
            score = 0,
            source = "异常兜底",
            elapsedMs = 0L,
            completed = false,
        )
    }

    // 悔棋
    /**
     * 悔棋：撤销到玩家上一次落子之前
     *
     * 若电脑正在思考会立即取消思考；弹出末尾非玩家手牌后再弹出玩家最后一手，
     * 保证回到玩家回合。终局后不可悔棋。
     */
    fun undo() {
        if (phase == GomokuPhase.FINISHED) return
        if (moves.none { it.player == humanPlayer }) return
        gameToken++
        cancelAi()
        var removed = 0
        while (board.moveCount > 0) {
            val packed = board.peekMove()
            if (packed < 0) break
            val r = packed / GomokuConstants.SIZE
            val c = packed % GomokuConstants.SIZE
            val topPlayer = GomokuPlayer.fromValue(board.valueAt(r, c))
            board.undo()
            if (moves.isNotEmpty()) moves.removeAt(moves.size - 1)
            removed++
            if (topPlayer == humanPlayer) break
        }
        lastMove = moves.lastOrNull()
        winLine = emptyList()
        result = GomokuResult.NONE
        resigned = false
        phase = GomokuPhase.PLAYING
        currentPlayer = humanPlayer
        publish()
        playClickSound()
        DiagLog.i(TAG, "悔棋 撤销手数=$removed 当前手数=${moves.size}")
        if (pageVisible) startTicker()
    }

    // 认输
    /**
     * 认输：当前对局判玩家负并计入战绩
     */
    fun resign() {
        if (phase == GomokuPhase.FINISHED) return
        if (moves.isEmpty()) return
        gameToken++
        cancelAi()
        resigned = true
        DiagLog.i(TAG, "玩家认输 手数=${moves.size}")
        finishWith(GomokuResult.AI_WIN, emptyList())
    }

    // 切换难度
    /**
     * 切换难度档位并持久化
     *
     * 若电脑正在思考，会以新难度重新搜索当前局面。
     *
     * @param newDifficulty 新难度
     */
    fun changeDifficulty(newDifficulty: GomokuDifficulty) {
        if (difficulty == newDifficulty) return
        difficulty = newDifficulty
        appContext?.let { GomokuPrefs.saveDifficulty(it, newDifficulty) }
        DiagLog.i(TAG, "切换难度 ${newDifficulty.label}")
        if (phase == GomokuPhase.AI_THINKING) {
            gameToken++
            cancelAi()
            _state.value = _state.value.copy(difficulty = newDifficulty)
            scheduleAi()
        } else {
            _state.value = _state.value.copy(difficulty = newDifficulty)
        }
    }

    // 切换玩家执子
    /**
     * 切换玩家执子并重新开局
     *
     * @param player 玩家新执子方
     */
    fun changeHumanPlayer(player: GomokuPlayer) {
        if (humanPlayer == player) return
        val context = appContext ?: return
        humanPlayer = player
        GomokuPrefs.saveHumanPlayer(context, player)
        DiagLog.i(TAG, "切换玩家执子 ${player.label}，自动重开")
        startNewGameInternal()
    }

    // 切换音效开关
    /**
     * 切换音效开关并持久化
     */
    fun toggleSound() {
        val context = appContext ?: return
        soundEnabled = !soundEnabled
        GomokuPrefs.saveSoundEnabled(context, soundEnabled)
        _state.value = _state.value.copy(soundEnabled = soundEnabled)
        DiagLog.i(TAG, "音效开关=${if (soundEnabled) "开" else "关"}")
    }

    // 清空战绩
    /**
     * 清空本地累计战绩
     */
    fun clearStats() {
        val context = appContext ?: return
        GomokuPrefs.clearStats(context)
        stats = GomokuStats()
        _state.value = _state.value.copy(stats = stats)
        DiagLog.i(TAG, "已重置战绩")
    }

    // 结束对局
    /**
     * 结算对局：更新阶段、结果、连线、战绩与持久化
     *
     * @param gameResult 对局结果
     * @param line 获胜连线（和棋/认输为空）
     */
    private fun finishWith(gameResult: GomokuResult, line: List<GomokuPoint>) {
        if (phase == GomokuPhase.FINISHED) return
        phase = GomokuPhase.FINISHED
        result = gameResult
        winLine = line
        stopTicker()
        cancelAi()
        val context = appContext
        val newStats = when (gameResult) {
            GomokuResult.HUMAN_WIN -> stats.copy(wins = stats.wins + 1)
            GomokuResult.AI_WIN -> stats.copy(losses = stats.losses + 1)
            GomokuResult.DRAW -> stats.copy(draws = stats.draws + 1)
            GomokuResult.NONE -> stats
        }
        stats = newStats
        if (context != null) {
            GomokuPrefs.saveStats(context, newStats)
            val summary = when (gameResult) {
                GomokuResult.HUMAN_WIN -> "最近一局：胜利 · ${moves.size} 手"
                GomokuResult.AI_WIN -> if (resigned) "最近一局：认输 · ${moves.size} 手" else "最近一局：惜败 · ${moves.size} 手"
                GomokuResult.DRAW -> "最近一局：和棋 · ${moves.size} 手"
                GomokuResult.NONE -> ""
            }
            if (summary.isNotEmpty()) GomokuPrefs.saveLastResult(context, summary)
        }
        if (soundEnabled) {
            when (gameResult) {
                GomokuResult.HUMAN_WIN -> GomokuSound.playWin()
                GomokuResult.AI_WIN -> if (resigned) GomokuSound.playResign() else GomokuSound.playLose()
                GomokuResult.DRAW -> GomokuSound.playDraw()
                GomokuResult.NONE -> Unit
            }
        }
        publish()
        val resultText = when (gameResult) {
            GomokuResult.HUMAN_WIN -> "胜"
            GomokuResult.AI_WIN -> "负"
            GomokuResult.DRAW -> "和"
            GomokuResult.NONE -> "无"
        }
        DiagLog.i(
            TAG,
            "对局结束 结果=$resultText 手数=${moves.size} 玩家用时=${formatDuration(humanSeconds)} " +
                "电脑用时=${formatDuration(aiSeconds)} 难度=${difficulty.label}",
        )
    }

    // 启动计时器
    /**
     * 启动每秒计时协程
     *
     * 仅在页面可见且对局未结束时计时；每秒为当前行棋方累计用时并发布状态。
     */
    private fun startTicker() {
        stopTicker()
        if (!pageVisible) return
        tickerJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                if (phase == GomokuPhase.FINISHED) break
                if (!pageVisible) break
                if (currentPlayer == humanPlayer) {
                    humanSeconds++
                } else {
                    aiSeconds++
                }
                _state.value = _state.value.copy(
                    humanSeconds = humanSeconds,
                    aiSeconds = aiSeconds,
                )
            }
        }
    }

    // 停止计时器
    /**
     * 停止计时协程
     */
    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    // 取消 AI 任务
    /**
     * 取消当前 AI 思考协程（不增加代次令牌，由调用方决定）
     */
    private fun cancelAi() {
        aiJob?.cancel()
        aiJob = null
    }

    // 播放落子音
    /**
     * 按当前音效开关播放落子提示音
     */
    private fun playStoneSound() {
        if (soundEnabled) GomokuSound.playStone()
    }

    // 播放按钮点击音
    /**
     * 按当前音效开关播放按钮点击提示音
     */
    private fun playClickSound() {
        if (soundEnabled) GomokuSound.playClick()
    }

    // 发布界面状态
    /**
     * 生成不可变界面状态快照并发布到状态流
     *
     * 每次发布递增棋盘版本号，驱动棋盘 Canvas 重绘。
     */
    private fun publish() {
        boardVersion++
        _state.value = GomokuUiState(
            board = board.snapshot(),
            moves = moves.toList(),
            humanPlayer = humanPlayer,
            currentPlayer = currentPlayer,
            phase = phase,
            result = result,
            winLine = winLine,
            lastMove = lastMove,
            difficulty = difficulty,
            humanSeconds = humanSeconds,
            aiSeconds = aiSeconds,
            stats = stats,
            soundEnabled = soundEnabled,
            boardVersion = boardVersion,
            lastAiDepth = lastAiDepth,
            lastAiNodes = lastAiNodes,
            lastAiElapsedMs = lastAiElapsedMs,
            lastAiSource = lastAiSource,
            resigned = resigned,
        )
    }
}
