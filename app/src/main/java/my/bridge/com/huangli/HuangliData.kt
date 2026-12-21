package my.bridge.com.huangli

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** 黄历小百科词条。 */
data class GlossaryTerm(
    val id: String,
    val term: String,
    val aliases: List<String>,
    val category: String,
    val categoryLabel: String,
    val summary: String,
    val explanation: String,
    val usageBoundary: String,
)

/** 抽签话题（事业/学业/人际/日常）。 */
data class RitualTopic(val id: String, val label: String, val hint: String)

/** 祈愿灯类型（平安灯/心愿灯/事业灯）。 */
data class RitualLamp(val id: String, val label: String, val hint: String)

/** 签文条目（12 支原创签）。 */
data class RitualSign(
    val id: String,
    val number: Int,
    val name: String,
    val verse: List<String>,
    val meaning: String,
    val action: String,
)

/** 祈愿与签语数据集合。 */
data class RitualData(
    val version: String,
    val provenance: String,
    val topics: List<RitualTopic>,
    val lamps: List<RitualLamp>,
    val signs: List<RitualSign>,
)

/** 二十四节气释义与生活建议。 */
data class SeasonalInfo(
    val name: String,
    val dateRange: String,
    val description: String,
    val healthTip: String,
)

/** 十二时辰养生条目。 */
data class HealthInfo(
    val key: String,
    val name: String,
    val time: String,
    val meridian: String,
    val organ: String,
    val focus: String,
    val advice: String,
    val avoid: String,
)

/** 择日活动分组。 */
data class ActivityGroup(val id: String, val label: String)

/** 择日活动匹配规则。 */
data class ActivityRule(
    val coreYi: List<String>,
    val relatedYi: List<String>,
    val greatJianChu: List<String>,
    val goodJianChu: List<String>,
)

/** 择日活动项（嫁娶/入伙/开业等 15 项）。 */
data class JiriActivity(
    val id: String,
    val label: String,
    val group: String,
    val featured: Boolean,
    val rule: ActivityRule,
) {
    /** 自动生成的择日说明文案。 */
    val summary: String get() = "挑选适合${rule.coreYi.joinToString("、")}的黄道吉日"
}

/** 地区节假日条目（来自参考应用 2025-2027 年节假日数据）。 */
data class HolidayInfo(
    val label: String,
    val short: String,
    val named: Boolean,
    val special: String,
    val badge: String,
)

/** 梦境示例解读。 */
data class DreamSample(
    val id: String,
    val title: String,
    val label: String,
    val dream: String,
    val mood: String,
    val context: String,
    val tradition: String,
    val reality: String,
    val details: List<Pair<String, String>>,
)

/** 黄历静态数据总集合（首次进入从 assets 懒加载并常驻缓存）。 */
data class HuangliAssets(
    val glossary: List<GlossaryTerm>,
    val glossaryByTerm: Map<String, GlossaryTerm>,
    val ritual: RitualData,
    val seasonal: Map<String, SeasonalInfo>,
    val health: List<HealthInfo>,
    val activityGroups: List<ActivityGroup>,
    val activities: List<JiriActivity>,
    val holidays: Map<String, Map<String, HolidayInfo>>,
    val dreams: List<DreamSample>,
    val wishes: List<String>,
) {
    /** 按术语/别名精确查找词条（用于宜忌条目点击解释）。 */
    fun findTerm(text: String): GlossaryTerm? {
        val key = text.trim()
        if (key.isEmpty()) return null
        glossaryByTerm[key]?.let { return it }
        return glossary.firstOrNull { it.term == key || it.aliases.contains(key) }
    }

    /** 按地区与日期取节假日信息。 */
    fun holiday(region: String, ymd: String): HolidayInfo? = holidays[region]?.get(ymd)
}

/**
 * 黄历数据加载器（assets 本地 JSON，零网络）。
 *
 * 数据文件均来自参考应用 huangli-0.7.0 的本地资产：
 * - huangli_glossary.json  439 条黄历术语词典
 * - huangli_ritual.json    12 支签文 + 3 种祈愿灯 + 4 个话题
 * - huangli_seasonal.json  24 节气释义与养生建议
 * - huangli_health.json    12 时辰经络养生
 * - huangli_activities.json 15 项择日活动及匹配规则
 * - huangli_holidays.json  内地/香港/台湾 2025-2027 节假日与调休
 * - huangli_dreams.json    4 篇梦境示例解读
 * - huangli_wishes.json    32 条每日小历祝愿语
 */
