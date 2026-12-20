package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val TAG = "聚合监控[小翼]"

/** 小翼管家直播协议常量（移植自 scripts/xiaoyi_test/self_register.py / self_p2p.py）。 */
private object XiaoyiCfg {
    const val BASE = "https://ehome.21cn.com"
    const val SECRET = "aa689479bcc510ebb46037aa0cb34b53"
    const val APP_KEY = "xy_guanjia"
    const val CLIENT_TYPE = "1005"
    const val VERSION = "1.0"
    const val APP_VERSION = "4.9.2.31"
    const val TURN_PASS = "pass"
}

/** 小翼直播加解密工具（AES-CBC PKCS7/NoPadding + HMAC）。 */
private object XiaoyiCrypto {

    private val random = SecureRandom()

    /** MD5 小写 hex。 */
    fun md5Hex(text: String): String =
        AggCrypto.hex(MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)))

    /** MD5 原始 16 字节。 */
    fun md5Bytes(text: String): ByteArray =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))

    /** HMAC-SHA1 原始字节。 */
    fun hmacSha1(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key, "HmacSHA1"))
        return mac.doFinal(data)
    }

    /** AES-128-CBC PKCS7 加密（返回密文字节）。 */
    fun aesEncryptPkcs7(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(plain)
    }

    /** AES-128-CBC 无填充解密（调用方保证长度 16 对齐）。 */
    fun aesDecryptNoPadding(key: ByteArray, iv: ByteArray, cipherText: ByteArray): ByteArray {
        if (cipherText.isEmpty() || cipherText.size % 16 != 0) return ByteArray(0)
        val cipher = Cipher.getInstance("AES/CBC/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(cipherText)
    }

    /** 容错解密（用于信令帧）：解出后去除 PKCS7 填充或尾零，首字节须为 '{' 才算成功。 */
    fun aesDecryptTolerant(key: ByteArray, iv: ByteArray, cipherText: ByteArray): ByteArray? {
        return try {
            val raw = aesDecryptNoPadding(key, iv, cipherText)
            if (raw.isEmpty()) return null
            var end = raw.size
            val pad = raw[raw.size - 1].toInt() and 0xFF
            if (pad in 1..16 && end >= pad) {
                var ok = true
                for (i in end - pad until end) {
                    if ((raw[i].toInt() and 0xFF) != pad) {
                        ok = false
                        break
                    }
                }
                if (ok) end -= pad
            }
            while (end > 0 && raw[end - 1].toInt() == 0) end--
            if (end <= 0 || raw[0] != '{'.code.toByte()) return null
            raw.copyOf(end)
        } catch (e: Exception) {
            null
        }
    }

    /** 仅解密前 n 字节（5010 媒体帧首部加密）。 */
    fun decryptPrefix(data: ByteArray, key: ByteArray, iv: ByteArray, n: Int = 32): ByteArray {
        val limit = minOf(n, data.size)
        val m = limit - limit % 16
        if (m <= 0) return ByteArray(0)
        return aesDecryptNoPadding(key, iv, data.copyOfRange(0, m))
    }

    /** 随机小写十六进制串（n 个字符）。 */
    fun randomHex(n: Int): String {
        val chars = "0123456789abcdef"
        val sb = StringBuilder(n)
        repeat(n) { sb.append(chars[random.nextInt(16)]) }
        return sb.toString()
    }

    /** 随机数字串（n 位）。 */
    fun randomDigits(n: Int): String {
        val sb = StringBuilder(n)
        repeat(n) { sb.append(random.nextInt(10)) }
        return sb.toString()
    }

    /** 大端 u16 编码。 */
    fun u16(v: Int): ByteArray = byteArrayOf(((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte())

    /** 大端 u32 编码。 */
    fun u32(v: Long): ByteArray = byteArrayOf(
        ((v shr 24) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(),
        ((v shr 8) and 0xFF).toByte(), (v and 0xFF).toByte(),
    )

    /** 读取大端 u16。 */
    fun readU16(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)

    /** 读取大端 u32。 */
    fun readU32(b: ByteArray, off: Int): Long =
        ((b[off].toLong() and 0xFF) shl 24) or ((b[off + 1].toLong() and 0xFF) shl 16) or
            ((b[off + 2].toLong() and 0xFF) shl 8) or (b[off + 3].toLong() and 0xFF)
}

/** STUN/TURN 报文构造与解析（移植自 live_pull2.py / ice_agent.py）。 */
private object XiaoyiStun {

    const val MAGIC = 0x2112A442
    private const val PRIORITY = 0x6EFFFCFFL
    private val SOFTWARE = "pjnath-2.11.1".toByteArray(Charsets.US_ASCII) + ByteArray(3)

    /** 属性编码（自动补 4 字节对齐）。 */
    private fun encodeAttrs(attrs: List<Pair<Int, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        for ((t, v) in attrs) {
            out.write(XiaoyiCrypto.u16(t))
            out.write(XiaoyiCrypto.u16(v.size))
            out.write(v)
            val pad = (4 - v.size % 4) % 4
            repeat(pad) { out.write(0) }
        }
        return out.toByteArray()
    }

    /**
     * 旧版 STUN 构造（TURN Allocate / CreatePermission / Binding 用，MI 长度按参考实现 +20）。
     */
    fun buildOld(
        msgType: Int,
        attrs: List<Pair<Int, ByteArray>>,
        miKey: ByteArray? = null,
        fingerprint: Boolean = false,
        txid: ByteArray = AggCrypto.randomBytes(12),
    ): ByteArray {
        var body = encodeAttrs(attrs)
        if (miKey != null) {
            val head = XiaoyiCrypto.u16(msgType) + XiaoyiCrypto.u16(body.size + 20) +
                XiaoyiCrypto.u32(MAGIC.toLong()) + txid
            val mac = XiaoyiCrypto.hmacSha1(miKey, head + body)
            body += XiaoyiCrypto.u16(0x0008) + XiaoyiCrypto.u16(20) + mac
        }
        val total = body.size + if (fingerprint) 8 else 0
        val msg = XiaoyiCrypto.u16(msgType) + XiaoyiCrypto.u16(total) +
            XiaoyiCrypto.u32(MAGIC.toLong()) + txid + body
        return if (fingerprint) {
            val crc = (java.util.zip.CRC32().apply { update(msg) }.value xor 0x5354554EL)
            msg + XiaoyiCrypto.u16(0x0028) + XiaoyiCrypto.u16(4) + XiaoyiCrypto.u32(crc)
        } else {
            msg
        }
    }

    /**
     * 严格版 STUN 构造（ICE 连通性检查/响应，MI 长度 +24 + FINGERPRINT，对齐 ice_agent.build_stun）。
     */
    fun buildStrict(
        msgType: Int,
        attrs: List<Pair<Int, ByteArray>>,
        miKey: ByteArray,
        txid: ByteArray = AggCrypto.randomBytes(12),
        fingerprint: Boolean = true,
    ): ByteArray {
        var body = encodeAttrs(attrs)
        val head = XiaoyiCrypto.u16(msgType) + XiaoyiCrypto.u16(body.size + 24) +
            XiaoyiCrypto.u32(MAGIC.toLong()) + txid
        val mac = XiaoyiCrypto.hmacSha1(miKey, head + body)
        body += XiaoyiCrypto.u16(0x0008) + XiaoyiCrypto.u16(20) + mac
        val total = body.size + if (fingerprint) 8 else 0
        val msg = XiaoyiCrypto.u16(msgType) + XiaoyiCrypto.u16(total) +
            XiaoyiCrypto.u32(MAGIC.toLong()) + txid + body
        return if (fingerprint) {
            val crc32 = CRC32().apply { update(msg) }
            val crc = crc32.value xor 0x5354554EL
            msg + XiaoyiCrypto.u16(0x8028) + XiaoyiCrypto.u16(4) + XiaoyiCrypto.u32(crc)
        } else {
            msg
        }
    }

    /** 把 vset 按小端/大端指定顺序组装为整数（参考 Python struct.pack(">Q", tie)）。 */
    fun u64(v: Long): ByteArray = ByteArray(8) { i -> ((v shr (56 - i * 8)) and 0xFF).toByte() }

    /** XOR 地址属性值编码（00 01 + xorport + xorip）。 */
    fun encXorAddr(ip: String, port: Int): ByteArray {
        val ipBytes = ip.split(".").map { it.toInt().toByte() }.toByteArray()
        val magic = XiaoyiCrypto.u32(MAGIC.toLong())
        val out = ByteArray(8)
        out[0] = 0
        out[1] = 1
        val xp = port xor (MAGIC shr 16)
        out[2] = ((xp shr 8) and 0xFF).toByte()
        out[3] = (xp and 0xFF).toByte()
        for (i in 0..3) out[4 + i] = (ipBytes[i].toInt() xor (magic[i].toInt() and 0xFF)).toByte()
        return out
    }

    /** 解码 XOR 地址属性值为 (ip, port)。 */
    fun decXorAddr(valBytes: ByteArray): Pair<String, Int>? {
        if (valBytes.size < 8) return null
        val port = XiaoyiCrypto.readU16(valBytes, 2) xor (MAGIC shr 16)
        val magic = XiaoyiCrypto.u32(MAGIC.toLong())
        val ip = (0..3).joinToString(".") { i ->
            ((valBytes[4 + i].toInt() and 0xFF) xor (magic[i].toInt() and 0xFF)).toString()
        }
        return ip to port
    }

    /** 解析 STUN 报文属性。 */
    data class StunInfo(val type: Int, val txid: ByteArray, val attrs: Map<Int, ByteArray>)

    /** 解析 STUN 报文。 */
    fun parse(data: ByteArray): StunInfo? {
        if (data.size < 20) return null
        val type = XiaoyiCrypto.readU16(data, 0)
        val length = XiaoyiCrypto.readU16(data, 2)
        val txid = data.copyOfRange(8, 20)
        val attrs = mutableMapOf<Int, ByteArray>()
        var pos = 20
        val end = minOf(20 + length, data.size)
        while (pos + 4 <= end) {
            val t = XiaoyiCrypto.readU16(data, pos)
            val ln = XiaoyiCrypto.readU16(data, pos + 2)
            if (pos + 4 + ln > data.size) break
            attrs[t] = data.copyOfRange(pos + 4, pos + 4 + ln)
            pos += 4 + ln + ((4 - ln % 4) % 4)
        }
        return StunInfo(type, txid, attrs)
    }

    /** 解析 STUN 属性表（返回 类型 -> 值）。 */
    fun parseAttrs(data: ByteArray): Map<Int, ByteArray> = parse(data)?.attrs ?: emptyMap()

    /** 构造 ICE Binding 检查包（对端 pwd 签名）。 */
    fun buildCheck(username: String, remotePwd: ByteArray, tie: Long, useCandidate: Boolean): ByteArray {
        val attrs = mutableListOf<Pair<Int, ByteArray>>()
        attrs.add(0x0024 to XiaoyiCrypto.u32(PRIORITY))
        if (useCandidate) attrs.add(0x0025 to ByteArray(0))
        attrs.add(0x802A to u64(tie))
        attrs.add(0x8022 to SOFTWARE)
        attrs.add(0x0006 to username.toByteArray(Charsets.UTF_8))
        return buildStrict(0x0001, attrs, remotePwd)
    }

    /** 构造 ICE Binding 成功响应（己方 pwd 签名）。 */
    fun buildResp(txid: ByteArray, mapped: Pair<String, Int>, localPwd: ByteArray): ByteArray {
        val attrs = listOf(
            0x0020 to encXorAddr(mapped.first, mapped.second),
            0x8022 to SOFTWARE,
        )
        return buildStrict(0x0101, attrs, localPwd, txid = txid)
    }

    /** 发送 TURN Send Indication（0x0016）经中继向 peer 发数据。 */
    fun sendIndication(sock: DatagramSocket, st: TurnState, peer: Pair<String, Int>, payload: ByteArray) {
        val peerAttr = encXorAddr(peer.first, peer.second)
        val body = ByteArrayOutputStream()
        body.write(XiaoyiCrypto.u16(0x0012))
        body.write(XiaoyiCrypto.u16(peerAttr.size))
        body.write(peerAttr)
        body.write(XiaoyiCrypto.u16(0x0013))
        body.write(XiaoyiCrypto.u16(payload.size))
        body.write(payload)
        val pad = (4 - payload.size % 4) % 4
        repeat(pad) { body.write(0) }
        val attrs = body.toByteArray()
        val hdr = XiaoyiCrypto.u16(0x0016) + XiaoyiCrypto.u16(attrs.size) +
            XiaoyiCrypto.u32(MAGIC.toLong()) + ByteArray(12)
        val pkt = hdr + attrs
        sock.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(st.addr.first), st.addr.second))
    }

    /** 解 TURN Data Indication（0x0017）中的 DATA 属性。 */
    fun unwrapIndication(data: ByteArray): ByteArray {
        if (data.size < 20 || XiaoyiCrypto.readU16(data, 0) != 0x0017) return ByteArray(0)
        val attrs = parseAttrs(data)
        return attrs[0x0013] ?: ByteArray(0)
    }

    /** 取 TURN Send/Data Indication 的对端地址。 */
    fun indicationPeer(data: ByteArray): Pair<String, Int>? {
        val info = parse(data) ?: return null
        if (info.type != 0x0016 && info.type != 0x0017) return null
        val valBytes = info.attrs[0x0012] ?: return null
        return decXorAddr(valBytes)
    }
}

/** TURN 分配后的会话状态。 */
private data class TurnState(
    val relay: Pair<String, Int>,
    val realm: ByteArray,
    val nonce: ByteArray,
    val key: ByteArray,
    val addr: Pair<String, Int>,
)

/** 小翼信令/注册云接口（移植自 self_register.py / self_p2p.py）。 */
private object XiaoyiCloud {

    /** 构造加密表单请求并 POST，返回响应 JSON。 */
    private fun postSigned(path: String, method: String, dataJson: String, accessToken: String): JSONObject {
        val secret = XiaoyiCfg.SECRET.toByteArray(Charsets.US_ASCII)
        // 与参考实现 self_register.py 一致：algorithms.AES(SECRET) 用完整 32 字节作 AES-256 密钥，
        // IV 取 SECRET[16:32]；此前误截成前 16 字节导致网关无法解密 params，返回 HTTP 500
        val key = secret
        val iv = secret.copyOfRange(16, 32)
        val plain = "accessToken=$accessToken&data=$dataJson"
        val params = AggCrypto.hex(XiaoyiCrypto.aesEncryptPkcs7(key, iv, plain.toByteArray(Charsets.UTF_8)))
        val nonce = XiaoyiCrypto.randomDigits(16)
        val ts = (System.currentTimeMillis() / 1000).toString()
        val raw = "appKey${XiaoyiCfg.APP_KEY}clientType${XiaoyiCfg.CLIENT_TYPE}method$method" +
            "nonce$nonce" + "params$params" + "timestamp$ts" + "version${XiaoyiCfg.VERSION}"
        val sig = AggCrypto.hmacSha256Hex(secret, raw)
        val body = "clientType=${XiaoyiCfg.CLIENT_TYPE}&method=$method&signature=$sig" +
            "&appKey=${XiaoyiCfg.APP_KEY}&params=$params&version=${XiaoyiCfg.VERSION}" +
            "&nonce=$nonce&timestamp=$ts"
        // 不手动设置 Accept-Encoding: gzip——OkHttp 仅在未手动指定时才会透明解压 gzip 响应；
        // 手动指定会拿到原始压缩字节导致 JSONObject 解析报 String cannot be converted to JSONObject
        val headers = linkedMapOf(
            "Content-Type" to "application/x-www-form-urlencoded",
            "User-Agent" to "okhttp/3.12.2",
        )
        val text = AggHttp.postBody(
            XiaoyiCfg.BASE + path,
            body,
            headers,
            AggHttp.trustAllClient,
            "application/x-www-form-urlencoded",
        )
        return JSONObject(text.ifBlank { "{}" })
    }

    /** ① 自签注册 e_appRegister（6210）→ 6211 ClientID/Token/信令地址/密钥。 */
    fun appRegister(accessToken: String): JSONObject {
        val data = JSONObject().apply {
            put("METHOD", "6210")
            put("SEQID", "300030")
            put(
                "BODY",
                JSONObject()
                    .put("UserId", accessToken)
                    .put("TimeStamp", System.currentTimeMillis().toString())
                    .put("AppVersion", XiaoyiCfg.APP_VERSION),
            )
        }.toString()
        val js = postSigned("/app2/sigtran/e_appRegister", "e_appRegister", data, accessToken)
        val body = js.optJSONObject("BODY") ?: throw IllegalStateException("小翼 e_appRegister 响应缺少 BODY：${js.toString().take(160)}")
        if (body.optString("ClientID").isBlank()) {
            throw IllegalStateException("小翼 e_appRegister 失败：${js.toString().take(160)}")
        }
        DiagLog.i(
            TAG,
            "[小翼] ① 自签注册成功：ClientID=${body.optString("ClientID").take(10)}… 信令=${body.optString("SignalingAddr")}",
        )
        return body
    }

    /** ② P2P 申请 ZJ_AppReqP2PConnect（6414）→ TurnUrl/StunUrl/TurnUsername。 */
    fun p2pConnect(accessToken: String, cid: String, did: String): JSONObject {
        val data = JSONObject().apply {
            put("METHOD", "6414")
            put("SEQID", "300031")
            put("FROM", JSONObject().put("ClientID", cid))
            put("TO", JSONObject().put("DID", did))
            put("BODY", JSONObject().put("Role", "offer"))
        }.toString()
        val js = postSigned("/app2/sigtran/ZJ_AppReqP2PConnect", "ZJ_AppReqP2PConnect", data, accessToken)
        val body = js.optJSONObject("BODY") ?: throw IllegalStateException("小翼 6415 响应缺少 BODY：${js.toString().take(160)}")
        if (body.optString("TurnUrl").isBlank()) {
            throw IllegalStateException("小翼 6415 失败：${js.toString().take(160)}")
        }
        DiagLog.i(TAG, "[小翼] ② P2P 申请成功：Turn=${body.optString("TurnUrl")} Stun=${body.optString("StunUrl")}")
        return body
    }
}

/** 信令 TCP 连接（2324 帧 AES-CBC 信封 + 密钥轮换）。 */
private class XiaoyiSignaling(private val sock: Socket, private val keys: MutableList<Pair<ByteArray, ByteArray>>) {

    private var pending = ByteArray(0)

    /** 发送加密 2324 帧（使用最新密钥）。 */
    fun sendEncrypted(ftype: Int, sub: Int, json: String) {
        val key = keys.last().first
        val iv = keys.last().second
        val enc = XiaoyiCrypto.aesEncryptPkcs7(key, iv, json.toByteArray(Charsets.UTF_8))
        val head = byteArrayOf(0x23, 0x24, ftype.toByte(), sub.toByte()) +
            XiaoyiCrypto.u16(enc.size) + byteArrayOf(0x31, 0x00)
        sock.getOutputStream().write(head + enc)
        sock.getOutputStream().flush()
    }

    /** 等待指定 METHOD 的解密 JSON 响应（超时返回 null）。 */
    fun waitMethod(method: String, timeoutMs: Long): JSONObject? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val objs = drainFrames()
            objs.firstOrNull { it.optString("METHOD") == method }?.let { return it }
            try {
                sock.soTimeout = 200
                val buf = ByteArray(8192)
                val n = sock.getInputStream().read(buf)
                if (n < 0) break
                if (n > 0) pending += buf.copyOfRange(0, n)
            } catch (e: SocketTimeoutException) {
                // 继续等待
            } catch (e: Exception) {
                DiagLog.w(TAG, "[小翼] 信令读取异常：${e.message}")
                break
            }
        }
        return drainFrames().firstOrNull { it.optString("METHOD") == method }
    }

    /** 从缓冲区解析所有完整 2324 帧并解密。 */
    private fun drainFrames(): List<JSONObject> {
        val out = mutableListOf<JSONObject>()
        var loop = true
        while (loop) {
            if (pending.size < 8) break
            if (pending[0] != 0x23.toByte() || pending[1] != 0x24.toByte()) {
                pending = pending.copyOfRange(1, pending.size)
                continue
            }
            val ln = XiaoyiCrypto.readU16(pending, 4)
            if (pending.size < 8 + ln) break
            val enc = pending[6].toInt() and 0xFF
            val body = pending.copyOfRange(8, 8 + ln)
            pending = pending.copyOfRange(8 + ln, pending.size)
            var text: ByteArray? = null
            if (enc == 0x31) {
                for (k in keys) {
                    val cand = XiaoyiCrypto.aesDecryptTolerant(k.first, k.second, body)
                    if (cand != null) {
                        text = cand
                        break
                    }
                }
            } else {
                text = body
            }
            val jsonText = text?.toString(Charsets.UTF_8)?.trim()?.trimEnd('\u0000')
            if (jsonText.isNullOrBlank()) continue
            val obj = runCatching { JSONObject(jsonText) }.getOrNull() ?: continue
            val b = obj.optJSONObject("BODY")
            if (b != null) {
                val ek = b.optString("EncKey")
                val iv = b.optString("EncLoad")
                if (ek.isNotBlank() && iv.isNotBlank()) {
                    val kb = ek.toByteArray(Charsets.US_ASCII).let { if (it.size > 16) it.copyOf(16) else it }
                    val vb = iv.toByteArray(Charsets.US_ASCII).let { if (it.size > 16) it.copyOf(16) else it }
                    if (kb.size == 16 && vb.size == 16 && keys.none { it.first.contentEquals(kb) && it.second.contentEquals(vb) }) {
                        keys.add(kb to vb)
                        DiagLog.i(TAG, "[小翼] 信令密钥已轮换（累计 ${keys.size} 组）")
                    }
                }
            }
            out.add(obj)
        }
        return out
    }
}

