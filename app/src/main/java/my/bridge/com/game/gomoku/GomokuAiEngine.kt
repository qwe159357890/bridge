package my.bridge.com.game.gomoku

import kotlin.math.min
import kotlin.random.Random

import my.bridge.com.core.common.DiagLog

/**
 * 五子棋 AI 统一引擎。
 *
 * 决策顺序（保证战术正确性优先于搜索）：
 * 1. 空棋盘走天元；
 * 2. 己方一步成五（必赢）；
 * 3. 对手一步成五（必防）；
 * 4. 己方一步形成活四/双四（对手无立即成五时直接必胜）；
 * 5. 开局库首应手；
 * 6. VCF 连续冲四搜索（普通/困难）；
 * 7. VCT 连续威胁搜索（困难）；
 * 8. Alpha-Beta 迭代加深主搜索；
 * 9. 简单档拟人随机扰动；
 * 10. 兜底贪心点评估。
 *
 * 棋盘/评估器/搜索器作为单例复用，置换表跨手保留、新局清空；
 * [think] 必须只在单一后台线程调用（由控制器串行调度）。
 */
object GomokuAiEngine {

    private const val TAG = "五子棋"

    /** 复用棋盘（AI 私有，不直接暴露给 UI）。 */
    private val board = GomokuBoard()

    /** 复用增量评估器。 */
    private val evaluator = GomokuEvaluator(board)

    /** 复用搜索器（持有可复用置换表）。 */
    private val search = GomokuSearch(board, evaluator)

    /**
     * AI 思考结果。
     *
     * @param move 落子线性下标（r*15+c）；无合法点返回 -1
     * @param depth 实际完成搜索深度（非搜索来源为 0）
     * @param nodes 搜索节点数
     * @param score 搜索评分
     * @param source 决策来源中文说明
     * @param elapsedMs 思考总耗时（毫秒）
     * @param completed 是否正常完成（false 表示被取消/中止，结果可能为兜底）
     */
    data class AiThinkResult(
        val move: Int,
        val depth: Int,
        val nodes: Long,
        val score: Int,
        val source: String,
        val elapsedMs: Long,
        val completed: Boolean,
    )

    // 预热棋形查表
    /**
     * 预热棋形查表
     *
     * 在后台线程提前构建 9 格窗口查表，避免玩家第一手后 AI 首次思考才建表。
     */
    fun warmup() {
        GomokuPatternTable.ensureBuilt()
    }

    // 清空对局置换表
    /**
     * 清空换局状态与置换表
     *
     * 新开一局时调用，丢弃上一局残留的置换表条目。
     */
    @Synchronized
    fun newSession() {
        search.clearTt()
    }

