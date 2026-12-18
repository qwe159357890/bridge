package my.bridge.com.aggmonitor

import android.content.Context
import android.util.Base64
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

private const val AUTH_TAG = "聚合监控"

/** 小翼管家 ehomeToken 自动获取/续期（移植自参考项目 e189_login.py + ehome_creds.py + xygj_client.py）。 */
object XiaoyiAuth {

    private const val DAY_MS = 24L * 3600L * 1000L
    private const val RENEW_THRESHOLD_MS = 3L * DAY_MS
    private const val REFRESH_RENEW_THRESHOLD_MS = 10L * DAY_MS
    private const val RENEW_FAIL_COOLDOWN_MS = 600_000L

    // 189 通行证 SDK 应用常量（参考 e189_login.py，非用户凭据）
    private const val E189_APP_KEY = "8015486604"
    private const val E189_APP_SECRET = "uqKJFqT7dUak7CXT9Hpr2UYWVLbsPpT7"
    private const val E189_DEVICE_ID = "e3d8690266d335a69cad1bbb8057fb75"
    private const val E189_GUID = "8392b25910dcd4f605e0dc5c4402f9f2"
    private const val E189_DEVICE_MODEL = "25102RKBEC"
    private const val E189_MOBILE_BRAND = "REDMI"
    private const val E189_OS_INFO = "Android:14"
    private const val E189_UA = "Mozilla/5.0 (Linux; Android 14; 25102RKBEC Build/UQ1A.240205.11251443; wv) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/146.0.7680.119 " +
        "Mobile Safari/537.36 clientCtaSdkVersion/v5.0.5 deviceSystemVersion/14 " +
        "deviceSystemType/Android clientPackageName/com.yueme.itv " +
        "clientPackageNameSign/de7573ffb57e8ea55ce86e6ce4e41cc9"
    private const val URL_ENCRYPT_CONF = "https://user.e.189.cn/api/logbox/config/encryptConf.do"
    private const val URL_NEED_CAPTCHA = "https://user.e.189.cn/api/logbox/oauth2/needcaptcha.do"
    private const val URL_LOGIN_BY_PWD = "https://user.e.189.cn/api/logbox/oauth2/oAuth2SdkLoginByPassword.do"
    private const val URL_REFRESH_189 = "https://open.e.189.cn/api/oauth2/refreshToken.do"

    // 主 API（api-xygj）签名三件套与 clientInfo（参考 xygj_client.py）
    private const val XYGJ_BASE = "https://api-xygj.189smarthome.com"
    private const val XYGJ_LOGIN_PATH = "/rest/openapi/3.0/user/login"
    private const val XYGJ_APP_ID = "as34W6j0"
    private const val XYGJ_PARTNER_ID = "507542b44f1511ea8f0a00ff52effd0b"
    private const val XYGJ_AES_SECRET = "f61d0f66e80c881ed5529e62e7d95b15"
    private const val XYGJ_PARTNER_SECRET = "7e3e825f4f1511ea8f0a00ff52effd0b"
    private const val XYGJ_CLIENT_JSON =
        "{\"apn\":\"WIFI\",\"appId\":\"as34W6j0\",\"channel\":\"01A0001\"," +
            "\"deviceId\":\"88ad52ebf532424a9e1f13fe89a188cb\",\"osType\":\"Android 14\"," +
            "\"protocolVer\":\"1.0.0\",\"userAgent\":\"REDMI-25102RKBEC\",\"version\":\"6.13.1\"}"

    // 凭据字段名
    private const val K_TOKEN = "ehomeToken"
    private const val K_EXPIRE_AT = "ehomeExpireAt"
    private const val K_REFRESH = "ehomeRefreshToken"
    private const val K_REFRESH_EXPIRE_AT = "ehomeRefreshExpireAt"
    private const val K_LAST_FAIL = "ehomeLastFailMs"

    // 189 账密登录返回字段
    private data class E189Tokens(
        val accessToken: String,
        val refreshToken: String,
        val atExpiresIn: Long,
        val rfExpiresIn: Long,
    )