/** TURN/ICE 协议与打洞辅助（移植自 live_pull2.py / live_pull3.py / ice_agent.py）。 */
private object XiaoyiPunch {

    /** 对 TURN 服务器发起分配并返回中继状态。 */
    fun allocateFull(udp: DatagramSocket, turn: String, username: String): TurnState {
        val hp = turn.split(":")
        val host = hp[0]
        val port = hp[1].toInt()
        val addr = InetAddress.getByName(host)
        val target = InetAddress.getByName(host) to port
        udp.soTimeout = 6000
        val req1 = XiaoyiStun.buildOld(0x0003, listOf(0x0019 to byteArrayOf(0x11, 0, 0, 0)))
        udp.send(DatagramPacket(req1, req1.size, target.first, target.second))
        val d1 = recvUdp(udp, 2048)
        val a1 = XiaoyiStun.parseAttrs(d1)
        val realm = a1[0x0014] ?: "user".toByteArray(Charsets.UTF_8)
        val nonce = a1[0x0015] ?: ByteArray(0)
        val key = XiaoyiCrypto.md5Bytes("$username:${String(realm, Charsets.UTF_8)}:${XiaoyiCfg.TURN_PASS}")
        val attrs2 = listOf(
            0x0019 to byteArrayOf(0x11, 0, 0, 0),
            0x0006 to username.toByteArray(Charsets.UTF_8),
            0x0014 to realm,
            0x0015 to nonce,
            0x000D to XiaoyiCrypto.u32(600),
        )
        val req2 = XiaoyiStun.buildOld(0x0003, attrs2, miKey = key)
        udp.send(DatagramPacket(req2, req2.size, target.first, target.second))
        val d2 = recvUdp(udp, 2048)
        val a2 = XiaoyiStun.parseAttrs(d2)
        val relay = a2[0x0016]?.let { XiaoyiStun.decXorAddr(it) }
            ?: throw IllegalStateException("小翼 TURN Allocate 失败（无 XOR-RELAYED-ADDRESS）")
        DiagLog.i(TAG, "[小翼] ④ TURN 分配成功：realm=${String(realm, Charsets.UTF_8)} relay=${relay.first}:${relay.second}")
        return TurnState(relay, realm, nonce, key, target.first.hostAddress!! to target.second)
    }

