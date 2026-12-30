package my.bridge.com.game.doudizhu

import android.content.Context

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

import my.bridge.com.core.common.DiagLog

/**
 * 斗地主对局控制器（经典叫抢加倍流程状态机 + AI 调度 + 存档 + 音效）。
 *
 * 逻辑与 HTML 原型 `assets/design/ui-mockup-doudizhu.html` 一一对应：
 * 叫地主 → 抢地主 → 加倍 → 出牌 → 结算，AI 三档难度、精确念牌、
 * 顶部记牌器、本地战绩与未完成对局自动存档。
 */
object DoudizhuController {

    private const val TAG = "斗地主"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(DoudizhuUiState())

    /** 界面状态流。 */
    val state: StateFlow<DoudizhuUiState> = _state.asStateFlow()

    private var appContext: Context? = null
    private var initialized = false
    private var pageVisible = false
    private var hostForeground = false
    private var hasSession = false

    /** 代次令牌：新一局/离开/后台时自增，用于丢弃过期延迟回调。 */
    private var roundToken = 0L

    private var stats = DdzStats()
    private var difficulty = DdzDifficulty.NORMAL
    private var soundOn = true
    private var musicOn = true

    private var calloutInfo: DdzCalloutInfo? = null
    private var toastInfo: DdzToastInfo? = null
    private var resultInfo: DdzResultInfo? = null
    private var calloutSeq = 0L
    private var toastSeq = 0L
    private var idleQuoteJob: Job? = null

    private var game = freshState()

    /**
     * 一局对局的内部可变状态（字段含义与 HTML 原型 state 一致）。
     */
    private class GameState {
        var phase: String = "idle"
        var hands: MutableList<MutableList<DdzCard>> = MutableList(3) { ArrayList() }
        var bottom: MutableList<DdzCard> = ArrayList()
        var landlord: Int = -1
        var multiplier: Int = 1
        var callOrder: MutableList<Int> = mutableListOf(0, 1, 2)
        var callIndex: Int = 0
        var passed: MutableList<Boolean> = mutableListOf(false, false, false)
        var caller: Int = -1
        var robQueue: MutableList<Int> = ArrayList()
        var robIndex: Int = 0
        var landlordCandidate: Int = -1
        var doubleQueue: MutableList<Int> = ArrayList()
        var doubleIndex: Int = 0
        var doubleFlags: MutableList<Boolean> = mutableListOf(false, false, false)
        var turn: Int = 0
        var lastPlay: DdzLastPlay? = null
        var passes: Int = 0
        var lastPlays: MutableList<DdzPlay?> = mutableListOf(null, null, null)
        var playedCount: MutableList<Int> = mutableListOf(0, 0, 0)
        var playedCards: MutableList<DdzCard> = ArrayList()
        var selected: MutableSet<Int> = HashSet()
        var hintMoves: MutableList<DdzMove> = ArrayList()
        var hintIndex: Int = 0
        var hintType: String = ""
        var bubbles: MutableList<String> = mutableListOf("", "", "")
        var message: String = "点击「新一局」开始"
    }

    // 创建全新对局状态
    /**
     * 创建一份初始的空对局状态
     *
     * @return 全新的内部对局状态
     */
    private fun freshState(): GameState = GameState()

    // 初始化持久化配置
    /**
     * 初始化持久化配置（幂等）
     *
     * 读取战绩、AI 难度与背景音乐开关。
     *
     * @param context 任意上下文，内部使用 applicationContext
     */
    private fun ensureInitialized(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        appContext = app
        stats = DoudizhuPrefs.loadStats(app)
        difficulty = DoudizhuPrefs.loadDifficulty(app)
        musicOn = DoudizhuPrefs.loadMusicOn(app)
        initialized = true
    }

    // 进入对局页
    /**
     * 进入斗地主页面
     *
     * 首次进入恢复未完成存档或展示开始界面；页面重建时保留当前对局并恢复 AI 调度。
     *
     * @param context 任意上下文，内部使用 applicationContext
     */
    fun enter(context: Context) {
        ensureInitialized(context)
        pageVisible = true
        hostForeground = true
        DoudizhuSound.init(context)
        DoudizhuSound.musicOn = musicOn
        DoudizhuSound.setHostActive(true)
        if (!hasSession) {
            hasSession = true
            val restored = restoreGameState()
            render()
            if (restored) toast("已恢复上次未完成的对局")
            resumeAiIfNeeded()
        } else {
            render()
            resumeAiIfNeeded()
        }
        DiagLog.i(TAG, "进入斗地主页面 难度=${difficulty.label} 音乐=${if (musicOn) "开" else "关"}")
    }

    // 页面组合销毁回调
    /**
     * 页面组合销毁时取消待执行的 AI 与延迟任务
     *
     * 保留当前对局状态以便页面重建后继续；主动返回由 [leavePage] 清理会话。
     */
    fun onPageDispose() {
        pageVisible = false
        hostForeground = false
        roundToken++
        clearIdleQuote()
        DoudizhuSound.setHostActive(false)
    }

    // 宿主前台回调
    /**
     * 页面回到前台时恢复背景音乐与 AI 调度
     */
    fun onHostStart() {
        if (!pageVisible || hostForeground) return
        hostForeground = true
        DoudizhuSound.setHostActive(true)
        resumeAiIfNeeded()
    }

    // 宿主后台回调
    /**
     * 页面进入后台时暂停背景音乐并取消延迟任务
     */
    fun onHostStop() {
        if (!pageVisible) return
        hostForeground = false
        roundToken++
        clearIdleQuote()
        DoudizhuSound.setHostActive(false)
    }

    // 主动返回游戏中心
    /**
     * 主动返回游戏中心：终止当前会话并释放音频资源
     *
     * 未完成对局已在状态变化时自动存档，下次进入可恢复。
     */
    fun leavePage() {
        pageVisible = false
        hostForeground = false
        roundToken++
        clearIdleQuote()
        hasSession = false
        DoudizhuSound.release()
        DiagLog.i(TAG, "退出斗地主页面")
    }

    // 发布界面状态并持久化
    /**
     * 发布最新界面状态并写入未完成对局存档
     */
    private fun render() {
        publish()
        persistGameState()
    }

