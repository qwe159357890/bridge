package my.bridge.com.radio

import java.util.Locale
import kotlin.math.floor

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

import my.bridge.com.core.common.DiagLog

/**
 * 收音机内置目录（assets/radio/stations.json）。
 *
 * 负责一次性解析全部 1643 台电台、生成频道序号、提供搜索归一、筛选、排序与
 * 频率徽章展示规则；规则与定档原型中的 RADIO_CATALOG 处理逻辑逐条对齐。
 */
object RadioCatalog {

    private const val TAG = "收音机目录"
    private const val ASSET_PATH = "radio/stations.json"

    private val nameSuffixRegex = Regex("人民广播电台|广播电视台|广播电台|广播|电台|调频|频率|频道")
    private val parenRegex = Regex("[（(].*?[)）]")
    private val spaceRegex = Regex("\\s+")

    private var catalog: RadioCatalogData? = null
    private var stationMap: Map<String, RadioStation> = emptyMap()
    private var availableRegions: List<String> = emptyList()
    private var availableCategories: List<String> = emptyList()
    private var catalogSource: String = "内置"
    private var customCount: Int = 0

    private val emptyStation = RadioStation(
        id = "",
        name = "暂无电台",
        freqs = emptyList(),
        region = "",
        city = "",
        category = "",
        curated = false,
        sources = listOf(RadioSource("默认流源", "HLS", 0, "", "主源")),
        order = 0,
        channel = "",
    )

    // 读取目录是否已加载
    /**
     * 判断目录是否已完成加载
     *
     * @return 已加载返回 true
     */
    fun isLoaded(): Boolean = catalog != null

    // 加载内置电台目录
    /**
     * 从 assets 加载并解析内置电台目录（幂等）
     *
     * 读取 assets/radio/stations.json，一次性完成模型转换、频道序号生成、
     * 地区/类别可用列表过滤，并缓存到内存供后续筛选使用。
     *
     * @param context 应用上下文（内部使用 applicationContext 读取 assets）
     * @return 解析完成后的目录数据
     */
    fun load(context: Context): RadioCatalogData {
        catalog?.let { return it }
        synchronized(this) {
            catalog?.let { return it }
            val app = context.applicationContext
            val startedAt = System.currentTimeMillis()
            val localText = RadioCatalogUpdater.readLocalCatalog(app)
            val source = if (localText != null) "已更新" else "内置"
            val json = localText ?: app.assets.open(ASSET_PATH)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            val parsed = parseCatalog(json)
            val custom = RadioCustomStations.load(app)
            val merged = if (custom.isEmpty()) {
                parsed.stations
            } else {
                parsed.stations + custom.mapIndexed { index, station ->
                    station.copy(order = parsed.stations.size + index)
                }
            }
            val mergedData = parsed.copy(stations = merged)
            catalog = mergedData
            catalogSource = source
            customCount = custom.size
            stationMap = merged.associateBy { it.id }
            availableRegions = mergedData.regionOrder.filter { region ->
                merged.any { it.region == region }
            }
            availableCategories = mergedData.categories.filter { category ->
                merged.any { it.category == category }
            }
            DiagLog.i(
                TAG,
                "[目录] 加载完成：来源=$source 共 ${merged.size} 台（自定义 $customCount），" +
                    "精选 ${merged.count { it.curated }} 台，" +
                    "FM ${merged.count { fmValue(it) != null }} 台，" +
                    "AM ${merged.count { amValue(it) != null }} 台，" +
                    "频道 ${merged.count { it.isChannel }} 台，" +
                    "耗时 ${System.currentTimeMillis() - startedAt}ms",
            )
            return mergedData
        }
    }

    // 重新加载目录
    /**
     * 清除缓存后重新加载目录（远程目录更新或自定义电台变更后调用）
     *
     * @param context 应用上下文
     * @return 重新加载后的目录数据
     */
    fun reload(context: Context): RadioCatalogData {
        synchronized(this) {
            catalog = null
            stationMap = emptyMap()
            availableRegions = emptyList()
            availableCategories = emptyList()
        }
        return load(context)
    }

    // 获取目录来源标签
    /**
     * 获取当前目录来源标签（内置 / 已更新）
     *
     * @return 来源标签
     */
    fun sourceLabel(): String = catalogSource