    /** STUN Binding 获取 srflx 公网映射地址。 */
    fun stunSrflx(udp: DatagramSocket, stunUrl: String): Pair<String, Int>? {
        return try {
            val hp = stunUrl.split(":")
            val target = InetAddress.getByName(hp[0]) to hp[1].toInt()
            val msg = XiaoyiStun.buildOld(0x0001, emptyList())
            udp.send(DatagramPacket(msg, msg.size, target.first, target.second))
            val d = recvUdp(udp, 2048)
            val attrs = XiaoyiStun.parseAttrs(d)
            attrs[0x0020]?.let { XiaoyiStun.decXorAddr(it) }
        } catch (e: Exception) {
            DiagLog.w(TAG, "[小翼] STUN Binding 失败（忽略 srflx）：${e.message}")
            null
        }
    }

    /** 为本机 UDP 套接字探测到目标主机的本地 IP。 */
    fun localIpOf(peerHost: String): String {
        return try {
            DatagramSocket().use { s ->
                s.connect(InetSocketAddress(peerHost, 9000))
                s.localAddress.hostAddress ?: "127.0.0.1"
            }
        } catch (e: Exception) {
            "127.0.0.1"
        }
    }

    /** 批量创建 TURN Permission（对齐 live_pull3.create_permissions）。 */
    fun createPermissions(udp: DatagramSocket, st: TurnState, user: String, ips: List<String>) {
        val distinct = ips.distinct()
        if (distinct.isEmpty()) return
        for (ip in distinct) {
            val ipb = ip.split(".").map { it.toInt().toByte() }.toByteArray()
            val magic = XiaoyiCrypto.u32(XiaoyiStun.MAGIC.toLong())
            val xorIp = ByteArray(4) { i -> (ipb[i].toInt() xor (magic[i].toInt() and 0xFF)).toByte() }
            val peerAttr = byteArrayOf(0, 1, 0, 0) + xorIp
            val attrs = listOf(
                0x0012 to peerAttr,
                0x0006 to user.toByteArray(Charsets.UTF_8),
                0x0014 to st.realm,
                0x0015 to st.nonce,
            )
            val pkt = XiaoyiStun.buildOld(0x0008, attrs, miKey = st.key)
            udp.send(DatagramPacket(pkt, pkt.size, InetAddress.getByName(st.addr.first), st.addr.second))
        }
        val oldTimeout = udp.soTimeout
        udp.soTimeout = 600
        var got = 0
        while (got < distinct.size) {
            try {
                recvUdp(udp, 2048)
                got++
            } catch (e: SocketTimeoutException) {
                break
            }
        }
        udp.soTimeout = oldTimeout
        DiagLog.i(TAG, "[小翼] ③ 已创建 TURN permission ${distinct.size} 个（收到响应 $got）")
    }