    // 计算下一步落子
    /**
     * 计算 AI 下一步落子
     *
     * 严格按「战术前置 → 开局库 → 威胁搜索 → Alpha-Beta → 兜底」链路决策，
     * 全程在调用线程同步执行；取消检查回调返回 false 时尽快返回未完成结果。
     *
     * @param snapshot 当前棋盘不可变快照（225 项）
     * @param aiColor AI 执子颜色值（1 黑 / 2 白）
     * @param difficulty 难度档位
     * @param isActive 协作取消检查回调
     * @return AI 思考结果
     */
    @Synchronized
    fun think(
        snapshot: List<Int>,
        aiColor: Int,
        difficulty: GomokuDifficulty,
        isActive: () -> Boolean,
    ): AiThinkResult {
        val startNanos = System.nanoTime()
        GomokuPatternTable.ensureBuilt()
        board.loadFrom(snapshot)
        evaluator.rebuild()

        val config = configFor(difficulty)
        val opp = opponent(aiColor)

        // 1) 空棋盘下天元
        if (board.moveCount == 0) {
            return result(
                move = pack(GomokuConstants.CENTER, GomokuConstants.CENTER),
                depth = 0,
                nodes = 0,
                score = 0,
                source = "开局库-空盘天元",
                startNanos = startNanos,
                completed = true,
            )
        }

        // 2) 己方一步成五，直接取胜
        val ownWin = findWinningMove(aiColor)
        if (ownWin >= 0) {
            return result(ownWin, 0, 0, GomokuSearch.WIN_SCORE, "必赢", startNanos, true)
        }

        // 3) 对手一步成五，必须堵防
        val oppWins = collectWinningMoves(opp)
        if (oppWins.isNotEmpty()) {
            val block = oppWins.maxByOrNull { evaluator.pointScore(aiColor, it) } ?: oppWins[0]
            return result(block, 0, 0, 0, "必防", startNanos, true)
        }

        // 4) 己方一步形成活四/双四，对手无法同时堵住两个成五点
        val doubleFour = findDoubleFourMove(aiColor)
        if (doubleFour >= 0) {
            return result(doubleFour, 0, 0, GomokuPatternTable.SCORE_OPEN_FOUR, "活四/双四", startNanos, true)
        }

        // 5) 开局库首应手
        val book = GomokuOpeningBook.lookup(board, aiColor)
        if (book != null && board.valueAtIndex(book.move) == GomokuConstants.EMPTY) {
            return result(book.move, 0, 0, 0, book.label, startNanos, true)
        }

        // 6) VCF 连续冲四搜索
        if (config.enableVcf) {
            val deadline = System.nanoTime() + config.vcfTimeMs * 1_000_000L
            val vcfSearch = GomokuThreatSearch(board, evaluator, isActive, deadline)
            val vcfMove = vcfSearch.findVcf(aiColor, config.vcfDepth)
            evaluator.rebuild()
            if (vcfMove != null && vcfMove >= 0 && board.valueAtIndex(vcfMove) == GomokuConstants.EMPTY) {
                return result(vcfMove, 0, 0, GomokuSearch.WIN_SCORE, "VCF 连续冲四", startNanos, true)
            }
        }

        // 7) VCT 连续威胁搜索（困难档）
        if (config.enableVct) {
            val deadline = System.nanoTime() + config.vctTimeMs * 1_000_000L
            val vctSearch = GomokuThreatSearch(board, evaluator, isActive, deadline)
            val vctMove = vctSearch.findVct(aiColor, config.vctDepth)
            evaluator.rebuild()
            if (vctMove != null && vctMove >= 0 && board.valueAtIndex(vctMove) == GomokuConstants.EMPTY) {
                return result(vctMove, 0, 0, GomokuSearch.WIN_SCORE, "VCT 连续威胁", startNanos, true)
            }
        }

        // 8) Alpha-Beta 迭代加深主搜索
        val searchResult = search.search(aiColor, config, isActive)
        var chosen = searchResult.move
        var source = searchResult.source
        if (!isActive()) {
            return result(
                move = fallbackMove(aiColor),
                depth = searchResult.depth,
                nodes = searchResult.nodes,
                score = searchResult.score,
                source = "已取消",
                startNanos = startNanos,
                completed = false,
            )
        }

        // 9) 简单档拟人扰动：小概率从根候选前三随机选择
        if (config.randomNoise && searchResult.topMoves.size > 1 &&
            Random.nextDouble() < EASY_RANDOM_PROBABILITY
        ) {
            val limit = min(3, searchResult.topMoves.size)
            chosen = searchResult.topMoves[Random.nextInt(limit)].move
            source = "AlphaBeta-随机扰动"
        }

        // 10) 兜底合法性校验
        if (chosen < 0 || board.valueAtIndex(chosen) != GomokuConstants.EMPTY) {
            chosen = fallbackMove(aiColor)
            source = "兜底贪心"
        }

        return result(
            move = chosen,
            depth = searchResult.depth,
            nodes = searchResult.nodes,
            score = searchResult.score,
            source = source,
            startNanos = startNanos,
            completed = true,
        )
    }

