package my.bridge.com.game.gomoku

/**
 * 搜索异常：用于在时间预算耗尽、节点超限或协程取消时快速展开递归栈。
 *
 * 单例且不填充堆栈，避免异常创建开销；捕获方为根迭代加深循环。
 */
internal object GomokuSearchAbort : RuntimeException("五子棋搜索中止") {
    override fun fillInStackTrace(): Throwable = this
}

/**
 * 五子棋搜索配置（按难度档位生成）。
 *
 * @param maxDepth 最大迭代加深深度
 * @param timeLimitMs 软时间预算（毫秒，达到后不再开启新迭代）
 * @param hardLimitMs 硬时间上限（毫秒，搜索过程中到达立即中止）
 * @param rootWidth 根节点候选宽度
 * @param innerWidth 内部节点候选宽度
 * @param ttBits 置换表容量指数（2^ttBits 项）
 * @param threatExtension 是否开启冲四威胁延伸
 * @param maxNodes 节点数硬上限
 * @param enableVcf 是否开启 VCF 连续冲四搜索
 * @param vcfDepth VCF 最大进攻手数
 * @param vcfTimeMs VCF 时间上限（毫秒）
 * @param enableVct 是否开启 VCT 连续威胁搜索
 * @param vctDepth VCT 最大进攻手数
 * @param vctTimeMs VCT 时间上限（毫秒）
 * @param randomNoise 是否启用简单档拟人随机扰动
 */
data class GomokuSearchConfig(
    val maxDepth: Int,
    val timeLimitMs: Long,
    val hardLimitMs: Long,
    val rootWidth: Int,
    val innerWidth: Int,
    val ttBits: Int,
    val threatExtension: Boolean,
    val maxNodes: Long,
    val enableVcf: Boolean,
    val vcfDepth: Int,
    val vcfTimeMs: Long,
    val enableVct: Boolean,
    val vctDepth: Int,
    val vctTimeMs: Long,
    val randomNoise: Boolean,
)

/**
 * 根节点候选评分。
 *
 * @param move 线性下标（r*15+c）
 * @param score 搜索分值
 */
data class GomokuScoredMove(val move: Int, val score: Int)

/**
 * 搜索最终结果。
 *
 * @param move 最佳落子线性下标
 * @param score 最佳分值
 * @param depth 实际完成的最大深度
 * @param nodes 搜索节点数
 * @param elapsedMs 搜索耗时（毫秒）
 * @param topMoves 根节点候选评分列表（按分值降序，用于简单档随机扰动）
 * @param source 决策来源说明
 */
data class GomokuSearchResult(
    val move: Int,
    val score: Int,
    val depth: Int,
    val nodes: Long,
    val elapsedMs: Long,
    val topMoves: List<GomokuScoredMove>,
    val source: String,
)

/**
 * 五子棋 Alpha-Beta 搜索器。
 *
 * 组合实现：
 * - 负极大 + Alpha-Beta 剪枝；
 * - 迭代加深（2,4,6...，随时保留已完成迭代的最佳走法）；
 * - 置换表（Zobrist 键 + 完整 key 校验 + 深度/边界标志/最佳走法）；
 * - 走法排序（置换表最佳走法、点分排序、杀手走法、历史启发）；
 * - 冲四威胁延伸（强制序列不因深度边界截断）；
 * - 时间预算、节点上限与协作取消检查（每 1024 节点）。
 *
 * 搜索器本身持有可复用的置换表与走法缓冲，避免每手重复分配大数组。
 */