object HuangliData {

    @Volatile
    private var cached: HuangliAssets? = null

    /** 读取并解析全部黄历静态数据（IO 线程执行，双检锁缓存）。 */
    suspend fun loadAll(context: Context): HuangliAssets = withContext(Dispatchers.IO) {
        cached?.let { return@withContext it }
        synchronized(this@HuangliData) {
            cached?.let { return@withContext it }
            val app = context.applicationContext
            val glossary = parseGlossary(readAsset(app, "huangli_glossary.json"))
            val ritual = parseRitual(readAsset(app, "huangli_ritual.json"))
            val seasonal = parseSeasonal(readAsset(app, "huangli_seasonal.json"))
            val health = parseHealth(readAsset(app, "huangli_health.json"))
            val (groups, activities) = parseActivities(readAsset(app, "huangli_activities.json"))
            val holidays = parseHolidays(readAsset(app, "huangli_holidays.json"))
            val dreams = parseDreams(readAsset(app, "huangli_dreams.json"))
            val wishes = parseWishes(readAsset(app, "huangli_wishes.json"))
            val byTerm = mutableMapOf<String, GlossaryTerm>()
            for (item in glossary) {
                byTerm.putIfAbsent(item.term, item)
                for (alias in item.aliases) byTerm.putIfAbsent(alias, item)
            }
            val assets = HuangliAssets(
                glossary = glossary,
                glossaryByTerm = byTerm,
                ritual = ritual,
                seasonal = seasonal,
                health = health,
                activityGroups = groups,
                activities = activities,
                holidays = holidays,
                dreams = dreams,
                wishes = wishes,
            )
            cached = assets
            assets
        }
    }

    /** 读取 assets 文本。 */
    private fun readAsset(context: Context, name: String): String =
        context.assets.open(name).bufferedReader(Charsets.UTF_8).use { it.readText() }