    // 发布界面状态
    /**
     * 将当前内部状态构建为不可变 UI 快照并推送给 Compose
     */
    private fun publish() {
        val st = game
        _state.value = DoudizhuUiState(
            phase = st.phase,
            hands = st.hands.map { it.toList() },
            bottom = st.bottom.toList(),
            landlord = st.landlord,
            multiplier = st.multiplier,
            turn = st.turn,
            lastPlays = st.lastPlays.toList(),
            selected = st.selected.toSet(),
            bubbles = st.bubbles.toList(),
            message = st.message,
            activeActor = activeActor(),
            doubleFlags = st.doubleFlags.toList(),
            playedCards = st.playedCards.toList(),
            hasLastPlay = st.lastPlay != null,
            hintType = st.hintType,
            stats = stats,
            difficulty = difficulty,
            soundOn = soundOn,
            musicOn = musicOn,
            callout = calloutInfo,
            toast = toastInfo,
            result = resultInfo,
        )
    }

    // 延迟调度（带代次令牌）
    /**
     * 延迟执行回调，仅当对局代次未变化且页面仍可见时生效
     *
     * @param ms 延迟毫秒数
     * @param block 待执行回调
     */
    private fun schedule(ms: Long, block: () -> Unit) {
        val token = roundToken
        scope.launch {
            delay(ms)
            if (token == roundToken && pageVisible && hostForeground) block()
        }
    }

    // 当前阶段是否轮到指定玩家
    /**
     * 判断当前阶段是否轮到指定玩家操作
     *
     * @param p 玩家索引
     * @return 轮到该玩家返回 true
     */
    private fun isActorTurn(p: Int): Boolean = when (game.phase) {
        "call" -> game.callOrder.getOrNull(game.callIndex) == p
        "rob" -> game.robQueue.getOrNull(game.robIndex) == p
        "double" -> game.doubleQueue.getOrNull(game.doubleIndex) == p
        "play" -> game.turn == p
        else -> false
    }

    // 获取当前行动玩家
    /**
     * 获取当前阶段正在操作的玩家索引
     *
     * @return 玩家索引；无行动方返回 -1
     */
    private fun activeActor(): Int = when (game.phase) {
        "call" -> game.callOrder.getOrNull(game.callIndex) ?: -1
        "rob" -> game.robQueue.getOrNull(game.robIndex) ?: -1
        "double" -> game.doubleQueue.getOrNull(game.doubleIndex) ?: -1
        "play" -> game.turn
        else -> -1
    }

    // 显示轻提示
    /**
     * 显示 1.5 秒自动消失的轻提示
     *
     * @param msg 提示文案
     */
    private fun toast(msg: String) {
        val info = DdzToastInfo(msg, ++toastSeq)
        toastInfo = info
        publish()
        scope.launch {
            delay(1500)
            if (toastInfo?.seq == info.seq) {
                toastInfo = null
                publish()
            }
        }
    }

    // 显示中央大字报牌
    /**
     * 触发中央大字报牌动画
     *
     * @param text 展示文案
     */
    private fun showCallout(text: String) {
        calloutInfo = DdzCalloutInfo(text, ++calloutSeq)
    }

    // 开始新一局
    /**
     * 开始新一局：洗牌发牌并进入叫地主阶段
     */
    fun startRound() {
        roundToken++
        resultInfo = null
        calloutInfo = null
        val deck = DdzRules.shuffle(DdzRules.makeDeck())
        val newHands: MutableList<MutableList<DdzCard>> = MutableList(3) { ArrayList() }
        for (i in 0 until 51) newHands[i % 3].add(deck[i])
        val newBottom = deck.subList(51, 54).toMutableList()
        for (i in 0 until 3) {
            newHands[i] = DdzRules.sortCards(newHands[i]).toMutableList()
        }
        val st = freshState()
        st.phase = "call"
        st.hands = newHands
        st.bottom = newBottom
        st.callOrder = mutableListOf(0, 1, 2)
        st.callIndex = 0
        st.message = "轮到你叫地主：牌好就叫，否则不叫"
        game = st
        clearIdleQuote()
        sfxDeal()
        render()
        if (kotlin.random.Random.nextDouble() < 0.3) {
            val greetToken = roundToken
            schedule(1100) {
                if (greetToken == roundToken && game.phase == "call") {
                    val p = if (kotlin.random.Random.nextBoolean()) 1 else 2
                    val line = if (kotlin.random.Random.nextBoolean()) "v1_03_hello" else "v2_01_hello"
                    aiSayQuote(p, line)
                }
            }
        }
    }

    // 玩家选择叫地主/不叫
    /**
     * 玩家点击叫地主或不叫
     *
     * @param call true 叫地主，false 不叫
     */
    fun humanCall(call: Boolean) {
        if (game.phase != "call" || game.callOrder.getOrNull(game.callIndex) != 0) return
        processCall(0, call)
    }

    // 处理叫地主
    /**
     * 处理指定玩家的叫地主决策
     *
     * @param p 玩家索引
     * @param call true 叫地主，false 不叫
     */
    private fun processCall(p: Int, call: Boolean) {
        if (game.phase != "call" || game.callOrder.getOrNull(game.callIndex) != p) return
        if (call) sfxCallLandlord() else sfxNoCall()
        game.bubbles[p] = if (call) "叫地主" else "不叫"
        game.message = DdzConstants.playerNames[p] + if (call) "：叫地主！" else "：不叫"
        showCallout(if (call) "叫地主" else "不叫")
        if (call) {
            game.caller = p
            game.landlordCandidate = p
            setupRobPhase(p)
            return
        }
        game.passed[p] = true
        game.callIndex++
        if (game.callIndex >= game.callOrder.size) {
            game.message = "三家都不叫，重新发牌…"
            render()
            schedule(950) { startRound() }
            return
        }
        val next = game.callOrder[game.callIndex]
        render()
        if (next != 0) schedule(780) { aiCall(next) }
    }

    // AI 叫地主决策
    /**
     * AI 根据手牌强度决定是否叫地主
     *
     * @param p AI 玩家索引
     */
    private fun aiCall(p: Int) {
        if (game.phase != "call" || game.callOrder.getOrNull(game.callIndex) != p) return
        val desire = DdzAi.evaluateBid(game.hands[p], p)
        val threshold = if (difficulty == DdzDifficulty.EASY) 2 else 1
        processCall(p, desire >= threshold)
    }

