package my.bridge.com.huangli

import com.nlf.calendar.Lunar
import com.nlf.calendar.LunarMonth
import com.nlf.calendar.LunarYear
import com.nlf.calendar.Solar
import com.nlf.calendar.util.LunarUtil
import java.util.Calendar
import java.util.Locale

/**
 * 黄历计算引擎（封装开源库 lunar-java 6tail / MIT）。
 *
 * 负责：单日完整黄历、万年历月视图、择日匹配、节气节日列表、五行穿衣、
 * 生肖参考、公农历换算与日期工具。所有方法均为纯计算，无副作用。
 */
object HuangliEngine {

    /** 支持年份下限（与参考应用一致）。 */
    const val MIN_YEAR = 1901

    /** 支持年份上限（lunar-java 支持至 2100 年）。 */
    const val MAX_YEAR = 2100

    /** 星期展示名（周一开头）。 */
    val WEEK_NAMES = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    /** 十二时辰基础名（与养生数据顺序一致）。 */
    private val SHICHEN_NAMES = listOf(
        "子时", "丑时", "寅时", "卯时", "辰时", "巳时",
        "午时", "未时", "申时", "酉时", "戌时", "亥时",
    )

    /** 十二时辰时间段。 */
    private val SHICHEN_TIMES = listOf(
        "23:00-01:00", "01:00-03:00", "03:00-05:00", "05:00-07:00",
        "07:00-09:00", "09:00-11:00", "11:00-13:00", "13:00-15:00",
        "15:00-17:00", "17:00-19:00", "19:00-21:00", "21:00-23:00",
    )

    /** 农历月份中文名（正月~腊月）。 */
    private val LUNAR_MONTH_NAMES = listOf("", "正", "二", "三", "四", "五", "六", "七", "八", "九", "十", "冬", "腊")

    /** 十二地支对应五行。 */
    private val ZHI_WUXING = mapOf(
        "子" to "水", "丑" to "土", "寅" to "木", "卯" to "木",
        "辰" to "土", "巳" to "火", "午" to "火", "未" to "土",
        "申" to "金", "酉" to "金", "戌" to "土", "亥" to "水",
    )

    /** 十天干对应五行。 */
    private val GAN_WUXING = mapOf(
        "甲" to "木", "乙" to "木", "丙" to "火", "丁" to "火",
        "戊" to "土", "己" to "土", "庚" to "金", "辛" to "金",
        "壬" to "水", "癸" to "水",
    )

    /** 十二生肖顺序（按地支子~亥）。 */
    private val ZODIACS = listOf("鼠", "牛", "虎", "兔", "龙", "蛇", "马", "羊", "猴", "鸡", "狗", "猪")

    /** 地支转生肖。 */
    private val ZHI_TO_ZODIAC = mapOf(
        "子" to "鼠", "丑" to "牛", "寅" to "虎", "卯" to "兔", "辰" to "龙", "巳" to "蛇",
        "午" to "马", "未" to "羊", "申" to "猴", "酉" to "鸡", "戌" to "狗", "亥" to "猪",
    )

    /** 生肖转地支。 */
    private val ZODIAC_TO_ZHI = ZHI_TO_ZODIAC.entries.associate { it.value to it.key }

    /** 六合配对（子丑、寅亥、卯戌、辰酉、巳申、午未）。 */
    private val LIU_HE = mapOf(
        "子" to "丑", "丑" to "子", "寅" to "亥", "亥" to "寅",
        "卯" to "戌", "戌" to "卯", "辰" to "酉", "酉" to "辰",
        "巳" to "申", "申" to "巳", "午" to "未", "未" to "午",
    )

    /** 三合局。 */
    private val SAN_HE = listOf(
        listOf("申", "子", "辰"), listOf("亥", "卯", "未"),
        listOf("寅", "午", "戌"), listOf("巳", "酉", "丑"),
    )

    /** 六冲配对。 */
    private val CHONG = mapOf(
        "子" to "午", "丑" to "未", "寅" to "申", "卯" to "酉",
        "辰" to "戌", "巳" to "亥", "午" to "子", "未" to "丑",
        "申" to "寅", "酉" to "卯", "戌" to "辰", "亥" to "巳",
    )

    /** 六害配对。 */
    private val HAI = mapOf(
        "子" to "未", "丑" to "午", "寅" to "巳", "卯" to "辰",
        "辰" to "卯", "巳" to "寅", "午" to "丑", "未" to "子",
        "申" to "亥", "酉" to "戌", "戌" to "酉", "亥" to "申",
    )