    /** 解析术语词典。 */
    private fun parseGlossary(raw: String): List<GlossaryTerm> {
        val arr = JSONArray(raw)
        val list = ArrayList<GlossaryTerm>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                GlossaryTerm(
                    id = o.optString("id"),
                    term = o.optString("term"),
                    aliases = o.optJSONArray("aliases").toStringList(),
                    category = o.optString("category"),
                    categoryLabel = o.optString("categoryLabel"),
                    summary = o.optString("summary"),
                    explanation = o.optString("explanation"),
                    usageBoundary = o.optString("usageBoundary"),
                ),
            )
        }
        return list
    }

    /** 解析祈愿与签语数据。 */
    private fun parseRitual(raw: String): RitualData {
        val o = JSONObject(raw)
        val topics = o.optJSONArray("topics").toObjectList().map {
            RitualTopic(it.optString("id"), it.optString("label"), it.optString("hint"))
        }
        val lamps = o.optJSONArray("lamps").toObjectList().map {
            RitualLamp(it.optString("id"), it.optString("label"), it.optString("hint"))
        }
        val signs = o.optJSONArray("signs").toObjectList().map {
            RitualSign(
                id = it.optString("id"),
                number = it.optInt("number"),
                name = it.optString("name"),
                verse = it.optJSONArray("verse").toStringList(),
                meaning = it.optString("meaning"),
                action = it.optString("action"),
            )
        }
        return RitualData(
            version = o.optString("version"),
            provenance = o.optString("provenance"),
            topics = topics,
            lamps = lamps,
            signs = signs,
        )
    }

    /** 解析二十四节气说明。 */
    private fun parseSeasonal(raw: String): Map<String, SeasonalInfo> {
        val root = JSONObject(raw)
        val map = LinkedHashMap<String, SeasonalInfo>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val o = root.optJSONObject(k) ?: continue
            map[k] = SeasonalInfo(
                name = o.optString("name", k),
                dateRange = o.optString("dateRange"),
                description = o.optString("description"),
                healthTip = o.optString("healthTip"),
            )
        }
        return map
    }

    /** 解析十二时辰养生。 */
    private fun parseHealth(raw: String): List<HealthInfo> {
        val arr = JSONArray(raw)
        val list = ArrayList<HealthInfo>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list.add(
                HealthInfo(
                    key = o.optString("key"),
                    name = o.optString("name"),
                    time = o.optString("time"),
                    meridian = o.optString("meridian"),
                    organ = o.optString("organ"),
                    focus = o.optString("focus"),
                    advice = o.optString("advice"),
                    avoid = o.optString("avoid"),
                ),
            )
        }
        return list
    }

    /** 解析择日活动与分组。 */
    private fun parseActivities(raw: String): Pair<List<ActivityGroup>, List<JiriActivity>> {
        val root = JSONObject(raw)
        val groups = root.optJSONArray("groups").toObjectList().map {
            ActivityGroup(it.optString("id"), it.optString("label"))
        }
        val activities = root.optJSONArray("activities").toObjectList().map { o ->
            val r = o.optJSONObject("rule") ?: JSONObject()
            JiriActivity(
                id = o.optString("id"),
                label = o.optString("label"),
                group = o.optString("group"),
                featured = o.optBoolean("featured"),
                rule = ActivityRule(
                    coreYi = r.optJSONArray("coreYi").toStringList(),
                    relatedYi = r.optJSONArray("relatedYi").toStringList(),
                    greatJianChu = r.optJSONArray("greatJianChu").toStringList(),
                    goodJianChu = r.optJSONArray("goodJianChu").toStringList(),
                ),
            )
        }
        return groups to activities
    }

    /** 解析地区节假日表。 */
    private fun parseHolidays(raw: String): Map<String, Map<String, HolidayInfo>> {
        val root = JSONObject(raw)
        val result = LinkedHashMap<String, Map<String, HolidayInfo>>()
        val regions = root.keys()
        while (regions.hasNext()) {
            val region = regions.next()
            val days = root.optJSONObject(region) ?: continue
            val map = HashMap<String, HolidayInfo>()
            val dates = days.keys()
            while (dates.hasNext()) {
                val date = dates.next()
                val o = days.optJSONObject(date) ?: continue
                map[date] = HolidayInfo(
                    label = o.optString("label"),
                    short = o.optString("short"),
                    named = o.optBoolean("named"),
                    special = o.optString("special"),
                    badge = o.optString("badge"),
                )
            }
            result[region] = map
        }
        return result
    }

    /** 解析梦境示例解读。 */
    private fun parseDreams(raw: String): List<DreamSample> {
        val arr = JSONArray(raw)
        val list = ArrayList<DreamSample>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val details = ArrayList<Pair<String, String>>()
            val d = o.optJSONArray("details")
            if (d != null) {
                for (j in 0 until d.length()) {
                    val pair = d.optJSONArray(j) ?: continue
                    details.add(pair.optString(0) to pair.optString(1))
                }
            }
            list.add(
                DreamSample(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    label = o.optString("label"),
                    dream = o.optString("dream"),
                    mood = o.optString("mood"),
                    context = o.optString("context"),
                    tradition = o.optString("tradition"),
                    reality = o.optString("reality"),
                    details = details,
                ),
            )
        }
        return list
    }

    /** 解析每日祝愿语列表。 */
    private fun parseWishes(raw: String): List<String> {
        val arr = JSONArray(raw)
        val list = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            if (s.isNotBlank()) list.add(s)
        }
        return list
    }
}

/** JSONArray 转字符串列表（空值返回空列表）。 */
private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    val list = ArrayList<String>(length())
    for (i in 0 until length()) {
        val s = optString(i)
        if (s.isNotBlank()) list.add(s)
    }
    return list
}

/** JSONArray 转 JSONObject 列表（跳过非对象元素）。 */
private fun JSONArray?.toObjectList(): List<JSONObject> {
    if (this == null) return emptyList()
    val list = ArrayList<JSONObject>(length())
    for (i in 0 until length()) {
        optJSONObject(i)?.let { list.add(it) }
    }
    return list
}