    /** 直接接收一个 UDP 报文（返回数据字节）。 */
    fun recvUdp(udp: DatagramSocket, maxLen: Int): ByteArray {
        val dp = DatagramPacket(ByteArray(maxLen), maxLen)
        udp.receive(dp)
        return dp.data.copyOf(dp.length)
    }

    /** 向设备所有候选发载荷（TURN 指示 + 首候选直连）。 */
    fun sendPath(udp: DatagramSocket, st: TurnState, cands: List<Pair<String, Int>>, payload: ByteArray) {
        for (c in cands) {
            runCatching { XiaoyiStun.sendIndication(udp, st, c, payload) }
        }
        cands.firstOrNull()?.let { c ->
            runCatching {
                udp.send(DatagramPacket(payload, payload.size, InetAddress.getByName(c.first), c.second))
            }
        }
    }

    /** 构造 2312 媒体请求帧（AES-CBC-PKCS7 加密 JSON）。 */
    fun build2312(mkey: ByteArray, miv: ByteArray, seqid: String): ByteArray {
        val plain = JSONObject().apply {
            put("METHOD", "2312")
            put("SEQID", seqid)
            put(
                "BODY",
                JSONObject()
                    .put("ChannelID", "1")
                    .put("CamID", "0")
                    .put("StreamID", "0")
                    .put("AudioID", "1")
                    .put("VideoDecSpt", "38"),
            )
        }.toString().toByteArray(Charsets.UTF_8)
        val enc = XiaoyiCrypto.aesEncryptPkcs7(mkey, miv, plain)
        val head = byteArrayOf(0x23, 0x24, 0x23, 0x12) + XiaoyiCrypto.u16(enc.size) +
            byteArrayOf(0x31, 0x00)
        return head + enc
    }

    /** 构造心跳帧（0000 seq）。 */
    fun buildKeepalive(seq: Int): ByteArray =
        byteArrayOf(0x23, 0x24, 0x00, 0x00, 0x00, 0x04, 0x00, seq.toByte(), 0x00, 0x01, 0x00, 0x00)

    /** 构造 SDP offer（中继优先，对齐 live_offer3.build_offer）。 */
    fun buildOffer(
        localIp: String,
        localPort: Int,
        srflx: Pair<String, Int>?,
        relay: Pair<String, Int>,
        ufrag: String,
        pwd: String,
    ): String {
        val random = SecureRandom().nextInt(50000) + 10000
        val lines = mutableListOf(
            "v=1",
            "o=cnt-id $random 1 nat 100 ipv 1",
            "s=ice ptp",
            "t=0",
            "p=method 1 ports 5000 per 10 interval 20.000",
            "a=ice-ufrag:$ufrag",
            "a=ice-pwd:$pwd",
            "m=audio ${relay.second} RTP/AVP 0",
            "c=IN IP4 ${relay.first}",
        )
        if (srflx != null) {
            lines.add("a=candidate:S${hexIp(srflx.first)} 1 UDP 1694498815 ${srflx.first} ${srflx.second} typ srflx")
        }
        lines.add("a=candidate:H${hexIp(localIp)} 1 UDP 2130706431 $localIp $localPort typ host")
        lines.add("a=candidate:R${hexIp(relay.first)} 1 UDP 16777215 ${relay.first} ${relay.second} typ relay")
        return lines.joinToString("\n") + "\n"
    }