    // 进入抢地主阶段
    /**
     * 叫地主成功后进入抢地主阶段并安排抢地主队列
     *
     * @param caller 叫地主的玩家索引
     */
    private fun setupRobPhase(caller: Int) {
        val queue = ArrayList<Int>()
        for (i in 1..2) {
            val p = (caller + i) % 3
            if (!game.passed[p]) queue.add(p)
        }
        game.robQueue = queue
        game.robIndex = 0
        game.phase = "rob"
        if (queue.isEmpty()) {
            finishRob()
            return
        }
        val actor = queue[0]
        game.message = DdzConstants.playerNames[caller] + " 叫地主，等待 " +
            DdzConstants.playerNames[actor] + " 抢地主"
        render()
        if (actor != 0) schedule(780) { aiRob(actor) }
    }

    // 玩家选择抢地主/不抢
    /**
     * 玩家点击抢地主或不抢
     *
     * @param rob true 抢地主，false 不抢
     */
    fun humanRob(rob: Boolean) {
        if (game.phase != "rob" || game.robQueue.getOrNull(game.robIndex) != 0) return
        processRob(0, rob)
    }

    // 处理抢地主
    /**
     * 处理指定玩家的抢地主决策
     *
     * @param p 玩家索引
     * @param rob true 抢地主并加倍倍数
     */
    private fun processRob(p: Int, rob: Boolean) {
        if (game.phase != "rob" || game.robQueue.getOrNull(game.robIndex) != p) return
        if (rob) {
            sfxRobLandlord()
            game.landlordCandidate = p
            game.multiplier *= 2
            game.bubbles[p] = "抢地主"
            game.message = DdzConstants.playerNames[p] + "：抢地主！倍数 ×2"
            showCallout("抢地主")
        } else {
            sfxNoRob()
            game.bubbles[p] = "不抢"
            game.message = DdzConstants.playerNames[p] + "：不抢"
            showCallout("不抢")
        }
        game.robIndex++
        if (game.robIndex >= game.robQueue.size) {
            finishRob()
            return
        }
        val next = game.robQueue[game.robIndex]
        render()
        if (next != 0) schedule(780) { aiRob(next) }
    }

    // AI 抢地主决策
    /**
     * AI 根据手牌强度与难度决定是否抢地主
     *
     * @param p AI 玩家索引
     */
    private fun aiRob(p: Int) {
        if (game.phase != "rob" || game.robQueue.getOrNull(game.robIndex) != p) return
        val desire = DdzAi.evaluateBid(game.hands[p], p)
        val threshold = when (difficulty) {
            DdzDifficulty.EASY -> 3
            DdzDifficulty.HARD -> 1
            DdzDifficulty.NORMAL -> 2
        }
        processRob(p, desire >= threshold)
    }

    // 抢地主结束，确定地主
    /**
     * 抢地主结束：确定地主、翻开底牌并进入加倍阶段
     */
    private fun finishRob() {
        val landlord = game.landlordCandidate
        game.landlord = landlord
        game.hands[landlord] = DdzRules.sortCards(game.hands[landlord] + game.bottom).toMutableList()
        game.bubbles = mutableListOf("", "", "")
        game.doubleFlags = mutableListOf(false, false, false)
        game.doubleQueue = mutableListOf(landlord, (landlord + 1) % 3, (landlord + 2) % 3)
        game.doubleIndex = 0
        game.phase = "double"
        val actor = game.doubleQueue[0]
        game.message = if (actor == 0) {
            DdzConstants.playerNames[landlord] + " 成为地主（倍数 ×" + game.multiplier + "），轮到你选择是否加倍"
        } else {
            DdzConstants.playerNames[landlord] + " 成为地主（倍数 ×" + game.multiplier + "），等待 " +
                DdzConstants.playerNames[actor] + " 选择加倍"
        }
        if (soundOn) DoudizhuSound.playDoubleBeep()
        render()
        if (actor != 0) schedule(820) { aiDouble(actor) }
    }

    // 玩家选择加倍/不加倍
    /**
     * 玩家点击加倍或不加倍
     *
     * @param doubled true 加倍
     */
    fun humanDouble(doubled: Boolean) {
        if (game.phase != "double" || game.doubleQueue.getOrNull(game.doubleIndex) != 0) return
        processDouble(0, doubled)
    }

    // 处理加倍
    /**
     * 处理指定玩家的加倍决策
     *
     * @param p 玩家索引
     * @param doubled true 加倍
     */
    private fun processDouble(p: Int, doubled: Boolean) {
        if (game.phase != "double" || game.doubleQueue.getOrNull(game.doubleIndex) != p) return
        if (doubled) sfxDoubleAction() else sfxNoDouble()
        game.doubleFlags[p] = doubled
        game.bubbles[p] = if (doubled) "加倍" else "不加倍"
        game.message = DdzConstants.playerNames[p] + "：" + if (doubled) "加倍！" else "不加倍"
        showCallout(if (doubled) "加倍" else "不加倍")
        game.doubleIndex++
        if (game.doubleIndex >= game.doubleQueue.size) {
            finishDouble()
            return
        }
        val next = game.doubleQueue[game.doubleIndex]
        if (next != 0) {
            render()
            schedule(780) { aiDouble(next) }
        } else {
            game.message = "轮到你选择是否加倍"
            render()
        }
    }

    // AI 加倍决策
    /**
     * AI 根据手牌强度与难度决定是否加倍
     *
     * @param p AI 玩家索引
     */
    private fun aiDouble(p: Int) {
        if (game.phase != "double" || game.doubleQueue.getOrNull(game.doubleIndex) != p) return
        val desire = DdzAi.evaluateBid(game.hands[p], p)
        val threshold = if (difficulty == DdzDifficulty.EASY) 3 else 2
        processDouble(p, desire >= threshold)
    }

    // 加倍结束，进入出牌阶段
    /**
     * 加倍结束：清空牌桌进入出牌阶段，由地主先出牌
     */
    private fun finishDouble() {
        game.phase = "play"
        game.turn = game.landlord
        game.lastPlay = null
        game.passes = 0
        game.lastPlays = mutableListOf(null, null, null)
        game.bubbles = mutableListOf("", "", "")
        game.selected.clear()
        game.hintMoves.clear()
        game.hintIndex = 0
        game.hintType = ""
        game.message = if (game.landlord == 0) {
            "轮到你出牌：你是地主，请先出牌"
        } else {
            DdzConstants.playerNames[game.landlord] + " 是地主，等待对方出牌"
        }
        render()
        if (game.landlord == 0) scheduleIdleQuote() else clearIdleQuote()
        if (game.landlord != 0) schedule(820) { aiTurn() }
    }

