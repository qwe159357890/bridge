package my.bridge.com.game.gomoku

/**
 * 五子棋小型开局库。
 *
 * 仅覆盖空盘首手与玩家首手后的应手（前 1~2 手），超出范围交给搜索；
 * 通过 8 种旋转/镜像对称将首手归一化，保证不同方位首手得到对称一致的应手。
 */
object GomokuOpeningBook {

    /**
     * 开局库查询结果。
     *
     * @param move 建议落子线性下标（r*15+c）
     * @param label 命中来源说明（用于日志）
     */
    data class BookMove(val move: Int, val label: String)

    // 查询开局库
    /**
     * 按当前局面查询开局库应手
     *
     * 规则：
     * - 空棋盘：执黑下天元；
     * - 仅有一手棋（玩家执黑首手）：天元空则下天元，天元被占则按对称归一化后
     *   在邻近斜向位置落子；
     * - 其他局面返回 null，由战术检查与搜索接管。
     *
     * @param board 当前棋盘
     * @param aiColor AI 执子颜色值（1 黑 / 2 白）
     * @return 命中开局库时返回应手，否则返回 null
     */
    fun lookup(board: GomokuBoard, aiColor: Int): BookMove? {
        if (board.moveCount == 0) {
            val center = pack(GomokuConstants.CENTER, GomokuConstants.CENTER)
            return BookMove(center, "开局库-空盘天元")
        }
        if (board.moveCount == 1) {
            val centerIdx = pack(GomokuConstants.CENTER, GomokuConstants.CENTER)
            if (board.valueAtIndex(centerIdx) == GomokuConstants.EMPTY) {
                return BookMove(centerIdx, "开局库-占天元")
            }
            // 天元被占：用对称归一化首手方向，选择相邻位置应手
            val first = board.moveAt(0)
            if (first < 0) return null
            val fr = first / GomokuConstants.SIZE
            val fc = first % GomokuConstants.SIZE
            val canonical = canonicalFirstMove(fr, fc)
            val nr = GomokuConstants.CENTER + canonical[0]
            val nc = GomokuConstants.CENTER + canonical[1]
            val candidate = pack(nr, nc)
            if (board.valueAtIndex(candidate) == GomokuConstants.EMPTY) {
                return BookMove(candidate, "开局库-对称应手")
            }
            // 极端情况：归一化点被占，围绕天元找第一个空点
            for (dr in -1..1) {
                for (dc in -1..1) {
                    if (dr == 0 && dc == 0) continue
                    val r = GomokuConstants.CENTER + dr
                    val c = GomokuConstants.CENTER + dc
                    if (board.valueAt(r, c) == GomokuConstants.EMPTY) {
                        return BookMove(pack(r, c), "开局库-邻近空点")
                    }
                }
            }
        }
        return null
    }

    // 归一化首手坐标偏移
    /**
     * 将首手相对天元的偏移归一化到 8 种对称中的第一象限代表
     *
     * @param r 首手行
     * @param c 首手列
     * @return 归一化后的相对偏移（相对天元，范围 -7..7）
     */
    private fun canonicalFirstMove(r: Int, c: Int): IntArray {
        val dx = r - GomokuConstants.CENTER
        val dy = c - GomokuConstants.CENTER
        // 8 种对称变换（旋转 + 镜像）
        val candidates = arrayOf(
            intArrayOf(dx, dy),
            intArrayOf(dx, -dy),
            intArrayOf(-dx, dy),
            intArrayOf(-dx, -dy),
            intArrayOf(dy, dx),
            intArrayOf(dy, -dx),
            intArrayOf(-dy, dx),
            intArrayOf(-dy, -dx),
        )
        var best = candidates[0]
        for (i in 1 until candidates.size) {
            val cand = candidates[i]
            if (cand[0] < best[0] || (cand[0] == best[0] && cand[1] < best[1])) {
                best = cand
            }
        }
        // 应手取归一化偏移的反向邻近点，避免与首手重叠
        val offR = if (best[0] > 0) 1 else if (best[0] < 0) -1 else 1
        val offC = if (best[1] > 0) 1 else if (best[1] < 0) -1 else 1
        return intArrayOf(offR, offC)
    }

    // 坐标打包为线性下标
    /**
     * 将行列坐标打包为线性下标
     *
     * @param r 行
     * @param c 列
     * @return r*15+c
     */
    private fun pack(r: Int, c: Int): Int = r * GomokuConstants.SIZE + c
}
