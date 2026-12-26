package my.bridge.com.game.gomoku

import kotlin.random.Random

/**
 * 五子棋规则引擎（纯数据结构，无 Android 依赖）。
 *
 * 棋盘内部为 17×17 带墙数组（四周 1 格 WALL），落子与撤销维护
 * Zobrist 哈希、2 格邻域计数与落子栈，供评估器与搜索共享。
 * 无禁手规则：横、竖、斜任意方向连续同色 ≥5 即胜。
 */
class GomokuBoard {

    /** 带墙棋盘单元格（0 空 / 1 黑 / 2 白 / 3 墙）。 */
    val cells = ByteArray(GomokuConstants.PADDED * GomokuConstants.PADDED)

    /** 每个交叉点周围 2 格（5×5）内的棋子数量，用于候选点过滤。 */
    val neighbor = IntArray(GomokuConstants.CELL_COUNT)

    /** 落子栈（存储 r*15+c）。 */
    private val moveStack = IntArray(GomokuConstants.CELL_COUNT)

    /** 当前已落子数。 */
    var moveCount: Int = 0
        private set

    /** 当前局面 Zobrist 哈希（不含轮次）。 */
    var hash: Long = 0L
        private set

    init {
        reset()
    }

    // 重置为空棋盘
    /**
     * 重置为空棋盘
     *
     * 清空带墙棋盘、邻域计数、落子栈与哈希，恢复初始状态。
     */
    fun reset() {
        cells.fill(GomokuConstants.WALL.toByte())
        for (r in 0 until GomokuConstants.SIZE) {
            for (c in 0 until GomokuConstants.SIZE) {
                cells[internalIndex(r, c)] = GomokuConstants.EMPTY.toByte()
            }
        }
        neighbor.fill(0)
        moveStack.fill(0)
        moveCount = 0
        hash = 0L
    }

    // 从不可变快照重建棋盘
    /**
     * 从不可变棋盘快照重建局面
     *
     * 用于 AI 搜索副本或外部恢复局面；按行优先顺序落子以保持哈希与邻域计数一致。
     *
     * @param snapshot 长度 225 的棋盘快照（0/1/2）
     */
    fun loadFrom(snapshot: List<Int>) {
        reset()
        for (idx in 0 until GomokuConstants.CELL_COUNT) {
            val value = snapshot.getOrNull(idx) ?: GomokuConstants.EMPTY
            if (value == GomokuConstants.EMPTY) continue
            val r = idx / GomokuConstants.SIZE
            val c = idx % GomokuConstants.SIZE
            place(r, c, if (value == GomokuConstants.WHITE) GomokuConstants.WHITE else GomokuConstants.BLACK)
        }
    }

    // 获取内部下标
    /**
     * 计算交叉点在带墙棋盘中的内部下标
     *
     * @param r 行（0~14）
     * @param c 列（0~14）
     * @return 带墙数组下标
     */
    fun internalIndex(r: Int, c: Int): Int =
        r * GomokuConstants.PADDED + c + GomokuConstants.PADDED_OFFSET

    // 判断坐标是否在棋盘内
    /**
     * 判断行列坐标是否在 15×15 棋盘范围内
     *
     * @param r 行
     * @param c 列
     * @return 在棋盘内返回 true
     */
    fun inBoard(r: Int, c: Int): Boolean =
        r in 0 until GomokuConstants.SIZE && c in 0 until GomokuConstants.SIZE

    // 读取指定坐标的值（越界返回墙）
    /**
     * 读取指定位置的单元格值
     *
     * 越界坐标返回 [GomokuConstants.WALL]，便于棋形窗口统一处理边界。
     *
     * @param r 行
     * @param c 列
     * @return 0 空 / 1 黑 / 2 白 / 3 墙
     */
    fun valueAt(r: Int, c: Int): Int {
        if (!inBoard(r, c)) return GomokuConstants.WALL
        return cells[internalIndex(r, c)].toInt()
    }

    // 读取线性下标对应的值
    /**
     * 读取线性下标（r*15+c）对应的单元格值
     *
     * @param index 线性下标（0~224）
     * @return 0 空 / 1 黑 / 2 白
     */
    fun valueAtIndex(index: Int): Int {
        val r = index / GomokuConstants.SIZE
        val c = index % GomokuConstants.SIZE
        return valueAt(r, c)
    }

    // 读取线性下标对应的行
    /**
     * 获取线性下标对应的行号
     *
     * @param index 线性下标
     * @return 行号（0~14）
     */
    fun rowOf(index: Int): Int = index / GomokuConstants.SIZE

