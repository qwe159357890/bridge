package my.bridge.com.aggmonitor

import android.util.Base64
import my.bridge.com.core.common.DiagLog
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

private const val TAG = "聚合监控"

/**
 * 大华云联告警图片 DHAV/HSEncrypt 解密（纯 Kotlin 实现，无需 LCOpenSDKmd.dll）。
 *
 * 逆向结论（LCOpenSDKmd.dll 旧版头 0x95 记录 + 实测样本 double check）：
 * - 文件头：magic "DHAV"、offset12 u32 总长度、offset22 u8 扩展区长度；
 *   有效头长 = 24 + 扩展区长度，扩展区内每条记录按 8 字节对齐；
 * - 旧版 tag 0x95 记录：+2 u16 前缀明文长度、+4 u32 加密区长度；
 * - 密钥派生：h1 = MD5_HEX(SN)，h2 = MD5_HEX("HS:" + h1)，
 *   key = Base64(h2 的 ASCII 十六进制串) 前 16 个 ASCII 字符（AES-128）；
 * - 加密区 AES-128-ECB 解密（仅前 encLen 字节加密，其余为明文直存）；
 * - 明文 = 前缀段 + 解密段 + 尾部明文段；文件尾有 8 字节校验/尾缀不计入明文。
 *
 * 失败（非 DHAV/未知 tag/密钥不匹配/非 JPEG）一律返回 null，由调用方降级提示。
 */
object DahuaDhavDecrypt {

    /** 判断字节数组是否以 JPEG 魔数 FF D8 开头。 */
    fun isJpeg(data: ByteArray): Boolean =
        data.size >= 2 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()

    /**
     * 解密 DHAV 告警图片；已是明文 JPEG 则原样返回。
     *
     * @param src 下载到的原始字节
     * @param deviceSn 设备 SN（与消息 deviceId 一致）
     * @return 明文 JPEG 字节；失败返回 null
     */
    fun decrypt(src: ByteArray, deviceSn: String): ByteArray? {
        if (isJpeg(src)) return src
        if (src.size < 32) return null
        // 头魔数校验 "DHAV"
        if (src[0] != 'D'.code.toByte() || src[1] != 'H'.code.toByte() ||
            src[2] != 'A'.code.toByte() || src[3] != 'V'.code.toByte()
        ) {
            return null
        }
        val totalField = readLe32(src, 12)
        val totalLen = if (totalField in 32..src.size) totalField else src.size
        val extraLen = src[22].toInt() and 0xFF
        val headerSize = 24 + extraLen
        if (headerSize + 16 > totalLen) return null
        // 在扩展区查找旧版 tag 0x95 记录（8 字节对齐，找不到再做逐字节兜底）
        var rec = findTag95(src, 24, headerSize)
        if (rec < 0) {
            DiagLog.w(
                TAG,
                "[大华云联] 告警图片头未找到旧版 0x95 记录（扩展区 $extraLen 字节），暂不支持该加密版本",
            )
            return null
        }
        val prefixLen = readLe16(src, rec + 2)
        val encLen = readLe32(src, rec + 4)
        if (prefixLen < 0 || encLen <= 0) return null
        val cipherStart = headerSize + prefixLen
        if (cipherStart + encLen > totalLen) return null
        val key = deriveKey(deviceSn) ?: return null
        val plain = try {
            val blocks = (encLen + 15) / 16
            val padded = ByteArray(blocks * 16)
            System.arraycopy(src, cipherStart, padded, 0, encLen)
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"))
            cipher.doFinal(padded)
        } catch (e: Exception) {
            DiagLog.w(TAG, "[大华云联] 告警图片 AES 解密异常：${e.message}")
            return null
        }
        val tailStart = cipherStart + encLen
        // 文件尾 8 字节不参与明文（与 SDK 计算一致）
        val tailLen = (totalLen - tailStart - 8).coerceAtLeast(0)
        val out = ByteArray(prefixLen + encLen + tailLen)
        if (prefixLen > 0) System.arraycopy(src, headerSize, out, 0, prefixLen)
        System.arraycopy(plain, 0, out, prefixLen, encLen)
        if (tailLen > 0) System.arraycopy(src, tailStart, out, prefixLen + encLen, tailLen)
        if (!isJpeg(out)) {
            DiagLog.w(TAG, "[大华云联] 图片解密结果不是 JPEG（SN 不匹配或加密版本变化）")
            return null
        }
        return out
    }

    /** 内部：在扩展区按 8 字节步进找 tag 0x95，找不到则逐字节兜底并校验字段合理性。 */
    private fun findTag95(src: ByteArray, from: Int, end: Int): Int {
        var p = from
        while (p + 8 <= end) {
            if ((src[p].toInt() and 0xFF) == 0x95) return p
            p += 8
        }
        p = from
        while (p + 8 <= end) {
            if ((src[p].toInt() and 0xFF) == 0x95) {
                val encLen = readLe32(src, p + 4)
                if (encLen > 0 && encLen <= 16 * 1024 * 1024) return p
            }
            p += 1
        }
        return -1
    }

    /** 内部：派生 AES-128 密钥：Base64(MD5_HEX("HS:" + MD5_HEX(SN)))[:16] 的 ASCII 字节。 */
    private fun deriveKey(sn: String): ByteArray? {
        if (sn.isBlank()) return null
        return try {
            val h1 = md5Hex(sn)
            val h2 = md5Hex("HS:$h1")
            val b64 = Base64.encodeToString(h2.toByteArray(Charsets.US_ASCII), Base64.NO_WRAP)
            if (b64.length < 16) return null
            b64.substring(0, 16).toByteArray(Charsets.US_ASCII)
        } catch (e: Exception) {
            DiagLog.w(TAG, "[大华云联] 告警图片密钥派生失败：${e.message}")
            null
        }
    }

    /** 内部：MD5 十六进制小写串。 */
    private fun md5Hex(text: String): String {
        val d = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(d.size * 2)
        for (b in d) sb.append(String.format("%02x", b.toInt() and 0xFF))
        return sb.toString()
    }

    /** 内部：小端 u16。 */
    private fun readLe16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    /** 内部：小端 u32（按有符号 Int 处理，告警图片长度远小于 2GB）。 */
    private fun readLe32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
}