    // 获取自定义电台数量
    /**
     * 获取当前合入的自定义电台数量
     *
     * @return 自定义电台数量
     */
    fun customStationCount(): Int = customCount

    // 获取当前目录数据
    /**
     * 获取已加载的目录数据
     *
     * @return 目录数据；未加载时返回 null
     */
    fun data(): RadioCatalogData? = catalog

    // 获取可用地区列表
    /**
     * 获取当前目录中实际存在电台的地区列表
     *
     * @return 按固定地区顺序过滤后的地区名列表
     */
    fun regions(): List<String> = availableRegions

    // 获取可用类别列表
    /**
     * 获取当前目录中实际存在电台的类别列表
     *
     * @return 按固定类别顺序过滤后的类别名列表
     */
    fun categories(): List<String> = availableCategories

    // 根据标识查找电台
    /**
     * 根据电台标识查找电台
     *
     * @param id 电台标识
     * @return 电台；不存在时返回 null
     */
    fun station(id: String?): RadioStation? = if (id.isNullOrEmpty()) null else stationMap[id]

    // 获取选中电台或兜底电台
    /**
     * 获取当前选中的电台，找不到时回退到目录第一台
     *
     * @param id 电台标识
     * @return 电台对象，目录为空时返回占位电台
     */
    fun stationOrDefault(id: String?): RadioStation {
        station(id)?.let { return it }
        return catalog?.stations?.firstOrNull() ?: emptyStation
    }

    // 解析目录 JSON
    /**
     * 解析内置电台目录 JSON 文本
     *
     * 按原型紧凑字段约定转换电台、频率、流源，并为无频率台生成两位频道序号，
     * 为每个流源标记主源/备用角色。
     *
     * @param json 目录 JSON 文本
     * @return 解析后的目录数据
     */
    private fun parseCatalog(json: String): RadioCatalogData {
        val root = JsonParser.parseString(json).asJsonObject
        val updatedAt = root.get("updatedAt")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
        val regionOrder = readStringList(root.getAsJsonArray("regionOrder"))
        val categories = readStringList(root.getAsJsonArray("categories"))
        val initObj = root.getAsJsonObject("init")
        val init = RadioInit(
            selected = readString(initObj, "selected"),
            favorites = readStringList(initObj?.getAsJsonArray("favorites")),
            recent = readStringList(initObj?.getAsJsonArray("recent")),
        )
        val stations = ArrayList<RadioStation>()
        var channelSeq = 0
        val stationArray = root.getAsJsonArray("stations") ?: JsonArray()
        stationArray.forEachIndexed { index, element ->
            val obj = element.asJsonObject
            val freqs = ArrayList<RadioFreq>()
            obj.getAsJsonArray("freqs")?.forEach { freqElement ->
                val arr = freqElement.asJsonArray
                if (arr.size() >= 2 && arr[0].isJsonPrimitive && arr[1].isJsonPrimitive) {
                    freqs.add(RadioFreq(arr[0].asString, arr[1].asDouble))
                }
            }
            val sources = ArrayList<RadioSource>()
            obj.getAsJsonArray("sources")?.forEachIndexed { sourceIndex, sourceElement ->
                val src = sourceElement.asJsonObject
                sources.add(
                    RadioSource(
                        label = readString(src, "label"),
                        format = readString(src, "format"),
                        bitrate = readInt(src, "bitrate"),
                        url = readString(src, "url"),
                        tag = if (sourceIndex == 0) "主源" else "备用",
                    ),
                )
            }
            if (sources.isEmpty()) {
                sources.add(RadioSource("默认流源", "HLS", 0, "", "主源"))
            }
            val curatedRaw = obj.get("curated")
            val curated = if (curatedRaw != null && curatedRaw.isJsonPrimitive) {
                runCatching { curatedRaw.asInt == 1 }.getOrDefault(false)
            } else {
                false
            }
            val channel = if (freqs.isEmpty()) {
                channelSeq += 1
                String.format(Locale.US, "%02d", channelSeq)
            } else {
                ""
            }
            stations.add(
                RadioStation(
                    id = readString(obj, "id"),
                    name = readString(obj, "name"),
                    freqs = freqs,
                    region = readString(obj, "region"),
                    city = readString(obj, "city"),
                    category = readString(obj, "category"),
                    curated = curated,
                    sources = sources,
                    order = index,
                    channel = channel,
                    pinyin = readString(obj, "pinyin"),
                    pyInit = readString(obj, "pyInit"),
                    origin = "builtin",
                ),
            )
        }
        return RadioCatalogData(
            updatedAt = updatedAt,
            regionOrder = regionOrder,
            categories = categories,
            init = init,
            stations = stations,
        )
    }