    // 读取线性下标对应的列
    /**
     * 获取线性下标对应的列号
     *
     * @param index 线性下标
     * @return 列号（0~14）
     */
    fun colOf(index: Int): Int = index % GomokuConstants.SIZE

    // 落子
    /**
     * 在指定空点落子
     *
     * 更新棋盘、Zobrist 哈希、落子栈以及 5×5 范围内的邻域计数。
     * 调用前需保证坐标合法且为空点。
     *
     * @param r 行
     * @param c 列
     * @param player 落子方（1 黑 / 2 白）
     * @return 落子成功返回 true，坐标非法或已占用返回 false
     */
    fun place(r: Int, c: Int, player: Int): Boolean {
        if (!inBoard(r, c) || player !in GomokuConstants.BLACK..GomokuConstants.WHITE) return false
        val idx = internalIndex(r, c)
        if (cells[idx].toInt() != GomokuConstants.EMPTY) return false
        cells[idx] = player.toByte()
        hash = hash xor zobristKey(player, r, c)
        moveStack[moveCount] = r * GomokuConstants.SIZE + c
        moveCount++
        updateNeighbor(r, c, +1)
        return true
    }

    // 撤销最后一手
    /**
     * 撤销最后一手落子
     *
     * 清空棋盘格、恢复哈希、弹栈并回退邻域计数。
     *
     * @return 被撤销落子的线性下标（r*15+c）；无子可撤返回 -1
     */
    fun undo(): Int {
        if (moveCount <= 0) return -1
        moveCount--
        val packed = moveStack[moveCount]
        val r = packed / GomokuConstants.SIZE
        val c = packed % GomokuConstants.SIZE
        val idx = internalIndex(r, c)
        val player = cells[idx].toInt()
        if (player == GomokuConstants.BLACK || player == GomokuConstants.WHITE) {
            hash = hash xor zobristKey(player, r, c)
        }
        cells[idx] = GomokuConstants.EMPTY.toByte()
        updateNeighbor(r, c, -1)
        return packed
    }

    // 更新邻域计数
    /**
     * 更新某点周围 5×5 范围内的邻域计数
     *
     * @param r 落子/撤子行
     * @param c 落子/撤子列
     * @param delta +1 落子，-1 撤子
     */
    private fun updateNeighbor(r: Int, c: Int, delta: Int) {
        val r0 = maxOf(0, r - 2)
        val r1 = minOf(GomokuConstants.SIZE - 1, r + 2)
        val c0 = maxOf(0, c - 2)
        val c1 = minOf(GomokuConstants.SIZE - 1, c + 2)
        for (rr in r0..r1) {
            val base = rr * GomokuConstants.SIZE
            for (cc in c0..c1) {
                neighbor[base + cc] += delta
            }
        }
    }

    // 查看最后一手
    /**
     * 查看落子栈顶的落子（不撤销）
     *
     * @return 线性下标；无落子返回 -1
     */
    fun peekMove(): Int = if (moveCount > 0) moveStack[moveCount - 1] else -1

    // 获取第 n 手落子
    /**
     * 获取落子栈中指定序号的落子线性下标
     *
     * @param order 落子序号（0 开始）
     * @return 线性下标；越界返回 -1
     */
    fun moveAt(order: Int): Int = if (order in 0 until moveCount) moveStack[order] else -1

    // 判断棋盘是否下满
    /**
     * 判断棋盘是否已下满
     *
     * @return 下满返回 true
     */
    fun isFull(): Boolean = moveCount >= GomokuConstants.CELL_COUNT

    // 判断某点是否为立即成五点
    /**
     * 判断指定空点是否为某方的立即成五点
     *
     * 不修改棋盘：假设该点落子，检查四个方向连续同色子是否达到 5。
     *
     * @param r 行
     * @param c 列
     * @param player 落子方（1 黑 / 2 白）
     * @return 落子后可连成五子返回 true
     */
    fun isWinningPoint(r: Int, c: Int, player: Int): Boolean {
        if (!inBoard(r, c) || valueAt(r, c) != GomokuConstants.EMPTY) return false
        for (dir in DIRECTIONS) {
            val count = 1 + countDirection(r, c, dir[0], dir[1], player) +
                countDirection(r, c, -dir[0], -dir[1], player)
            if (count >= 5) return true
        }
        return false
    }

    // 判断落子点是否成五
    /**
     * 判断刚落在指定点的棋子是否形成五连
     *
     * @param r 落子行
     * @param c 落子列
     * @param player 落子方（1 黑 / 2 白）
     * @return 连续同色棋子 ≥5 返回 true
     */
    fun isWinAt(r: Int, c: Int, player: Int): Boolean {
        if (!inBoard(r, c) || valueAt(r, c) != player) return false
        for (dir in DIRECTIONS) {
            val count = 1 + countDirection(r, c, dir[0], dir[1], player) +
                countDirection(r, c, -dir[0], -dir[1], player)
            if (count >= 5) return true
        }
        return false
    }

