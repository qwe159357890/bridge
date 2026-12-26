package my.bridge.com.game.gomoku

/**
 * 五子棋基础常量。
 *
 * 棋盘逻辑为 15×15，内部使用 17×17 带墙棋盘以消除边界判断；
 * 对外坐标统一使用 r（行，0 在顶部）/ c（列，0 在左侧）。
 */
object GomokuConstants {

    /** 棋盘路数（15 路）。 */
    const val SIZE = 15

    /** 棋盘交叉点总数（15×15）。 */
    const val CELL_COUNT = SIZE * SIZE

    /** 单元格状态：空。 */
    const val EMPTY = 0

    /** 单元格状态：黑棋（先手）。 */
    const val BLACK = 1

    /** 单元格状态：白棋（后手）。 */
    const val WHITE = 2

    /** 单元格状态：边界墙（越界视为被堵）。 */
    const val WALL = 3

    /** 带墙棋盘边长（15 + 左右各 1）。 */
    const val PADDED = SIZE + 2

    /** 带墙棋盘下标偏移：内部下标 = r * PADDED + c + 18。 */
    const val PADDED_OFFSET = PADDED + 1

    /** 天元所在行列。 */
    const val CENTER = 7
}

/**
 * 五子棋执子方。
 *
 * @param value 与棋盘单元格一致的整数值（1 黑 / 2 白）
 * @param label 中文简称
 */
enum class GomokuPlayer(val value: Int, val label: String) {

    /** 黑棋，先手。 */
    BLACK(GomokuConstants.BLACK, "黑"),

    /** 白棋，后手。 */
    WHITE(GomokuConstants.WHITE, "白");

    // 获取对手执子方
    /**
     * 获取对手执子方
     *
     * @return 黑棋返回白棋，白棋返回黑棋
     */
    fun opposite(): GomokuPlayer = if (this == BLACK) WHITE else BLACK

    companion object {

        // 根据棋盘整数值解析执子方
        /**
         * 根据棋盘整数值解析执子方
         *
         * @param value 1 黑 / 2 白
         * @return 对应执子方
         */
        fun fromValue(value: Int): GomokuPlayer = if (value == GomokuConstants.WHITE) WHITE else BLACK

        // 根据持久化名称解析执子方
        /**
         * 根据持久化名称解析执子方
         *
         * @param name 持久化名称（BLACK/WHITE）
         * @return 对应执子方，非法值默认黑棋
         */
        fun fromName(name: String?): GomokuPlayer = if (name == "WHITE") WHITE else BLACK
    }
}

/**
 * 五子棋难度档位。
 *
 * @param label 界面展示名称
 * @param description 难度说明
 */
enum class GomokuDifficulty(val label: String, val description: String) {

    /** 简单：浅层搜索 + 拟人扰动，适合新手。 */
    EASY("简单", "轻松休闲"),

    /** 普通：完整搜索 + VCF 威胁搜索。 */
    NORMAL("普通", "势均力敌"),

    /** 困难：深层迭代加深 + 置换表 + VCF/VCT。 */
    HARD("困难", "全力以赴");