    // 更新选中牌集合
    /**
     * 更新玩家当前选中的牌（点击或拖动连选后调用）
     *
     * @param ids 新的选中牌 id 集合
     */
    fun updateSelection(ids: Set<Int>) {
        if (game.phase != "play") return
        game.selected = ids.toMutableSet()
        game.hintMoves.clear()
        game.hintIndex = 0
        game.hintType = ""
        publish()
    }

    // 非出牌阶段点击手牌提示
    /**
     * 非出牌阶段点击手牌时给出阶段提示
     */
    fun notifyHandLocked() {
        if (game.phase == "call" || game.phase == "rob" || game.phase == "double") {
            toast("请先完成叫地主、抢地主与加倍")
        }
    }

    // 播放选牌音效
    /**
     * 播放点击或拖动选牌时的纸牌摩擦音与轻提示音
     */
    fun playSelectSound() {
        if (!soundOn) return
        DoudizhuSound.playCc0(true, 0.24f)
        DoudizhuSound.playBeep()
    }

    // 玩家点击出牌
    /**
     * 校验玩家选中的牌并执行出牌
     */
    fun playSelected() {
        if (game.phase != "play" || game.turn != 0) return
        clearIdleQuote()
        val cards = DdzRules.sortCards(game.hands[0].filter { it.id in game.selected })
        if (cards.isEmpty()) {
            toast("请先选择要出的牌")
            return
        }
        val typeInfo = DdzRules.findType(cards)
        if (typeInfo == null) {
            game.message = "所选牌不符合任何牌型，请重新选择"
            render()
            sfxError()
            return
        }
        if (game.lastPlay != null && !DdzRules.canBeat(typeInfo, game.lastPlay!!.typeInfo)) {
            game.message = "压不过上家的牌，换牌或点「不要」"
            render()
            sfxError()
            return
        }
        playCards(0, cards, typeInfo)
    }

    // 执行出牌
    /**
     * 执行指定玩家的出牌（扣手牌、记牌、倍数、音效、提示与胜负判断）
     *
     * @param p 玩家索引
     * @param cards 出的牌
     * @param typeInfo 牌型信息
     */
    private fun playCards(p: Int, cards: List<DdzCard>, typeInfo: DdzCardTypeInfo) {
        val ids = cards.map { it.id }.toSet()
        game.hands[p] = game.hands[p].filterNot { it.id in ids }.toMutableList()
        game.playedCount[p]++
        game.playedCards.addAll(cards)
        var extra = ""
        if (typeInfo.type == "bomb" || typeInfo.type == "rocket") {
            game.multiplier *= 2
            extra = if (typeInfo.type == "rocket") "「王炸」翻倍！" else "「炸弹」翻倍！"
            if (typeInfo.type == "rocket") sfxRocket() else sfxBomb()
        } else {
            sfxPlayCard(typeInfo)
        }
        game.lastPlay = DdzLastPlay(cards.toList(), typeInfo, p)
        game.lastPlays[p] = DdzPlay(cards.toList(), false)
        game.passes = 0
        if (p == 0) game.selected.clear()
        game.hintMoves.clear()
        game.hintIndex = 0
        game.hintType = ""
        game.bubbles[p] = ""
        val comboName = DdzRules.cardCombinationName(typeInfo)
        game.message = DdzConstants.playerNames[p] + " 出牌：" + comboName + if (extra.isNotEmpty()) " · $extra" else ""
        showCallout(comboName)
        render()

        // AI 剩余 2 张/1 张时用语音提醒
        if (p != 0 && game.hands[p].size in 1..2) {
            val remainCount = game.hands[p].size
            val warnToken = roundToken
            schedule(750) {
                if (warnToken == roundToken && game.phase == "play") {
                    if (remainCount == 2) aiSayTts(p, "warn_two", "我剩两张牌了！")
                    else aiSayTts(p, "warn_one", "我剩一张牌了！")
                }
            }
        }
        // 玩家打出长牌型/炸弹时，AI 用 B 站语音包台词捧场或接梗
        val isCombo = typeInfo.type in listOf(
            "straight", "pair_straight", "plane", "plane_single", "plane_pair",
            "four_two", "four_two_pairs",
        ) || cards.size >= 5
        if (p == 0 && isCombo) {
            val token = roundToken
            schedule(900) {
                if (token == roundToken && game.phase == "play") {
                    val speaker = if (kotlin.random.Random.nextBoolean()) 1 else 2
                    val lines = listOf("v1_07_good_cards", "v2_05_good_cards", "v1_05_cooperate", "v2_03_cooperate")
                    aiSayQuote(speaker, lines[kotlin.random.Random.nextInt(lines.size)])
                }
            }
        }
        if ((typeInfo.type == "bomb" || typeInfo.type == "rocket") && p == 0 &&
            kotlin.random.Random.nextDouble() < 0.6
        ) {
            val token = roundToken
            schedule(1350) {
                if (token == roundToken) {
                    val speaker = if (kotlin.random.Random.nextBoolean()) 1 else 2
                    val line = if (kotlin.random.Random.nextBoolean()) "v1_02_dont_go" else "v1_16_dont_go2"
                    aiSayQuote(speaker, line)
                }
            }
        }
        if (game.hands[p].isEmpty()) {
            endRound(p)
            return
        }
        advanceTurn()
    }

    // 轮到下一位玩家
    /**
     * 出牌后推进到下一家；若回到上一手出牌者则开启新一轮
     */
    private fun advanceTurn() {
        if (game.phase != "play") return
        game.turn = (game.turn + 1) % 3
        if (game.lastPlay != null && game.turn == game.lastPlay!!.player) {
            game.lastPlay = null
            game.passes = 0
            game.lastPlays = mutableListOf(null, null, null)
            game.message = "新一轮出牌，" + DdzConstants.playerNames[game.turn] + "请出牌"
        } else if (game.turn == 0 && game.lastPlay != null) {
            game.message = "轮到你：压过" + DdzConstants.playerNames[game.lastPlay!!.player] + "的" +
                DdzRules.cardCombinationName(game.lastPlay!!.typeInfo) + "，或者不要"
        } else if (game.turn == 0) {
            game.message = "轮到你出牌"
        }
        game.hintMoves.clear()
        game.hintIndex = 0
        game.hintType = ""
        render()
        if (game.turn == 0) scheduleIdleQuote() else clearIdleQuote()
        if (game.phase == "play" && game.turn != 0) schedule(780) { aiTurn() }
    }

