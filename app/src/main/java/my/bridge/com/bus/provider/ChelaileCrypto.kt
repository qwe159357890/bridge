package my.bridge.com.bus.provider

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

import android.util.Base64

import org.json.JSONArray
import org.json.JSONObject

import timber.log.Timber

/**
 * 车来了通信层加解密：MD5 参数签名、AES/ECB/PKCS5 解密（微信/H5 双密钥）、响应信封解析。
 */
object ChelaileCrypto {

    // 计算参数签名（cryptoSign）
    /**
     * 计算车来了请求参数签名
     *
     * 将参数按插入顺序拼成 "key"="value"&... 后追加盐值，取 MD5 小写 32 位十六进制
     *
     * @param params 参与签名的请求参数（保持顺序）
     * @return 小写 32 位 MD5 签名
     */
    fun cryptoSign(params: Map<String, String>): String {
        val text = params.entries.joinToString("&") { "\"${it.key}\"=\"${it.value}\"" } +
            ChelaileConfig.SIGN_SALT
        val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }

    // 对 Base64 密文尝试多把 AES 密钥解密为明文 JSON
    /**
     * 解密车来了加密响应（依次尝试微信小程序密钥与 H5 密钥，必须得到合法 JSON）
     *
     * @param cipherTextBase64 Base64 编码的 AES 密文
     * @return 解密后的 JSON 明文字符串
     * @throws Exception 所有密钥均解密失败或结果非法 JSON 时抛出
     */
    fun decryptResult(cipherTextBase64: String): String {
        val clean = cipherTextBase64.filterNot { it.isWhitespace() }
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        val cipherBytes = Base64.decode(padded, Base64.DEFAULT)
        val keys = listOf(
            ChelaileConfig.AES_KEY_WX,
            ChelaileConfig.AES_KEY_H5,
        ).distinct()
        var lastError: Exception? = null
        for (key in keys) {
            try {
                val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"))
                val plain = String(cipher.doFinal(cipherBytes), Charsets.UTF_8).trim()
                // 校验解密结果必须是 JSON 对象或数组，防止错误密钥碰巧通过填充校验
                requireValidJson(plain)
                return plain
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("车来了响应解密失败")
    }

    // 校验字符串是合法 JSON 对象或数组
    private fun requireValidJson(text: String) {
        val trimmed = text.trim()
        val isObject = runCatching { JSONObject(trimmed) }.isSuccess
        if (isObject) return
        val isArray = runCatching { JSONArray(trimmed) }.isSuccess
        if (!isArray) throw IllegalArgumentException("解密结果不是合法 JSON")
    }

    // 从响应文本中截取第一个完整 JSON 对象文本
    private fun extractFirstJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        if (start < 0) throw IllegalArgumentException("车来了响应不包含 JSON")
        var depth = 0
        var inString = false
        var escaped = false
        var end = -1
        for (i in start until raw.length) {
            val c = raw[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        end = i + 1
                        break
                    }
                }
            }
        }
        if (end <= start) {
            val last = raw.lastIndexOf('}')
            if (last > start) return raw.substring(start, last + 1)
            return raw.substring(start)
        }
        return raw.substring(start, end)
    }

    // 解析车来了响应信封并返回 data 对应的 JSON 对象
    /**
     * 解析车来了响应信封（自动剥离 **YGKJ 前缀/后缀、解析 jsonr.data、按需 AES 解密）
     *
     * @param raw 原始响应文本
     * @return 解析后的 data JSON 对象
     */
    fun extractEnvelopeDataJson(raw: String): JSONObject {
        val jsonStr = extractFirstJsonObject(raw)
        val envelope = JSONObject(jsonStr)
        val jsonr = envelope.optJSONObject("jsonr")
        val dataAny = jsonr?.opt("data") ?: envelope.opt("data")

        if (dataAny is String && dataAny.isNotBlank()) {
            return try {
                val decrypted = decryptResult(dataAny)
                JSONObject(decrypted)
            } catch (e: Exception) {
                Timber.d("车来了响应 data 按明文 JSON 解析：${e.message}")
                JSONObject(dataAny)
            }
        }

        if (dataAny is JSONObject) {
            val encryptResult = dataAny.optString("encryptResult")
            if (encryptResult.isNotBlank()) {
                val decrypted = decryptResult(encryptResult)
                return JSONObject(decrypted)
            }
            return dataAny
        }

        return jsonr ?: envelope
    }

    // 解析明文 JSON 响应（剥离前后缀）
    /**
     * 解析车来了明文接口响应（剥离 **YGKJ 前缀与 YGKJ## 后缀）
     *
     * @param raw 原始响应文本
     * @return JSON 对象
     */
    fun parsePlainJson(raw: String): JSONObject {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        val jsonText = if (start >= 0 && end > start) {
            trimmed.substring(start, end + 1)
        } else {
            trimmed.removePrefix("**YGKJ").removeSuffix("YGKJ##").trim()
        }
        return JSONObject(jsonText)
    }

    // 掩码显示敏感值（日志/界面用）
    /**
     * 对密钥等敏感字符串做掩码显示
     *
     * @param raw 原始字符串
     * @return 仅保留末 4 位的掩码文本
     */
    fun maskSecret(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length <= 4) return "****"
        return "****" + trimmed.takeLast(4)
    }
}