    /** IP 四段转 8 位十六进制。 */
    private fun hexIp(ip: String): String =
        ip.split(".").joinToString("") { String.format("%02x", it.toInt() and 0xFF) }

    /** ICE 打洞：持续发检查直到收到对端检查/响应（最多 8 秒）。 */
    fun icePunch(
        udp: DatagramSocket,
        st: TurnState,
        localUfrag: String,
        localPwd: String,
        devUfrag: String,
        devPwd: String,
        devCands: List<Pair<String, Int>>,
        turnUser: String,
    ): Boolean {
        if (devCands.isEmpty()) return false
        val username = "$devUfrag:$localUfrag"
        val tie = SecureRandom().nextLong()
        val permitted = devCands.map { it.first }.toMutableSet()
        var connected = false
        var connectedAt = 0L
        val t0 = System.currentTimeMillis()
        var lastCheck = 0L
        udp.soTimeout = 50
        DiagLog.i(TAG, "[小翼] ⑤ ICE 打洞开始：USERNAME=$username 设备候选=${devCands.joinToString { "${it.first}:${it.second}" }}")
        while (System.currentTimeMillis() - t0 < 8000) {
            val now = System.currentTimeMillis()
            if (now - lastCheck > 120) {
                lastCheck = now
                val chk = XiaoyiStun.buildCheck(username, devPwd.toByteArray(Charsets.UTF_8), tie, connected)
                sendPath(udp, st, devCands, chk)
            }
            try {
                while (true) {
                    val dp = DatagramPacket(ByteArray(4096), 4096)
                    udp.receive(dp)
                    val data = dp.data.copyOf(dp.length)
                    val inner = XiaoyiStun.unwrapIndication(data)
                    val viaRelay = inner.isNotEmpty()
                    val pkt = if (viaRelay) inner else data
                    if (pkt.size < 20 || (pkt[0].toInt() and 0xC0) != 0) continue
                    val peer = if (viaRelay) XiaoyiStun.indicationPeer(data) else (dp.address.hostAddress to dp.port)
                    if (peer == null) continue
                    val info = XiaoyiStun.parse(pkt) ?: continue
                    if (viaRelay && peer.first !in permitted) {
                        createPermissions(udp, st, turnUser, listOf(peer.first))
                        permitted.add(peer.first)
                    }
                    if (info.type == 0x0001) {
                        val resp = XiaoyiStun.buildResp(
                            info.txid, peer,
                            localPwd.toByteArray(Charsets.UTF_8),
                        )
                        if (viaRelay) {
                            XiaoyiStun.sendIndication(udp, st, peer, resp)
                        } else {
                            udp.send(DatagramPacket(resp, resp.size, InetAddress.getByName(peer.first), peer.second))
                        }
                        if (!connected) DiagLog.i(TAG, "[小翼] ⑤ 收到对端 ICE 检查（路径=${if (viaRelay) "中继" else "直连"}），已回应")
                        connected = true
                        connectedAt = now
                    } else if (info.type == 0x0101) {
                        if (!connected) DiagLog.i(TAG, "[小翼] ⑤ 收到 ICE Binding 响应（路径=${if (viaRelay) "中继" else "直连"}）")
                        connected = true
                        connectedAt = now
                    }
                }
            } catch (e: SocketTimeoutException) {
                // 50ms 无包，继续循环
            } catch (e: Exception) {
                DiagLog.w(TAG, "[小翼] ICE 收包异常：${e.message}")
            }
            if (connected && connectedAt > 0 && now - connectedAt > 400) break
        }
        DiagLog.i(TAG, "[小翼] ⑤ ICE 打洞结束 connected=$connected（耗时 ${System.currentTimeMillis() - t0}ms）")
        return connected
    }
}

/** 5010 媒体帧解析器（逐条移植 media_demux.MediaParser）。 */
private class XiaoyiMediaParser(
    private val onVideo: (ByteArray) -> Unit,
    private val onAudio: (ByteArray) -> Unit,
) {

    private var key = ByteArray(0)
    private var iv = ByteArray(0)
    private val psCache = mutableMapOf<Int, ByteArray>()
    private var psSent = false
    private var vStarted = false
    private var idrSeen = 0
    private val stats = mutableMapOf<String, Int>()

    private val tHeads = listOf(byteArrayOf(0x0A, 0x01), byteArrayOf(0x0F, 0x01))
    private val tConts = listOf(byteArrayOf(0x00, 0x01), byteArrayOf(0x05, 0x01))
    private val tPs = listOf(byteArrayOf(0x1B, 0x01), byteArrayOf(0x13, 0x01))
    private val tAudio = byteArrayOf(0x1F, 0x02)
    private val tIdr = listOf(byteArrayOf(0x12, 0x01), byteArrayOf(0x12, 0x06))

    /** 绑定本场 6424 媒体密钥并重置 GOP 对齐状态。 */
    fun setKeys(k: ByteArray, v: ByteArray) {
        key = k
        iv = v
        psCache.clear()
        psSent = false
        vStarted = false
        idrSeen = 0
    }

    private fun count(name: String) {
        stats[name] = (stats[name] ?: 0) + 1
    }

    private fun startsWith(b: ByteArray, prefix: ByteArray): Boolean {
        if (b.size < prefix.size) return false
        for (i in prefix.indices) if (b[i] != prefix[i]) return false
        return true
    }

    /** 处理一帧完整 2324/5010 媒体包。 */
    fun feed(raw: ByteArray) {
        if (raw.size < 8 || raw[0] != 0x23.toByte() || raw[1] != 0x24.toByte() ||
            raw[2] != 0x50.toByte() || raw[3] != 0x10.toByte()
        ) {
            return
        }
        val ln = XiaoyiCrypto.readU16(raw, 4)
        val enc = raw[6].toInt() and 0xFF
        val bodyEnd = minOf(8 + ln, raw.size)
        if (bodyEnd - 8 < 8) return
        val body = raw.copyOfRange(8, bodyEnd)
        if (enc == 0x31) {
            val head: ByteArray
            val tail: ByteArray
            if (body.size > 32) {
                head = XiaoyiCrypto.decryptPrefix(body, key, iv, 32)
                tail = body.copyOfRange(32, body.size)
            } else {
                val n = body.size - body.size % 16
                head = XiaoyiCrypto.decryptPrefix(body, key, iv, n)
                tail = body.copyOfRange(n, body.size)
            }
            if (head.size < 6 || head[0] != 0x00.toByte() || head[1] != 0x01.toByte()) {
                count("解密失败")
                return
            }
            val typ = head.copyOfRange(4, 6)
            val full = head + tail
            when {
                typ.contentEquals(tAudio) -> {
                    val audio = (head.copyOfRange(14, head.size) + tail)
                    onAudio(audio.copyOf(minOf(320, audio.size)))
                }
                tPs.any { typ.contentEquals(it) } -> {
                    val idx = indexOfStartCode(full)
                    if (idx >= 0 && idx + 4 < full.size) {
                        val nal = ((full[idx + 4].toInt() and 0xFF) shr 1) and 0x3F
                        psCache[nal] = full.copyOfRange(idx, full.size)
                    }
                    count("参数集")
                }
                else -> {
                    if (!vStarted) {
                        if (tIdr.any { typ.contentEquals(it) }) idrSeen++
                        if (idrSeen < 1) {
                            count("等I帧丢弃")
                            return
                        }
                        vStarted = true
                        DiagLog.i(TAG, "[小翼] 已对齐首个 I 帧，开始输出视频")
                    }
                    flushPs()
                    if (full.size > 6) onVideo(full.copyOfRange(6, full.size))
                }
            }
        } else {
            val typ = body.copyOfRange(4, 6)
            when {
                typ.contentEquals(tAudio) -> {
                    val end = minOf(14 + 320, body.size)
                    if (end > 14) onAudio(body.copyOfRange(14, end))
                }
                tHeads.any { typ.contentEquals(it) } && ln > 20 -> {
                    if (!vStarted) {
                        count("等I帧丢弃")
                        return
                    }
                    flushPs()
                    if (body.size > 14) onVideo(body.copyOfRange(14, body.size))
                }
                tConts.any { typ.contentEquals(it) } -> {
                    if (!vStarted) {
                        count("等I帧丢弃")
                        return
                    }
                    flushPs()
                    if (body.size > 6) onVideo(body.copyOfRange(6, body.size))
                }
                tPs.any { typ.contentEquals(it) } -> {
                    val idx = indexOfStartCode(body)
                    if (idx >= 0 && idx + 4 < body.size) {
                        val nal = ((body[idx + 4].toInt() and 0xFF) shr 1) and 0x3F
                        psCache[nal] = body.copyOfRange(idx, body.size)
                        count("参数集")
                    }
                }
                else -> count("未识别")
            }
        }
    }

    /** 查找 AnnexB 起始码。 */
    private fun indexOfStartCode(b: ByteArray): Int {
        var i = 0
        while (i + 3 < b.size) {
            if (b[i] == 0.toByte() && b[i + 1] == 0.toByte() && b[i + 2] == 0.toByte() && b[i + 3] == 1.toByte()) {
                return i
            }
            i++
        }
        return -1
    }

    /** 按 VPS→SPS→PPS 顺序补发参数集。 */
    private fun flushPs() {
        if (psSent || psCache.isEmpty()) return
        for (nal in listOf(32, 33, 34)) {
            psCache[nal]?.let { onVideo(it) }
        }
        psSent = true
        count("参数集下发")
        DiagLog.i(TAG, "[小翼] 已按 VPS→SPS→PPS 顺序下发参数集")
    }

    /** 输出解析统计。 */
    fun statsText(): String = stats.entries.joinToString("、") { "${it.key}=${it.value}" }
}

