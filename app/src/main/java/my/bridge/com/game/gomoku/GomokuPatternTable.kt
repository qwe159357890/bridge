package my.bridge.com.game.gomoku

import my.bridge.com.core.common.DiagLog

/**
 * 五子棋完整棋形识别查表器。
 *
 * 以候选落子点为中心，取该方向上左右各 4 格共 9 格窗口，
 * 每格编码为 4 态（0 空 / 1 己方 / 2 对方 / 3 墙），
 * 用 9 位四进制数（4^9 = 262144）作为查表下标。
 *
 * 分类采用「威胁深度」递归定义，天然覆盖连续形与跳形：
 * - 成五：窗口内已有连续 5 个己方子；
 * - 活四：存在 2 个及以上立即成五点；
 * - 冲四/跳四：恰有 1 个立即成五点；
 * - 活三/跳活三：再走一手可形成活四；
 * - 眠三：再走一手只能形成冲四；
 * - 活二：再走一手可形成活三；
 * - 眠二：再走一手只能形成眠三；
 * - 单子：其他情况。
 *
 * 查表在首次使用时（AI 后台线程）一次性预计算，热路径仅做 O(1) 查表。
 */
object GomokuPatternTable {

    private const val TAG = "五子棋"

    /** 棋形类别编号。 */
    const val CAT_NONE = 0
    const val CAT_SINGLE = 1
    const val CAT_SLEEP_TWO = 2
    const val CAT_OPEN_TWO = 3
    const val CAT_SLEEP_THREE = 4
    const val CAT_OPEN_THREE = 5
    const val CAT_FOUR = 6
    const val CAT_OPEN_FOUR = 7
    const val CAT_FIVE = 8

    /** 各类别对应的基础分值（与设计文档分值口径一致，可在调参时统一调整）。 */
    val CATEGORY_SCORES: IntArray = intArrayOf(
        0,      // CAT_NONE
        2,      // CAT_SINGLE
        10,     // CAT_SLEEP_TWO
        80,     // CAT_OPEN_TWO
        500,    // CAT_SLEEP_THREE
        4_000,  // CAT_OPEN_THREE
        10_000, // CAT_FOUR
        100_000,// CAT_OPEN_FOUR
        1_000_000, // CAT_FIVE
    )

    /** 成五分值（用于战术判定）。 */
    const val SCORE_FIVE: Int = 1_000_000

    /** 活四分值。 */
    const val SCORE_OPEN_FOUR: Int = 100_000

    /** 冲四/跳四分值。 */
    const val SCORE_FOUR: Int = 10_000

    /** 活三分值。 */
    const val SCORE_OPEN_THREE: Int = 4_000

    /** 眠三分值。 */
    const val SCORE_SLEEP_THREE: Int = 500

    /** 9 格窗口四进制状态总数：4^9。 */
    private const val TABLE_SIZE = 1 shl 18

    /** 中心格下标（左起第 4 格，左右各 4 格）。 */
    private const val CENTER_INDEX = 4

    /** 查表分值表（下标为 9 格四态编码）。 */
    private val scoreTable = IntArray(TABLE_SIZE)

    /** 分类记忆表：0 未计算，其余存储「类别 + 1」。 */
    private val categoryMemo = ByteArray(TABLE_SIZE)

    /** 是否已完成预计算。 */
    @Volatile
    private var built: Boolean = false

    // 确保查表已构建
    /**
     * 确保棋形查表已完成预计算（幂等、线程安全）
     *
     * 首次调用会遍历全部「中心为己方」的 9 格状态并递归分类，
     * 完成后记录耗时与非零表项数量。建议在 AI 后台线程提前调用预热。
     */
    fun ensureBuilt() {
        if (built) return
        synchronized(this) {
            if (built) return
            val startNs = System.nanoTime()
            var valid = 0
            var nonSingle = 0
            for (code in 0 until TABLE_SIZE) {
                // 中心格（4 号位）必须为己方（1），否则不是合法评估窗口
                if (((code ushr (CENTER_INDEX * 2)) and 3) != 1) continue
                valid++
                val category = classifyCode(code)
                val score = CATEGORY_SCORES[category]
                scoreTable[code] = score
                if (category > CAT_SINGLE) nonSingle++
            }
            built = true
            val costMs = (System.nanoTime() - startNs) / 1_000_000L
            runCatching {
                DiagLog.i(TAG, "棋形查表预计算完成 有效窗口=$valid 非单子窗口=$nonSingle 用时=${costMs}ms")
            }
        }
    }

    // 查询编码对应分值
    /**
     * 查询 9 格窗口编码对应的棋形分
     *
     * @param code 9 格四态编码（0 ~ 262143）
     * @return 棋形基础分值
     */
    fun scoreOf(code: Int): Int {
        if (!built) ensureBuilt()
        return scoreTable[code]
    }