    // 主 API 登录响应字段
    private data class XygjLoginInfo(
        val tyToken: String,
        val refreshToken: String,
        val tyAtExpiresIn: Long,
        val rfExpiresIn: Long,
    )

    // 189 账密登录业务错误（携带 result 与 msg，便于判断 -17 账号或密码错误）
    private class E189LoginException(val result: String, val msg: String) :
        Exception("189 账密登录失败：result=$result msg=$msg")

    // 189 刷新接口响应字段
    private data class Refresh189Info(
        val accessToken: String,
        val refreshToken: String,
        val expiresIn: Long,
    )

    /** 公开入口：用账号密码走 189 SDK 登录并落盘新 ehomeToken（显式登录时调用）。 */
    fun loginWithPasswordAndSave(context: Context, username: String, password: String): Boolean =
        loginByPassword(context, username, password)

    /** 读取当前 ehomeToken 的到期时间戳（毫秒，未知返回 0）。 */
    fun expireAt(context: Context): Long =
        AggPrefs.loadCred(context, AggPlatform.XIAOYI)[K_EXPIRE_AT]?.toLongOrNull() ?: 0L

    /** 读取当前 ehomeToken（可能为空或临期，仅用于展示/诊断）。 */
    fun currentToken(context: Context): String =
        AggPrefs.loadCred(context, AggPlatform.XIAOYI)[K_TOKEN].orEmpty()

    /** 确保 ehomeToken 可用：临期/缺失时按 refreshToken→189 刷新→账密登录链路自动续期。 */
    fun ensureToken(context: Context, forceRenew: Boolean = false): String {
        val cred = AggPrefs.loadCred(context, AggPlatform.XIAOYI)
        val user = cred["username"].orEmpty().trim()
        val pwd = cred["password"].orEmpty()
        var token = cred[K_TOKEN].orEmpty()
        var refresh = cred[K_REFRESH].orEmpty()
        var expireAtMs = cred[K_EXPIRE_AT]?.toLongOrNull() ?: 0L
        var refreshExpireAtMs = cred[K_REFRESH_EXPIRE_AT]?.toLongOrNull() ?: 0L
        val now = System.currentTimeMillis()

        // 老安装只有静态 token 时：先用主 API 登录补齐 refreshToken / 到期时间
        if (token.isNotBlank() && refresh.isBlank()) {
            runCatching { mainApiLogin(token) }.onSuccess { info ->
                if (info != null && info.refreshToken.isNotBlank()) {
                    refresh = info.refreshToken
                    val exp = if (info.tyAtExpiresIn > 0) now + info.tyAtExpiresIn * 1000L else expireAtMs
                    val rfExp = if (info.rfExpiresIn > 0) now + info.rfExpiresIn * 1000L else refreshExpireAtMs
                    saveAuth(context, token, exp, refresh, rfExp)
                    expireAtMs = exp
                    refreshExpireAtMs = rfExp
                    DiagLog.i(AUTH_TAG, "[小翼认证] 已从主 API 补齐 refreshToken（到期=${exp}）")
                }
            }.onFailure { DiagLog.w(AUTH_TAG, "[小翼认证] 主 API 补齐 refreshToken 失败：${it.message}") }
        }

        val tokenLeft = if (expireAtMs > 0) expireAtMs - now else -1L
        val refreshLeft = if (refreshExpireAtMs > 0) refreshExpireAtMs - now else -1L
        val refreshNearExpire = refreshExpireAtMs > 0 && refreshLeft in 0..REFRESH_RENEW_THRESHOLD_MS
        if (!forceRenew && token.isNotBlank() && tokenLeft > RENEW_THRESHOLD_MS && !refreshNearExpire) {
            return token
        }

        // 失败冷却期内不再刷 189 接口（其有限流 429）
        val lastFail = cred[K_LAST_FAIL]?.toLongOrNull() ?: 0L
        if (!forceRenew && lastFail > 0 && now - lastFail < RENEW_FAIL_COOLDOWN_MS) {
            DiagLog.w(AUTH_TAG, "[小翼认证] 续期冷却中，暂用现有 token")
            if (token.isNotBlank()) return token
        }

        // refreshToken 临期：优先用账号密码重新登录（可重置约 90 天有效期）
        if (refreshNearExpire && user.isNotBlank() && pwd.isNotBlank()) {
            if (loginByPassword(context, user, pwd)) {
                return currentToken(context).ifBlank { token }
            }
            DiagLog.w(AUTH_TAG, "[小翼认证] refreshToken 临期且账密重登失败，继续尝试刷新")
        }

        // ① 189 刷新接口换新 accessToken → ② 主 API 登录校验并换 tyToken
        if (refresh.isNotBlank()) {
            val rj = refresh189(refresh)
            if (rj != null && rj.accessToken.isNotBlank()) {
                val info = runCatching { mainApiLogin(rj.accessToken) }.getOrNull()
                if (info != null && info.tyToken.isNotBlank()) {
                    val exps = listOf(rj.expiresIn, info.tyAtExpiresIn).filter { it > 0 }
                    val expIn = exps.minOrNull() ?: 0L
                    val newExpire = if (expIn > 0) now + expIn * 1000L else expireAtMs
                    val newRefresh = info.refreshToken.ifBlank { refresh }
                    val newRefreshExp = if (info.rfExpiresIn > 0) now + info.rfExpiresIn * 1000L else refreshExpireAtMs
                    saveAuth(context, info.tyToken, newExpire, newRefresh, newRefreshExp)
                    DiagLog.i(
                        AUTH_TAG,
                        "[小翼认证] 189 刷新+主 API 登录成功：token=${info.tyToken.take(8)}… " +
                            "到期=${newExpire}（189 expiresIn=${rj.expiresIn}s 主API=${info.tyAtExpiresIn}s）",
                    )
                    return info.tyToken
                }
            }
        }

        // ③ refreshToken 不可用时：用账号密码走 189 SDK 账密登录兜底
        if (user.isNotBlank() && pwd.isNotBlank()) {
            if (loginByPassword(context, user, pwd)) {
                return currentToken(context).ifBlank { token }
            }
        }

        // 记录失败冷却并兜底使用未过期旧 token
        saveAuthField(context, K_LAST_FAIL, now.toString())
        if (token.isNotBlank()) {
            DiagLog.w(AUTH_TAG, "[小翼认证] 自动续期失败，继续使用现有 token（前缀=${token.take(8)}…）")
            return token
        }
        throw IllegalStateException("小翼管家 ehomeToken 获取失败（189 账号密码登录/刷新均失败，请到账号面板重新登录小翼管家或查看日志）")
    }