/**
 * HEVC AnnexB 访问单元组装器：把零散 NAL 切片聚合成完整 AU 再写入 TS 复用器。
 */
private class HevcAuAssembler(private val onAu: (ByteArray, Boolean) -> Unit) {

    private var raw = ByteArray(0)
    private val au = ByteArrayOutputStream()
    private var hasVcl = false
    private var isKey = false

    /** 喂入一段 AnnexB 字节流（可能含多 NAL 或半截 NAL）。 */
    fun feed(data: ByteArray) {
        raw += data
        var pos = 0
        while (true) {
            val cur = findStartCode(raw, pos) ?: run {
                raw = if (pos >= raw.size) ByteArray(0) else raw.copyOfRange(pos, raw.size)
                return
            }
            val next = findStartCode(raw, cur.first + cur.second)
            if (next == null) {
                // 保留当前起始码及未完整 NAL 等待下次拼接
                raw = if (cur.first >= raw.size) ByteArray(0) else raw.copyOfRange(cur.first, raw.size)
                return
            }
            val nal = raw.copyOfRange(cur.first + cur.second, next.first)
            processNal(nal)
            pos = next.first
        }
    }

    /** 查找 AnnexB 起始码，返回 (位置, 长度 3/4)。 */
    private fun findStartCode(b: ByteArray, from: Int): Pair<Int, Int>? {
        var i = from
        while (i + 3 <= b.size) {
            if (b[i] == 0.toByte() && b[i + 1] == 0.toByte()) {
                if (i + 4 <= b.size && b[i + 2] == 0.toByte() && b[i + 3] == 1.toByte()) return i to 4
                if (b[i + 2] == 1.toByte()) return i to 3
            }
            i++
        }
        return null
    }

    /** 按 NAL 类型切分访问单元（新帧首片/参数集/AUD 触发上一 AU 刷新）。 */
    private fun processNal(nal: ByteArray) {
        if (nal.size < 2) return
        val type = ((nal[0].toInt() and 0xFF) shr 1) and 0x3F
        val isVcl = type <= 31
        val firstSlice = isVcl && nal.size > 2 && (nal[2].toInt() and 0x80) != 0
        val isPsOrAud = type in 32..35
        if ((firstSlice || isPsOrAud) && hasVcl) {
            flush()
        }
        au.write(byteArrayOf(0, 0, 0, 1))
        au.write(nal)
        if (isVcl) {
            hasVcl = true
            if (type in 16..23) isKey = true
        }
    }

    /** 刷出当前访问单元。 */
    fun flush() {
        if (au.size() == 0) return
        val bytes = au.toByteArray()
        val key = isKey
        au.reset()
        hasVcl = false
        isKey = false
        onAu(bytes, key)
    }

    /** 收尾刷新。 */
    fun close() {
        flush()
    }
}

/**
 * 小翼管家实时直播会话：自签注册→信令 6213→P2P/TURN→6422/6424→ICE 打洞→5010 媒体解密
 * → H.265 AnnexB + G.711A → 本地 MPEG-TS HTTP（ExoPlayer 播放）。
 */