    // 查找获胜连线
    /**
     * 查找包含指定落子点的获胜连线
     *
     * 沿横、竖、主对角、副对角四个方向向两侧统计连续同色棋子；
     * 任意方向达到 5 子即返回完整连续段坐标，用于界面高亮。
     *
     * @param r 落子行
     * @param c 落子列
     * @param player 落子方（1 黑 / 2 白）
     * @return 获胜连线坐标列表；未成五返回 null
     */
    fun findWinLine(r: Int, c: Int, player: Int): List<GomokuPoint>? {
        if (!inBoard(r, c) || valueAt(r, c) != player) return null
        for (dir in DIRECTIONS) {
            val dr = dir[0]
            val dc = dir[1]
            // 向前统计并记录坐标
            val forward = ArrayList<GomokuPoint>(6)
            var rr = r + dr
            var cc = c + dc
            while (inBoard(rr, cc) && valueAt(rr, cc) == player) {
                forward.add(GomokuPoint(rr, cc))
                rr += dr
                cc += dc
            }
            // 向后统计并记录坐标
            val backward = ArrayList<GomokuPoint>(6)
            rr = r - dr
            cc = c - dc
            while (inBoard(rr, cc) && valueAt(rr, cc) == player) {
                backward.add(GomokuPoint(rr, cc))
                rr -= dr
                cc -= dc
            }
            val total = forward.size + backward.size + 1
            if (total >= 5) {
                val line = ArrayList<GomokuPoint>(total)
                for (i in backward.indices.reversed()) line.add(backward[i])
                line.add(GomokuPoint(r, c))
                line.addAll(forward)
                return line
            }
        }
        return null
    }

    // 统计某方向连续同色子数量
    /**
     * 统计从起点沿指定方向连续同色棋子的数量（不含起点本身）
     *
     * @param r 起点行
     * @param c 起点列
     * @param dr 行方向增量
     * @param dc 列方向增量
     * @param player 目标颜色
     * @return 连续同色棋子数量
     */
    private fun countDirection(r: Int, c: Int, dr: Int, dc: Int, player: Int): Int {
        var count = 0
        var rr = r + dr
        var cc = c + dc
        while (inBoard(rr, cc) && valueAt(rr, cc) == player) {
            count++
            rr += dr
            cc += dc
        }
        return count
    }

    // 生成不可变棋盘快照
    /**
     * 生成 225 个交叉点的不可变棋盘快照
     *
     * @return 按行优先顺序排列的只读列表
     */
    fun snapshot(): List<Int> {
        val list = ArrayList<Int>(GomokuConstants.CELL_COUNT)
        for (r in 0 until GomokuConstants.SIZE) {
            for (c in 0 until GomokuConstants.SIZE) {
                list.add(valueAt(r, c))
            }
        }
        return list
    }

    // 获取带轮次哈希
    /**
     * 获取带轮次信息的 Zobrist 哈希键
     *
     * @param side 当前行棋方（1 黑 / 2 白）
     * @return 局面哈希异或轮次键
     */
    fun hashWithSide(side: Int): Long = hash xor SIDE_KEYS[if (side == GomokuConstants.WHITE) 1 else 0]

    // 获取落子 Zobrist 键
    /**
     * 获取某方在指定位置落子的 Zobrist 随机键
     *
     * @param player 落子方（1 黑 / 2 白）
     * @param r 行
     * @param c 列
     * @return 64 位随机键
     */
    private fun zobristKey(player: Int, r: Int, c: Int): Long =
        ZOBRIST[if (player == GomokuConstants.WHITE) 1 else 0][r * GomokuConstants.SIZE + c]

    companion object {

        /** 四个检查方向：横、竖、主对角、副对角。 */
        val DIRECTIONS: Array<IntArray> = arrayOf(
            intArrayOf(1, 0),
            intArrayOf(0, 1),
            intArrayOf(1, 1),
            intArrayOf(1, -1),
        )

        /** Zobrist 随机键表（固定种子，保证不同进程/局面键稳定可复现）。 */
        private val ZOBRIST: Array<LongArray> = run {
            val random = Random(20261225)
            Array(2) { LongArray(GomokuConstants.CELL_COUNT) { random.nextLong() } }
        }

        /** 轮次随机键（区分黑/白行棋）。 */
        private val SIDE_KEYS: LongArray = run {
            val random = Random(20261226)
            longArrayOf(random.nextLong(), random.nextLong())
        }
    }
}