    /** 用账号密码走 189 SDK 登录并保存 accessToken/refreshToken 到期时间。 */
    private fun loginByPassword(
        context: Context,
        username: String,
        password: String,
        allowDefaultFallback: Boolean = true,
    ): Boolean {
        return try {
            var usedPassword = password
            val info = try {
                e189Login(username, usedPassword)
            } catch (e: E189LoginException) {
                val defaultPwd = AggDefaults.password(AggPlatform.XIAOYI)
                val canFallback = allowDefaultFallback && e.result == "-17" &&
                    username.trim() == AggDefaults.USERNAME &&
                    password != defaultPwd && defaultPwd.isNotBlank()
                DiagLog.w(
                    AUTH_TAG,
                    "[小翼认证] 189 登录凭据诊断：账号=${AggPrefs.maskedUser(username)} " +
                        "当前密码长度=${password.length} 是否内置默认=${password == defaultPwd} " +
                        "result=${e.result} msg=${e.msg}",
                )
                if (!canFallback) throw e
                // 历史安装可能保存了与内置默认不一致的旧密码（phoneToToken 不校验密码，问题此前未暴露），
                // 189 返回 -17 时用内置默认密码重试一次并自动纠正本地凭据
                DiagLog.w(AUTH_TAG, "[小翼认证] 189 返回账号或密码错误，尝试使用内置默认密码重试")
                usedPassword = defaultPwd
                e189Login(username, defaultPwd)
            }
            if (info.accessToken.isBlank()) return false
            val now = System.currentTimeMillis()
            val exp = if (info.atExpiresIn > 0) now + info.atExpiresIn * 1000L else now + 7 * DAY_MS
            val rfExp = if (info.rfExpiresIn > 0) now + info.rfExpiresIn * 1000L else 0L
            saveAuth(context, info.accessToken, exp, info.refreshToken, rfExp)
            if (usedPassword != password) {
                val cur = AggPrefs.loadCred(context, AggPlatform.XIAOYI).toMutableMap()
                cur["password"] = usedPassword
                AggPrefs.saveCred(context, AggPlatform.XIAOYI, cur)
                DiagLog.i(AUTH_TAG, "[小翼认证] 已用内置默认密码登录成功，并纠正本地保存的小翼密码")
            }
            DiagLog.i(
                AUTH_TAG,
                "[小翼认证] 189 账密登录成功：token=${info.accessToken.take(8)}… 到期=${exp}" +
                    "（atExpiresIn=${info.atExpiresIn}s refreshExpiresIn=${info.rfExpiresIn}s）",
            )
            true
        } catch (e: Exception) {
            val defaultPwd = AggDefaults.password(AggPlatform.XIAOYI)
            DiagLog.w(
                AUTH_TAG,
                "[小翼认证] 189 账密登录失败：${e.message}（账号=${AggPrefs.maskedUser(username)} " +
                    "密码长度=${password.length} 是否内置默认=${password == defaultPwd}）",
            )
            false
        }
    }

