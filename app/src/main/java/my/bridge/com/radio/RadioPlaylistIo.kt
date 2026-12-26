package my.bridge.com.radio

import java.nio.charset.Charset

import android.content.Context
import android.net.Uri

import my.bridge.com.core.common.DiagLog

/**
 * M3U / PLS 播放列表导入导出工具。
 *
 * 导入支持 UTF-8（含 BOM）与 GBK 回退；单文件最大 2MB、最多 500 条；
 * 每条导入为自定义电台（默认地区/类别「其他」），按 URL + 名称去重。
 */
object RadioPlaylistIo {

    private const val TAG = "收音机导入"
    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_ITEMS = 500
    private val fmRegex = Regex("(?i)(?<![A-Za-z])FM\\s*(\\d{2,3}(?:\\.\\d+)?)")
    private val amRegex = Regex("(?i)(?<![A-Za-z])AM\\s*(\\d{2,4})")

    /**
     * 导入结果。
     *
     * @param stations 解析出的电台列表
     * @param skipped 跳过条数（重复/无效）
     * @param errors 错误信息
     */
    data class ImportResult(
        val stations: List<RadioStation>,
        val skipped: Int,
        val errors: List<String>,
    )

    // 读取文本文件
    /**
     * 通过 SAF Uri 读取播放列表文本（自动识别 UTF-8 / GBK）
     *
     * @param context 应用上下文
     * @param uri 文档 Uri
     * @return 文本内容
     */
    fun readText(context: Context, uri: Uri): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(MAX_BYTES + 1)
            var total = 0
            while (total < buffer.size) {
                val read = input.read(buffer, total, buffer.size - total)
                if (read <= 0) break
                total += read
            }
            buffer.copyOf(total)
        } ?: throw IllegalStateException("无法读取所选文件")
        if (bytes.size > MAX_BYTES) {
            throw IllegalStateException("文件过大（超过 2MB）")
        }
        val utf8 = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        return if (utf8.contains('\uFFFD')) {
            runCatching { String(bytes, Charset.forName("GBK")) }.getOrDefault(utf8)
        } else {
            utf8
        }
    }

    // 写入文本文件
    /**
     * 通过 SAF Uri 写入导出文本
     *
     * @param context 应用上下文
     * @param uri 目标文档 Uri
     * @param text 文本内容
     * @return 是否写入成功
     */
    fun writeText(context: Context, uri: Uri, text: String): Boolean {
        return runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                output.write(text.toByteArray(Charsets.UTF_8))
                output.flush()
            } ?: return false
            true
        }.onFailure {
            DiagLog.w(TAG, "[导入导出] 写入失败：${it.message}")
        }.getOrDefault(false)
    }

    // 解析播放列表
    /**
     * 解析 M3U/M3U8/PLS 文本
     *
     * @param text 文件文本
     * @param fileName 文件名（用于判断格式与默认台名）
     * @return 解析结果
     */
    fun parse(text: String, fileName: String): ImportResult {
        val lower = fileName.lowercase()
        return if (lower.endsWith(".pls")) parsePls(text) else parseM3u(text)
    }

    // 解析 M3U
    /**
     * 解析 M3U/M3U8 文本
     *
     * @param text 文本
     * @return 解析结果
     */
    private fun parseM3u(text: String): ImportResult {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val entries = ArrayList<Pair<String, String>>()
        var pendingName = ""
        lines.forEach { line ->
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    pendingName = line.substringAfter(',', "").trim()
                }

                line.startsWith("#") -> Unit

                line.startsWith("http://", ignoreCase = true) ||
                    line.startsWith("https://", ignoreCase = true) -> {
                    val url = line.substringBefore("|").trim()
                    entries.add((pendingName.ifBlank { deriveName(url) }) to url)
                    pendingName = ""
                }
            }
        }
        return buildStations(entries)
    }

    // 解析 PLS
    /**
     * 解析 PLS 文本
     *
     * @param text 文本
     * @return 解析结果
     */
    private fun parsePls(text: String): ImportResult {
        val files = HashMap<Int, String>()
        val titles = HashMap<Int, String>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            val idx = line.indexOf('=')
            if (idx <= 0) return@forEach
            val key = line.substring(0, idx).trim().lowercase()
            val value = line.substring(idx + 1).trim()
            val fileMatch = Regex("^file(\\d+)$").find(key)
            if (fileMatch != null) {
                files[fileMatch.groupValues[1].toInt()] = value
                return@forEach
            }
            val titleMatch = Regex("^title(\\d+)$").find(key)
            if (titleMatch != null) {
                titles[titleMatch.groupValues[1].toInt()] = value
            }
        }
        val entries = files.toSortedMap().map { (index, url) ->
            (titles[index].orEmpty().ifBlank { deriveName(url) }) to url
        }
        return buildStations(entries)
    }

    // 由条目生成后台
    /**
     * 将名称/URL 条目转换为自定义电台列表（去重、限量）
     *
     * @param entries 名称与 URL 对
     * @return 导入结果
     */
    private fun buildStations(entries: List<Pair<String, String>>): ImportResult {
        val result = ArrayList<RadioStation>()
        val seen = HashSet<String>()
        var skipped = 0
        var invalid = 0
        for ((rawName, rawUrl) in entries) {
            if (result.size >= MAX_ITEMS) {
                skipped += 1
                continue
            }
            val url = rawUrl.trim()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                invalid += 1
                skipped += 1
                continue
            }
            val name = rawName.trim().ifBlank { deriveName(url) }
            val key = name.lowercase() + "|" + url
            if (!seen.add(key)) {
                skipped += 1
                continue
            }
            val freqs = ArrayList<RadioFreq>()
            fmRegex.find(name)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { value ->
                if (value in 76.0..120.0) freqs.add(RadioFreq(RadioBands.FM, value))
            }
            amRegex.find(name)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { value ->
                if (value in 500..1800) freqs.add(RadioFreq(RadioBands.AM, value.toDouble()))
            }
            val id = RadioCustomStations.newId()
            result.add(
                RadioStation(
                    id = id,
                    name = name,
                    freqs = freqs,
                    region = "其他",
                    city = "",
                    category = "其他",
                    curated = false,
                    sources = listOf(
                        RadioSource(
                            label = "导入源",
                            format = RadioCustomStations.inferFormat(url),
                            bitrate = 0,
                            url = url,
                            tag = "主源",
                        ),
                    ),
                    order = 0,
                    channel = "",
                    origin = "custom",
                ),
            )
        }
        val errors = ArrayList<String>()
        if (invalid > 0) errors.add("无效地址 $invalid 条")
        if (skipped > 0) errors.add("跳过 $skipped 条")
        return ImportResult(result, skipped, errors)
    }

    // 推导默认台名
    /**
     * 从 URL 推导默认台名
     *
     * @param url 流地址
     * @return 台名
     */
    private fun deriveName(url: String): String {
        val host = runCatching { Uri.parse(url).host }.getOrNull().orEmpty()
        val pathName = url.substringBefore('?').substringAfterLast('/')
            .substringBeforeLast('.')
            .ifBlank { host }
        return pathName.ifBlank { "自定义电台" }.take(40)
    }

    // 导出为 M3U 文本
    /**
     * 将电台列表导出为扩展 M3U 文本
     *
     * @param stations 电台列表
     * @return M3U 文本
     */
    fun buildM3u(stations: List<RadioStation>): String {
        val sb = StringBuilder("#EXTM3U\n")
        stations.forEach { station ->
            val source = station.sources.firstOrNull() ?: return@forEach
            sb.append("#EXTINF:-1,").append(station.name).append('\n')
            sb.append(source.url).append('\n')
        }
        return sb.toString()
    }
}
