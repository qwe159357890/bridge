package my.bridge.com.radio

import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

import android.content.Context
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

import my.bridge.com.core.common.DiagLog
import my.bridge.com.core.network.ws.ServerAddress

/**
 * 收音机远程目录更新器。
 *
 * 服务端提供公开只读接口 `/api/radio/catalog/meta` 与 `/api/radio/catalog/stations.json`；
 * 客户端每 24 小时静默检查，也可在管理面板手动检查。下载后校验 JSON 结构与 sha256，
 * 通过临时文件原子替换 `filesDir/radio/stations.json`；任何失败自动保留现有目录（含内置 assets）。
 */
object RadioCatalogUpdater {

    private const val TAG = "收音机目录更新"
    private const val DIR_NAME = "radio"
    private const val FILE_NAME = "stations.json"
    private const val META_FILE_NAME = "catalog_meta.json"
    private const val META_PATH = "/api/radio/catalog/meta"
    private const val CATALOG_PATH = "/api/radio/catalog/stations.json"
    private const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    private const val UA =
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    /**
     * 远程元信息。
     *
     * @param updatedAt 目录更新时间
     * @param sha256 目录文件 sha256
     * @param count 电台数量
     * @param url 目录下载地址
     */
    data class RemoteMeta(
        val updatedAt: String,
        val sha256: String,
        val count: Int,
        val url: String,
    )

    /**
     * 本地目录元信息。
     *
     * @param updatedAt 目录更新时间
     * @param sha256 文件 sha256
     * @param count 电台数量
     * @param source 来源（内置 / 已更新）
     */
    data class LocalMeta(
        val updatedAt: String,
        val sha256: String,
        val count: Int,
        val source: String,
    )