    // 处理玩家不要
    /**
     * 处理指定玩家选择不要
     *
     * @param p 玩家索引
     */
    private fun passPlayer(p: Int) {
        if (game.phase != "play" || game.turn != p || game.lastPlay == null) return
        val passText = sfxPass()
        game.lastPlays[p] = DdzPlay(pass = true)
        game.passes++
        game.bubbles[p] = passText
        game.message = DdzConstants.playerNames[p] + "：" + passText
        if (p == 0) game.selected.clear()
        game.hintMoves.clear()
        game.hintIndex = 0
        game.hintType = ""
        showCallout(passText)
        val next = (game.turn + 1) % 3
        if (next == game.lastPlay!!.player) {
            game.turn = next
            game.lastPlay = null
            game.passes = 0
            game.lastPlays = mutableListOf(null, null, null)
            game.message = "两家都不要，" + DdzConstants.playerNames[next] + "重新出牌"
            render()
            if (next == 0) scheduleIdleQuote() else clearIdleQuote()
            if (next != 0) schedule(780) { aiTurn() }
        } else {
            game.turn = next
            if (next == 0 && game.lastPlay != null) {
                game.message = "轮到你：压过" + DdzConstants.playerNames[game.lastPlay!!.player] + "的" +
                    DdzRules.cardCombinationName(game.lastPlay!!.typeInfo) + "，或者不要"
            }
            render()
            if (next == 0) scheduleIdleQuote() else clearIdleQuote()
            if (next != 0) schedule(780) { aiTurn() }
        }
    }

    // 玩家点击不要
    /**
     * 玩家点击不要按钮
     */
    fun humanPass() {
        if (game.phase != "play" || game.turn != 0) return
        clearIdleQuote()
        if (game.lastPlay == null) {
            toast("现在轮到你领出，不能不要")
            return
        }
        passPlayer(0)
    }

    // AI 行动
    /**
     * 当前 AI 玩家选择并执行出牌或不要
     */
    private fun aiTurn() {
        if (game.phase != "play" || game.turn == 0) return
        val p = game.turn
        val move = DdzAi.chooseAiMove(p, game.hands, game.landlord, game.lastPlay, difficulty)
        if (move == null) {
            if (game.lastPlay == null) {
                // 领出时若启发式未返回候选，兜底选代价最低的合法牌，避免卡死
                val fallback = DdzRules.generateMoves(game.hands[p])
                    .sortedBy { DdzRules.moveCost(it, game.hands[p]) }
                    .firstOrNull()
                if (fallback != null) {
                    playCards(p, fallback.cards, fallback.typeInfo)
                    return
                }
            }
            passPlayer(p)
            return
        }
        playCards(p, move.cards, move.typeInfo)
    }

    // 玩家点击提示
    /**
     * 循环推荐当前可出的合法牌型并自动选中
     */
    fun hintMove() {
        if (game.phase != "play" || game.turn != 0) return
        if (game.hintMoves.isEmpty()) {
            val legal = DdzRules.generateMoves(game.hands[0])
                .filter { DdzRules.canBeat(it.typeInfo, game.lastPlay?.typeInfo) }
                .sortedBy { DdzRules.moveCost(it, game.hands[0]) }
                .toMutableList()
            game.hintMoves = legal
            game.hintIndex = 0
            if (legal.isEmpty()) {
                game.hintType = ""
                game.message = if (game.lastPlay != null) "没有能压过的牌，点「不要」吧" else "没有可出的牌"
                render()
                sfxError()
                return
            }
        }
        val move = game.hintMoves[game.hintIndex % game.hintMoves.size]
        game.hintIndex++
        game.selected = move.cards.map { it.id }.toMutableSet()
        val typeName = DdzConstants.typeNames[move.typeInfo.type] ?: move.typeInfo.type
        game.hintType = typeName
        game.message = "提示：$typeName（${move.cards.size} 张）"
        if (soundOn) DoudizhuSound.playBeep()
        render()
    }

    // 结算本局
    /**
     * 结算本局胜负、倍数、积分与战绩并弹出结算弹窗
     *
     * @param winner 先出完牌的玩家索引
     */
    private fun endRound(winner: Int) {
        clearIdleQuote()
        game.phase = "over"
        val landlordWon = winner == game.landlord
        var springText = ""
        if (landlordWon) {
            val farmers = (0..2).filter { it != game.landlord }
            if (farmers.all { game.playedCount[it] == 0 }) {
                game.multiplier *= 2
                springText = "春天 ×2"
            }
        } else {
            if (game.playedCount[game.landlord] == 1) {
                game.multiplier *= 2
                springText = "反春天 ×2"
            }
        }
        val delta = IntArray(3)
        val landlordFactor = if (game.doubleFlags[game.landlord]) 2 else 1
        for (f in 0..2) {
            if (f == game.landlord) continue
            val farmerFactor = if (game.doubleFlags[f]) 2 else 1
            val stake = game.multiplier * landlordFactor * farmerFactor
            if (landlordWon) {
                delta[game.landlord] += stake
                delta[f] -= stake
            } else {
                delta[game.landlord] -= stake
                delta[f] += stake
            }
        }
        val playerWon = (game.landlord == 0) == landlordWon

        var newStats = stats.copy(total = stats.total + 1, score = stats.score + delta[0])
        if (playerWon) {
            val newStreak = stats.streak + 1
            newStats = newStats.copy(
                wins = stats.wins + 1,
                streak = newStreak,
                bestStreak = maxOf(stats.bestStreak, newStreak),
            )
            if (springText.isNotEmpty()) sfxSpring() else sfxWin()
        } else {
            newStats = newStats.copy(streak = 0)
            sfxLose()
        }
        stats = newStats
        DoudizhuPrefs.saveStats(requireContext(), stats)

        game.message = if (landlordWon) "地主获胜" else "农民获胜"
        game.bubbles = mutableListOf("", "", "")
        DoudizhuPrefs.clearGame(requireContext())
        resultInfo = buildResultInfo(playerWon, landlordWon, delta, springText)
        render()
        val endToken = roundToken
        schedule(1700) {
            if (endToken == roundToken && game.phase == "over") {
                val lines = if (playerWon) {
                    listOf("v1_02_dont_go", "v1_16_dont_go2", "v1_07_good_cards", "v2_05_good_cards")
                } else {
                    listOf("v1_11_play_again", "v1_13_goodbye", "v1_12_leave", "v2_09_play_again")
                }
                playPackVoice(lines[kotlin.random.Random.nextInt(lines.size)], false)
            }
        }
    }

