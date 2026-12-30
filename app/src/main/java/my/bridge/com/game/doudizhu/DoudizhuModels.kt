package my.bridge.com.game.doudizhu

/**
 * 斗地主常量与基础文案。
 *
 * 点数 v 取值：3~10 对应点数本身，11=J、12=Q、13=K、14=A、15=2、16=小王、17=大王。
 */
object DdzConstants {

    /** 花色列表（与 HTML 原型一致）。 */
    val suits: List<Pair<String, Boolean>> = listOf(
        "♠" to false,
        "♥" to true,
        "♣" to false,
        "♦" to true,
    )

    /** 三名玩家名称（0=玩家自己，1=右侧老掌柜，2=左侧吟游诗人）。 */
    val playerNames: List<String> = listOf("你", "老掌柜", "吟游诗人")

    /** 牌型中文名称表。 */
    val typeNames: Map<String, String> = mapOf(
        "single" to "单张",
        "pair" to "对子",
        "triple" to "三张",
        "triple_single" to "三带一",
        "triple_pair" to "三带二",
        "straight" to "顺子",
        "pair_straight" to "连对",
        "plane" to "飞机",
        "plane_single" to "飞机带翅膀",
        "plane_pair" to "飞机带对",
        "four_two" to "四带二",
        "four_two_pairs" to "四带两对",
        "bomb" to "炸弹",
        "rocket" to "王炸",
    )

    /** 按牌点称呼（用于中央大字报牌与语音键）。 */
    val rankSpoken: Map<Int, String> = mapOf(
        3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "七", 8 to "八", 9 to "九",
        10 to "十", 11 to "勾", 12 to "圈", 13 to "K", 14 to "尖", 15 to "二",
        16 to "小王", 17 to "大王",
    )

    /** 顶部记牌条与记牌器弹窗的展示顺序（大王 → 3）。 */
    val counterRankOrder: List<Int> = listOf(17, 16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3)

    // 生成点数显示文案
    /**
     * 生成点数在牌桌/记牌器中的短标签
     *
     * @param v 点数（3~17）
     * @return 中文或数字短标签
     */
    fun rankShortLabel(v: Int): String = when (v) {
        17 -> "大王"
        16 -> "小王"
        15 -> "2"
        14 -> "A"
        13 -> "K"
        12 -> "Q"
        11 -> "J"
        else -> v.toString()
    }

    // 生成点数标准牌面文案
    /**
     * 生成点数标准牌面文案
     *
     * @param v 点数（3~17）
     * @return 牌面点数文本（如 J、Q、K、A、2、小王、大王）
     */
    fun rankLabel(v: Int): String = when (v) {
        11 -> "J"
        12 -> "Q"
        13 -> "K"
        14 -> "A"
        15 -> "2"
        16 -> "小王"
        17 -> "大王"
        else -> v.toString()
    }
}

/**
 * 单张扑克牌。
 *
 * @param id 卡牌唯一标识（用于选中状态与存档恢复）
 * @param v 点数（3~17）
 * @param suit 花色符号，大小王为 ★
 * @param red 是否红色花色
 * @param rank 牌面点数文案
 * @param joker 是否大小王
 */
data class DdzCard(
    val id: Int,
    val v: Int,
    val suit: String,
    val red: Boolean,
    val rank: String,
    val joker: Boolean,
)

/**
 * 识别出的牌型信息。
 *
 * @param type 牌型标识（single/pair/straight/bomb 等）
 * @param main 主牌点数（比较大小用）
 * @param cmpLen 比较张数（同类型同张数才能比较）
 */
data class DdzCardTypeInfo(
    val type: String,
    val main: Int,
    val cmpLen: Int,
)

/**
 * 一手候选出牌（牌 + 牌型）。
 *
 * @param cards 出的牌
 * @param typeInfo 牌型信息
 */
data class DdzMove(
    val cards: List<DdzCard>,
    val typeInfo: DdzCardTypeInfo,
)

/**
 * 牌桌上当前需要压制的上一手牌。
 *
 * @param cards 出的牌
 * @param typeInfo 牌型信息
 * @param player 出牌玩家索引
 */
data class DdzLastPlay(
    val cards: List<DdzCard>,
    val typeInfo: DdzCardTypeInfo,
    val player: Int,
)

/**
 * 某位玩家最近一次操作展示（出牌或不要）。
 *
 * @param cards 出的牌（不要时为空）
 * @param pass 是否不要
 */
data class DdzPlay(
    val cards: List<DdzCard> = emptyList(),
    val pass: Boolean = false,
)

/**
 * 斗地主累计战绩。
 *
 * @param score 累计积分
 * @param total 总局数
 * @param wins 胜局数
 * @param streak 当前连胜
 * @param bestStreak 最高连胜
 */