    /**
     * 检查更新结果。
     *
     * @param updated 是否发生了目录更新
     * @param message 面向用户的提示文案
     */
    data class UpdateResult(
        val updated: Boolean,
        val message: String,
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    // 目录文件路径
    /**
     * 获取本地下载目录文件
     *
     * @param context 应用上下文
     * @return 本地 stations.json 文件（不一定存在）
     */
    fun localCatalogFile(context: Context): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, FILE_NAME)
    }

    // 元信息文件路径
    /**
     * 获取本地目录元信息文件
     *
     * @param context 应用上下文
     * @return catalog_meta.json 文件
     */
    private fun localMetaFile(context: Context): File {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, META_FILE_NAME)
    }

    // 读取本地目录文本
    /**
     * 读取本地已下载的目录 JSON 文本（不存在或非法返回 null）
     *
     * @param context 应用上下文
     * @return 目录 JSON 文本；无有效本地目录返回 null
     */
    fun readLocalCatalog(context: Context): String? {
        val file = localCatalogFile(context)
        if (!file.isFile) return null
        return runCatching {
            val text = file.readText(Charsets.UTF_8)
            if (!isValidCatalogText(text)) return null
            text
        }.onFailure {
            DiagLog.w(TAG, "[目录更新] 本地目录读取失败：${it.message}")
        }.getOrNull()
    }

    // 校验目录文本
    /**
     * 校验目录 JSON 是否可解析且包含有效电台数组
     *
     * @param text 目录 JSON 文本
     * @return 合法返回 true
     */
    private fun isValidCatalogText(text: String): Boolean {
        return runCatching {
            val root = JsonParser.parseString(text).asJsonObject
            val stations = root.getAsJsonArray("stations") ?: return false
            stations.size() > 0
        }.getOrDefault(false)
    }

    // 读取本地元信息
    /**
     * 读取本地目录元信息
     *
     * @param context 应用上下文
     * @return 本地元信息；不存在或解析失败返回 null
     */
    fun readLocalMeta(context: Context): LocalMeta? {
        val file = localMetaFile(context)
        if (!file.isFile) return null
        return runCatching {
            val obj = JsonParser.parseString(file.readText(Charsets.UTF_8)).asJsonObject
            LocalMeta(
                updatedAt = obj.get("updatedAt")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                sha256 = obj.get("sha256")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                count = obj.get("count")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0,
                source = obj.get("source")?.takeIf { it.isJsonPrimitive }?.asString ?: "已更新",
            )
        }.getOrNull()
    }

    // 保存本地元信息
    /**
     * 保存本地目录元信息
     *
     * @param context 应用上下文
     * @param meta 元信息
     */
    private fun saveLocalMeta(context: Context, meta: LocalMeta) {
        runCatching {
            val obj = JsonObject()
            obj.addProperty("updatedAt", meta.updatedAt)
            obj.addProperty("sha256", meta.sha256)
            obj.addProperty("count", meta.count)
            obj.addProperty("source", meta.source)
            val file = localMetaFile(context)
            file.writeText(obj.toString(), Charsets.UTF_8)
        }.onFailure {
            DiagLog.w(TAG, "[目录更新] 保存元信息失败：${it.message}")
        }
    }

    // 判断是否需要自动检查
    /**
     * 判断是否到达自动检查间隔（24 小时）
     *
     * @param context 应用上下文
     * @return 需要检查返回 true
     */
    fun shouldAutoCheck(context: Context): Boolean {
        val last = RadioPrefs.loadCatalogLastCheck(context)
        return last <= 0L || System.currentTimeMillis() - last >= CHECK_INTERVAL_MS
    }

    // 检查并更新目录
    /**
     * 检查远程目录并更新本地文件（阻塞 IO，需在 IO 线程调用）
     *
     * @param context 应用上下文
     * @param force 是否忽略版本相同仍强制检查（手动触发）
     * @param currentUpdatedAt 当前生效目录的 updatedAt
     * @return 更新结果
     */
    suspend fun checkAndUpdate(
        context: Context,
        force: Boolean,
        currentUpdatedAt: String,
    ): UpdateResult = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        runCatching {
            val base = ServerAddress.restBaseUrl().trimEnd('/')
            val meta = fetchMeta(base)
            val local = readLocalMeta(app)
            val sameUpdatedAt = meta.updatedAt.isNotBlank() && meta.updatedAt == currentUpdatedAt
            val sameSha = meta.sha256.isNotBlank() && meta.sha256 == local?.sha256
            if (!force && sameUpdatedAt && sameSha) {
                return@runCatching UpdateResult(false, "已是最新目录（${meta.updatedAt.ifBlank { currentUpdatedAt }}）")
            }
            if (meta.updatedAt == currentUpdatedAt && meta.sha256.isNotBlank() && meta.sha256 == local?.sha256) {
                return@runCatching UpdateResult(false, "已是最新目录（${meta.updatedAt}）")
            }
            val downloaded = downloadCatalog(base, meta.url)
            val sha = sha256Hex(downloaded)
            if (meta.sha256.isNotBlank() && !sha.equals(meta.sha256, ignoreCase = true)) {
                DiagLog.w(TAG, "[目录更新] 校验失败：远端 sha=${meta.sha256} 实际 sha=$sha")
                return@runCatching UpdateResult(false, "目录校验失败（sha256 不一致）")
            }
            if (!isValidCatalogText(downloaded)) {
                return@runCatching UpdateResult(false, "目录内容无效，已保留原目录")
            }
            val count = runCatching {
                JsonParser.parseString(downloaded).asJsonObject.getAsJsonArray("stations")?.size() ?: 0
            }.getOrDefault(0)
            if (meta.count > 0 && count != meta.count) {
                DiagLog.w(TAG, "[目录更新] 数量校验不一致：meta=${meta.count} 实际=$count，仍采用实际数量")
            }
            val file = localCatalogFile(app)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(downloaded, Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(downloaded, Charsets.UTF_8)
                tmp.delete()
            }
            val updatedAt = meta.updatedAt.ifBlank {
                runCatching {
                    JsonParser.parseString(downloaded).asJsonObject.get("updatedAt")
                        ?.takeIf { it.isJsonPrimitive }?.asString ?: ""
                }.getOrDefault("")
            }
            saveLocalMeta(
                app,
                LocalMeta(
                    updatedAt = updatedAt,
                    sha256 = sha,
                    count = count,
                    source = "已更新",
                ),
            )
            DiagLog.i(TAG, "[目录更新] 更新成功：版本=$updatedAt 台数=$count sha=${sha.take(12)}")
            UpdateResult(true, "电台目录已更新（$count 台，${updatedAt.ifBlank { "未知日期" }}）")
        }.onFailure {
            DiagLog.w(TAG, "[目录更新] 检查失败：${it.message}")
        }.getOrElse {
            UpdateResult(false, "检查更新失败：网络异常或服务不可用")
        }
    }

    // 拉取远端元信息
    /**
     * 请求远端目录元信息
     *
     * @param base 服务地址（无结尾斜杠）
     * @return 远端元信息
     */
    private fun fetchMeta(base: String): RemoteMeta {
        val request = Request.Builder()
            .url(base + META_PATH)
            .header("User-Agent", UA)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("meta 接口 HTTP ${response.code}")
            }
            val obj = JsonParser.parseString(response.body?.string().orEmpty()).asJsonObject
            val url = obj.get("url")?.takeIf { it.isJsonPrimitive }?.asString?.ifBlank { CATALOG_PATH }
                ?: CATALOG_PATH
            return RemoteMeta(
                updatedAt = obj.get("updatedAt")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                sha256 = obj.get("sha256")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
                count = obj.get("count")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0,
                url = url,
            )
        }
    }

    // 下载目录文本
    /**
     * 下载远程目录 JSON 文本
     *
     * @param base 服务地址（无结尾斜杠）
     * @param url 目录下载路径（相对或绝对）
     * @return 目录 JSON 文本
     */
    private fun downloadCatalog(base: String, url: String): String {
        val target = if (url.startsWith("http://") || url.startsWith("https://")) {
            url
        } else {
            base + "/" + url.trimStart('/')
        }
        val request = Request.Builder()
            .url(target)
            .header("User-Agent", UA)
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("目录接口 HTTP ${response.code}")
            }
            return response.body?.string() ?: throw IllegalStateException("目录内容为空")
        }
    }

    // 计算 SHA-256
    /**
     * 计算字符串 SHA-256（小写十六进制）
     *
     * @param text 输入文本
     * @return 十六进制摘要
     */
    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { String.format(Locale.US, "%02x", it) }
    }
}
