package my.bridge.com.aggmonitor

import android.util.Base64
import org.bouncycastle.math.ec.rfc7748.X25519
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 聚合监控公共加解密工具（各平台协议移植共用）。
 *
 * 包含：十六进制摘要、HMAC、Base64、RFC3986 URL 编码、
 * AES（ECB 零填充 / CBC-PKCS7 / GCM / CTR / CFB128）、RSA-PKCS1v1.5、X25519 协商。
 */
object AggCrypto {

    private val random = SecureRandom()

    /** 字节数组转小写十六进制。 */
    fun hex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** 十六进制字符串转字节数组。 */
    fun unhex(s: String): ByteArray =
        s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** MD5 摘要（小写 hex）。 */
    fun md5Hex(text: String): String =
        hex(MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8)))

    /** SHA1 摘要（小写 hex）。 */
    fun sha1Hex(text: String): String =
        hex(MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8)))

    /** SHA256 摘要（小写 hex）。 */
    fun sha256Hex(text: String): String =
        hex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)))

    /** HMAC 小写十六进制。 */
    fun hmacHex(alg: String, key: ByteArray, text: String): String {
        val mac = Mac.getInstance(alg)
        mac.init(SecretKeySpec(key, alg))
        return hex(mac.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    /** HMAC-MD5。 */
    fun hmacMd5Hex(key: String, text: String): String =
        hmacHex("HmacMD5", key.toByteArray(Charsets.UTF_8), text)

    /** HMAC-SHA256（字符串密钥）。 */
    fun hmacSha256Hex(key: String, text: String): String =
        hmacHex("HmacSHA256", key.toByteArray(Charsets.UTF_8), text)

    /** HMAC-SHA256（字节密钥）。 */
    fun hmacSha256Hex(key: ByteArray, text: String): String =
        hmacHex("HmacSHA256", key, text)

    /** Base64 编码（无换行）。 */
    fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    /** Base64 解码。 */
    fun unb64(text: String): ByteArray = Base64.decode(text, Base64.DEFAULT)

    /** RFC3986 风格 URL 编码（仅保留 A-Za-z0-9-._）。 */
    fun encRfc3986(s: String): String =
        URLEncoder.encode(s, "UTF-8")
            .replace("+", "%20")
            .replace("*", "%2A")
            .replace("%7E", "~")

    /** 生成 n 位随机字符串（给定字符表）。 */
    fun randomString(n: Int, chars: String): String = buildString {
        repeat(n) { append(chars[random.nextInt(chars.length)]) }
    }

    /** 生成 16 字节随机 IV。 */
    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    /**
     * AES-128-ECB 零填充加密并输出 hex（复刻 CryptoJS ZeroPadding）。
     *
     * 注意：明文长度刚好对齐 16 字节时会额外补一整块 16 字节零（参考实现定点）。
     */
    fun aesEcbZeroHex(plain: String, key: String): String {
        val data = plain.toByteArray(Charsets.UTF_8)
        val padLen = if (data.size % 16 == 0) 16 else 16 - (data.size % 16)
        val padded = data + ByteArray(padLen)
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"))
        return hex(cipher.doFinal(padded))
    }

    /** AES-CBC / PKCS7 加密，输出小写 hex（vpaas params）。 */
    fun aesCbcPkcs7Hex(plain: String, key: ByteArray, iv: ByteArray): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return hex(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
    }

    /** AES-256-GCM 加密（返回标记 + 密文，与 reference AESGCM.encrypt 输出一致）。 */
    fun aesGcmEncrypt(key: ByteArray, nonce: ByteArray, plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return cipher.doFinal(plain)
    }

    /** AES-256-GCM 解密。 */
    fun aesGcmDecrypt(key: ByteArray, nonce: ByteArray, cipherText: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        return cipher.doFinal(cipherText)
    }

    /** AES-CTR（NoPadding）解密/加密（乔安告警截图密文）。 */
    fun aesCtr(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    /** AES-128-CFB128 加密（NoPadding，等价 Python cryptography modes.CFB；返回 IV+密文）。 */
    fun aesCfb128EncryptWithIv(key: ByteArray, iv: ByteArray, plain: ByteArray): ByteArray {
        val ecb = Cipher.getInstance("AES/ECB/NoPadding")
        val keySpec = SecretKeySpec(key, "AES")
        val out = ByteArray(iv.size + plain.size)
        System.arraycopy(iv, 0, out, 0, iv.size)
        var reg = iv.copyOf()
        var off = 0
        while (off < plain.size) {
            ecb.init(Cipher.ENCRYPT_MODE, keySpec)
            val ks = ecb.doFinal(reg)
            val n = minOf(16, plain.size - off)
            val next = ByteArray(16)
            for (i in 0 until n) {
                val c = (plain[off + i].toInt() xor ks[i].toInt()).toByte()
                out[iv.size + off + i] = c
                next[i] = c
            }
            if (n == 16) {
                reg = next
            }
            off += n
        }
        return out
    }

    /** RSA-PKCS1v1.5 加密（DER SPKI 公钥 base64，返回原始密文字节）。 */
    fun rsaPkcs1Encrypt(pubkeyB64: String, text: String): ByteArray {
        val der = Base64.decode(pubkeyB64, Base64.DEFAULT)
        val pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, pub)
        return cipher.doFinal(text.toByteArray(Charsets.UTF_8))
    }

    /** 生成 X25519 密钥对：返回 (私钥 32B, 公钥 32B)。 */
    fun x25519KeyPair(): Pair<ByteArray, ByteArray> {
        val priv = ByteArray(32)
        val pub = ByteArray(32)
        X25519.generatePrivateKey(random, priv)
        X25519.generatePublicKey(priv, 0, pub, 0)
        return priv to pub
    }

    /** X25519 协商共享密钥（32 字节）。 */
    fun x25519Agreement(priv: ByteArray, otherPub: ByteArray): ByteArray {
        val out = ByteArray(32)
        if (!X25519.calculateAgreement(priv, 0, otherPub, 0, out, 0)) {
            throw IllegalStateException("X25519 协商失败")
        }
        return out
    }
}