    // 构建结算弹窗信息
    /**
     * 根据结算数据构建结算弹窗文案
     *
     * @param playerWon 玩家是否获胜
     * @param landlordWon 地主是否获胜
     * @param delta 三名玩家积分变化
     * @param springText 春天/反春天文案（无则为空）
     * @return 结算弹窗信息
     */
    private fun buildResultInfo(
        playerWon: Boolean,
        landlordWon: Boolean,
        delta: IntArray,
        springText: String,
    ): DdzResultInfo {
        val role = if (game.landlord == 0) "地主" else "农民"
        // 生成带符号的积分文本
        fun signed(n: Int): String = (if (n >= 0) "+" else "") + n
        val detail = buildString {
            append("底分 1 分 × 倍数 ").append(game.multiplier)
            if (springText.isNotEmpty()) append("（").append(springText).append("）")
            append("\n加倍情况：")
            append(
                (0..2).joinToString(" · ") { i ->
                    DdzConstants.playerNames[i] + if (game.doubleFlags[i]) "加倍" else "不加倍"
                },
            )
            append("\n地主 ").append(DdzConstants.playerNames[game.landlord])
                .append("：").append(signed(delta[game.landlord]))
                .append(" 分 · 你：").append(signed(delta[0])).append(" 分")
        }
        return DdzResultInfo(
            title = if (playerWon) "胜利" else "惜败",
            sub = (if (landlordWon) "地主获胜" else "农民获胜") + " · 你是" + role,
            deltaText = signed(delta[0]) + " 分",
            deltaPlus = delta[0] >= 0,
            detail = detail,
        )
    }

    // 关闭结算弹窗
    /**
     * 关闭结算弹窗并保留牌桌结果
     */
    fun dismissResult() {
        resultInfo = null
        render()
    }

    // 清理催促语音计时
    /**
     * 取消玩家 9 秒未出牌的催促语音任务
     */
    private fun clearIdleQuote() {
        idleQuoteJob?.cancel()
        idleQuoteJob = null
    }

    // 安排催促语音计时
    /**
     * 安排玩家 9 秒未出牌时的 AI 催促语音与气泡
     */
    private fun scheduleIdleQuote() {
        clearIdleQuote()
        if (!(game.phase == "play" && game.turn == 0)) return
        val token = roundToken
        idleQuoteJob = scope.launch {
            delay(9000)
            if (token == roundToken && pageVisible && hostForeground &&
                game.phase == "play" && game.turn == 0
            ) {
                val p = if (kotlin.random.Random.nextBoolean()) 1 else 2
                val line = if (kotlin.random.Random.nextBoolean()) "v1_06_hurry" else "v2_04_hurry"
                aiSayQuote(p, line)
            }
        }
    }

    // 切换音效开关
    /**
     * 切换音效开关并提示
     */
    fun toggleSound() {
        soundOn = !soundOn
        render()
        if (soundOn) DoudizhuSound.playBeep()
        toast(if (soundOn) "音效已开启" else "音效已关闭")
    }

    // 切换背景音乐
    /**
     * 切换背景音乐开关并持久化
     */
    fun toggleMusic() {
        musicOn = !musicOn
        DoudizhuPrefs.saveMusicOn(requireContext(), musicOn)
        DoudizhuSound.setMusicEnabled(musicOn)
        render()
        toast(if (musicOn) "背景音乐已开启" else "背景音乐已关闭")
    }

    // 切换 AI 难度
    /**
     * 切换 AI 难度并持久化
     *
     * @param value 目标难度
     */
    fun setDifficulty(value: DdzDifficulty) {
        difficulty = value
        DoudizhuPrefs.saveDifficulty(requireContext(), value)
        render()
        toast("AI 难度已切换为：${value.label}")
    }

    // 重置本地战绩
    /**
     * 清空本地累计战绩
     */
    fun resetStats() {
        stats = DdzStats()
        DoudizhuPrefs.saveStats(requireContext(), stats)
        render()
        toast("战绩已重置")
    }

    // 试听动作/牌型音效
    /**
     * 设置弹窗内试听指定动作/牌型音效
     *
     * @param id 试听条目标识
     */
    fun playPreviewSfx(id: String) {
        if (!soundOn) {
            soundOn = true
            render()
        }
        when (id) {
            "call" -> sfxCallLandlord()
            "nocall" -> sfxNoCall()
            "rob" -> sfxRobLandlord()
            "norob" -> sfxNoRob()
            "double" -> sfxDoubleAction()
            "nodouble" -> sfxNoDouble()
            "straight" -> sfxPlayCard(DdzCardTypeInfo("straight", 0, 5))
            "pairstraight" -> sfxPlayCard(DdzCardTypeInfo("pair_straight", 0, 6))
            "plane" -> sfxPlayCard(DdzCardTypeInfo("plane", 0, 6))
            "triple" -> sfxPlayCard(DdzCardTypeInfo("triple_single", 5, 4))
            "fourtwo" -> sfxPlayCard(DdzCardTypeInfo("four_two", 6, 6))
            "single" -> sfxPlayCard(DdzCardTypeInfo("pair", 3, 2))
            "bomb" -> sfxBomb()
            "rocket" -> sfxRocket()
            "pass" -> sfxPass()
            "win" -> sfxWin()
            "lose" -> sfxLose()
        }
    }

    // 试听角色语音包台词
    /**
     * 设置弹窗内试听 B 站语音包角色台词
     *
     * @param id 台词标识
     */
    fun playPreviewPack(id: String) {
        val item = DdzPackVoices.firstOrNull { it.id == id } ?: return
        playPackVoice(id, true)
        toast("试听：${item.text}")
    }