    // 读取字符串字段
    /**
     * 从 JSON 对象安全读取字符串字段
     *
     * @param obj JSON 对象，可为空
     * @param key 字段名
     * @return 字符串值；字段缺失或非原始类型时返回空串
     */
    private fun readString(obj: JsonObject?, key: String): String {
        val value: JsonElement = obj?.get(key) ?: return ""
        return if (value.isJsonPrimitive) value.asString else ""
    }

    // 读取整数字段
    /**
     * 从 JSON 对象安全读取整数字段
     *
     * @param obj JSON 对象，可为空
     * @param key 字段名
     * @return 整数值；字段缺失或解析失败时返回 0
     */
    private fun readInt(obj: JsonObject?, key: String): Int {
        val value: JsonElement = obj?.get(key) ?: return 0
        if (!value.isJsonPrimitive) return 0
        return runCatching { value.asInt }.getOrDefault(0)
    }

    // 读取字符串数组
    /**
     * 将 JSON 数组转换为字符串列表
     *
     * @param array JSON 数组，可为空
     * @return 过滤掉非原始元素后的字符串列表
     */
    private fun readStringList(array: JsonArray?): List<String> {
        if (array == null) return emptyList()
        val result = ArrayList<String>()
        array.forEach { element ->
            if (element.isJsonPrimitive) result.add(element.asString)
        }
        return result
    }

    // 取当前选中流源下标
    /**
     * 计算电台当前选中的流源下标（自动钳制到合法范围）
     *
     * @param station 电台
     * @param sourceIndex 各电台流源选择记录
     * @return 合法流源下标；流源列表为空时返回 0
     */
    fun sourceIndexOf(station: RadioStation, sourceIndex: Map<String, Int>): Int {
        if (station.sources.isEmpty()) return 0
        val raw = sourceIndex[station.id] ?: 0
        return raw.coerceIn(0, station.sources.size - 1)
    }

    // 取当前选中流源
    /**
     * 取电台当前选中的流源对象
     *
     * @param station 电台
     * @param sourceIndex 各电台流源选择记录
     * @return 流源对象；无流源时返回占位流源
     */
    fun currentSource(station: RadioStation, sourceIndex: Map<String, Int>): RadioSource {
        if (station.sources.isEmpty()) return emptyStation.sources[0]
        return station.sources[sourceIndexOf(station, sourceIndex)]
    }

    // 取电台 FM 频率值
    /**
     * 取电台主 FM 频率数值
     *
     * @param station 电台
     * @return FM 频率（MHz）；没有 FM 频率返回 null
     */
    fun fmValue(station: RadioStation): Double? =
        station.freqs.firstOrNull { it.band == RadioBands.FM }?.value

    // 取电台 AM 频率值
    /**
     * 取电台主 AM 频率数值
     *
     * @param station 电台
     * @return AM 频率（kHz）；没有 AM 频率返回 null
     */
    fun amValue(station: RadioStation): Double? =
        station.freqs.firstOrNull { it.band == RadioBands.AM }?.value

    // 格式化频率数值
    /**
     * 按原型规则格式化频率数值
     *
     * FM 整数频率补一位小数（如 90 → 90.0）；其余数值为整数时省略小数位，
     * 非整数保持原始小数表示。
     *
     * @param freq 频率项
     * @return 展示用频率字符串
     */
    fun formatFreqValue(freq: RadioFreq): String {
        if (freq.band == RadioBands.FM && freq.value == floor(freq.value)) {
            return String.format(Locale.US, "%.1f", freq.value)
        }
        return if (freq.value == floor(freq.value)) {
            freq.value.toLong().toString()
        } else {
            freq.value.toString()
        }
    }