data class DdzStats(
    val score: Int = 0,
    val total: Int = 0,
    val wins: Int = 0,
    val streak: Int = 0,
    val bestStreak: Int = 0,
)

/**
 * AI 难度档位。
 *
 * @param label 中文名称
 * @param description 难度说明
 */
enum class DdzDifficulty(val label: String, val description: String) {

    /** 简单：更保守、容易漏压/乱出。 */
    EASY(
        "简单",
        "简单：AI 叫牌更保守、跟牌容易失误，偶尔会漏压或乱出，适合新手熟悉规则。",
    ),

    /** 普通：完整启发式。 */
    NORMAL(
        "普通",
        "普通：当前启发式 AI——会算牌型、留炸弹、农民配合队友、优先走长牌型，有一定挑战。",
    ),

    /** 困难：更积极压制与残局处理。 */
    HARD(
        "困难",
        "困难：更积极抢地主/压制，优先一把出完，会拆牌评估与拆炸惩罚，地主/农民残局更会顶牌挡牌。",
    );

    companion object {

        // 根据持久化名称解析难度
        /**
         * 根据持久化名称解析难度档位
         *
         * @param name 持久化名称（easy/normal/hard，大小写不敏感）
         * @return 对应难度，非法值默认普通
         */
        fun fromKey(name: String?): DdzDifficulty = when (name) {
            "easy" -> EASY
            "hard" -> HARD
            else -> NORMAL
        }
    }
}

/**
 * B 站语音包切分后的角色台词条目。
 *
 * @param id 资源标识（与文件名一致）
 * @param group 语音包分组（A/B）
 * @param text 台词文本（气泡展示）
 */
data class DdzPackVoice(
    val id: String,
    val group: String,
    val text: String,
)

/**
 * 语音包 28 条角色台词清单（与 HTML 原型一致）。
 */
val DdzPackVoices: List<DdzPackVoice> = listOf(
    DdzPackVoice("v1_01_dont_quarrel", "A", "不要吵了，不要吵了，专心玩游戏吧"),
    DdzPackVoice("v1_02_dont_go", "A", "不要走，决战到天亮"),
    DdzPackVoice("v1_03_hello", "A", "大家好，很高兴见到各位"),
    DdzPackVoice("v1_04_sorry_leave", "A", "各位真不好意思，我得离开一会儿"),
    DdzPackVoice("v1_05_cooperate", "A", "和你合作真是太愉快了"),
    DdzPackVoice("v1_06_hurry", "A", "快点吧，我等的花儿都谢了"),
    DdzPackVoice("v1_07_good_cards", "A", "你的牌打得也太好了"),
    DdzPackVoice("v1_08_mm_or_gg", "A", "你是妹妹还是哥哥啊"),
    DdzPackVoice("v1_09_make_friends", "A", "我们交个朋友吧"),
    DdzPackVoice("v1_10_contact", "A", "能不能告诉我你的联系方式啊"),
    DdzPackVoice("v1_11_play_again", "A", "下次再玩吧"),
    DdzPackVoice("v1_12_leave", "A", "我要走了"),
    DdzPackVoice("v1_13_goodbye", "A", "再见啦，我会想念大家的"),
    DdzPackVoice("v1_14_disconnect", "A", "怎么又断线了，网络怎么这么差呀"),
    DdzPackVoice("v1_15_quarrel2", "A", "不要吵了，有什么好吵的，专心玩游戏吧"),
    DdzPackVoice("v1_16_dont_go2", "A", "不要走，决战到天亮"),
    DdzPackVoice("v2_01_hello", "B", "大家好，很高兴见到各位"),
    DdzPackVoice("v2_02_sorry_leave", "B", "各位真不好意思，我要离开一会儿"),
    DdzPackVoice("v2_03_cooperate", "B", "和你合作真是太愉快了"),
    DdzPackVoice("v2_04_hurry", "B", "快点吧，我等的花儿都谢了"),
    DdzPackVoice("v2_05_good_cards", "B", "你的牌打得也太好了"),
    DdzPackVoice("v2_06_mm_or_gg", "B", "你是妹妹还是哥哥啊"),
    DdzPackVoice("v2_07_make_friends", "B", "我们交个朋友吧"),
    DdzPackVoice("v2_08_contact", "B", "能不能告诉我你的联系方式啊"),
    DdzPackVoice("v2_09_play_again", "B", "下次再玩吧"),
    DdzPackVoice("v2_10_leave", "B", "我要走了"),
    DdzPackVoice("v2_11_goodbye", "B", "再见啦，我会想念大家的"),
    DdzPackVoice("v2_12_disconnect", "B", "怎么又断线了，网络怎么这么差呀"),
)