    // 播放角色语音包台词
    /**
     * 播放 B 站语音包台词，必要时自动开启音效
     *
     * @param id 台词标识
     * @param enableIfOff 音效关闭时是否自动开启
     * @return 是否成功提交播放
     */
    private fun playPackVoice(id: String, enableIfOff: Boolean): Boolean {
        if (DdzPackVoices.none { it.id == id }) return false
        if (!soundOn && enableIfOff) {
            soundOn = true
            render()
        }
        if (!soundOn) return false
        return DoudizhuSound.playPackVoice(id, 0.95f)
    }

    // AI 语音提醒
    /**
     * AI 剩余牌数语音提醒并弹气泡
     *
     * @param p AI 玩家索引
     * @param key 语音键
     * @param text 气泡文案
     */
    private fun aiSayTts(p: Int, key: String, text: String) {
        if (soundOn) DoudizhuSound.playVoice(key, 0.95f)
        if (p == 1 || p == 2) {
            game.bubbles[p] = text
            render()
            val token = roundToken
            scope.launch {
                delay(1800)
                if (token == roundToken && game.bubbles[p] == text) {
                    game.bubbles[p] = ""
                    render()
                }
            }
        }
    }

    // AI 角色台词气泡与语音
    /**
     * AI 说一句角色台词并弹气泡
     *
     * @param p AI 玩家索引
     * @param id 台词标识
     */
    private fun aiSayQuote(p: Int, id: String) {
        val item = DdzPackVoices.firstOrNull { it.id == id } ?: return
        if (soundOn) DoudizhuSound.playPackVoice(id, 0.95f)
        if (p == 1 || p == 2) {
            val text = item.text
            game.bubbles[p] = text
            render()
            val token = roundToken
            scope.launch {
                delay(2000)
                if (token == roundToken && game.bubbles[p] == text) {
                    game.bubbles[p] = ""
                    render()
                }
            }
        }
    }

    // 播放发牌音效
    /**
     * 播放发牌纸牌摩擦音效（连续 5 次）
     */
    private fun sfxDeal() {
        if (!soundOn) return
        for (i in 0 until 5) {
            scope.launch {
                delay(i * 55L)
                if (pageVisible && soundOn) DoudizhuSound.playCc0(true, 0.34f)
            }
        }
    }

    // 播放错误提示音
    /**
     * 播放非法操作提示音
     */
    private fun sfxError() {
        if (!soundOn) return
        DoudizhuSound.playErrorBeep()
    }

    // 播放叫地主语音
    /**
     * 播放叫地主真人语音
     */
    private fun sfxCallLandlord() {
        if (!soundOn) return
        if (!DoudizhuSound.playVoice("call_landlord")) DoudizhuSound.playBeep()
    }

    // 播放不叫语音
    /**
     * 播放不叫真人语音
     */
    private fun sfxNoCall() {
        if (!soundOn) return
        if (!DoudizhuSound.playVoice("no_call")) DoudizhuSound.playBeep()
    }

    // 播放抢地主语音
    /**
     * 播放抢地主真人语音
     */
    private fun sfxRobLandlord() {
        if (!soundOn) return
        if (!DoudizhuSound.playVoice("rob_landlord")) DoudizhuSound.playBeep()
    }

    // 播放不抢语音
    /**
     * 播放不抢真人语音
     */
    private fun sfxNoRob() {
        if (!soundOn) return
        if (!DoudizhuSound.playVoice("no_rob")) DoudizhuSound.playBeep()
    }

    // 播放加倍语音
    /**
     * 播放加倍真人语音
     */
    private fun sfxDoubleAction() {
        if (!soundOn) return
        if (!DoudizhuSound.playVoice("double")) DoudizhuSound.playBeep()
    }

    // 播放不加倍语音
    /**
     * 播放不加倍真人语音
     */
    private fun sfxNoDouble() {
        if (!soundOn) return
        if (!DoudizhuSound.playVoice("no_double")) DoudizhuSound.playBeep()
    }

    // 播放出牌语音与特效
    /**
     * 播放出牌纸牌声、精确念牌语音与飞机引擎特效
     *
     * @param typeInfo 出的牌型
     */
    private fun sfxPlayCard(typeInfo: DdzCardTypeInfo) {
        if (!soundOn) return
        val type = typeInfo.type
        DoudizhuSound.playCc0(false, 0.28f)
        if (type == "plane" || type == "plane_single" || type == "plane_pair") {
            DoudizhuSound.playAirplane(0.8f)
        }
        val voiceMap = mapOf(
            "single" to "single",
            "pair" to "pair",
            "triple" to "triple",
            "triple_single" to "triple_single",
            "triple_pair" to "triple_pair",
            "straight" to "straight",
            "pair_straight" to "pair_straight",
            "plane" to "plane",
            "plane_single" to "plane_wing",
            "plane_pair" to "plane_wing",
            "four_two" to "four_two",
            "four_two_pairs" to "four_two_pairs",
            "bomb" to "bomb",
            "rocket" to "rocket",
        )
        val exactKey = DdzRules.rankVoiceKey(type, typeInfo.main)
        val key = exactKey ?: voiceMap[type]
        val played = if (key != null) DoudizhuSound.playVoice(key, 0.96f) else false
        if (type == "bomb" || type == "rocket") {
            DoudizhuSound.playBombBoom(0.85f)
        }
        if (!played) DoudizhuSound.playBeep()
    }

    // 播放炸弹音效
    /**
     * 播放炸弹语音与“嘣”爆炸声
     */
    private fun sfxBomb() {
        if (!soundOn) return
        DoudizhuSound.playCc0(false, 0.24f)
        DoudizhuSound.playVoice("bomb")
        DoudizhuSound.playBombBoom(0.92f)
    }

    // 播放王炸音效
    /**
     * 播放王炸语音与连续两段爆炸声
     */
    private fun sfxRocket() {
        if (!soundOn) return
        DoudizhuSound.playCc0(false, 0.24f)
        DoudizhuSound.playVoice("rocket")
        DoudizhuSound.playBombBoom(0.9f)
        scope.launch {
            delay(260)
            if (pageVisible && soundOn) DoudizhuSound.playBombBoom(0.95f)
        }
    }