    companion object {

        // 根据持久化名称解析难度
        /**
         * 根据持久化名称解析难度
         *
         * @param name 持久化名称（EASY/NORMAL/HARD）
         * @return 对应难度，非法值默认普通
         */
        fun fromName(name: String?): GomokuDifficulty =
            entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

/**
 * 对局阶段。
 */
enum class GomokuPhase {

    /** 等待玩家落子。 */
    PLAYING,

    /** 电脑思考中（电脑回合）。 */
    AI_THINKING,

    /** 对局已结束。 */
    FINISHED,
}

/**
 * 对局结果。
 */
enum class GomokuResult {

    /** 尚未分出胜负。 */
    NONE,

    /** 玩家获胜。 */
    HUMAN_WIN,

    /** 电脑获胜。 */
    AI_WIN,

    /** 平局（棋盘下满）。 */
    DRAW,
}

/**
 * 棋盘坐标点。
 *
 * @param r 行（0~14，自上而下）
 * @param c 列（0~14，自左向右）
 */
data class GomokuPoint(val r: Int, val c: Int)

/**
 * 一手落子记录。
 *
 * @param r 行
 * @param c 列
 * @param player 落子方
 */
data class GomokuMove(val r: Int, val c: Int, val player: GomokuPlayer) {

    /** 换算为棋盘线性下标（r*15+c）。 */
    val index: Int get() = r * GomokuConstants.SIZE + c
}

/**
 * 本地累计战绩。
 *
 * @param wins 玩家胜局数
 * @param losses 玩家负局数
 * @param draws 和棋数
 */
data class GomokuStats(
    val wins: Int = 0,
    val losses: Int = 0,
    val draws: Int = 0,
) {

    /** 总对局数。 */
    val total: Int get() = wins + losses + draws
}

/**
 * 五子棋界面状态（不可变快照，供 Compose 观察）。
 *
 * @param board 225 个交叉点的不可变快照（0 空 / 1 黑 / 2 白）
 * @param moves 按时间顺序的落子列表
 * @param humanPlayer 玩家执子方
 * @param currentPlayer 当前行棋方
 * @param phase 对局阶段
 * @param result 对局结果
 * @param winLine 获胜连线坐标（未分胜负为空）
 * @param lastMove 最后一手
 * @param difficulty 当前难度
 * @param humanSeconds 玩家累计用时（秒）
 * @param aiSeconds 电脑累计用时（秒）
 * @param stats 累计战绩
 * @param soundEnabled 音效开关
 * @param boardVersion 棋盘版本号（每次变化自增，驱动 Canvas 重绘）
 * @param lastAiDepth 最近一次 AI 搜索完成深度
 * @param lastAiNodes 最近一次 AI 搜索节点数
 * @param lastAiElapsedMs 最近一次 AI 搜索耗时（毫秒）
 * @param lastAiSource AI 决策来源（必赢/必防/威胁搜索/AlphaBeta 等）
 * @param resigned 本局是否由玩家认输结束
 */
data class GomokuUiState(
    val board: List<Int> = List(GomokuConstants.CELL_COUNT) { GomokuConstants.EMPTY },
    val moves: List<GomokuMove> = emptyList(),
    val humanPlayer: GomokuPlayer = GomokuPlayer.BLACK,
    val currentPlayer: GomokuPlayer = GomokuPlayer.BLACK,
    val phase: GomokuPhase = GomokuPhase.PLAYING,
    val result: GomokuResult = GomokuResult.NONE,
    val winLine: List<GomokuPoint> = emptyList(),
    val lastMove: GomokuMove? = null,
    val difficulty: GomokuDifficulty = GomokuDifficulty.NORMAL,
    val humanSeconds: Int = 0,
    val aiSeconds: Int = 0,
    val stats: GomokuStats = GomokuStats(),
    val soundEnabled: Boolean = true,
    val boardVersion: Int = 0,
    val lastAiDepth: Int = 0,
    val lastAiNodes: Long = 0L,
    val lastAiElapsedMs: Long = 0L,
    val lastAiSource: String = "",
    val resigned: Boolean = false,
) {

    /** 电脑执子方。 */
    val aiPlayer: GomokuPlayer get() = humanPlayer.opposite()

    /** 当前是否轮到玩家落子。 */
    val isHumanTurn: Boolean get() = phase == GomokuPhase.PLAYING && currentPlayer == humanPlayer

    /** 是否可悔棋（存在玩家落子且未终局）。 */
    val canUndo: Boolean get() = phase != GomokuPhase.FINISHED && moves.any { it.player == humanPlayer }

    /** 是否可认输（未终局且已至少落一子）。 */
    val canResign: Boolean get() = phase != GomokuPhase.FINISHED && moves.isNotEmpty()

    /** 格式化玩家用时。 */
    val humanTimeText: String get() = formatDuration(humanSeconds)

    /** 格式化电脑用时。 */
    val aiTimeText: String get() = formatDuration(aiSeconds)

    /** 获胜方（未分胜负返回 null）。 */
    val winner: GomokuPlayer?
        get() = when (result) {
            GomokuResult.HUMAN_WIN -> humanPlayer
            GomokuResult.AI_WIN -> aiPlayer
            else -> null
        }
}

// 格式化秒数为 mm:ss
/**
 * 格式化秒数为 mm:ss 文本
 *
 * @param seconds 累计秒数（非负）
 * @return 形如 01:23 的文本
 */
fun formatDuration(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val minutes = safe / 60
    val remain = safe % 60
    return "%02d:%02d".format(minutes, remain)
}

// 格式化棋盘坐标为可读坐标（列字母 + 行号）
/**
 * 将棋盘内部坐标格式化为可读坐标
 *
 * 列使用 A~O 字母（从左到右），行从上到下为 15~1，与常见棋谱习惯一致。
 *
 * @param r 行（0~14）
 * @param c 列（0~14）
 * @return 例如天元 (7,7) 返回 H8
 */
fun formatGomokuPoint(r: Int, c: Int): String {
    if (r !in 0 until GomokuConstants.SIZE || c !in 0 until GomokuConstants.SIZE) return "--"
    val colChar = ('A' + c)
    val rowNumber = GomokuConstants.SIZE - r
    return "$colChar$rowNumber"
}
