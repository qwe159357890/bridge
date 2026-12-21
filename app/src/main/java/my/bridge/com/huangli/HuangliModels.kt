package my.bridge.com.huangli

/** 五行穿衣色系建议（大吉/次吉/平/消耗/不宜五档）。 */
data class HuangliColorGuide(
    val key: String,
    val level: String,
    val title: String,
    val element: String,
    val colors: String,
    val bgColor: Long,
    val description: String,
)

/** 今日生肖参考（特吉/次吉/留意）。 */
data class HuangliZodiacFortune(
    val lucky: List<String>,
    val secondLucky: List<String>,
    val caution: List<String>,
)

/** 单个时辰的吉凶、宜忌与养生信息。 */
data class HuangliShichen(
    val key: String,
    val name: String,
    val time: String,
    val ganZhi: String,
    val tianShen: String,
    val tianShenType: String,
    val isJi: Boolean,
    val yi: List<String>,
    val ji: List<String>,
    val chong: String,
    val sha: String,
    val xunKong: String,
    val meridian: String,
    val organ: String,
    val focus: String,
    val advice: String,
    val avoid: String,
)

/** 八字四柱（年/月/日/时）。 */
data class HuangliPillar(
    val label: String,
    val ganZhi: String,
    val ganElement: String,
    val zhiElement: String,
    val naYin: String,
)

/** 某一天的完整黄历信息。 */
data class HuangliDay(
    val year: Int,
    val month: Int,
    val day: Int,
    val ymd: String,
    val weekDay: String,
    val weekIndex: Int,
    val isToday: Boolean,
    val lunarMonthText: String,
    val lunarDayText: String,
    val lunarText: String,
    val lunarYearGanZhi: String,
    val lunarMonthGanZhi: String,
    val dayGanZhi: String,
    val shengXiao: String,
    val xingZuo: String,
    val jieQiToday: String,
    val currentJieQi: String,
    val currentJieQiRange: String,
    val nextJieQi: String,
    val nextJieQiDays: Int?,
    val festival: String,
    val festivals: List<String>,
    val holiday: HolidayInfo?,
    val yi: List<String>,
    val ji: List<String>,
    val chongShengXiao: String,
    val chongDesc: String,
    val sha: String,
    val zhiXing: String,
    val tianShen: String,
    val tianShenType: String,
    val tianShenLuck: String,
    val dayNaYin: String,
    val dayWuXing: String,
    val pengZuGan: String,
    val pengZuZhi: String,
    val xiu: String,
    val xiuLuck: String,
    val xiuSong: String,
    val zheng: String,
    val animal: String,
    val gong: String,
    val shou: String,
    val taiShen: String,
    val dayLu: String,
    val jiShen: List<String>,
    val xiongSha: List<String>,
    val xiShen: String,
    val fuShen: String,
    val caiShen: String,
    val yangGuiShen: String,
    val yinGuiShen: String,
    val nineStarDay: String,
    val nineStarMonth: String,
    val nineStarYear: String,
    val moonPhase: String,
    val wuHou: String,
    val hou: String,
    val season: String,
    val eightChar: List<HuangliPillar>,
    val shichen: List<HuangliShichen>,
    val currentShichenIndex: Int,
    val zodiacFortune: HuangliZodiacFortune,
    val colorGuides: List<HuangliColorGuide>,
    val dailyWish: String,
    val riqianTitle: String,
    val riqianCaption: String,
    val seasonalInfo: SeasonalInfo?,
)

/** 万年历月视图单元格。 */
data class HuangliCalendarCell(
    val year: Int,
    val month: Int,
    val day: Int,
    val ymd: String,
    val inMonth: Boolean,
    val solarDay: Int,
    val lunarLabel: String,
    val lunarDay: String,
    val isTerm: Boolean,
    val isFestival: Boolean,
    val holidayBadge: String,
    val holidayLabel: String,
    val isToday: Boolean,
)

/** 万年历某月的数据（固定 6 行 42 格）。 */
data class HuangliCalendarMonth(
    val year: Int,
    val month: Int,
    val cells: List<HuangliCalendarCell>,
    val monthMarks: List<Pair<String, String>>,
)

/** 择日结果条目。 */
data class JiriMatch(
    val ymd: String,
    val year: Int,
    val month: Int,
    val day: Int,
    val weekDay: String,
    val lunarText: String,
    val dayGanZhi: String,
    val level: String,
    val jianChu: String,
    val tianShen: String,
    val tianShenType: String,
    val matchedYi: List<String>,
    val matchedRelated: List<String>,
    val yi: List<String>,
    val ji: List<String>,
    val chong: String,
    val sha: String,
) {
    /** 匹配等级展示名（首选/推荐/可参考）。 */
    val levelLabel: String
        get() = when (level) {
            "great" -> "首选"
            "good" -> "推荐"
            else -> "可参考"
        }
}

/** 节气与节日列表条目。 */
data class FestivalItem(
    val ymd: String,
    val name: String,
    val kind: String,
    val weekDay: String,
    val lunarText: String,
    val badge: String,
    val daysFromStart: Int,
)