class XiaoyiLiveSession(private val context: Context, private val device: AggDevice) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val muxer = GstTsMuxer(buffer)
    private val recorder = LiveFrameRecorder(videoH264 = false)
    private var encoder: GstAudioEncoder? = null
    @Volatile
    private var stopped = false
    private var udp: DatagramSocket? = null
    private var sigSock: Socket? = null
    private var streamThread: Thread? = null
    private var rxThread: Thread? = null
    private var turn: TurnState? = null
    private var devCands: List<Pair<String, Int>> = emptyList()
    private var mkey = ByteArray(0)
    private var miv = ByteArray(0)
    private var xiaoyiCid = ""
    @Volatile
    private var ptzReady = false
    private val ptzLock = Any()
    private var ptzSeq = 210000

    private fun randomPwd(len: Int): String = XiaoyiCrypto.randomHex(len)

    /** 同步建立小翼直播会话（注册→信令→TURN→ICE 打洞），启动本地 TS 服务后返回播放地址。 */
    fun start(): String {
        try {
            // ehomeToken 改为自动维护：临期自动走 189 refreshToken/账密登录续期
            val ehomeToken = XiaoyiAuth.ensureToken(context)
            DiagLog.i(
                TAG,
                "[小翼] ehomeToken 就绪：前缀=${ehomeToken.take(8)}… 到期=${XiaoyiAuth.expireAt(context)}",
            )
            val did = device.deviceId
            DiagLog.i(TAG, "[小翼] 开始建立直播会话：${device.name}（DID=$did）")
            val reg = XiaoyiCloud.appRegister(ehomeToken)
            val cid = reg.optString("ClientID")
            xiaoyiCid = cid
            val clientToken = reg.optString("ClientToken")
            val skey = reg.optString("SignalingEncKey").toByteArray(Charsets.US_ASCII)
            val sload = reg.optString("SignalingEncLoad").toByteArray(Charsets.US_ASCII)
            val sigAddr = reg.optString("SignalingAddr")
            val p2p = XiaoyiCloud.p2pConnect(ehomeToken, cid, did)
            val didUsed = did

            val hp = sigAddr.split(":")
            val sig = Socket()
            sig.connect(InetSocketAddress(hp[0], hp[1].toInt()), 8000)
            sig.soTimeout = 4000
            sigSock = sig
            val keys = mutableListOf(skey to sload)
            val signaling = XiaoyiSignaling(sig, keys)
            val loginJson = JSONObject().apply {
                put("METHOD", "6213")
                put("SEQID", "700000")
                put("BODY", JSONObject().put("ClientID", cid).put("ClientToken", clientToken))
            }.toString()
            signaling.sendEncrypted(0x62, 0x13, loginJson)
            val ans6214 = signaling.waitMethod("6214", 5000)
                ?: throw IllegalStateException("小翼 6213 信令登录失败（无 6214 应答）")
            DiagLog.i(TAG, "[小翼] ② 6213 信令登录成功")

            val udpSock = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(0))
                runCatching { receiveBufferSize = 8 * 1024 * 1024 }
            }
            udp = udpSock
            val turnUrl = p2p.optString("TurnUrl")
            val turnUser = p2p.optString("TurnUsername")
            val stunUrl = p2p.optString("StunUrl").ifBlank { turnUrl }
            val st = XiaoyiPunch.allocateFull(udpSock, turnUrl, turnUser)
            turn = st
            val srflx = XiaoyiPunch.stunSrflx(udpSock, stunUrl)
            val localIp = XiaoyiPunch.localIpOf(turnUrl.substringBefore(":"))
            val localPort = udpSock.localPort
            val ufrag = XiaoyiCrypto.randomHex(8)
            val pwd = randomPwd(22)
            val offerSdp = XiaoyiPunch.buildOffer(localIp, localPort, srflx, st.relay, ufrag, pwd)
            val offer = JSONObject().apply {
                put("METHOD", "6422")
                put("SEQID", "700001")
                put("FROM", JSONObject().put("ClientID", cid))
                put("TO", JSONObject().put("DID", didUsed))
                put("BODY", JSONObject().put("Type", "1").put("SDP", offerSdp))
            }.toString()
            signaling.sendEncrypted(0x64, 0x22, offer)
            val ans6424 = signaling.waitMethod("6424", 10000)
                ?: throw IllegalStateException("小翼 6422 未收到 6424 应答")
            val body = ans6424.optJSONObject("BODY") ?: throw IllegalStateException("小翼 6424 响应缺 BODY")
            mkey = body.optString("EncKey").toByteArray(Charsets.US_ASCII).let { if (it.size > 16) it.copyOf(16) else it }
            miv = body.optString("EncLoad").toByteArray(Charsets.US_ASCII).let { if (it.size > 16) it.copyOf(16) else it }
            if (mkey.size < 16 || miv.size < 16) throw IllegalStateException("小翼 6424 媒体密钥缺失")
            var devUfrag = ""
            var devPwd = ""
            val cands = mutableListOf<Pair<String, Int>>()
            body.optString("SDP").lineSequence().forEach { line ->
                when {
                    line.startsWith("a=ice-ufrag:") -> devUfrag = line.substringAfter(":").trim()
                    line.startsWith("a=ice-pwd:") -> devPwd = line.substringAfter(":").trim()
                    line.startsWith("a=candidate:") -> {
                        val parts = line.substringAfter(":").trim().split(Regex("\\s+"))
                        if (parts.size >= 6) {
                            val ip = parts[4]
                            val port = parts[5].toIntOrNull() ?: 0
                            if (ip.isNotBlank() && port > 0) cands.add(ip to port)
                        }
                    }
                }
            }
            devCands = cands.distinct()
            DiagLog.i(
                TAG,
                "[小翼] ④ 6424 成功：设备 ufrag=$devUfrag 候选=${devCands.joinToString { "${it.first}:${it.second}" }}",
            )
            if (devUfrag.isBlank() || devPwd.isBlank() || devCands.isEmpty()) {
                throw IllegalStateException("小翼 6424 设备 SDP 缺少 ICE 参数")
            }
            XiaoyiPunch.createPermissions(udpSock, st, turnUser, devCands.map { it.first })
            val ack = JSONObject().apply {
                put("METHOD", "6425")
                put("SEQID", "1")
                put("FROM", JSONObject().put("ClientID", cid))
                put("TO", JSONObject().put("DID", didUsed))
                put("CODE", "0")
            }.toString()
            signaling.sendEncrypted(0x64, 0x25, ack)

            val connected = XiaoyiPunch.icePunch(
                udpSock, st, ufrag, pwd, devUfrag, devPwd, devCands, turnUser,
            )
            if (!connected) throw IllegalStateException("小翼 ICE 打洞失败（8 秒内未连通）")
            // ICE 连通且媒体密钥/候选就绪后允许发送 3428 云台控制帧
            ptzReady = true

            val enc = GstAudioEncoder(muxer)
            enc.onAdts = { base, idx, adts -> recorder.onAudioAdts(base + idx * 128L, adts) }
            if (enc.start()) {
                encoder = enc
                muxer.audioEnabled = true
            } else {
                muxer.audioEnabled = false
            }
            val port = server.start()
            val url = "http://127.0.0.1:$port/live.ts"
            DiagLog.i(TAG, "[小翼] 本地 TS 播放地址：$url")
            streamThread = Thread({ streamLoop(udpSock, st, ufrag, pwd, devUfrag, devCands, turnUser) }, "xiaoyi-live").apply {
                isDaemon = true
                start()
            }
            return url
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    /** 收流主循环：独立收包线程 + 心跳/2312 保活 + 媒体解析入 TS。 */
    private fun streamLoop(
        udpSock: DatagramSocket,
        st: TurnState,
        localUfrag: String,
        localPwd: String,
        devUfrag: String,
        cands: List<Pair<String, Int>>,
        turnUser: String,
    ) {
        val assembler = HevcAuAssembler { au, key ->
            val ts = elapsedMs()
            muxer.writeVideo(au, ts, key)
            recorder.onVideoFrame(au, ts, key)
        }
        val parser = XiaoyiMediaParser(
            onVideo = { data -> assembler.feed(data) },
            onAudio = { data -> if (muxer.isStarted) encoder?.feed(data, elapsedMs()) },
        )
        parser.setKeys(mkey, miv)

        val queue = LinkedBlockingQueue<ByteArray>(2000)
        var acked = false
        var got2313 = false
        var rxStopped = false
        var dropped = 0
        var lastData = System.currentTimeMillis()
        var lastMedia = lastData
        val rx = Thread({
            while (!rxStopped && !stopped) {
                try {
                    val dp = DatagramPacket(ByteArray(4096), 4096)
                    udpSock.receive(dp)
                    val data = dp.data.copyOf(dp.length)
                    val inner = XiaoyiStun.unwrapIndication(data)
                    val pkt = if (inner.isNotEmpty()) inner else data
                    if (pkt.size < 4 || pkt[0] != 0x23.toByte() || pkt[1] != 0x24.toByte()) continue
                    lastData = System.currentTimeMillis()
                    val t = XiaoyiCrypto.readU16(pkt, 2)
                    if (t == 0x5010) lastMedia = System.currentTimeMillis()
                    if (t == 0xFFFF) acked = true
                    if (t == 0x2313) {
                        got2313 = true
                        DiagLog.i(TAG, "[小翼] ⑥ 收到 2313，设备开始推流")
                    }
                    if (!queue.offer(pkt)) dropped++
                } catch (e: SocketTimeoutException) {
                    // 继续
                } catch (e: Exception) {
                    if (!stopped) DiagLog.w(TAG, "[小翼] 收包线程异常：${e.message}")
                    break
                }
            }
        }, "xiaoyi-rx").apply {
            isDaemon = true
            start()
        }
        rxThread = rx

        var kaSeq = 1
        var lastKa = 0L
        var reqSent = 0L
        val t0 = System.currentTimeMillis()
        var frames = 0
        try {
            while (!stopped) {
                val now = System.currentTimeMillis()
                if (now - lastMedia > 20000) {
                    throw IllegalStateException("小翼连接中断（20 秒无媒体帧）")
                }
                if (now - lastKa > 5000) {
                    lastKa = now
                    val ka = XiaoyiPunch.buildKeepalive(kaSeq)
                    XiaoyiPunch.sendPath(udpSock, st, cands, ka)
                    kaSeq = (kaSeq + 1) and 0xFF
                }
                if (acked && (reqSent == 0L || now - reqSent > 60000)) {
                    reqSent = now
                    val seqid = ((now % 900000) + 100000).toString()
                    XiaoyiPunch.sendPath(udpSock, st, cands, XiaoyiPunch.build2312(mkey, miv, seqid))
                    DiagLog.i(TAG, "[小翼] ⑥ 已发送 2312 请求推流（acked=${acked} got2313=${got2313}）")
                }
                val pkt = try {
                    queue.poll(50, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    null
                }
                if (pkt == null) continue
                frames++
                parser.feed(pkt)
                if (frames % 300 == 0) {
                    DiagLog.i(
                        TAG,
                        "[小翼] 直播转发中：收包 $frames 帧（${parser.statsText()}）耗时 ${(now - t0) / 1000}s",
                    )
                }
            }
        } catch (e: Exception) {
            if (!stopped) DiagLog.e(TAG, "[小翼] 直播流异常：${e.message}", e)
        } finally {
            rxStopped = true
            runCatching { assembler.close() }
            runCatching { rx.interrupt() }
            DiagLog.i(TAG, "[小翼] 直播流结束：累计处理 $frames 包（丢包=$dropped）")
            buffer.close()
            runCatching { encoder?.stop() }
            runCatching { server.stop() }
        }
    }

    private val streamStartNs = System.nanoTime()

    /** 相对第一帧的毫秒时间戳（供 TSMuxer 统一音视频 PTS 基准）。 */
    private fun elapsedMs(): Long = (System.nanoTime() - streamStartNs) / 1_000_000L

    /** 判断会话是否属于指定设备。 */
    fun matches(deviceId: String): Boolean = device.deviceId == deviceId

    // 发送小翼云台方向命令（3428 加密帧走 TURN/直连通道）
    fun sendPtz(h: Int, v: Int): Boolean {
        /** 构造并发送小翼 3428 云台控制帧
         *
         * :param h: 水平速度（正右负左，界面固定 ±5）
         * :param v: 垂直速度（正上负下，界面固定 ±5）
         * :return: 是否已发出（会话未就绪返回 false）
         */
        if (stopped || !ptzReady) return false
        val udpSock = udp ?: return false
        val st = turn ?: return false
        val cid = xiaoyiCid
        if (cid.isBlank() || mkey.size < 16 || miv.size < 16) return false
        val control = when {
            h == 0 && v == 0 -> "0"
            kotlin.math.abs(h) >= kotlin.math.abs(v) -> if (h > 0) "4" else "3"
            else -> if (v > 0) "1" else "2"
        }
        val stop = control == "0"
        val seq: Int
        synchronized(ptzLock) {
            ptzSeq += 1
            seq = ptzSeq
            val body = JSONObject().apply {
                put("PTZType", "0")
                put("PTZControl", control)
                put("Speed", if (stop) "0" else "7")
                put("Step", if (stop) "0" else "360")
            }
            val plain = JSONObject().apply {
                put("METHOD", "3428")
                put("SEQID", seq.toString())
                put("FROM", JSONObject().put("ClientID", cid))
                put("TO", JSONObject().put("DID", device.deviceId))
                put("BODY", body)
            }.toString().toByteArray(Charsets.UTF_8)
            val enc = XiaoyiCrypto.aesEncryptPkcs7(mkey, miv, plain)
            val frame = byteArrayOf(0x23, 0x24, 0x34, 0x28) +
                XiaoyiCrypto.u16(enc.size) + byteArrayOf(0x31, 0x00) + enc
            runCatching { XiaoyiPunch.sendPath(udpSock, st, devCands, frame) }
                .onFailure {
                    DiagLog.w(TAG, "[小翼] 云台帧 3428 发送失败：${it.message}")
                    return false
                }
        }
        DiagLog.i(TAG, "[小翼] 已发送云台帧 3428 control=$control seq=$seq")
        return true
    }

    /** 判断会话是否已被取消/停止（供管理器在阻塞启动返回后校验）。 */
    fun isStopped(): Boolean = stopped

    /** 开始录像：帧级旁路写独立 TS 文件（补参数集，不与直播缓冲竞争）。 */
    fun startRecord(path: String): Boolean = recorder.start(path)

    /** 结束录像，返回原始 TS 文件路径（未在录像返回 null）。 */
    fun stopRecord(): String? = recorder.stop()

    /** 停止小翼直播会话并释放全部资源（幂等）。 */
    fun stop() {
        if (stopped) return
        stopped = true
        ptzReady = false
        runCatching { recorder.stop() }
        DiagLog.i(TAG, "[小翼] 停止直播会话：${device.name}（${device.deviceId}）")
        runCatching { udp?.close() }
        runCatching { sigSock?.close() }
        runCatching { rxThread?.interrupt() }
        runCatching { streamThread?.interrupt() }
        buffer.close()
        runCatching { encoder?.stop() }
        runCatching { server.stop() }
    }
}

