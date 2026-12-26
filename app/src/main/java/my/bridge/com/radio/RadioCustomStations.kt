package my.bridge.com.radio

import java.io.File
import java.util.Locale
import java.util.UUID

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

import my.bridge.com.core.common.DiagLog

/**
 * 自定义电台本地存储与校验。
 *
 * 数据保存在 `filesDir/radio/custom_stations.json`，与内置目录分离；
 * 内置目录远程更新不会覆盖用户自定义电台。
 */
object RadioCustomStations {

    private const val TAG = "收音机自定义"
    private const val DIR_NAME = "radio"
    private const val FILE_NAME = "custom_stations.json"
    private const val BASE_ORDER = 100000

    // 获取自定义电台文件
    /**
     * 获取自定义电台持久化文件
     *
     * @param context 应用上下文
     * @return 本地 JSON 文件
     */
    private fun fileOf(context: Context): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, FILE_NAME)
    }

    // 加载自定义电台列表
    /**
     * 读取本地保存的自定义电台列表
     *
     * @param context 应用上下文
     * @return 自定义电台列表；文件不存在或损坏时返回空列表
     */
    fun load(context: Context): List<RadioStation> {
        val file = fileOf(context)
        if (!file.isFile) return emptyList()
        return runCatching {
            val root = JsonParser.parseString(file.readText(Charsets.UTF_8)).asJsonObject
            val array = root.getAsJsonArray("stations") ?: return emptyList()
            val result = ArrayList<RadioStation>()
            array.forEachIndexed { index, element ->
                if (!element.isJsonObject) return@forEachIndexed
                val obj = element.asJsonObject
                val id = obj.get("id")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEachIndexed
                val name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEachIndexed
                val freqs = ArrayList<RadioFreq>()
                obj.getAsJsonArray("freqs")?.forEach { freqEl ->
                    if (freqEl.isJsonArray) {
                        val arr = freqEl.asJsonArray
                        if (arr.size() >= 2 && arr[0].isJsonPrimitive && arr[1].isJsonPrimitive) {
                            freqs.add(RadioFreq(arr[0].asString, arr[1].asDouble))
                        }
                    }
                }
                val sources = ArrayList<RadioSource>()
                obj.getAsJsonArray("sources")?.forEachIndexed { sourceIndex, srcEl ->
                    if (!srcEl.isJsonObject) return@forEachIndexed
                    val so = srcEl.asJsonObject
                    val url = so.get("url")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEachIndexed
                    if (!url.startsWith("http://") && !url.startsWith("https://")) return@forEachIndexed
                    sources.add(
                        RadioSource(
                            label = so.get("label")?.takeIf { it.isJsonPrimitive }?.asString
                                ?.ifBlank { "自定义源" } ?: "自定义源",
                            format = so.get("format")?.takeIf { it.isJsonPrimitive }?.asString
                                ?.ifBlank { inferFormat(url) } ?: inferFormat(url),
                            bitrate = runCatching {
                                so.get("bitrate")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
                            }.getOrDefault(0),
                            url = url,
                            tag = if (sourceIndex == 0) "主源" else "备用",
                        ),
                    )
                }
                if (sources.isEmpty()) return@forEachIndexed
                val channel = if (freqs.isEmpty()) String.format(Locale.US, "%02d", index + 1) else ""
                result.add(
                    RadioStation(
                        id = id,
                        name = name,
                        freqs = freqs,
                        region = obj.get("region")?.takeIf { it.isJsonPrimitive }?.asString
                            ?.ifBlank { "其他" } ?: "其他",
                        city = obj.get("city")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                        category = obj.get("category")?.takeIf { it.isJsonPrimitive }?.asString
                            ?.ifBlank { "其他" } ?: "其他",
                        curated = false,
                        sources = sources,
                        order = BASE_ORDER + index,
                        channel = channel,
                        origin = "custom",
                    ),
                )
            }
            result
        }.onFailure {
            DiagLog.w(TAG, "[自定义] 读取失败：${it.message}")
        }.getOrDefault(emptyList())
    }

    // 保存自定义电台列表
    /**
     * 保存自定义电台列表到本地 JSON（原子覆盖）
     *
     * @param context 应用上下文
     * @param stations 自定义电台列表
     * @return 是否保存成功
     */
    fun save(context: Context, stations: List<RadioStation>): Boolean {
        return runCatching {
            val array = JsonArray()
            stations.filter { it.isCustom }.forEach { st ->
                val obj = JsonObject()
                obj.addProperty("id", st.id)
                obj.addProperty("name", st.name)
                obj.addProperty("region", st.region)
                obj.addProperty("city", st.city)
                obj.addProperty("category", st.category)
                val freqs = JsonArray()
                st.freqs.forEach { freq ->
                    val fe = JsonArray()
                    fe.add(freq.band)
                    fe.add(freq.value)
                    freqs.add(fe)
                }
                obj.add("freqs", freqs)
                val sources = JsonArray()
                st.sources.forEach { src ->
                    val so = JsonObject()
                    so.addProperty("label", src.label)
                    so.addProperty("format", src.format)
                    so.addProperty("bitrate", src.bitrate)
                    so.addProperty("url", src.url)
                    sources.add(so)
                }
                obj.add("sources", sources)
                array.add(obj)
            }
            val root = JsonObject()
            root.addProperty("updatedAt", System.currentTimeMillis())
            root.add("stations", array)
            val file = fileOf(context)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
            DiagLog.i(TAG, "[自定义] 已保存 ${stations.size} 台")
            true
        }.onFailure {
            DiagLog.e(TAG, "[自定义] 保存失败：${it.message}", it)
        }.getOrDefault(false)
    }

    // 生成自定义电台标识
    /**
     * 生成新的自定义电台唯一标识
     *
     * @return custom_ 前缀 + UUID
     */
    fun newId(): String = "custom_" + UUID.randomUUID().toString().replace("-", "").take(12)

    // 推断流格式
    /**
     * 根据地址推断流格式
     *
     * @param url 流地址
     * @return HLS 或 MP3
     */
    fun inferFormat(url: String): String {
        val lower = url.lowercase(Locale.ROOT)
        return if (lower.contains(".m3u8") || lower.contains(".m3u")) "HLS" else "MP3"
    }

    // 校验自定义电台输入
    /**
     * 校验自定义电台表单
     *
     * @param name 台名
     * @param sources 流源列表
     * @return 错误文案；合法返回 null
     */
    fun validate(name: String, sources: List<RadioSource>): String? {
        if (name.isBlank()) return "请填写电台名称"
        val valid = sources.filter { it.url.isNotBlank() }
        if (valid.isEmpty()) return "请至少填写一个流源地址"
        valid.forEach { src ->
            val url = src.url.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                return "流源地址需以 http:// 或 https:// 开头"
            }
        }
        return null
    }
}