    /** 189 SDK 账密登录：encryptConf 取公钥 → needcaptcha 风控探测 → 表单登录 → XXTea 解密 returnParas。 */
    private fun e189Login(username: String, password: String): E189Tokens {
        val baseHeaders = linkedMapOf(
            "User-Agent" to E189_UA,
            "Accept" to "*/*",
            "Origin" to "null",
            "Referer" to "file:///android_asset/ctares/login.html",
        )
        // ① 取 RSA 公钥与密文前缀
        val confText = AggHttp.postBody(
            URL_ENCRYPT_CONF,
            formBody(mapOf("appId" to E189_APP_KEY)),
            baseHeaders,
            AggHttp.client,
            "application/x-www-form-urlencoded",
        )
        val conf = JSONObject(confText)
        val data = conf.optJSONObject("data") ?: JSONObject()
        val pubKey = data.optString("pubKey")
        if (conf.optString("result") != "0" || pubKey.isBlank()) {
            throw IllegalStateException("189 加密配置获取失败：${confText.take(160)}")
        }
        val pre = data.optString("pre").ifBlank { "{NRP}" }
        val userEnc = pre + rsaEncryptHex(pubKey, username)
        val pwdEnc = pre + rsaEncryptHex(pubKey, password)
        // ② 风控探测：返回 "0" 才继续
        val need = AggHttp.postBody(
            URL_NEED_CAPTCHA,
            formBody(
                linkedMapOf(
                    "appKey" to E189_APP_KEY,
                    "userName" to userEnc,
                    "guid" to E189_GUID,
                    "reqId" to "undefined",
                    "headerDeviceId" to E189_GUID,
                ),
            ),
            baseHeaders,
            AggHttp.client,
            "application/x-www-form-urlencoded",
        ).trim()
        if (need != "0") {
            throw IllegalStateException("189 账密登录触发图形验证码/风控（needcaptcha=${need.take(40)}），请稍后重试")
        }
        // ③ 提交账密登录表单
        val form = linkedMapOf(
            "appKey" to E189_APP_KEY,
            "deviceInfo" to buildDeviceInfo(),
            "apptype" to "wap",
            "loginType" to "1",
            "dynamicCheck" to "false",
            "userName" to userEnc,
            "password" to pwdEnc,
            "validateCode" to "",
            "captchaToken" to "",
            "jointWay" to "2|1",
            "jointVersion" to "v5.0.5",
            "operator" to "",
            "nwc" to "WIFI",
            "nws" to "2",
            "guid" to E189_GUID,
            "reqId" to "undefined",
            "headerDeviceId" to E189_GUID,
        )
        val loginText = AggHttp.postBody(
            URL_LOGIN_BY_PWD,
            formBody(form),
            baseHeaders,
            AggHttp.client,
            "application/x-www-form-urlencoded",
        )
        val js = JSONObject(loginText)
        if (js.optString("result") != "0") {
            throw E189LoginException(js.optString("result"), js.optString("msg"))
        }
        val fields = decryptReturnParas(js.optString("returnParas"))
        val access = fields["accessToken"].orEmpty()
        if (access.isBlank()) throw IllegalStateException("189 响应 returnParas 缺少 accessToken")
        return E189Tokens(
            accessToken = access,
            refreshToken = fields["refreshToken"].orEmpty(),
            atExpiresIn = fields["atExpiresIn"]?.toLongOrNull() ?: 0L,
            rfExpiresIn = fields["rfExpiresIn"]?.toLongOrNull() ?: 0L,
        )
    }