    // 按频段挑选主频率
    /**
     * 按当前频段档挑选要展示的主频率
     *
     * @param station 电台
     * @param band 当前频段档（all / FM / AM / channel）
     * @return 主频率；无合适频率时返回 null
     */
    fun pickFreq(station: RadioStation, band: String): RadioFreq? {
        if (station.freqs.isEmpty()) return null
        return when (band) {
            RadioBands.FM -> station.freqs.firstOrNull { it.band == RadioBands.FM }
            RadioBands.AM -> station.freqs.firstOrNull { it.band == RadioBands.AM }
            RadioBands.CHANNEL -> null
            else -> station.freqs.firstOrNull { it.band == RadioBands.FM }
                ?: station.freqs.firstOrNull { it.band == RadioBands.AM }
        }
    }

    // 取副频率
    /**
     * 取主频率之外的副频率（双频台副标记）
     *
     * @param station 电台
     * @param band 当前频段档
     * @param primary 主频率
     * @return 副频率；无副频率或频道档时返回 null
     */
    fun altFreq(station: RadioStation, band: String, primary: RadioFreq?): RadioFreq? {
        if (primary == null || band == RadioBands.CHANNEL) return null
        return station.freqs.firstOrNull { it.band != primary.band }
    }

    // 计算频率徽章
    /**
     * 计算电台在指定频段档下的频率徽章
     *
     * 无频率台显示「频道 + 两位序号」；指定频段无对应频率时回退到全部频段，
     * 双频台附带副频率标记。
     *
     * @param station 电台
     * @param band 当前频段档（all / FM / AM / channel）
     * @return 频率徽章展示模型
     */
    fun frequencyBadge(station: RadioStation, band: String): RadioFreqBadge {
        if (station.freqs.isEmpty()) {
            return RadioFreqBadge(
                unit = "频道",
                value = station.channel.ifEmpty { "—" },
                alt = null,
            )
        }
        val picked = pickFreq(station, band)
        if (picked != null) {
            return RadioFreqBadge(
                unit = picked.band,
                value = formatFreqValue(picked),
                alt = altFreq(station, band, picked),
            )
        }
        val fallback = pickFreq(station, RadioBands.ALL)
        if (fallback != null) {
            return RadioFreqBadge(
                unit = fallback.band,
                value = formatFreqValue(fallback),
                alt = altFreq(station, band, fallback),
            )
        }
        return RadioFreqBadge(
            unit = "频道",
            value = station.channel.ifEmpty { "—" },
            alt = null,
        )
    }

    // 归一化文本
    /**
     * 搜索用文本归一化（转小写、去空白、去括号内容）
     *
     * @param text 原始文本
     * @return 归一化后的文本
     */
    fun normalizeText(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        return parenRegex.replace(spaceRegex.replace(text.lowercase(Locale.ROOT), ""), "")
    }

    // 去除台名后缀词
    /**
     * 去掉台名中的常见后缀词（广播、电台、频道等）
     *
     * @param text 原始文本
     * @return 去除后缀词后的文本
     */
    fun stripName(text: String?): String {
        return nameSuffixRegex.replace(normalizeText(text), "")
    }

    // 判断电台是否匹配关键词
    /**
     * 判断电台是否匹配搜索关键词
     *
     * 支持台名、地区、城市、类别、频率（fm93.4 / 934 / am990 / 990）、
     * 中波/调频别名与全国台补充关键词（央广/cnr/cri 等）。
     *
     * @param station 电台
     * @param keyword 搜索关键词
     * @return 匹配返回 true；关键词为空视为匹配
     */
    fun matchesKeyword(station: RadioStation, keyword: String): Boolean {
        val raw = keyword.trim().lowercase(Locale.ROOT)
        if (raw.isEmpty()) return true
        var compact = spaceRegex.replace(raw, "")
        if (compact == "中波") compact = "am"
        if (compact == "调频") compact = "fm"
        if (compact.isEmpty()) return true
        val fields = ArrayList<String>()
        fields.add(normalizeText(station.name))
        fields.add(stripName(station.name))
        fields.add(normalizeText(station.region))
        fields.add(normalizeText(station.city))
        fields.add(normalizeText(station.category))
        if (station.pinyin.isNotBlank()) fields.add(station.pinyin.lowercase(Locale.ROOT))
        if (station.pyInit.isNotBlank()) fields.add(station.pyInit.lowercase(Locale.ROOT))
        station.freqs.forEach { freq ->
            val value = formatFreqValue(freq)
            val band = freq.band.lowercase(Locale.ROOT)
            fields.add(band + value)
            fields.add(band + value.replace(".", ""))
            fields.add(value)
            fields.add(value.replace(".", ""))
        }
        if (station.region == "全国") {
            fields.add("央广")
            fields.add("中央台")
            fields.add("中央人民广播电台")
            fields.add("cnr")
            fields.add("cri")
            fields.add("国际台")
        }
        val joined = fields.joinToString("|")
        if (joined.contains(compact)) return true
        val stripped = nameSuffixRegex.replace(compact, "")
        if (stripped.isNotEmpty() && stripped != compact && joined.contains(stripped)) return true
        return false
    }

