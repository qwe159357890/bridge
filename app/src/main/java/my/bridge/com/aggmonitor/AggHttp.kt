package my.bridge.com.aggmonitor

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/**
 * 聚合监控公共 HTTP 工具。
 *
 * 提供两个 OkHttpClient：
 * - [client]：系统默认证书校验（千里眼等）；
 * - [trustAllClient]：跳过证书与主机名校验（和家亲/乔安等参考实现同样 verify=False 的云接口）。
 *
 * 所有阻塞调用均由适配器在 IO 线程执行；异常统一抛 [AggHttpException]。
 */
object AggHttp {

    /** 通用 HTTP 异常（带状态码与响应片段）。 */
    class AggHttpException(message: String) : Exception(message)

    private val JSON_TYPE = "application/json;charset=utf-8".toMediaType()

    /** 系统证书校验客户端（超时 20 秒）。 */
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    /** 跳过证书校验客户端（仅用于参考实现同样 verify=False 的平台云接口）。 */
    val trustAllClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .sslSocketFactory(trustAllSslContext().socketFactory, trustAllManager())
        .hostnameVerifier { _, _ -> true }
        .build()

    /** 构造信任所有证书的 SSLContext。 */
    private fun trustAllSslContext(): SSLContext {
        val mgr = trustAllManager()
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf(mgr), SecureRandom()) }
    }

    /** 信任所有证书的 TrustManager。 */
    private fun trustAllManager(): X509TrustManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** 发送 GET 请求返回响应文本（非 2xx 抛异常）。 */
    fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        httpClient.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw AggHttpException("HTTP ${resp.code}：${text.take(160)}")
            return text
        }
    }

    /** 发送原始字符串 POST（默认 application/json）返回响应文本。 */
    fun postBody(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
        contentType: String = "application/json;charset=utf-8",
    ): String {
        val builder = Request.Builder().url(url)
            .post(body.toRequestBody(contentType.toMediaType()))
        headers.forEach { (k, v) -> builder.header(k, v) }
        httpClient.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw AggHttpException("HTTP ${resp.code}：${text.take(160)}")
            return text
        }
    }

    /** 发送 GET 请求返回原始字节（图片下载用；非 2xx 抛异常）。 */
    fun getBytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): ByteArray {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (k, v) -> builder.header(k, v) }
        httpClient.newCall(builder.build()).execute().use { resp ->
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            if (!resp.isSuccessful) throw AggHttpException("HTTP ${resp.code}")
            return bytes
        }
    }

    /** 构造带查询参数的 URL（简单拼接，调用方保证已编码）。 */
    fun urlWithQuery(base: String, query: String): String =
        if (query.isBlank()) base else "$base?$query"

    /** 校验 URL 合法性（非法直接抛异常，便于给出中文提示）。 */
    fun requireUrl(url: String): String {
        if (url.toHttpUrlOrNull() == null) throw AggHttpException("地址非法：${url.take(80)}")
        return url
    }
}