/**
 * 设置弹窗中的音效试听条目。
 *
 * @param id 试听标识
 * @param label 按钮文案
 */
data class DdzSoundTestItem(
    val id: String,
    val label: String,
)

/**
 * 设置弹窗音效试听清单（与 HTML 原型一致）。
 */
val DdzSoundTestItems: List<DdzSoundTestItem> = listOf(
    DdzSoundTestItem("call", "叫地主"),
    DdzSoundTestItem("nocall", "不叫"),
    DdzSoundTestItem("rob", "抢地主"),
    DdzSoundTestItem("norob", "不抢"),
    DdzSoundTestItem("double", "加倍"),
    DdzSoundTestItem("nodouble", "不加倍"),
    DdzSoundTestItem("straight", "顺子"),
    DdzSoundTestItem("pairstraight", "连对"),
    DdzSoundTestItem("plane", "飞机"),
    DdzSoundTestItem("triple", "三带一"),
    DdzSoundTestItem("fourtwo", "四带二"),
    DdzSoundTestItem("single", "对三"),
    DdzSoundTestItem("bomb", "炸弹"),
    DdzSoundTestItem("rocket", "王炸"),
    DdzSoundTestItem("pass", "不要"),
    DdzSoundTestItem("win", "胜利"),
    DdzSoundTestItem("lose", "失败"),
)

/**
 * 中央大字报牌信息。
 *
 * @param text 展示文案（如 对三、顺子、炸弹）
 * @param seq 自增序号（每次触发刷新动画）
 */
data class DdzCalloutInfo(
    val text: String,
    val seq: Long,
)

/**
 * 轻提示信息。
 *
 * @param text 提示文案
 * @param seq 自增序号（每次触发刷新计时）
 */
data class DdzToastInfo(
    val text: String,
    val seq: Long,
)

/**
 * 结算弹窗信息。
 *
 * @param title 标题（胜利/惜败）
 * @param sub 胜负与身份说明
 * @param deltaText 积分变化文本
 * @param deltaPlus 是否加分（决定颜色）
 * @param detail 倍数与加倍详情
 */
data class DdzResultInfo(
    val title: String,
    val sub: String,
    val deltaText: String,
    val deltaPlus: Boolean,
    val detail: String,
)

/**
 * 斗地主界面状态快照（驱动 Compose 重组）。
 */
data class DoudizhuUiState(
    val phase: String = "idle",
    val hands: List<List<DdzCard>> = listOf(emptyList(), emptyList(), emptyList()),
    val bottom: List<DdzCard> = emptyList(),
    val landlord: Int = -1,
    val multiplier: Int = 1,
    val turn: Int = 0,
    val lastPlays: List<DdzPlay?> = listOf(null, null, null),
    val selected: Set<Int> = emptySet(),
    val bubbles: List<String> = listOf("", "", ""),
    val message: String = "点击「新一局」开始",
    val activeActor: Int = -1,
    val doubleFlags: List<Boolean> = listOf(false, false, false),
    val playedCards: List<DdzCard> = emptyList(),
    val hasLastPlay: Boolean = false,
    val hintType: String = "",
    val stats: DdzStats = DdzStats(),
    val difficulty: DdzDifficulty = DdzDifficulty.NORMAL,
    val soundOn: Boolean = true,
    val musicOn: Boolean = true,
    val callout: DdzCalloutInfo? = null,
    val toast: DdzToastInfo? = null,
    val result: DdzResultInfo? = null,
)

/**
 * 未完成对局的本地存档结构（所有字段可空，兼容旧存档与容错）。
 */
data class DdzSavedGame(
    val phase: String? = null,
    val hands: List<List<DdzCard>>? = null,
    val bottom: List<DdzCard>? = null,
    val landlord: Int? = null,
    val multiplier: Int? = null,
    val callOrder: List<Int>? = null,
    val callIndex: Int? = null,
    val passed: List<Boolean>? = null,
    val caller: Int? = null,
    val robQueue: List<Int>? = null,
    val robIndex: Int? = null,
    val landlordCandidate: Int? = null,
    val doubleQueue: List<Int>? = null,
    val doubleIndex: Int? = null,
    val doubleFlags: List<Boolean>? = null,
    val turn: Int? = null,
    val lastPlay: DdzLastPlay? = null,
    val passes: Int? = null,
    val lastPlays: List<DdzPlay?>? = null,
    val playedCount: List<Int>? = null,
    val playedCards: List<DdzCard>? = null,
    val bubbles: List<String>? = null,
    val message: String? = null,
)