    // 查找己方一步成五点
    /**
     * 查找己方立即成五的空点
     *
     * @param side 落子方颜色值
     * @return 成五点线性下标；不存在返回 -1
     */
    private fun findWinningMove(side: Int): Int {
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            if (board.isWinningPoint(r, c, side)) return idx
        }
        return -1
    }

    // 收集一步成五点
    /**
     * 收集某方当前所有立即成五点
     *
     * @param side 目标方颜色值
     * @return 成五点线性下标列表
     */
    private fun collectWinningMoves(side: Int): List<Int> {
        val result = ArrayList<Int>(4)
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            if (board.isWinningPoint(r, c, side)) result.add(idx)
        }
        return result
    }

    // 查找一步活四或双四
    /**
     * 查找己方一步形成活四或双四的着法
     *
     * 落子后若存在 2 个及以上立即成五点，且对手当前无立即成五点（调用前已保证），
     * 则对手无法同时堵住，判定为强制胜势着法。
     *
     * @param side 己方颜色值
     * @return 制胜着法线性下标；不存在返回 -1
     */
    private fun findDoubleFourMove(side: Int): Int {
        val opp = opponent(side)
        val candidates = ArrayList<Int>(32)
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            if (evaluator.pointScore(side, idx) >= GomokuPatternTable.SCORE_FOUR) {
                candidates.add(idx)
            }
        }
        if (candidates.isEmpty()) return -1
        candidates.sortByDescending { evaluator.pointScore(side, it) }
        for (move in candidates) {
            val r = move / GomokuConstants.SIZE
            val c = move % GomokuConstants.SIZE
            board.place(r, c, side)
            evaluator.afterBoardChange(r, c)
            var winCount = 0
            try {
                for (idx in 0 until GomokuConstants.CELL_COUNT) {
                    val rr = idx / GomokuConstants.SIZE
                    val cc = idx % GomokuConstants.SIZE
                    if (board.valueAt(rr, cc) != GomokuConstants.EMPTY) continue
                    if (board.neighbor[idx] == 0) continue
                    if (board.isWinningPoint(rr, cc, side)) {
                        winCount++
                        if (winCount >= 2) break
                    }
                }
            } finally {
                board.undo()
                evaluator.afterBoardChange(r, c)
            }
            if (winCount >= 2) return move
        }
        return -1
    }

    // 贪心兜底选点
    /**
     * 贪心兜底选点
     *
     * 在合法候选点中选择「己方进攻分 + 0.9 × 对手防守分」最高者；
     * 无候选点时返回天元或任意空点。
     *
     * @param side 己方颜色值
     * @return 落子线性下标
     */
    private fun fallbackMove(side: Int): Int {
        val opp = opponent(side)
        var best = -1
        var bestScore = -1L
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            val attack = evaluator.pointScore(side, idx).toLong()
            val defend = evaluator.pointScore(opp, idx).toLong()
            val score = attack + defend * 9 / 10
            if (score > bestScore) {
                bestScore = score
                best = idx
            }
        }
        if (best >= 0) return best
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            if (board.valueAtIndex(idx) == GomokuConstants.EMPTY) return idx
        }
        return pack(GomokuConstants.CENTER, GomokuConstants.CENTER)
    }

    // 构建思考结果
    /**
     * 构建 AI 思考结果并计算耗时
     *
     * @param move 落子线性下标
     * @param depth 完成深度
     * @param nodes 节点数
     * @param score 分值
     * @param source 决策来源
     * @param startNanos 思考起始纳秒时间
     * @param completed 是否正常完成
     * @return 思考结果
     */
    private fun result(
        move: Int,
        depth: Int,
        nodes: Long,
        score: Int,
        source: String,
        startNanos: Long,
        completed: Boolean,
    ): AiThinkResult {
        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
        return AiThinkResult(move, depth, nodes, score, source, elapsedMs, completed)
    }

    // 按难度生成搜索配置
    /**
     * 根据难度档位生成搜索配置
     *
     * @param difficulty 难度档位
     * @return 搜索配置
     */
    fun configFor(difficulty: GomokuDifficulty): GomokuSearchConfig = when (difficulty) {
        GomokuDifficulty.EASY -> GomokuSearchConfig(
            maxDepth = 2,
            timeLimitMs = 80L,
            hardLimitMs = 150L,
            rootWidth = 8,
            innerWidth = 6,
            ttBits = 12,
            threatExtension = false,
            maxNodes = 30_000L,
            enableVcf = false,
            vcfDepth = 0,
            vcfTimeMs = 0L,
            enableVct = false,
            vctDepth = 0,
            vctTimeMs = 0L,
            randomNoise = true,
        )

        GomokuDifficulty.NORMAL -> GomokuSearchConfig(
            maxDepth = 6,
            timeLimitMs = 300L,
            hardLimitMs = 500L,
            rootWidth = 12,
            innerWidth = 8,
            ttBits = 16,
            threatExtension = true,
            maxNodes = 400_000L,
            enableVcf = true,
            vcfDepth = 10,
            vcfTimeMs = 80L,
            enableVct = false,
            vctDepth = 0,
            vctTimeMs = 0L,
            randomNoise = false,
        )

        GomokuDifficulty.HARD -> GomokuSearchConfig(
            maxDepth = 10,
            timeLimitMs = 900L,
            hardLimitMs = 1_200L,
            rootWidth = 16,
            innerWidth = 10,
            ttBits = 18,
            threatExtension = true,
            maxNodes = 2_000_000L,
            enableVcf = true,
            vcfDepth = 16,
            vcfTimeMs = 150L,
            enableVct = true,
            vctDepth = 8,
            vctTimeMs = 100L,
            randomNoise = false,
        )
    }

    // 输出诊断日志摘要
    /**
     * 记录 AI 思考结果诊断日志
     *
     * @param difficulty 难度档位
     * @param aiColor AI 执子颜色值
     * @param thinkResult 思考结果
     */
    fun logResult(difficulty: GomokuDifficulty, aiColor: Int, thinkResult: AiThinkResult) {
        val r = thinkResult.move / GomokuConstants.SIZE
        val c = thinkResult.move % GomokuConstants.SIZE
        DiagLog.i(
            TAG,
            "AI 完成 难度=${difficulty.label} 执子=${if (aiColor == GomokuConstants.BLACK) "黑" else "白"} " +
                "来源=${thinkResult.source} 深度=${thinkResult.depth} 节点=${thinkResult.nodes} " +
                "分值=${thinkResult.score} 用时=${thinkResult.elapsedMs}ms 最佳点=${formatGomokuPoint(r, c)}",
        )
    }

    // 获取对手颜色值
    /**
     * 获取对手颜色值
     *
     * @param player 当前颜色值
     * @return 对手颜色值
     */
    private fun opponent(player: Int): Int =
        if (player == GomokuConstants.WHITE) GomokuConstants.BLACK else GomokuConstants.WHITE

    // 打包行列坐标为线性下标
    /**
     * 将行列坐标打包为线性下标
     *
     * @param r 行
     * @param c 列
     * @return r*15+c
     */
    private fun pack(r: Int, c: Int): Int = r * GomokuConstants.SIZE + c

    /** 简单档随机扰动概率。 */
    private const val EASY_RANDOM_PROBABILITY = 0.10
}
