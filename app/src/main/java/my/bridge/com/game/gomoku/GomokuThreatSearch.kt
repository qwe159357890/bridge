package my.bridge.com.game.gomoku

/**
 * 五子棋威胁空间搜索（VCF / VCT）。
 *
 * - VCF（Victory by Continuous Four）：只走能形成冲四的着法，
 *   对手被迫在唯一成五点堵防，若连续冲四最终成五或形成双四则必胜；
 * - VCT（Victory by Continuous Threat）：在 VCF 基础上加入活三强迫着法，
 *   对手防守后若仍能连续强迫取胜则判定胜势。
 *
 * 搜索受硬时间上限与取消回调约束，超时/取消时安全返回 null，
 * 所有落子/撤销均通过 placeAndRun 保证异常路径也能恢复棋盘与评估器。
 */
class GomokuThreatSearch(
    private val board: GomokuBoard,
    private val evaluator: GomokuEvaluator,
    private val isActive: () -> Boolean,
    private val hardDeadlineNanos: Long,
) {

    /** 搜索节点计数。 */
    private var nodes: Long = 0L

    // 执行 VCF 连续冲四搜索
    /**
     * 搜索当前行棋方是否存在连续冲四必胜着法
     *
     * @param side 进攻方颜色值（1 黑 / 2 白）
     * @param maxAttackMoves 最大进攻手数
     * @return 必胜序列首手线性下标；未找到或超时返回 null
     */
    fun findVcf(side: Int, maxAttackMoves: Int): Int? {
        nodes = 0L
        return try {
            vcf(side, maxAttackMoves)
        } catch (e: GomokuSearchAbort) {
            null
        }
    }

    // 执行 VCT 连续威胁搜索
    /**
     * 搜索当前行棋方是否存在连续威胁（冲四 + 活三）必胜着法
     *
     * @param side 进攻方颜色值（1 黑 / 2 白）
     * @param maxAttackMoves 最大进攻手数
     * @return 必胜序列首手线性下标；未找到或超时返回 null
     */
    fun findVct(side: Int, maxAttackMoves: Int): Int? {
        nodes = 0L
        return try {
            vct(side, maxAttackMoves)
        } catch (e: GomokuSearchAbort) {
            null
        }
    }

    // VCF 递归
    /**
     * VCF 递归搜索：进攻方连续冲四，防守方被迫堵防
     *
     * @param side 进攻方颜色值
     * @param depth 剩余进攻手数
     * @return 必胜序列首手；失败返回 null
     */
    private fun vcf(side: Int, depth: Int): Int? {
        checkAbort()
        if (depth <= 0) return null
        val opp = opponent(side)
        val moves = forcingFourMoves(side)
        for (move in moves) {
            var result: Int? = null
            placeAndRun(move, side) {
                val r = move / GomokuConstants.SIZE
                val c = move % GomokuConstants.SIZE
                if (board.isWinAt(r, c, side)) {
                    result = move
                    return@placeAndRun
                }
                val myWins = winningPoints(side, 2)
                if (myWins.isEmpty()) return@placeAndRun
                // 对手存在立即成五点：我方冲四来不及，失败
                if (winningPoints(opp, 1).isNotEmpty()) return@placeAndRun
                if (myWins.size >= 2) {
                    // 双四/活四：对手只能堵一个，必胜
                    result = move
                    return@placeAndRun
                }
                // 唯一成五点，对手被迫堵防
                val blockMove = myWins[0]
                var sub: Int? = null
                placeAndRun(blockMove, opp) {
                    sub = vcf(side, depth - 1)
                }
                if (sub != null) result = move
            }
            if (result != null) return result
        }
        return null
    }

    // VCT 递归
    /**
     * VCT 递归搜索：进攻方连续威胁（冲四/活三），验证对手所有防守是否仍会被杀
     *
     * @param side 进攻方颜色值
     * @param depth 剩余进攻手数
     * @return 必胜序列首手；失败返回 null
     */
    private fun vct(side: Int, depth: Int): Int? {
        checkAbort()
        if (depth <= 0) return null
        val opp = opponent(side)
        val moves = forcingThreatMoves(side)
        for (move in moves) {
            var result: Int? = null
            placeAndRun(move, side) {
                val r = move / GomokuConstants.SIZE
                val c = move % GomokuConstants.SIZE
                if (board.isWinAt(r, c, side)) {
                    result = move
                    return@placeAndRun
                }
                val myWins = winningPoints(side, 2)
                if (winningPoints(opp, 1).isNotEmpty()) return@placeAndRun
                if (myWins.size >= 2) {
                    result = move
                    return@placeAndRun
                }
                if (myWins.size == 1) {
                    // 冲四：对手被迫堵唯一成五点
                    val blockMove = myWins[0]
                    var sub: Int? = null
                    placeAndRun(blockMove, opp) {
                        sub = vct(side, depth - 1)
                    }
                    if (sub != null) result = move
                } else {
                    // 活三：对手必须防守我方后续的冲四/活四威胁点
                    val threats = forcingFourMoves(side).take(3)
                    if (threats.isEmpty()) return@placeAndRun
                    var allWin = true
                    for (defMove in threats) {
                        var sub: Int? = null
                        placeAndRun(defMove, opp) {
                            sub = vct(side, depth - 1)
                        }
                        if (sub == null) {
                            allWin = false
                            break
                        }
                    }
                    if (allWin) result = move
                }
            }
            if (result != null) return result
        }
        return null
    }

    // 生成冲四候选着法
    /**
     * 生成所有能形成冲四/活四/成五的候选着法（按进攻分降序）
     *
     * @param side 进攻方颜色值
     * @return 候选着法线性下标列表（最多 12 个）
     */
    private fun forcingFourMoves(side: Int): List<Int> {
        val result = ArrayList<Int>(16)
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            val score = evaluator.pointScore(side, idx)
            if (score >= GomokuPatternTable.SCORE_FOUR) result.add(idx)
        }
        if (result.size > 1) {
            result.sortByDescending { evaluator.pointScore(side, it) }
        }
        return if (result.size > 12) result.subList(0, 12) else result
    }

    // 生成连续威胁候选着法
    /**
     * 生成所有能形成冲四或活三的强迫着法（按进攻分降序）
     *
     * @param side 进攻方颜色值
     * @return 候选着法线性下标列表（最多 10 个）
     */
    private fun forcingThreatMoves(side: Int): List<Int> {
        val result = ArrayList<Int>(16)
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            val score = evaluator.pointScore(side, idx)
            if (score >= GomokuPatternTable.SCORE_OPEN_THREE) result.add(idx)
        }
        if (result.size > 1) {
            result.sortByDescending { evaluator.pointScore(side, it) }
        }
        return if (result.size > 10) result.subList(0, 10) else result
    }

    // 收集立即成五点
    /**
     * 收集某方当前可立即成五的空点
     *
     * @param side 目标方颜色值
     * @param cap 最多收集数量（>=2 时用于判断双四/活四）
     * @return 成五点线性下标列表
     */
    private fun winningPoints(side: Int, cap: Int): List<Int> {
        val result = ArrayList<Int>(cap)
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            if (board.valueAt(r, c) != GomokuConstants.EMPTY) continue
            if (board.neighbor[idx] == 0) continue
            if (board.isWinningPoint(r, c, side)) {
                result.add(idx)
                if (result.size >= cap) break
            }
        }
        return result
    }

    // 落子执行并保证撤销
    /**
     * 临时落子执行递归块，并在返回/异常时撤销恢复棋盘与评估器
     *
     * @param move 落子线性下标
     * @param player 落子方颜色值
     * @param block 递归执行块
     */
    private inline fun placeAndRun(move: Int, player: Int, block: () -> Unit) {
        val r = move / GomokuConstants.SIZE
        val c = move % GomokuConstants.SIZE
        board.place(r, c, player)
        evaluator.afterBoardChange(r, c)
        try {
            block()
        } finally {
            board.undo()
            evaluator.afterBoardChange(r, c)
        }
    }

    // 周期性检查超时与取消
    /**
     * 周期性检查威胁搜索的硬时间上限与取消状态
     *
     * 每 1024 个节点检查一次，触发时抛出 [GomokuSearchAbort]。
     */
    private fun checkAbort() {
        nodes++
        if ((nodes and 1023L) != 0L) return
        if (!isActive()) throw GomokuSearchAbort
        if (System.nanoTime() >= hardDeadlineNanos) throw GomokuSearchAbort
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
}