    /** 相刑配对。 */
    private val XING = mapOf(
        "子" to listOf("卯"), "丑" to listOf("戌"), "寅" to listOf("巳"),
        "卯" to listOf("子"), "辰" to listOf("辰"), "巳" to listOf("申"),
        "午" to listOf("午"), "未" to listOf("丑"), "申" to listOf("寅"),
        "酉" to listOf("酉"), "戌" to listOf("未"), "亥" to listOf("亥"),
    )

    /** 六破配对。 */
    private val PO = mapOf(
        "子" to "酉", "丑" to "辰", "寅" to "亥", "卯" to "午",
        "辰" to "丑", "巳" to "申", "午" to "卯", "未" to "戌",
        "申" to "巳", "酉" to "子", "戌" to "未", "亥" to "寅",
    )

    /** 五行生克关系表。 */
    private val WUXING_RELATION = mapOf(
        "木" to mapOf("生我" to "水", "我生" to "火", "克我" to "金", "我克" to "土", "同类" to "木"),
        "火" to mapOf("生我" to "木", "我生" to "土", "克我" to "水", "我克" to "金", "同类" to "火"),
        "土" to mapOf("生我" to "火", "我生" to "金", "克我" to "木", "我克" to "水", "同类" to "土"),
        "金" to mapOf("生我" to "土", "我生" to "水", "克我" to "火", "我克" to "木", "同类" to "金"),
        "水" to mapOf("生我" to "金", "我生" to "木", "克我" to "土", "我克" to "火", "同类" to "水"),
    )

    /** 五行颜色建议表（与参考应用一致）。 */
    private data class ColorElement(val colors: String, val desc: String, val bg: Long)

    private val COLOR_ELEMENTS = mapOf(
        "木" to ColorElement("绿色、青色、翠色、浅绿色", "木属性色系，偏生发舒展，适合提振活力。", 0xFFE8F5E8),
        "火" to ColorElement("红色、粉色、橙色、紫色、花色", "火属性色系，偏温暖明快，适合激发行动力。", 0xFFFFE1E1),
        "土" to ColorElement("黄色、咖啡色、棕色、卡其色、褐色", "土属性色系，偏稳重厚实，适合增强稳定感。", 0xFFFFF4B7),
        "金" to ColorElement("白色、银色、杏色、乳白色", "金属性色系，偏清爽利落，适合提升效率与专注。", 0xFFF5F5F5),
        "水" to ColorElement("黑色、蓝色、灰色", "水属性色系，偏沉稳包容，适合聚势蓄力。", 0xFFE8F4FD),
    )

    /** 特殊节气对应的每日小历题句。 */
    private val SPECIAL_CAPTION = mapOf(
        "寒露" to "露凝秋深", "霜降" to "草木染秋",
        "立冬" to "冬日初来", "小雪" to "候雪听冬",
    )

    /** 当前系统时间的小时（0~23）。 */
    fun currentHour(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)