    // 计算某点某方向的棋形分
    /**
     * 计算「在指定空点落子后」某一方向上的棋形分
     *
     * 以 (r,c) 为中心，沿 (dr,dc) 方向取左右各 4 格组装 9 格窗口；
     * 中心恒视为落子方己方，越界视为墙。
     *
     * @param board 棋盘
     * @param r 候选落子行
     * @param c 候选落子列
     * @param color 落子方颜色值（1 黑 / 2 白）
     * @param dr 行方向增量
     * @param dc 列方向增量
     * @return 该方向的棋形分
     */
    fun pointDirectionScore(
        board: GomokuBoard,
        r: Int,
        c: Int,
        color: Int,
        dr: Int,
        dc: Int,
    ): Int {
        var code = 0
        // 沿方向展开 -4..+4 共 9 格
        for (offset in -4..4) {
            val digit: Int = if (offset == 0) {
                1
            } else {
                val v = board.valueAt(r + offset * dr, c + offset * dc)
                when (v) {
                    GomokuConstants.EMPTY -> 0
                    GomokuConstants.WALL -> 3
                    color -> 1
                    else -> 2
                }
            }
            code = code or (digit shl ((offset + 4) * 2))
        }
        return scoreOf(code)
    }

    // 计算某点四方向总进攻分
    /**
     * 计算「在指定空点落子后」四个方向棋形分之和
     *
     * @param board 棋盘
     * @param r 候选落子行
     * @param c 候选落子列
     * @param color 落子方颜色值（1 黑 / 2 白）
     * @return 四方向棋形总分
     */
    fun pointTotalScore(board: GomokuBoard, r: Int, c: Int, color: Int): Int {
        var total = 0
        for (dir in GomokuBoard.DIRECTIONS) {
            total += pointDirectionScore(board, r, c, color, dir[0], dir[1])
        }
        return total
    }

    // 对 9 格编码递归分类
    /**
     * 对 9 格窗口编码进行威胁深度分类（带记忆化）
     *
     * 要求窗口中心格为己方（1）；否则返回 [CAT_NONE]。
     *
     * @param code 9 格四态编码
     * @return 棋形类别编号
     */
    private fun classifyCode(code: Int): Int {
        // 非中心己方窗口不评估
        if (((code ushr (CENTER_INDEX * 2)) and 3) != 1) return CAT_NONE
        val cached = categoryMemo[code].toInt()
        if (cached != 0) return cached - 1

        // 解码 9 格状态（每格 2 bit）
        val digits = IntArray(9)
        var value = code
        for (i in 0..8) {
            digits[i] = value and 3
            value = value ushr 2
        }

        val category = classifyDigits(digits)
        categoryMemo[code] = (category + 1).toByte()
        return category
    }

    // 根据解码后的 9 格状态分类棋形
    /**
     * 根据解码后的 9 格状态判定最强棋形
     *
     * @param digits 长度 9 的窗口状态数组（0 空 / 1 己 / 2 敌 / 3 墙）
     * @return 棋形类别编号
     */
    private fun classifyDigits(digits: IntArray): Int {
        // 已有五连
        if (hasFive(digits)) return CAT_FIVE

        // 立即成五点数量决定活四/冲四
        val winMoves = countWinningMoves(digits)
        if (winMoves >= 2) return CAT_OPEN_FOUR
        if (winMoves == 1) return CAT_FOUR

        var canSleepThree = false
        var canOpenTwo = false
        var canSleepTwo = false

        // 枚举我方下一手，递归判定威胁深度
        for (j in 0..8) {
            if (digits[j] != 0) continue
            digits[j] = 1
            val childCode = encodeDigits(digits)
            val childCategory = classifyCode(childCode)
            digits[j] = 0
            when (childCategory) {
                CAT_FIVE, CAT_OPEN_FOUR -> return CAT_OPEN_THREE
                CAT_FOUR -> canSleepThree = true
                CAT_OPEN_THREE -> canOpenTwo = true
                CAT_SLEEP_THREE -> canSleepTwo = true
            }
        }
        if (canSleepThree) return CAT_SLEEP_THREE
        if (canOpenTwo) return CAT_OPEN_TWO
        if (canSleepTwo) return CAT_SLEEP_TWO
        return CAT_SINGLE
    }

    // 将 9 格状态编码为四进制整数
    /**
     * 将 9 格状态数组重新编码为四进制整数
     *
     * @param digits 长度 9 的状态数组
     * @return 编码整数
     */
    private fun encodeDigits(digits: IntArray): Int {
        var code = 0
        for (i in 0..8) {
            code = code or (digits[i] shl (i * 2))
        }
        return code
    }

    // 判断窗口内是否已有五连
    /**
     * 判断 9 格窗口内是否已有连续 5 个己方子
     *
     * @param digits 窗口状态数组
     * @return 存在五连返回 true
     */
    private fun hasFive(digits: IntArray): Boolean {
        for (start in 0..4) {
            var allOwn = true
            for (k in 0 until 5) {
                if (digits[start + k] != 1) {
                    allOwn = false
                    break
                }
            }
            if (allOwn) return true
        }
        return false
    }

    // 统计立即成五点数量
    /**
     * 统计窗口内所有空位中「落子即可成五」的数量
     *
     * @param digits 窗口状态数组
     * @return 立即成五的空位数
     */
    private fun countWinningMoves(digits: IntArray): Int {
        var count = 0
        for (j in 0..8) {
            if (digits[j] != 0) continue
            digits[j] = 1
            val win = hasFive(digits)
            digits[j] = 0
            if (win) count++
        }
        return count
    }
}