    // 获取选台基础列表
    /**
     * 获取选台范围基础列表（精选或全部）
     *
     * @param scope 选台范围
     * @return 按目录顺序排列的基础电台列表
     */
    private fun tuneBase(scope: RadioScope): List<RadioStation> {
        val all = catalog?.stations ?: return emptyList()
        if (scope == RadioScope.ALL) return all
        return all.filter { it.curated }
    }

    // 按频段对选台列表排序
    /**
     * 按频段档对电台列表排序
     *
     * FM 按 MHz 升序、AM 按 kHz 升序，频率相同按原始目录顺序兜底；
     * 全部与频道档保持原始顺序。
     *
     * @param list 待排序列表
     * @param band 当前频段档
     * @return 排序后的列表
     */
    private fun sortTuneList(list: List<RadioStation>, band: String): List<RadioStation> {
        return when (band) {
            RadioBands.FM -> list.sortedWith(
                compareBy<RadioStation> { fmValue(it) ?: Double.MAX_VALUE }.thenBy { it.order },
            )

            RadioBands.AM -> list.sortedWith(
                compareBy<RadioStation> { amValue(it) ?: Double.MAX_VALUE }.thenBy { it.order },
            )

            else -> list
        }
    }

    // 计算选台列表
    /**
     * 按当前状态计算选台标签下的可见电台列表
     *
     * 依次应用精选范围、频段档、地区、类别、关键词过滤，并按频段规则排序。
     *
     * @param state 页面状态
     * @return 过滤并排序后的电台列表
     */
    private fun tuneStations(state: RadioState): List<RadioStation> {
        val filtered = tuneBase(state.scope).filter { station ->
            if (state.band == RadioBands.FM && fmValue(station) == null) return@filter false
            if (state.band == RadioBands.AM && amValue(station) == null) return@filter false
            if (state.band == RadioBands.CHANNEL && !station.isChannel) return@filter false
            if (state.region != "全部" && station.region != state.region) return@filter false
            if (state.category != "全部" && station.category != state.category) return@filter false
            matchesKeyword(station, state.keyword)
        }
        return sortTuneList(filtered, state.band)
    }

    // 计算当前可见电台列表
    /**
     * 计算当前标签下的可见电台列表
     *
     * 选台标签走完整筛选与排序；唱片架按收藏顺序、最近收听按时间倒序，
     * 两者仅应用关键词过滤。
     *
     * @param state 页面状态
     * @return 当前可见电台列表
     */
    fun visibleStations(state: RadioState): List<RadioStation> {
        return when (state.tab) {
            RadioTab.FAV -> state.favorites.mapNotNull { station(it) }
                .filter { matchesKeyword(it, state.keyword) }

            RadioTab.RECENT -> state.recent.mapNotNull { station(it.id) }
                .filter { matchesKeyword(it, state.keyword) }

            RadioTab.TUNE -> tuneStations(state)
        }
    }

    // 格式化相对时间
    /**
     * 将时间戳格式化为「刚刚 / N 分钟前 / N 小时前 / 昨天 / N 天前」
     *
     * @param timestamp 时间戳（毫秒）
     * @param now 当前时间戳（毫秒），默认取系统当前时间
     * @return 相对时间文案
     */
    fun formatRelative(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        val diff = (now - timestamp).coerceAtLeast(0L)
        return when {
            diff < 60_000L -> "刚刚"
            diff < 3_600_000L -> "${diff / 60_000L} 分钟前"
            diff < 86_400_000L -> "${diff / 3_600_000L} 小时前"
            diff < 172_800_000L -> "昨天"
            else -> "${diff / 86_400_000L} 天前"
        }
    }
}