    /** 今日日期 yyyy-MM-dd。 */
    fun todayYmd(): String {
        val c = Calendar.getInstance()
        return formatYmd(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /** 格式化日期为 yyyy-MM-dd。 */
    fun formatYmd(year: Int, month: Int, day: Int): String =
        String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

    /** 解析 yyyy-MM-dd 为年月日三元组。 */
    fun parseYmd(ymd: String): Triple<Int, Int, Int> {
        val parts = ymd.split("-")
        if (parts.size != 3) {
            val c = Calendar.getInstance()
            return Triple(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        }
        return Triple(
            parts[0].toIntOrNull() ?: 2026,
            parts[1].toIntOrNull() ?: 1,
            parts[2].toIntOrNull() ?: 1,
        )
    }

    /** 日期前后偏移（基于正午计算避免夏令时误差）。 */
    fun addDays(ymd: String, delta: Int): String {
        val (y, m, d) = parseYmd(ymd)
        val c = Calendar.getInstance()
        c.clear()
        c.set(y, m - 1, d, 12, 0, 0)
        c.add(Calendar.DAY_OF_MONTH, delta)
        return formatYmd(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    /** 星期下标（周一=0，周日=6）。 */
    fun weekdayIndexMonday(ymd: String): Int {
        val (y, m, d) = parseYmd(ymd)
        val c = Calendar.getInstance()
        c.clear()
        c.set(y, m - 1, d, 12, 0, 0)
        val dow = c.get(Calendar.DAY_OF_WEEK)
        return (dow + 5) % 7
    }

    /** 星期展示名（周一~周日）。 */
    fun weekDayName(ymd: String): String = WEEK_NAMES[weekdayIndexMonday(ymd)]

    /** 两个日期相差天数（to - from）。 */
    fun daysBetween(fromYmd: String, toYmd: String): Int {
        val (y1, m1, d1) = parseYmd(fromYmd)
        val (y2, m2, d2) = parseYmd(toYmd)
        val c1 = Calendar.getInstance().apply { clear(); set(y1, m1 - 1, d1, 12, 0, 0) }
        val c2 = Calendar.getInstance().apply { clear(); set(y2, m2 - 1, d2, 12, 0, 0) }
        return Math.round((c2.timeInMillis - c1.timeInMillis) / 86_400_000.0).toInt()
    }

    /** 某年某月总天数。 */
    fun monthDays(year: Int, month: Int): Int {
        val c = Calendar.getInstance()
        c.clear()
        c.set(year, month - 1, 1, 12, 0, 0)
        return c.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    /** 某年某月 1 号是周几（周一=0）。 */
    fun firstWeekdayMonday(year: Int, month: Int): Int = weekdayIndexMonday(formatYmd(year, month, 1))

    /** 月份序号（用于万年历分页：从 1901-01 起）。 */
    fun monthPageIndex(year: Int, month: Int): Int = (year - MIN_YEAR) * 12 + (month - 1)

    /** 总月份数（1901-01 至 2100-12）。 */
    fun totalMonthPages(): Int = (MAX_YEAR - MIN_YEAR + 1) * 12

    /** 月份页码反解年月。 */
    fun yearMonthFromPage(page: Int): Pair<Int, Int> {
        val safe = page.coerceIn(0, totalMonthPages() - 1)
        return (MIN_YEAR + safe / 12) to (safe % 12 + 1)
    }

    /** 小时转十二时辰下标（23 点归子时）。 */
    fun hourToShichenIndex(hour: Int): Int = if (hour == 23) 0 else (hour + 1) / 2

    /** 构建某一天的完整黄历信息。 */
    fun buildDay(
        assets: HuangliAssets,
        region: String,
        year: Int,
        month: Int,
        day: Int,
        hour: Int = 12,
    ): HuangliDay {
        val solar = Solar.fromYmd(year, month, day)
        val lunar = solar.lunar
        val ymd = solar.toYmd()
        val isToday = ymd == todayYmd()
        val lunarMonthText = lunar.monthInChinese + "月"
        val lunarDayText = lunar.dayInChinese
        val festivals = (lunar.festivals + solar.festivals).filter { it.isNotBlank() }.distinct()
        val jieQiToday = lunar.jieQi ?: ""
        val currentJq = lunar.getCurrentJieQi()
        val currentJieQi = currentJq?.name ?: ""
        val nextJq = lunar.getNextJieQi(true)
        val nextJieQi = nextJq?.name ?: ""
        val nextJieQiDays = nextJq?.let { daysBetween(ymd, it.solar.toYmd()) }
        val season = seasonOf(solar)
        val dayZhi = lunar.dayZhi
        val dayWuXing = ZHI_WUXING[dayZhi] ?: "木"
        val eightChar = buildEightChar(lunar)
        val times = lunar.times
        val shichen = buildShichen(assets, times)
        val dayGanZhi = lunar.dayInGanZhi
        val zodiacFortune = buildZodiacFortune(dayGanZhi, lunar.yearInGanZhi, lunar.monthInGanZhi)
        val colorGuides = buildColorGuides(dayWuXing)
        val dailyWish = pickDailyWish(assets.wishes, ymd)
        val riqianTitle = if (jieQiToday.isNotBlank()) jieQiToday else seasonLabel(season) + "一签"
        val riqianCaption = when {
            SPECIAL_CAPTION.containsKey(jieQiToday) -> SPECIAL_CAPTION[jieQiToday] ?: dailyWish
            jieQiToday.isNotBlank() -> "记下时令"
            else -> dailyWish
        }
        val seasonalInfo = assets.seasonal[currentJieQi.ifBlank { jieQiToday }]
        val nsDay = lunar.dayNineStar
        val nsMonth = lunar.monthNineStar
        val nsYear = lunar.yearNineStar
        return HuangliDay(
            year = year,
            month = month,
            day = day,
            ymd = ymd,
            weekDay = weekDayName(ymd),
            weekIndex = weekdayIndexMonday(ymd),
            isToday = isToday,
            lunarMonthText = lunarMonthText,
            lunarDayText = lunarDayText,
            lunarText = "农历$lunarMonthText$lunarDayText",
            lunarYearGanZhi = lunar.yearInGanZhi,
            lunarMonthGanZhi = lunar.monthInGanZhi,
            dayGanZhi = dayGanZhi,
            shengXiao = lunar.yearShengXiao,
            xingZuo = solar.xingZuo,
            jieQiToday = jieQiToday,
            currentJieQi = currentJieQi,
            currentJieQiRange = assets.seasonal[currentJieQi]?.dateRange ?: "",
            nextJieQi = nextJieQi,
            nextJieQiDays = nextJieQiDays,
            festival = festivals.firstOrNull() ?: "",
            festivals = festivals,
            holiday = assets.holiday(region, ymd),
            yi = lunar.dayYi.filter { it.isNotBlank() },
            ji = lunar.dayJi.filter { it.isNotBlank() },
            chongShengXiao = lunar.dayChongShengXiao,
            chongDesc = lunar.dayChongDesc,
            sha = lunar.daySha,
            zhiXing = lunar.zhiXing,
            tianShen = lunar.dayTianShen,
            tianShenType = lunar.dayTianShenType,
            tianShenLuck = lunar.dayTianShenLuck,
            dayNaYin = lunar.dayNaYin,
            dayWuXing = dayWuXing,
            pengZuGan = lunar.pengZuGan,
            pengZuZhi = lunar.pengZuZhi,
            xiu = lunar.xiu,
            xiuLuck = lunar.xiuLuck,
            xiuSong = lunar.xiuSong,
            zheng = lunar.zheng,
            animal = lunar.animal,
            gong = lunar.gong,
            shou = lunar.shou,
            taiShen = lunar.dayPositionTai,
            dayLu = lunar.dayLu,
            jiShen = lunar.dayJiShen,
            xiongSha = lunar.dayXiongSha,
            xiShen = lunar.dayPositionXiDesc,
            fuShen = lunar.dayPositionFuDesc,
            caiShen = lunar.dayPositionCaiDesc,
            yangGuiShen = lunar.dayPositionYangGuiDesc,
            yinGuiShen = lunar.dayPositionYinGuiDesc,
            nineStarDay = "${nsDay.number}${nsDay.color}${nsDay.wuXing} · ${nsDay.nameInXuanKong}",
            nineStarMonth = "${nsMonth.number}${nsMonth.color}${nsMonth.wuXing} · ${nsMonth.nameInXuanKong}",
            nineStarYear = "${nsYear.number}${nsYear.color}${nsYear.wuXing} · ${nsYear.nameInXuanKong}",
            moonPhase = lunar.yueXiang,
            wuHou = lunar.wuHou,
            hou = lunar.hou,
            season = season,
            eightChar = eightChar,
            shichen = shichen,
            currentShichenIndex = hourToShichenIndex(hour),
            zodiacFortune = zodiacFortune,
            colorGuides = colorGuides,
            dailyWish = dailyWish,
            riqianTitle = riqianTitle,
            riqianCaption = riqianCaption,
            seasonalInfo = seasonalInfo,
        )
    }

    /** 构建八字四柱。 */
    private fun buildEightChar(lunar: Lunar): List<HuangliPillar> {
        val ec = lunar.eightChar
        return listOf(
            HuangliPillar("年柱", ec.year, GAN_WUXING[ec.yearGan] ?: "", ZHI_WUXING[ec.yearZhi] ?: "", ec.yearNaYin),
            HuangliPillar("月柱", ec.month, GAN_WUXING[ec.monthGan] ?: "", ZHI_WUXING[ec.monthZhi] ?: "", ec.monthNaYin),
            HuangliPillar("日柱", ec.day, GAN_WUXING[ec.dayGan] ?: "", ZHI_WUXING[ec.dayZhi] ?: "", ec.dayNaYin),
            HuangliPillar("时柱", ec.time, GAN_WUXING[ec.timeGan] ?: "", ZHI_WUXING[ec.timeZhi] ?: "", ec.timeNaYin),
        )
    }

    /** 构建十二时辰（取 lunar-java 前 12 个时辰，对应 00:00 起子时至 21:00 亥时）。 */
    private fun buildShichen(assets: HuangliAssets, times: List<com.nlf.calendar.LunarTime>): List<HuangliShichen> {
        return (0 until 12).map { i ->
            val t = times.getOrNull(i)
            val h = assets.health.getOrNull(i)
            val yi = normalizeTimeList(t?.yi)
            val ji = normalizeTimeList(t?.ji)
            HuangliShichen(
                key = h?.key ?: "s$i",
                name = h?.name ?: SHICHEN_NAMES[i],
                time = h?.time ?: SHICHEN_TIMES[i],
                ganZhi = t?.ganZhi ?: "",
                tianShen = t?.tianShen ?: "",
                tianShenType = t?.tianShenType ?: "",
                isJi = t?.tianShenLuck == "吉",
                yi = yi,
                ji = ji,
                chong = t?.chongShengXiao ?: "",
                sha = t?.sha ?: "",
                xunKong = t?.xunKong ?: "",
                meridian = h?.meridian ?: "",
                organ = h?.organ ?: "",
                focus = h?.focus ?: "",
                advice = h?.advice ?: "",
                avoid = h?.avoid ?: "",
            )
        }
    }

    /** 处理时辰宜忌里的占位「无」。 */
    private fun normalizeTimeList(list: List<String>?): List<String> {
        if (list.isNullOrEmpty()) return emptyList()
        if (list.size == 1 && list[0] == "无") return emptyList()
        return list.filter { it.isNotBlank() && it != "无" }
    }

    /** 生肖运势算法（与参考应用逐行对齐）。 */
    private fun buildZodiacFortune(dayGanZhi: String, yearGanZhi: String, monthGanZhi: String): HuangliZodiacFortune {
        val dayZhi = dayGanZhi.takeLast(1)
        val yearZhi = yearGanZhi.takeLast(1)
        val monthZhi = monthGanZhi.takeLast(1)
        val luckyOrder = mutableListOf<String>()
        fun addLucky(items: List<String>) {
            for (z in items) if (z.isNotBlank() && z !in luckyOrder) luckyOrder.add(z)
        }
        addLucky(listOfNotNull(ZHI_TO_ZODIAC[LIU_HE[dayZhi]]))
        val sanHe = SAN_HE.firstOrNull { it.contains(dayZhi) } ?: emptyList()
        addLucky(sanHe.filter { it != dayZhi }.mapNotNull { ZHI_TO_ZODIAC[it] })
        addLucky(ZODIACS)
        val lucky = luckyOrder.take(3)
        val cautionOrder = mutableListOf<String>()
        fun addCaution(items: List<String>) {
            for (z in items) if (z.isNotBlank() && z !in lucky && z !in cautionOrder) cautionOrder.add(z)
        }
        addCaution((XING[dayZhi] ?: emptyList()).mapNotNull { ZHI_TO_ZODIAC[it] })
        addCaution(listOfNotNull(ZHI_TO_ZODIAC[HAI[dayZhi]]))
        addCaution(listOfNotNull(ZHI_TO_ZODIAC[CHONG[dayZhi]]))
        addCaution(listOfNotNull(ZHI_TO_ZODIAC[PO[dayZhi]]))
        addCaution(ZODIACS)
        val caution = cautionOrder.take(3)
        val used = (lucky + caution).toSet()
        val secondLucky = ZODIACS.filter { it !in used }.map { zodiac ->
            val zhi = ZODIAC_TO_ZHI[zodiac] ?: ""
            var score = 0
            if (zhi == monthZhi) score += 2
            if (zhi == yearZhi) score -= 2
            if (CHONG[zhi] == yearZhi) score -= 2
            if (CHONG[zhi] == monthZhi) score -= 2
            if (HAI[zhi] == yearZhi) score -= 1
            if (HAI[zhi] == monthZhi) score -= 1
            if (LIU_HE[zhi] == yearZhi) score += 1
            if (LIU_HE[zhi] == monthZhi) score += 1
            zodiac to score
        }.sortedWith(
            compareByDescending<Pair<String, Int>> { it.second }
                .thenBy { ZODIACS.indexOf(it.first) },
        ).take(3).map { it.first }
        return HuangliZodiacFortune(lucky, secondLucky, caution)
    }

    /** 五行穿衣五档建议（与参考应用逐行对齐）。 */
    private fun buildColorGuides(dayWuXing: String): List<HuangliColorGuide> {
        val rel = WUXING_RELATION[dayWuXing] ?: return emptyList()
        val a = dayWuXing
        val woSheng = rel["我生"] ?: return emptyList()
        val woKe = rel["我克"] ?: return emptyList()
        val keWo = rel["克我"] ?: return emptyList()
        val shengWo = rel["生我"] ?: return emptyList()
        val same = rel["同类"] ?: return emptyList()
        fun guide(key: String, level: String, element: String, description: String): HuangliColorGuide {
            val info = COLOR_ELEMENTS[element] ?: ColorElement("", "", 0xFFF5F5F5)
            return HuangliColorGuide(key, level, key, element, info.colors, info.bg, description)
        }
        return listOf(
            guide(
                "贵人色", "吉", woSheng,
                "${a}生${woSheng}，为贵人色。${COLOR_ELEMENTS[woSheng]?.desc.orEmpty()}，易招贵人，易获扶助，与整体环境更容易协调。",
            ),
            guide(
                "合作色", "次吉", same,
                "与当日五行相符，为幸运色。${COLOR_ELEMENTS[same]?.desc.orEmpty()}，与他人合作、沟通协作时可优先选择。",
            ),
            guide(
                "招财色", "平", keWo,
                "${keWo}克${a}，为奋斗进财色。${COLOR_ELEMENTS[keWo]?.desc.orEmpty()}，做事会更有挑战，需投入更多精力。",
            ),
            guide(
                "消耗色", "较差", shengWo,
                "${shengWo}生${a}，为消耗色。${COLOR_ELEMENTS[shengWo]?.desc.orEmpty()}，你去承接外部生扶，过程相对耗神。",
            ),
            guide(
                "不利色", "不宜", woKe,
                "${a}克${woKe}，为不利色。${COLOR_ELEMENTS[woKe]?.desc.orEmpty()}，容易出现事倍功半的感受，关键事项建议谨慎推进。",
            ),
        )
    }

    /** 每日祝愿语（FNV-1a 哈希，按日期稳定取一条）。 */
    private fun pickDailyWish(wishes: List<String>, ymd: String): String {
        if (wishes.isEmpty()) return "愿你平安喜乐"
        var hash = 2166136261L
        for (ch in "riqian-wish:$ymd") {
            hash = (hash xor ch.code.toLong()) and 0xFFFFFFFFL
            hash = (hash * 16777619L) and 0xFFFFFFFFL
        }
        return wishes[(hash % wishes.size).toInt()]
    }

    /** 季节代码（按立春/立夏/立秋/立冬节气分界）。 */
    fun seasonOf(solar: Solar): String {
        val year = solar.year
        val ymd = solar.toYmd()
        val table = Solar.fromYmd(year, 6, 1).lunar.jieQiTable
        val liChun = table["立春"]?.toYmd() ?: "$year-02-04"
        val liXia = table["立夏"]?.toYmd() ?: "$year-05-05"
        val liQiu = table["立秋"]?.toYmd() ?: "$year-08-07"
        val liDong = table["立冬"]?.toYmd() ?: "$year-11-07"
        return when {
            ymd >= liDong || ymd < liChun -> "winter"
            ymd < liXia -> "spring"
            ymd < liQiu -> "summer"
            else -> "autumn"
        }
    }

    /** 季节中文前缀（春/夏/秋/冬）。 */
    fun seasonLabel(season: String): String = when (season) {
        "spring" -> "春日"
        "summer" -> "夏日"
        "autumn" -> "秋日"
        else -> "冬日"
    }

    /** 当前日期的季节（供页面主题与装饰使用）。 */
    fun seasonOfYmd(ymd: String): String {
        val (y, m, d) = parseYmd(ymd)
        return runCatching { seasonOf(Solar.fromYmd(y, m, d)) }.getOrDefault("winter")
    }

    /** 构建万年历某月 42 格数据。 */
    fun buildCalendarMonth(
        assets: HuangliAssets,
        region: String,
        year: Int,
        month: Int,
        todayYmd: String = todayYmd(),
    ): HuangliCalendarMonth {
        val first = formatYmd(year, month, 1)
        val offset = weekdayIndexMonday(first)
        val start = addDays(first, -offset)
        val cells = ArrayList<HuangliCalendarCell>(42)
        val marks = LinkedHashMap<String, String>()
        for (i in 0 until 42) {
            val ymd = addDays(start, i)
            val (y, m, d) = parseYmd(ymd)
            val solar = Solar.fromYmd(y, m, d)
            val lunar = solar.lunar
            val inMonth = y == year && m == month
            val term = lunar.jieQi ?: ""
            val festivals = (lunar.festivals + solar.festivals).filter { it.isNotBlank() }
            val holiday = assets.holiday(region, ymd)
            val holidayLabel = when {
                holiday == null -> ""
                holiday.named && holiday.short.isNotBlank() -> holiday.short
                holiday.label.isNotBlank() -> holiday.label
                else -> holiday.special
            }
            val lunarDay = if (d == 1) lunar.monthInChinese + "月" else lunar.dayInChinese
            val lunarLabel = when {
                term.isNotBlank() -> term
                festivals.isNotEmpty() -> festivals.first()
                holidayLabel.isNotBlank() -> holidayLabel
                else -> lunarDay
            }
            val cell = HuangliCalendarCell(
                year = y,
                month = m,
                day = d,
                ymd = ymd,
                inMonth = inMonth,
                solarDay = d,
                lunarLabel = lunarLabel,
                lunarDay = lunarDay,
                isTerm = term.isNotBlank(),
                isFestival = festivals.isNotEmpty(),
                holidayBadge = holiday?.badge ?: "",
                holidayLabel = holidayLabel,
                isToday = ymd == todayYmd,
            )
            cells.add(cell)
            if (inMonth && (term.isNotBlank() || festivals.isNotEmpty() || holiday?.badge?.isNotBlank() == true)) {
                val key = "$ymd-$lunarLabel"
                marks.putIfAbsent(key, lunarLabel)
            }
        }
        return HuangliCalendarMonth(year, month, cells, marks.map { it.key to it.value })
    }

    /** 择日匹配：返回 null 表示不适合，否则返回匹配结果与等级。 */
    fun matchJiri(activity: JiriActivity, year: Int, month: Int, day: Int): JiriMatch? {
        val solar = Solar.fromYmd(year, month, day)
        val lunar = solar.lunar
        val yi = lunar.dayYi.filter { it.isNotBlank() }
        val ji = lunar.dayJi.filter { it.isNotBlank() }
        val jianChu = lunar.zhiXing
        val matchedYi = yi.filter { item -> activity.rule.coreYi.any { item.contains(it) } }
        if (matchedYi.isEmpty()) return null
        if (ji.any { item -> activity.rule.coreYi.any { item.contains(it) } }) return null
        if (ji.contains("诸事不宜")) return null
        if (jianChu == "破" || jianChu == "危") return null
        val matchedRelated = yi.filter { item -> activity.rule.relatedYi.any { item.contains(it) } }
        val level = when {
            jianChu in activity.rule.greatJianChu && ji.size <= 3 -> "great"
            jianChu in activity.rule.greatJianChu || jianChu in activity.rule.goodJianChu -> "good"
            else -> "normal"
        }
        val ymd = solar.toYmd()
        return JiriMatch(
            ymd = ymd,
            year = year,
            month = month,
            day = day,
            weekDay = weekDayName(ymd),
            lunarText = "农历${lunar.monthInChinese}月${lunar.dayInChinese}",
            dayGanZhi = lunar.dayInGanZhi,
            level = level,
            jianChu = jianChu,
            tianShen = lunar.dayTianShen,
            tianShenType = lunar.dayTianShenType,
            matchedYi = matchedYi,
            matchedRelated = matchedRelated,
            yi = yi,
            ji = ji,
            chong = lunar.dayChongShengXiao,
            sha = lunar.daySha,
        )
    }

    /** 从起始日起查询 N 天内的择日匹配结果（按等级与日期排序）。 */
    fun findJiriRange(activity: JiriActivity, startYmd: String, days: Int): List<JiriMatch> {
        val result = ArrayList<JiriMatch>()
        for (i in 0 until days) {
            val ymd = addDays(startYmd, i)
            val (y, m, d) = parseYmd(ymd)
            val match = runCatching { matchJiri(activity, y, m, d) }.getOrNull() ?: continue
            result.add(match)
        }
        val rank = mapOf("great" to 0, "good" to 1, "normal" to 2)
        return result.sortedWith(compareBy<JiriMatch> { rank[it.level] ?: 9 }.thenBy { it.ymd })
    }

    /** 查询未来 N 天的节气/节日/假期列表（供「节气与节日」页）。 */
    fun buildFestivalList(
        assets: HuangliAssets,
        region: String,
        startYmd: String,
        days: Int = 365,
    ): List<FestivalItem> {
        val list = ArrayList<FestivalItem>()
        for (i in 0 until days) {
            val ymd = addDays(startYmd, i)
            val (y, m, d) = parseYmd(ymd)
            val solar = Solar.fromYmd(y, m, d)
            val lunar = solar.lunar
            val weekDay = weekDayName(ymd)
            val lunarText = "农历${lunar.monthInChinese}月${lunar.dayInChinese}"
            val holiday = assets.holiday(region, ymd)
            val term = lunar.jieQi ?: ""
            if (term.isNotBlank()) {
                list.add(FestivalItem(ymd, term, "节气", weekDay, lunarText, holiday?.badge ?: "", i))
            }
            val festivals = (lunar.festivals + solar.festivals).filter { it.isNotBlank() }.distinct()
            for (f in festivals) {
                list.add(FestivalItem(ymd, f, "传统节日", weekDay, lunarText, holiday?.badge ?: "", i))
            }
            if (holiday != null && (holiday.badge.isNotBlank() || holiday.named)) {
                val name = holiday.label.ifBlank { holiday.special }
                if (name.isNotBlank()) {
                    list.add(FestivalItem(ymd, name, "假期", weekDay, lunarText, holiday.badge, i))
                }
            }
        }
        return list
    }

    /** 公历转农历（返回农历完整展示文本与干支）。 */
    fun solarToLunar(year: Int, month: Int, day: Int): SolarLunarResult? {
        return runCatching {
            val solar = Solar.fromYmd(year, month, day)
            val lunar = solar.lunar
            SolarLunarResult(
                solarYmd = solar.toYmd(),
                weekDay = weekDayName(solar.toYmd()),
                lunarYear = lunar.year,
                lunarMonth = lunar.month,
                lunarDay = lunar.day,
                lunarText = "农历${lunar.yearInGanZhi}年${lunar.monthInChinese}月${lunar.dayInChinese}",
                shengXiao = lunar.yearShengXiao,
                yearGanZhi = lunar.yearInGanZhi,
                monthGanZhi = lunar.monthInGanZhi,
                dayGanZhi = lunar.dayInGanZhi,
                jieQi = lunar.jieQi ?: "",
                yi = lunar.dayYi,
                ji = lunar.dayJi,
                naYin = lunar.dayNaYin,
            )
        }.getOrNull()
    }

    /** 农历转公历（支持闰月：isLeap=true 时取负月份）。 */
    fun lunarToSolar(lunarYear: Int, lunarMonth: Int, lunarDay: Int, isLeap: Boolean): String? {
        if (lunarYear < MIN_YEAR || lunarYear > MAX_YEAR) return null
        if (lunarMonth !in 1..12) return null
        return runCatching {
            val signed = if (isLeap) -lunarMonth else lunarMonth
            Lunar.fromYmd(lunarYear, signed, lunarDay).solar.toYmd()
        }.getOrNull()
    }

    /** 某农历年的闰月月份（0 表示无闰月）。 */
    fun leapMonthOf(lunarYear: Int): Int = runCatching {
        LunarYear.fromYear(lunarYear).leapMonth
    }.getOrDefault(0)

    /** 某农历年某月的天数（signedMonth 为负表示闰月）。 */
    fun lunarMonthDayCount(lunarYear: Int, signedMonth: Int): Int = runCatching {
        LunarMonth.fromYm(lunarYear, signedMonth).dayCount
    }.getOrDefault(30)

    /** 农历月份选项（含闰月，返回 signedMonth 到 展示名）。 */
    fun lunarMonthOptions(lunarYear: Int): List<Pair<Int, String>> {
        val leap = leapMonthOf(lunarYear)
        val list = ArrayList<Pair<Int, String>>()
        for (m in 1..12) {
            list.add(m to (LUNAR_MONTH_NAMES[m] + "月"))
            if (leap == m) list.add(-m to ("闰" + LUNAR_MONTH_NAMES[m] + "月"))
        }
        return list
    }

    /** 农历日期名称（初一~三十）。 */
    fun lunarDayLabel(day: Int): String {
        val names = listOf(
            "", "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
            "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
            "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十",
        )
        return names.getOrElse(day) { day.toString() }
    }
}

/** 公历转农历结果（日期工具页使用）。 */
data class SolarLunarResult(
    val solarYmd: String,
    val weekDay: String,
    val lunarYear: Int,
    val lunarMonth: Int,
    val lunarDay: Int,
    val lunarText: String,
    val shengXiao: String,
    val yearGanZhi: String,
    val monthGanZhi: String,
    val dayGanZhi: String,
    val jieQi: String,
    val yi: List<String>,
    val ji: List<String>,
    val naYin: String,
)
