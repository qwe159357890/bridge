package my.bridge.com.game.gomoku

/**
 * 五子棋增量评估器。
 *
 * 为每个候选空点缓存「黑方落在此处的进攻分」与「白方落在此处的进攻分」，
 * 并维护双方候选点分数总和，供静态评估 O(1) 读取、供走法排序 O(1) 读取单点分。
 *
 * 增量更新规则：
 * - 落子/撤销只影响经过该点的 4 条线（半径 4）以及 5×5 邻域内候选状态变化；
 * - 对受影响点重新计算双方分数并更新总分，其余点保持不变；
 * - 重置时对全盘候选点重建一次，保证与全量计算严格一致。
 */
class GomokuEvaluator(private val board: GomokuBoard) {

    /** 双方点分缓存：索引为 (player-1)*225 + idx。 */
    private val scores = IntArray(2 * GomokuConstants.CELL_COUNT)

    /** 双方候选空点分总和（黑/白）。 */
    private val sums = IntArray(2)

    /** 受影响点去重标记数组。 */
    private val marks = IntArray(GomokuConstants.CELL_COUNT)

    /** 去重标记令牌（自增避免清空数组）。 */
    private var markToken = 0

    /** 受影响点临时列表（复用，避免热路径分配）。 */
    private val affected = IntArray(GomokuConstants.CELL_COUNT)

    init {
        rebuild()
    }

    // 全量重建评估缓存
    /**
     * 全量重建点分缓存与总分
     *
     * 扫描所有空且周围 2 格内有棋子的候选点，计算黑/白双方点分并累加总分。
     * 构造时与 AI 搜索重置/外部状态校正时调用。
     */
    fun rebuild() {
        scores.fill(0)
        sums[0] = 0
        sums[1] = 0
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            val black = GomokuPatternTable.pointTotalScore(
                board, r, c, GomokuConstants.BLACK,
            )
            val white = GomokuPatternTable.pointTotalScore(
                board, r, c, GomokuConstants.WHITE,
            )
            scores[idx] = black
            scores[GomokuConstants.CELL_COUNT + idx] = white
            sums[0] += black
            sums[1] += white
        }
    }

    // 棋盘变化后增量刷新
    /**
     * 棋盘在 (r,c) 发生落子或撤销后增量刷新受影响点
     *
     * 受影响范围包括：
     * - 5×5 邻域（候选资格变化）；
     * - 横、竖、主对角、副对角四个方向半径 4 内的空点（棋形窗口变化）。
     *
     * @param r 变化点行
     * @param c 变化点列
     */
    fun afterBoardChange(r: Int, c: Int) {
        markToken++
        var count = 0

        // 1) 5×5 邻域
        val r0 = maxOf(0, r - 2)
        val r1 = minOf(GomokuConstants.SIZE - 1, r + 2)
        val c0 = maxOf(0, c - 2)
        val c1 = minOf(GomokuConstants.SIZE - 1, c + 2)
        for (rr in r0..r1) {
            val base = rr * GomokuConstants.SIZE
            for (cc in c0..c1) {
                val idx = base + cc
                if (marks[idx] == markToken) continue
                marks[idx] = markToken
                affected[count++] = idx
            }
        }

        // 2) 四方向半径 4 内的点
        for (dir in GomokuBoard.DIRECTIONS) {
            val dr = dir[0]
            val dc = dir[1]
            for (step in 1..4) {
                val rr1 = r + dr * step
                val cc1 = c + dc * step
                if (board.inBoard(rr1, cc1)) {
                    val idx = rr1 * GomokuConstants.SIZE + cc1
                    if (marks[idx] != markToken) {
                        marks[idx] = markToken
                        affected[count++] = idx
                    }
                }
                val rr2 = r - dr * step
                val cc2 = c - dc * step
                if (board.inBoard(rr2, cc2)) {
                    val idx = rr2 * GomokuConstants.SIZE + cc2
                    if (marks[idx] != markToken) {
                        marks[idx] = markToken
                        affected[count++] = idx
                    }
                }
            }
        }

        // 3) 逐点重算并更新总分
        for (i in 0 until count) {
            val idx = affected[i]
            val rr = idx / GomokuConstants.SIZE
            val cc = idx % GomokuConstants.SIZE
            val oldBlack = scores[idx]
            val oldWhite = scores[GomokuConstants.CELL_COUNT + idx]

            val newBlack: Int
            val newWhite: Int
            if (board.valueAt(rr, cc) != GomokuConstants.EMPTY || board.neighbor[idx] == 0) {
                newBlack = 0
                newWhite = 0
            } else {
                newBlack = GomokuPatternTable.pointTotalScore(
                    board, rr, cc, GomokuConstants.BLACK,
                )
                newWhite = GomokuPatternTable.pointTotalScore(
                    board, rr, cc, GomokuConstants.WHITE,
                )
            }
            if (newBlack != oldBlack) {
                scores[idx] = newBlack
                sums[0] += newBlack - oldBlack
            }
            if (newWhite != oldWhite) {
                scores[GomokuConstants.CELL_COUNT + idx] = newWhite
                sums[1] += newWhite - oldWhite
            }
        }
    }

    // 读取某方在某空点的进攻分
    /**
     * 读取某方在指定空点的进攻分（四方向棋形分之和）
     *
     * @param player 落子方颜色值（1 黑 / 2 白）
     * @param index 线性下标（r*15+c）
     * @return 进攻分；非候选点或已占用返回 0
     */
    fun pointScore(player: Int, index: Int): Int {
        val offset = if (player == GomokuConstants.WHITE) GomokuConstants.CELL_COUNT else 0
        return scores[offset + index]
    }

    // 读取某方总分
    /**
     * 读取某方全部候选空点进攻分总和
     *
     * @param player 落子方颜色值（1 黑 / 2 白）
     * @return 总分
     */
    fun totalScore(player: Int): Int =
        sums[if (player == GomokuConstants.WHITE) 1 else 0]

    // 静态评估
    /**
     * 从当前行棋方视角计算静态评估分
     *
     * 评估公式：己方候选点总分 - 对方候选点总分，并做安全区间钳制，
     * 避免分值接近胜负阈值或溢出。
     *
     * @param side 当前行棋方颜色值（1 黑 / 2 白）
     * @return 己方视角评估分（正数利好己方）
     */
    fun staticEval(side: Int): Int {
        val me = totalScore(side)
        val opp = totalScore(opponent(side))
        val raw = me - opp
        return raw.coerceIn(-EVAL_LIMIT, EVAL_LIMIT)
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

    companion object {

        /** 静态评估安全上限（低于搜索胜负分阈值）。 */
        const val EVAL_LIMIT: Int = 3_000_000
    }
}