class GomokuSearch(
    private val board: GomokuBoard,
    private val evaluator: GomokuEvaluator,
) {

    /** 置换表容量指数（当前已分配）。 */
    private var ttBits: Int = 0

    /** 置换表掩码。 */
    private var ttMask: Int = 0

    /** 置换表完整哈希键。 */
    private var ttKeys = LongArray(0)

    /** 置换表最佳走法。 */
    private var ttMoves = IntArray(0)

    /** 置换表分值。 */
    private var ttScores = IntArray(0)

    /** 置换表搜索深度。 */
    private var ttDepths = ByteArray(0)

    /** 置换表边界标志（0 空 / 1 EXACT / 2 LOWER / 3 UPPER）。 */
    private var ttFlags = ByteArray(0)

    /** 每个 ply 的候选走法缓冲（避免递归节点分配对象）。 */
    private val moveBuffers: Array<IntArray> =
        Array(GomokuConstants.CELL_COUNT + 1) { IntArray(GomokuConstants.CELL_COUNT) }

    /** 每个 ply 的候选排序分缓冲。 */
    private val scoreBuffers: Array<IntArray> =
        Array(GomokuConstants.CELL_COUNT + 1) { IntArray(GomokuConstants.CELL_COUNT) }

    /** 杀手走法（每层 2 个）。 */
    private val killers = IntArray((GomokuConstants.CELL_COUNT + 1) * 2) { -1 }

    /** 历史启发表（按颜色分 2 组，每组 225 项）。 */
    private val history = IntArray(2 * GomokuConstants.CELL_COUNT)

    /** 当前搜索配置。 */
    private lateinit var config: GomokuSearchConfig

    /** 当前搜索的取消检查回调。 */
    private var isActiveCheck: () -> Boolean = { true }

    /** 当前搜索时间起点与截止时间（纳秒）。 */
    private var startNanos: Long = 0L
    private var softDeadlineNanos: Long = 0L
    private var hardDeadlineNanos: Long = 0L

    /** 当前搜索节点数。 */
    private var nodes: Long = 0L

    // 确保置换表容量
    /**
     * 确保置换表至少具备指定容量
     *
     * 仅在需要更大容量时重新分配，难度降低时保留已有容量避免反复分配。
     *
     * @param bits 容量指数（2^bits 项）
     */
    fun ensureTt(bits: Int) {
        val normalized = bits.coerceIn(8, 20)
        if (ttBits >= normalized) return
        val size = 1 shl normalized
        ttBits = normalized
        ttMask = size - 1
        ttKeys = LongArray(size)
        ttMoves = IntArray(size) { -1 }
        ttScores = IntArray(size)
        ttDepths = ByteArray(size)
        ttFlags = ByteArray(size)
    }

    // 清空置换表
    /**
     * 清空置换表条目（保留已分配数组）
     *
     * 新开一局时调用，避免上一局残留条目占用缓存或误命中。
     */
    fun clearTt() {
        ttFlags.fill(0)
        ttMoves.fill(-1)
        ttDepths.fill(0)
    }

    // 执行带时间预算的搜索
    /**
     * 对当前局面执行迭代加深 Alpha-Beta 搜索
     *
     * 从深度 2 开始逐层加深，软时间预算耗尽后不再开启新迭代；
     * 搜索中到达硬时间上限/节点上限/取消时，返回上一次完整迭代的最佳走法。
     *
     * @param side 当前行棋方颜色值（1 黑 / 2 白）
     * @param config 搜索配置
     * @param isActive 协作取消检查回调（返回 false 时尽快中止）
     * @param maxDepthOverride 可选深度覆盖（基准测试/指定深度用）
     * @return 搜索结果
     */
    fun search(
        side: Int,
        config: GomokuSearchConfig,
        isActive: () -> Boolean,
        maxDepthOverride: Int? = null,
    ): GomokuSearchResult {
        this.config = config
        this.isActiveCheck = isActive
        startNanos = System.nanoTime()
        softDeadlineNanos = startNanos + config.timeLimitMs * 1_000_000L
        hardDeadlineNanos = startNanos + config.hardLimitMs * 1_000_000L
        nodes = 0L
        killers.fill(-1)
        history.fill(0)
        ensureTt(config.ttBits)

        // 先做一次静态候选生成，作为首轮中止时的兜底
        val fallbackCount = generateCandidates(side, config.rootWidth, -1, 0)
        val fallbackMove = when {
            fallbackCount > 0 -> moveBuffers[0][0]
            board.moveCount == 0 -> GomokuConstants.CENTER * GomokuConstants.SIZE + GomokuConstants.CENTER
            else -> findAnyEmptyMove()
        }

        val maxDepth = (maxDepthOverride ?: config.maxDepth).coerceAtLeast(1)
        var bestMove = fallbackMove
        var bestScore = 0
        var completedDepth = 0
        var topMoves: List<GomokuScoredMove> = listOf(GomokuScoredMove(fallbackMove, 0))
        var preferredMove = -1

        var depth = 2
        if (maxDepth < 2) depth = 1
        while (depth <= maxDepth) {
            // 软预算检查：已经完成至少一轮且到达软截止则结束加深
            if (completedDepth > 0 && System.nanoTime() >= softDeadlineNanos) break
            if (System.nanoTime() >= hardDeadlineNanos) break
            try {
                val outcome = searchRoot(depth, side, preferredMove)
                if (outcome.bestMove >= 0) {
                    bestMove = outcome.bestMove
                    bestScore = outcome.bestScore
                    completedDepth = depth
                    preferredMove = outcome.bestMove
                    if (outcome.scoredMoves.isNotEmpty()) topMoves = outcome.scoredMoves
                    // 已找到必胜/必败分值，无需继续加深
                    if (bestScore > MATE_BOUND || bestScore < -MATE_BOUND) break
                }
            } catch (e: GomokuSearchAbort) {
                break
            }
            depth += 1
        }

        val elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L
        return GomokuSearchResult(
            move = bestMove,
            score = bestScore,
            depth = completedDepth,
            nodes = nodes,
            elapsedMs = elapsedMs,
            topMoves = topMoves,
            source = "AlphaBeta",
        )
    }

    // 搜索根节点一层
    /**
     * 搜索根节点：对全部根候选执行窗口搜索并排序
     *
     * @param depth 当前迭代深度
     * @param side 当前行棋方
     * @param preferredMove 上一轮最佳走法（用于排序优先）
     * @return 根节点结果
     */
    private fun searchRoot(depth: Int, side: Int, preferredMove: Int): RootOutcome {
        val opp = opponent(side)
        val count = generateCandidates(side, config.rootWidth, preferredMove, 0)
        if (count == 0) return RootOutcome(-1, 0, emptyList())
        val moves = moveBuffers[0]
        val scored = ArrayList<GomokuScoredMove>(count)
        var alpha = -INF_SCORE
        var bestMove = -1
        var bestScore = -INF_SCORE

        for (i in 0 until count) {
            nodes++
            checkAbort()
            val move = moves[i]
            val r = move / GomokuConstants.SIZE
            val c = move % GomokuConstants.SIZE
            val moveAttack = evaluator.pointScore(side, move)
            board.place(r, c, side)
            evaluator.afterBoardChange(r, c)
            val score: Int
            try {
                score = if (board.isWinAt(r, c, side)) {
                    WIN_SCORE - 1
                } else {
                    val extension = if (config.threatExtension && moveAttack >= GomokuPatternTable.SCORE_FOUR) 1 else 0
                    -negamax(depth - 1 + extension, -INF_SCORE, -alpha, opp, 1)
                }
            } finally {
                board.undo()
                evaluator.afterBoardChange(r, c)
            }
            scored.add(GomokuScoredMove(move, score))
            if (score > bestScore) {
                bestScore = score
                bestMove = move
            }
            if (bestScore > alpha) alpha = bestScore
        }
        scored.sortByDescending { it.score }
        return RootOutcome(bestMove, bestScore, scored)
    }

    // 负极大 Alpha-Beta 搜索
    /**
     * 负极大 Alpha-Beta 递归搜索
     *
     * @param depth 剩余搜索深度
     * @param alpha 当前 Alpha 下界
     * @param beta 当前 Beta 上界
     * @param side 当前行棋方颜色值
     * @param ply 当前层数（用于距离胜负分与走法缓冲）
     * @return 当前行棋方视角的最佳分值
     */
    private fun negamax(depth: Int, alphaIn: Int, beta: Int, side: Int, ply: Int): Int {
        nodes++
        checkAbort()
        if (depth <= 0 || ply >= GomokuConstants.CELL_COUNT) return evaluator.staticEval(side)

        val key = board.hashWithSide(side)
        val ttIdx = ttIndex(key)
        var alpha = alphaIn
        var ttMove = -1
        if (ttFlags[ttIdx].toInt() != 0 && ttKeys[ttIdx] == key) {
            val flag = ttFlags[ttIdx].toInt()
            val storedDepth = ttDepths[ttIdx].toInt()
            val ttScore = fromTtScore(ttScores[ttIdx], ply)
            ttMove = ttMoves[ttIdx]
            if (storedDepth >= depth) {
                when (flag) {
                    TT_EXACT -> return ttScore
                    TT_LOWER -> if (ttScore >= beta) return ttScore
                    TT_UPPER -> if (ttScore <= alpha) return ttScore
                }
            }
        }

        val alphaOrig = alpha
        val opp = opponent(side)
        val moveCount = generateCandidates(side, config.innerWidth, ttMove, ply)
        if (moveCount == 0) return 0
        val moves = moveBuffers[ply]

        var bestScore = -INF_SCORE
        var bestMove = -1
        for (i in 0 until moveCount) {
            val move = moves[i]
            val r = move / GomokuConstants.SIZE
            val c = move % GomokuConstants.SIZE
            val moveAttack = evaluator.pointScore(side, move)
            board.place(r, c, side)
            evaluator.afterBoardChange(r, c)
            val score: Int
            try {
                score = if (board.isWinAt(r, c, side)) {
                    WIN_SCORE - ply
                } else {
                    val extension = if (config.threatExtension && moveAttack >= GomokuPatternTable.SCORE_FOUR) 1 else 0
                    val nextDepth = depth - 1 + extension
                    -negamax(nextDepth, -beta, -alpha, opp, ply + 1)
                }
            } finally {
                board.undo()
                evaluator.afterBoardChange(r, c)
            }
            if (score > bestScore) {
                bestScore = score
                bestMove = move
            }
            if (bestScore > alpha) alpha = bestScore
            if (alpha >= beta) {
                // 更新杀手走法与历史启发
                val killerBase = ply * 2
                if (killers[killerBase] != bestMove) {
                    killers[killerBase + 1] = killers[killerBase]
                    killers[killerBase] = bestMove
                }
                val sideOffset = if (side == GomokuConstants.WHITE) GomokuConstants.CELL_COUNT else 0
                val historyIdx = sideOffset + bestMove
                history[historyIdx] = minOf(history[historyIdx] + depth * depth, 1_000_000)
                break
            }
        }

        // 写入置换表
        val flag = when {
            bestScore <= alphaOrig -> TT_UPPER
            bestScore >= beta -> TT_LOWER
            else -> TT_EXACT
        }
        ttKeys[ttIdx] = key
        ttMoves[ttIdx] = bestMove
        ttScores[ttIdx] = toTtScore(bestScore, ply)
        ttDepths[ttIdx] = depth.coerceIn(0, 127).toByte()
        ttFlags[ttIdx] = flag.toByte()
        return bestScore
    }

    // 生成并按启发分排序候选走法
    /**
     * 生成当前节点的候选走法并按启发分排序裁剪
     *
     * 候选仅包含空且 2 格邻域内有棋子的交叉点；排序综合
     * 己方进攻分、对方防守分、置换表最佳走法、杀手走法与历史启发。
     *
     * @param side 当前行棋方
     * @param width 保留的最大候选数
     * @param ttMove 置换表最佳走法（-1 表示无）
     * @param ply 当前层数（决定写入哪个缓冲）
     * @return 实际候选数（候选写入 moveBuffers[ply] 前 count 项）
     */
    private fun generateCandidates(side: Int, width: Int, ttMove: Int, ply: Int): Int {
        val moves = moveBuffers[ply]
        val scores = scoreBuffers[ply]
        val opp = opponent(side)
        val sideOffset = if (side == GomokuConstants.WHITE) GomokuConstants.CELL_COUNT else 0
        val killerBase = ply * 2
        val killer1 = killers[killerBase]
        val killer2 = killers[killerBase + 1]
        var count = 0

        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            val attack = evaluator.pointScore(side, idx)
            val defend = evaluator.pointScore(opp, idx)
            var score = attack * 100 + defend * 90
            if (idx == ttMove) {
                score = TT_MOVE_BONUS
            } else if (idx == killer1 || idx == killer2) {
                score += KILLER_BONUS
                score += minOf(history[sideOffset + idx], HISTORY_BONUS_CAP)
            } else {
                score += minOf(history[sideOffset + idx], HISTORY_BONUS_CAP)
            }
            moves[count] = idx
            scores[count] = score
            count++
        }
        if (count == 0) return 0

        // 部分选择排序：只选出前 width 个，避免全排序开销
        val take = minOf(width, count)
        for (i in 0 until take) {
            var best = i
            for (j in i + 1 until count) {
                if (scores[j] > scores[best]) best = j
            }
            if (best != i) {
                val tm = moves[i]
                moves[i] = moves[best]
                moves[best] = tm
                val ts = scores[i]
                scores[i] = scores[best]
                scores[best] = ts
            }
        }
        return take
    }

    // 检查超时/取消/节点上限
    /**
     * 周期性检查时间预算、节点上限与取消状态
     *
     * 每 1024 个节点检查一次以降低热路径开销，触发条件时抛出 [GomokuSearchAbort]。
     */
    private fun checkAbort() {
        if ((nodes and 1023L) != 0L) return
        if (!isActiveCheck()) throw GomokuSearchAbort
        if (System.nanoTime() >= hardDeadlineNanos) throw GomokuSearchAbort
        if (nodes > config.maxNodes) throw GomokuSearchAbort
    }

    // 计算置换表下标
    /**
     * 将 64 位 Zobrist 键混合映射到置换表下标
     *
     * @param key 局面哈希键
     * @return 置换表下标
     */
    private fun ttIndex(key: Long): Int {
        val mixed = (key xor (key ushr 32)).toInt()
        return mixed and ttMask
    }

    // 将分值转换为置换表存储分值
    /**
     * 将搜索分值转换为置换表存储分值（处理胜负分的 ply 偏移）
     *
     * @param score 当前 ply 视角分值
     * @param ply 当前层数
     * @return 存储分值
     */
    private fun toTtScore(score: Int, ply: Int): Int = when {
        score > MATE_BOUND -> score + ply
        score < -MATE_BOUND -> score - ply
        else -> score
    }

    // 将置换表存储分值还原为当前 ply 视角
    /**
     * 将置换表存储分值还原为当前 ply 视角分值
     *
     * @param raw 存储分值
     * @param ply 当前层数
     * @return 当前 ply 视角分值
     */
    private fun fromTtScore(raw: Int, ply: Int): Int = when {
        raw > MATE_BOUND -> raw - ply
        raw < -MATE_BOUND -> raw + ply
        else -> raw
    }

    // 查找任意空点
    /**
     * 在候选为空时查找任意空点作为兜底
     *
     * @return 空点线性下标；棋盘已满返回天元下标
     */
    private fun findAnyEmptyMove(): Int {
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            if (board.valueAtIndex(idx) == GomokuConstants.EMPTY) return idx
        }
        return GomokuConstants.CENTER * GomokuConstants.SIZE + GomokuConstants.CENTER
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

    /**
     * 根节点搜索结果。
     *
     * @param bestMove 最佳落子
     * @param bestScore 最佳分值
     * @param scoredMoves 根候选评分列表
     */
    private data class RootOutcome(
        val bestMove: Int,
        val bestScore: Int,
        val scoredMoves: List<GomokuScoredMove>,
    )

    companion object {

        /** 搜索胜负分（高于所有静态评估分）。 */
        const val WIN_SCORE: Int = 5_000_000

        /** 胜负分判定阈值。 */
        const val MATE_BOUND: Int = 4_000_000

        /** 搜索无穷大边界。 */
        private const val INF_SCORE: Int = 10_000_000

        /** 置换表条目边界标志。 */
        private const val TT_EXACT = 1
        private const val TT_LOWER = 2
        private const val TT_UPPER = 3

        /** 置换表最佳走法的排序加分。 */
        private const val TT_MOVE_BONUS = 1_500_000_000

        /** 杀手走法加分。 */
        private const val KILLER_BONUS = 20_000

        /** 历史启发加分上限。 */
        private const val HISTORY_BONUS_CAP = 10_000
    }
}