    // 播放不要语音
    /**
     * 随机播放“不要/要不起/过”语音并返回对应文案
     *
     * @return 本次选择的文案
     */
    private fun sfxPass(): String {
        val options = listOf(
            "pass_buyao" to "不要",
            "pass_yaobuqi" to "要不起",
            "pass_guo" to "过",
        )
        val pick = options[kotlin.random.Random.nextInt(options.size)]
        if (soundOn) DoudizhuSound.playVoice(pick.first)
        return pick.second
    }

    // 播放胜利语音
    /**
     * 播放胜利真人语音
     */
    private fun sfxWin() {
        if (!soundOn) return
        if (!DoudizhuSound.playVoice("win")) DoudizhuSound.playBeep()
    }

    // 播放失败语音
    /**
     * 播放失败真人语音
     */
    private fun sfxLose() {
        if (!soundOn) return
        if (!DoudizhuSound.playVoice("lose")) DoudizhuSound.playBeep()
    }

    // 播放春天语音
    /**
     * 播放春天语音并接胜利语音
     */
    private fun sfxSpring() {
        if (!soundOn) return
        if (DoudizhuSound.playVoice("spring")) {
            scope.launch {
                delay(900)
                if (pageVisible && soundOn) DoudizhuSound.playVoice("win")
            }
        } else {
            sfxWin()
        }
    }

    // 保存未完成对局存档
    /**
     * 将当前对局写入本地存档（结束或空闲时清除存档）
     */
    private fun persistGameState() {
        val ctx = appContext ?: return
        runCatching {
            if (game.phase == "idle" || game.phase == "over") {
                DoudizhuPrefs.clearGame(ctx)
                return
            }
            val snapshot = DdzSavedGame(
                phase = game.phase,
                hands = game.hands.map { it.toList() },
                bottom = game.bottom.toList(),
                landlord = game.landlord,
                multiplier = game.multiplier,
                callOrder = game.callOrder.toList(),
                callIndex = game.callIndex,
                passed = game.passed.toList(),
                caller = game.caller,
                robQueue = game.robQueue.toList(),
                robIndex = game.robIndex,
                landlordCandidate = game.landlordCandidate,
                doubleQueue = game.doubleQueue.toList(),
                doubleIndex = game.doubleIndex,
                doubleFlags = game.doubleFlags.toList(),
                turn = game.turn,
                lastPlay = game.lastPlay,
                passes = game.passes,
                lastPlays = game.lastPlays.toList(),
                playedCount = game.playedCount.toList(),
                playedCards = game.playedCards.toList(),
                bubbles = game.bubbles.toList(),
                message = game.message,
            )
            DoudizhuPrefs.saveGame(ctx, snapshot)
        }
    }

    // 恢复未完成对局存档
    /**
     * 读取并校验本地未完成对局存档，成功则替换当前对局状态
     *
     * @return 恢复成功返回 true
     */
    private fun restoreGameState(): Boolean {
        val ctx = appContext ?: return false
        return runCatching {
            val saved = DoudizhuPrefs.loadGame(ctx) ?: return false
            val allowed = listOf("call", "rob", "double", "play")
            val phase = saved.phase ?: return false
            if (phase !in allowed) return false
            val savedHands = saved.hands ?: return false
            if (savedHands.size != 3) return false
            val savedBottom = saved.bottom ?: return false
            if (savedBottom.size != 3) return false
            val restored = freshState()
            restored.phase = phase
            restored.hands = savedHands.map { it.toMutableList() }.toMutableList()
            restored.bottom = savedBottom.toMutableList()
            val savedLandlord = saved.landlord ?: -1
            restored.landlord = if (savedLandlord in -1..2) savedLandlord else -1
            restored.multiplier = maxOf(1, saved.multiplier ?: 1)
            restored.callOrder = (saved.callOrder ?: listOf(0, 1, 2)).toMutableList()
            restored.callIndex = (saved.callIndex ?: 0).coerceIn(0, restored.callOrder.size)
            restored.passed = (saved.passed ?: listOf(false, false, false)).toMutableList()
            restored.caller = saved.caller ?: -1
            restored.robQueue = (saved.robQueue ?: emptyList()).toMutableList()
            restored.robIndex = (saved.robIndex ?: 0).coerceIn(0, restored.robQueue.size)
            val savedCandidate = saved.landlordCandidate ?: -1
            restored.landlordCandidate = if (savedCandidate in 0..2) savedCandidate else -1
            restored.doubleQueue = (saved.doubleQueue ?: emptyList()).toMutableList()
            restored.doubleIndex = (saved.doubleIndex ?: 0).coerceIn(0, restored.doubleQueue.size)
            restored.doubleFlags = (saved.doubleFlags ?: listOf(false, false, false)).toMutableList()
            restored.turn = saved.turn ?: 0
            restored.lastPlay = saved.lastPlay
            restored.passes = saved.passes ?: 0
            val lastPlays = saved.lastPlays
            restored.lastPlays = if (lastPlays != null && lastPlays.size == 3) {
                lastPlays.toMutableList()
            } else {
                mutableListOf(null, null, null)
            }
            restored.playedCount = (saved.playedCount ?: listOf(0, 0, 0)).toMutableList()
            restored.playedCards = (saved.playedCards ?: emptyList()).toMutableList()
            val bubbles = saved.bubbles
            restored.bubbles = if (bubbles != null && bubbles.size == 3) {
                bubbles.toMutableList()
            } else {
                mutableListOf("", "", "")
            }
            restored.message = saved.message ?: "已恢复上次未完成对局"
            game = restored
            true
        }.getOrDefault(false)
    }

    // 恢复后继续推进 AI
    /**
     * 若当前行动方为 AI，则在短暂延迟后恢复推进流程
     */
    private fun resumeAiIfNeeded() {
        val actor = activeActor()
        if (actor <= 0) return
        when (game.phase) {
            "call" -> schedule(800) { aiCall(actor) }
            "rob" -> schedule(800) { aiRob(actor) }
            "double" -> schedule(800) { aiDouble(actor) }
            "play" -> schedule(800) { aiTurn() }
        }
    }

    // 获取应用上下文
    /**
     * 获取已初始化的应用上下文
     *
     * @return 应用上下文
     */
    private fun requireContext(): Context =
        appContext ?: error("DoudizhuController 尚未初始化")
}