    /** 构造 189 设备信息 JSON 并做 XXTea 加密转大写 hex。 */
    private fun buildDeviceInfo(): String {
        val raw = "{\"imei\":\"\",\"imsi\":\"\",\"deviceId\":\"$E189_DEVICE_ID\"," +
            "\"terminalInfo\":\"$E189_DEVICE_MODEL\",\"osInfo\":\"$E189_OS_INFO\"," +
            "\"mobileBrand\":\"$E189_MOBILE_BRAND\",\"mobileModel\":\"$E189_DEVICE_MODEL\"}"
        val enc = xxteaEncrypt(raw.toByteArray(Charsets.UTF_8), E189_APP_SECRET.toByteArray(Charsets.UTF_8))
            ?: throw IllegalStateException("deviceInfo XXTea 加密失败")
        return hexUpper(enc)
    }

    /** RSA PKCS1v15 加密文本并转大写 hex。 */
    private fun rsaEncryptHex(pubKeyB64: String, text: String): String {
        val keyBytes = Base64.decode(pubKeyB64, Base64.DEFAULT)
        val pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pub)
        return hexUpper(cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /** 解密 returnParas：取 paras 十六进制 → XXTea 解密 → key=value 字典。 */
    private fun decryptReturnParas(returnParas: String): Map<String, String> {
        val kv = returnParas.split("&").mapNotNull { item ->
            val i = item.indexOf('=')
            if (i > 0) item.substring(0, i) to item.substring(i + 1) else null
        }.toMap()
        val parasHex = kv["paras"].orEmpty()
        if (parasHex.isBlank()) return emptyMap()
        val plain = xxteaDecrypt(
            hexToBytes(parasHex),
            E189_APP_SECRET.toByteArray(Charsets.UTF_8),
        ) ?: return emptyMap()
        val text = String(plain, Charsets.UTF_8)
        val out = linkedMapOf<String, String>()
        text.split("&").forEach { item ->
            val i = item.indexOf('=')
            if (i > 0) {
                out[URLDecoder.decode(item.substring(0, i), "UTF-8")] =
                    URLDecoder.decode(item.substring(i + 1), "UTF-8")
            }
        }
        return out
    }

    /** 调 189 刷新接口用 refreshToken 换新 accessToken。 */
    private fun refresh189(refreshToken: String): Refresh189Info? {
        return try {
            val text = AggHttp.postBody(
                URL_REFRESH_189,
                formBody(
                    linkedMapOf(
                        "clientId" to E189_APP_KEY,
                        "refreshToken" to refreshToken,
                        "grantType" to "refresh_token",
                        "format" to "json",
                    ),
                ),
                linkedMapOf("User-Agent" to "okhttp/3.12.2"),
                AggHttp.client,
                "application/x-www-form-urlencoded",
            )
            val js = JSONObject(text)
            if (js.optString("result") != "0") {
                DiagLog.w(AUTH_TAG, "[小翼认证] 189 刷新失败：result=${js.optString("result")} msg=${js.optString("msg")}")
                return null
            }
            Refresh189Info(
                accessToken = js.optString("accessToken"),
                refreshToken = js.optString("refreshToken"),
                expiresIn = js.optLong("expiresIn", 0L),
            )
        } catch (e: Exception) {
            DiagLog.w(AUTH_TAG, "[小翼认证] 189 刷新请求异常：${e.message}")
            null
        }
    }

    /** 主 API 登录（loginMode=2，凭 189 tyToken）并解密响应。 */
    private fun mainApiLogin(tyToken: String): XygjLoginInfo? {
        val paramJson = "{\"tyToken\":\"$tyToken\",\"loginMode\":\"2\"}"
        val enc = aesEcbPkcs7Upper(paramJson, XYGJ_AES_SECRET)
        val seq = SimpleDateFormat("yyyyMMddHHmmss", Locale.getDefault()).format(Date()) +
            String.format(Locale.US, "%03d", System.currentTimeMillis() % 1000)
        val rid = UUID.randomUUID().toString()
        val signSrc = seq + rid + XYGJ_CLIENT_JSON + enc + XYGJ_PARTNER_SECRET
        val sig = MessageDigest.getInstance("MD5")
            .digest(signSrc.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        val body = "{\"clientInfo\":$XYGJ_CLIENT_JSON,\"encryptParam\":\"$enc\"," +
            "\"partnerId\":\"$XYGJ_PARTNER_ID\",\"sequenceNo\":\"$seq\",\"signature\":\"$sig\"}"
        val headers = linkedMapOf(
            "grant-type" to "userToken",
            "X-Request-ID" to rid,
            "User-Agent" to "okhttp/3.12.2",
        )
        val text = AggHttp.postBody(
            XYGJ_BASE + XYGJ_LOGIN_PATH,
            body,
            headers,
            AggHttp.client,
            "application/json;charset=UTF-8",
        )
        val js = JSONObject(text)
        if (js.optString("code") != "0") {
            DiagLog.w(AUTH_TAG, "[小翼认证] 主 API 登录失败：code=${js.optString("code")} message=${js.optString("message")}")
            return null
        }
        val plain = aesEcbPkcs7Decrypt(js.optString("encryptParam"), XYGJ_AES_SECRET)
        if (plain.isBlank()) return null
        val info = JSONObject(plain)
        return XygjLoginInfo(
            tyToken = info.optString("tyToken").ifBlank { tyToken },
            refreshToken = info.optString("refreshToken"),
            tyAtExpiresIn = info.optLong("tyAtExpiresIn", 0L),
            rfExpiresIn = info.optLong("rfExpiresIn", 0L),
        )
    }

    /** 保存 ehomeToken 及其刷新凭据到小翼凭据表。 */
    private fun saveAuth(
        context: Context,
        token: String,
        expireAtMs: Long,
        refreshToken: String,
        refreshExpireAtMs: Long,
    ) {
        val cur = AggPrefs.loadCred(context, AggPlatform.XIAOYI).toMutableMap()
        cur[K_TOKEN] = token
        if (expireAtMs > 0) cur[K_EXPIRE_AT] = expireAtMs.toString()
        if (refreshToken.isNotBlank()) cur[K_REFRESH] = refreshToken
        if (refreshExpireAtMs > 0) cur[K_REFRESH_EXPIRE_AT] = refreshExpireAtMs.toString()
        cur.remove(K_LAST_FAIL)
        AggPrefs.saveCred(context, AggPlatform.XIAOYI, cur)
    }

    /** 仅更新单个凭据字段（用于失败冷却时间）。 */
    private fun saveAuthField(context: Context, key: String, value: String) {
        val cur = AggPrefs.loadCred(context, AggPlatform.XIAOYI).toMutableMap()
        cur[key] = value
        AggPrefs.saveCred(context, AggPlatform.XIAOYI, cur)
    }

    /** 表单 URL 编码拼接。 */
    private fun formBody(map: Map<String, String>): String =
        map.entries.joinToString("&") {
            URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
        }

    /** 字节转大写十六进制。 */
    private fun hexUpper(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    /** 十六进制字符串转字节。 */
    private fun hexToBytes(hex: String): ByteArray =
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** AES-ECB-PKCS5 加密并输出大写 hex（主 API encryptParam）。 */
    private fun aesEcbPkcs7Upper(plain: String, secretHex: String): String {
        val key = hexToBytes(secretHex)
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        return hexUpper(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** AES-ECB-PKCS5 解密主 API 响应 encryptParam（失败返回空串）。 */
    private fun aesEcbPkcs7Decrypt(hex: String, secretHex: String): String {
        if (hex.isBlank()) return ""
        return try {
            val key = hexToBytes(secretHex)
            val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            String(cipher.doFinal(hexToBytes(hex)), Charsets.UTF_8)
        } catch (e: Exception) {
            ""
        }
    }

    /** 字节数组按小端 32 位字组装为 Int 数组（复刻 189 SDK）。 */
    private fun toIntArray(data: ByteArray, addLen: Boolean): IntArray {
        val len = if (data.size % 4 == 0) data.size / 4 else data.size / 4 + 1
        val arr = IntArray(if (addLen) len + 1 else len)
        if (addLen) arr[len] = data.size
        for (i in data.indices) {
            arr[i ushr 2] = arr[i ushr 2] or ((data[i].toInt() and 0xFF) shl ((i and 3) shl 3))
        }
        return arr
    }

    /** Int 数组还原为字节数组（按需按末尾长度字截断，非法返回 null）。 */
    private fun fromIntArray(arr: IntArray, hasLen: Boolean): ByteArray? {
        var len = arr.size shl 2
        if (hasLen) {
            val n = arr[arr.size - 1].toLong() and 0xFFFFFFFFL
            if (n > len || n <= 0) return null
            len = n.toInt()
        }
        val out = ByteArray(len)
        for (i in 0 until len) {
            out[i] = (((arr[i ushr 2].toLong() and 0xFFFFFFFFL) ushr ((i and 3) shl 3)) and 0xFFL).toByte()
        }
        return out
    }

    /** XXTea 加密（复刻 189 SDK d3.b）。 */
    private fun xxteaEncrypt(data: ByteArray, key: ByteArray): ByteArray? {
        val arr = toIntArray(data, true)
        var k = toIntArray(key, false)
        if (k.size < 4) k = k.copyOf(4)
        val length = arr.size - 1
        if (length < 1) return fromIntArray(arr, false)
        var i = arr[length]
        var rounds = 52 / (length + 1) + 6
        var i3 = 0
        while (rounds > 0) {
            i3 -= 1640531527
            val i5 = (i3 ushr 2) and 3
            var i6 = 0
            while (i6 < length) {
                val i7 = i6 + 1
                val i8 = arr[i7]
                i = ((((i ushr 5) xor (i8 shl 2)) + ((i8 ushr 3) xor (i shl 4))) xor
                    ((i8 xor i3) + (i xor k[(i6 and 3) xor i5]))) + arr[i6]
                arr[i6] = i
                i6 = i7
            }
            val i9 = arr[0]
            i = ((((i ushr 5) xor (i9 shl 2)) + ((i9 ushr 3) xor (i shl 4))) xor
                ((i9 xor i3) + (i xor k[i5 xor (i6 and 3)]))) + arr[length]
            arr[length] = i
            rounds -= 1
        }
        return fromIntArray(arr, false)
    }

    /** XXTea 解密（复刻 189 SDK d3.a）。 */
    private fun xxteaDecrypt(data: ByteArray, key: ByteArray): ByteArray? {
        val arr = toIntArray(data, false)
        var k = toIntArray(key, false)
        if (k.size < 4) k = k.copyOf(4)
        val length = arr.size - 1
        if (length < 1) return fromIntArray(arr, true)
        var i = arr[0]
        val rounds = 52 / (length + 1) + 6
        var i2 = rounds * (-1640531527)
        while (i2 != 0) {
            val i3 = (i2 ushr 2) and 3
            var i4 = length
            while (i4 > 0) {
                val i5 = arr[i4 - 1]
                val mx = ((i xor i2) + (i5 xor k[(i4 and 3) xor i3])) xor
                    (((i5 ushr 5) xor (i shl 2)) + ((i ushr 3) xor (i5 shl 4)))
                i = arr[i4] - mx
                arr[i4] = i
                i4 -= 1
            }
            val i6 = arr[length]
            val mx = ((i xor i2) + (k[i3 xor (i4 and 3)] xor i6)) xor
                (((i6 ushr 5) xor (i shl 2)) + ((i ushr 3) xor (i6 shl 4)))
            i = arr[0] - mx
            arr[0] = i
            i2 += 1640531527
        }
        return fromIntArray(arr, true)
    }
}
