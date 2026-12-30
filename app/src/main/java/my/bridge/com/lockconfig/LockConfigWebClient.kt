package my.bridge.com.lockconfig

import com.google.gson.JsonObject
import com.google.gson.JsonParser

import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

import my.bridge.com.core.common.DiagLog

/**
 * Web 主服务器客户端（手动刷新 + 手机中转拉取上报）。
 *
 * - 刷新：GET http://<选中地址>/api/config?device_id=<设备ID> 与 /api/admin/devices，
 *   连接/读取/写入超时 10 秒，仅用户手动点击「刷新」时调用，不做自动轮询与推送；
 * - 拉取上报：本地服务器处理完板子 GET /api/config 后异步 POST /api/report/pull，
 *   超时 5 秒，失败/超时仅记录手机本地日志，绝不阻塞或影响给板子的响应。
 */
object LockConfigWebClient {

    /** 刷新与设备列表请求超时（秒，与需求文档一致）。 */
    private const val TIMEOUT_S = 10L

    /** 拉取上报请求超时（秒，与需求文档一致）。 */
    private const val REPORT_TIMEOUT_S = 5L

    /** JSON 请求体媒体类型。 */
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_S, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_S, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_S, TimeUnit.SECONDS)
        .build()

    /** 上报专用客户端（独立 5 秒超时，异步 enqueue 不占用本地服务器请求线程）。 */
    private val reportClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(REPORT_TIMEOUT_S, TimeUnit.SECONDS)
        .readTimeout(REPORT_TIMEOUT_S, TimeUnit.SECONDS)
        .writeTimeout(REPORT_TIMEOUT_S, TimeUnit.SECONDS)
        .build()

    // 异步上报板子拉取事件到 Web 主服务器（POST /api/report/pull，失败只记日志不影响板子响应）
    fun reportPullAsync(
        address: String,
        deviceId: String,
        status: Int,
        found: Boolean,
        overrideCount: Int,
        boardIp: String,
    ) {
        val url = "http://${address.trimEnd('/')}/api/report/pull"
        val body = JsonObject()
        body.addProperty("device_id", deviceId)
        body.addProperty("status", status)
        body.addProperty("found", found)
        body.addProperty("override_count", overrideCount)
        body.addProperty("board_ip", boardIp)
        val request = try {
            Request.Builder()
                .url(url)
                .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
        } catch (e: Exception) {
            DiagLog.w("LockCfg", "拉取上报请求构造失败：device_id=$deviceId 来源=$address 原因=${e.message}")
            return
        }
        try {
            reportClient.newCall(request).enqueue(object : Callback {
                // 上报网络失败：只记录本地日志
                override fun onFailure(call: Call, e: IOException) {
                    DiagLog.w("LockCfg", "拉取上报失败：device_id=$deviceId 来源=$address 原因=${e.message}")
                }

                // 上报 HTTP 响应：记录成功或状态码，失败不影响本地记录
                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        if (resp.code == 200) {
                            DiagLog.i("LockCfg", "拉取上报成功：device_id=$deviceId 状态=$status 来源=$address")
                        } else {
                            DiagLog.w("LockCfg", "拉取上报失败：device_id=$deviceId 来源=$address HTTP ${resp.code}")
                        }
                    }
                }
            })
        } catch (e: Exception) {
            DiagLog.w("LockCfg", "拉取上报下发失败：device_id=$deviceId 来源=$address 原因=${e.message}")
        }
    }

    // 提取服务器平台标识：优先 JSON 顶层 platform 字段，缺失时用 X-Platform 响应头兜底（都缺失返回空串）
    /**
     * 提取服务器平台标识。
     *
     * :param root: 已解析的 JSON 根对象（可能为 null）
     * :param headerPlatform: 响应头 X-Platform 的值（可能为 null）
     * :return: 平台标识字符串；JSON 与响应头都没有时返回空串
     */
    private fun extractPlatform(root: JsonObject?, headerPlatform: String?): String {
        val fromBody = root?.get("platform")
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
            ?.asString?.trim().orEmpty()
        if (fromBody.isNotEmpty()) return fromBody
        return headerPlatform?.trim().orEmpty()
    }

    // 从 Web 主服务器拉取已配置设备列表（/api/admin/devices；先校验平台标识，再解析业务数据）
    suspend fun fetchDeviceList(address: String, expectedPlatform: String): DeviceListOutcome = withContext(Dispatchers.IO) {
        val url = "http://$address/api/admin/devices"
        try {
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { resp ->
                val bodyText = resp.body?.string() ?: ""
                val root = runCatching { JsonParser.parseString(bodyText) }.getOrNull()
                val obj = root?.takeIf { it.isJsonObject }?.asJsonObject
                // 先校验平台标识：不相等或缺失都立即拒绝整次刷新（连非 200 错误响应也要先校验）
                val platform = extractPlatform(obj, resp.header("X-Platform"))
                if (platform != expectedPlatform) {
                    DiagLog.w(
                        "LockCfg",
                        "设备列表平台校验不匹配：期望=$expectedPlatform 实际=${platform.ifEmpty { "（缺失）" }} 来源=$address",
                    )
                    return@withContext DeviceListOutcome.PlatformMismatch(platform.ifEmpty { null })
                }
                if (resp.code != 200) {
                    return@withContext DeviceListOutcome.Failure("HTTP ${resp.code}")
                }
                if (obj == null) {
                    return@withContext DeviceListOutcome.Failure("返回内容不是 JSON 对象")
                }
                val devicesEl = obj.get("devices")
                if (devicesEl == null || !devicesEl.isJsonArray) {
                    return@withContext DeviceListOutcome.Failure("返回缺少 devices 数组")
                }
                val ids = mutableListOf<String>()
                for (el in devicesEl.asJsonArray) {
                    val id = when {
                        el.isJsonObject -> el.asJsonObject.get("device_id")
                            ?.takeIf { it.isJsonPrimitive }?.asString ?: ""
                        el.isJsonPrimitive -> el.asString
                        else -> ""
                    }.trim()
                    if (LockConfigSchema.isValidDeviceId(id) && !ids.contains(id)) ids.add(id)
                }
                DeviceListOutcome.Success(ids)
            }
        } catch (e: Exception) {
            DeviceListOutcome.Failure("${e.message ?: "网络异常"}")
        }
    }

    // 从 Web 主服务器拉取指定设备配置（仅手动刷新触发；404/错误响应也先校验平台标识再判业务结果）
    suspend fun fetch(address: String, deviceId: String, expectedPlatform: String): RefreshOutcome = withContext(Dispatchers.IO) {
        val encoded = runCatching { URLEncoder.encode(deviceId, "UTF-8") }.getOrDefault(deviceId)
        val url = "http://$address/api/config?device_id=$encoded"
        try {
            val request = Request.Builder().url(url).get().build()
            client.newCall(request).execute().use { resp ->
                val bodyText = resp.body?.string() ?: ""
                val root = runCatching { JsonParser.parseString(bodyText) }.getOrNull()
                val obj = root?.takeIf { it.isJsonObject }?.asJsonObject
                // 平台标识优先于业务状态判断：即使 404/400 也先识别是否连错项目，避免误判「未配置该设备」
                val platform = extractPlatform(obj, resp.header("X-Platform"))
                if (platform != expectedPlatform) {
                    DiagLog.w(
                        "LockCfg",
                        "单设备平台校验不匹配：device_id=$deviceId 期望=$expectedPlatform " +
                            "实际=${platform.ifEmpty { "（缺失）" }} 来源=$address",
                    )
                    return@withContext RefreshOutcome.PlatformMismatch(platform.ifEmpty { null })
                }
                if (resp.code == 404) {
                    return@withContext RefreshOutcome.NotFound("Web 未配置该设备，未覆盖本地")
                }
                if (resp.code != 200) {
                    return@withContext RefreshOutcome.Failure("刷新失败：HTTP ${resp.code}")
                }
                if (obj == null) {
                    return@withContext RefreshOutcome.Failure("刷新失败：Web 返回内容不是 JSON 对象")
                }
                val foundEl = obj.get("found")
                val found = foundEl != null && foundEl.isJsonPrimitive &&
                    foundEl.asJsonPrimitive.isBoolean && foundEl.asJsonPrimitive.asBoolean
                if (!found) {
                    return@withContext RefreshOutcome.NotFound("Web 未配置该设备，未覆盖本地")
                }
                val settingsEl = obj.get("settings")
                if (settingsEl == null || !settingsEl.isJsonObject) {
                    return@withContext RefreshOutcome.Failure("刷新失败：Web 返回的 settings 不是 JSON 对象")
                }
                RefreshOutcome.Success(settingsEl.asJsonObject)
            }
        } catch (e: Exception) {
            RefreshOutcome.Failure("刷新失败：${e.message ?: "网络异常"}")
        }
    }
}