/** 小翼直播会话管理器（同一时刻只保留一路）。 */
object XiaoyiLiveManager {

    private val lock = Any()
    private var session: XiaoyiLiveSession? = null

    /** 启动某设备的小翼直播会话并返回本地 TS URL（会先停掉旧会话）。 */
    fun start(context: Context, device: AggDevice): String {
        val s = XiaoyiLiveSession(context.applicationContext, device)
        val old: XiaoyiLiveSession?
        synchronized(lock) {
            old = session
            session = s
        }
        runCatching { old?.stop() }
        return try {
            val url = s.start()
            if (s.isStopped()) throw IllegalStateException("已取消")
            url
        } catch (e: Exception) {
            synchronized(lock) { if (session === s) session = null }
            runCatching { s.stop() }
            throw e
        }
    }

    /** 发送当前小翼会话的云台方向命令（仅当会话对应指定设备）。 */
    fun sendPtz(deviceId: String, h: Int, v: Int): Boolean {
        val s = synchronized(lock) { session } ?: return false
        if (!s.matches(deviceId)) return false
        return s.sendPtz(h, v)
    }

    /** 开始当前小翼直播会话录像（把本地 TS 字节旁路写入文件）。 */
    fun startRecord(path: String): Boolean {
        val s = synchronized(lock) { session } ?: return false
        return s.startRecord(path)
    }

    /** 结束当前小翼直播会话录像，返回原始 TS 文件路径。 */
    fun stopRecord(): String? {
        val s = synchronized(lock) { session } ?: return null
        return s.stopRecord()
    }

    /** 停止当前小翼直播会话。 */
    fun stop() {
        val s = synchronized(lock) {
            val cur = session
            session = null
            cur
        }
        runCatching { s?.stop() }
    }
}
