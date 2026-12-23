package my.bridge.com.paperang

import android.graphics.Bitmap

/** Protocol_02 命令字（喵喵机经典机型）。查询命令的应答命令字 = 请求命令字 + 1。 */
internal object P02 {
    const val PRINT_DATA = 0x00
    const val GET_VERSION = 0x04
    const val GET_SN = 0x0A
    const val GET_BATTERY = 0x10
    const val SET_CRC_KEY = 0x18
    const val SET_DENSITY = 0x19
    const val FEED_LINE = 0x1A
    const val SET_PAPER_TYPE = 0x2C
    const val GET_MODEL = 0x30
    const val GET_PRINTED_LINES = 0x34
    const val GET_IDLE = 0x36

    /** 标准 CRC 密钥 0x35769521（注册帧的数据域，小端）。 */
    const val CRC_KEY = 0x35769521
}

/**
 * 喵喵机 Protocol_02 帧协议 + 位图转打印数据（仅 Paperang_P1S）。
 *
 * 协议依据：作业帮喵喵机 7.61.00 静态逆向（`CommUtil.packData_02`、`HprtUtil.createPrintBitmapData`）。
 * 全部多字节字段为小端。
 */
object PaperangProtocol {

    /** P1S 打印头像素宽。 */
    const val WIDTH_PX = 384

    /** P1S 每包行数。 */
    const val LINES_PER_PACKET = 40

    /**
     * 打印结束后的走纸行数（Protocol_02）。官方 `CommUtil.getFeedLineByDevType` 对 P1 / P1S / P1L / P1X / P2L
     * 返回 262（侦察报告与参考实现写的 280 是错的）。作用是把最后一行送出出纸口。
     */
    const val FEED_LINES_02 = 262

    /**
     * 打印结束后的走纸参数（Protocol_A5）。官方 `BluetoothManager.sendPrintEnd` 在 A5 协议下调用的是不带行数的
     * `Protocol_A5.feedLine()`，参数为 0；含义以真机实测为准（见台账 §5.6）。
     */
    const val FEED_PARAM_A5 = 0

    /** SDK 默认浓度。 */
    const val DENSITY = 75

    private const val HEADER: Byte = 0x02
    private const val TAIL: Byte = 0x03

    val lineBytes: Int get() = (WIDTH_PX + 7) / 8

    val packetBytes: Int get() = lineBytes * LINES_PER_PACKET

    /**
     * 打印机的 CRC32：多项式 0xEDB88320，但初值不是全 1，而是 `0x35769521 ^ 0xFFFFFFFF = 0xCA896ADE`
     * （官方 `CRC32Util.crc32_calc(standardKey, …)`）。两种协议的帧都用它，只覆盖数据域。
     * 初值错了打印机不会报错，而是直接丢弃这一帧、不回任何字节——2026-12-22 真机零应答的根因。
     */
    fun crc32(data: ByteArray): Long {
        var c = CRC_INIT
        for (b in data) {
            c = (c ushr 8) xor CRC_TABLE[((b.toInt() xor c.toInt()) and 0xFF)]
        }
        return (c xor 0xFFFFFFFFL) and 0xFFFFFFFFL
    }

    private const val CRC_INIT = 0xCA896ADEL

    private val CRC_TABLE: LongArray = LongArray(256) { i ->
        var c = i.toLong()
        repeat(8) { c = (c ushr 1) xor (if (c and 1L != 0L) 0xEDB88320L else 0L) }
        c
    }

    /** 一帧应答：[head] 为帧头（0x02 或 0xA5）；[key] 为 02 协议的命令字或 A5 协议的子命令字；[payload] 为参数域。 */
    class Frame(val head: Int, val key: Int, val type: Int, val payload: ByteArray)

    /**
     * 按帧头算整帧长度；数据不足返回 0，帧头不认识返回 -1。
     * 02 协议：`02 | cmd | seq | len(2B 小端) | data | crc(4B) | 03`，整帧 = len + 10。
     * A5 协议：`A5 | 01 | len(2B 小端) | content | crc(4B) | 5A`，整帧 = len + 9。
     */
    fun frameLength(buf: ByteArray, offset: Int): Int {
        return when (buf[offset].toInt() and 0xFF) {
            0x02 -> {
                if (buf.size - offset < 5) return 0
                le16(buf, offset + 3) + 10
            }
            0xA5 -> {
                if (buf.size - offset < 4) return 0
                le16(buf, offset + 2) + 9
            }
            else -> -1
        }
    }

    private fun le16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun put32(b: ByteArray, off: Int, v: Long) {
        b[off] = v.toByte()
        b[off + 1] = (v shr 8).toByte()
        b[off + 2] = (v shr 16).toByte()
        b[off + 3] = (v shr 24).toByte()
    }

    /** 解析一帧完整应答（02 或 A5）。 */
    fun parse(frame: ByteArray): Frame {
        return when (frame[0].toInt() and 0xFF) {
            0x02 -> {
                val len = le16(frame, 3)
                Frame(0x02, frame[1].toInt() and 0xFF, 0, frame.copyOfRange(5, 5 + len))
            }
            0xA5 -> {
                // content = func | child | type(请求=1 / 应答=2) | paramsLen(2B 小端) | params
                val plen = le16(frame, 7)
                Frame(0xA5, frame[5].toInt() and 0xFF, frame[6].toInt() and 0xFF, frame.copyOfRange(9, 9 + plen))
            }
            else -> Frame(frame[0].toInt() and 0xFF, 0, 0, ByteArray(0))
        }
    }

    /** 打包 Protocol_A5 帧（整段 content）。 */
    fun packA5(content: ByteArray): ByteArray {
        val n = content.size
        val f = ByteArray(n + 9)
        f[0] = 0xA5.toByte()
        f[1] = 1
        f[2] = n.toByte()
        f[3] = (n shr 8).toByte()
        System.arraycopy(content, 0, f, 4, n)
        put32(f, 4 + n, crc32(content))
        f[n + 8] = 0x5A
        return f
    }

    /** 打包 Protocol_A5 命令帧：content = func | child | type(请求=1) | paramsLen(2B 小端) | params。 */
    fun packA5Cmd(func: Int, child: Int, params: ByteArray = ByteArray(0)): ByteArray {
        val content = ByteArray(5 + params.size)
        content[0] = func.toByte()
        content[1] = child.toByte()
        content[2] = 1
        content[3] = params.size.toByte()
        content[4] = (params.size shr 8).toByte()
        System.arraycopy(params, 0, content, 5, params.size)
        return packA5(content)
    }

    /**
     * A5 协议的一个打印数据包（func=5，child=27，type=1）。
     * body = seq(2B 小端，从 1 起) | len(inner)(2B 小端) | inner，
     * inner = 精度(1) | 每行字节数(2B 小端) | 横向偏移(2B 小端) | 00 | len(data)(2B 小端) | data。
     */
    fun buildA5Chunk(data: ByteArray, seq: Int): ByteArray {
        val inner = ByteArray(8 + data.size)
        inner[0] = 1
        inner[1] = lineBytes.toByte()
        inner[2] = (lineBytes shr 8).toByte()
        inner[6] = data.size.toByte()
        inner[7] = (data.size shr 8).toByte()
        System.arraycopy(data, 0, inner, 8, data.size)
        val bodyLen = 4 + inner.size
        val content = ByteArray(9 + inner.size)
        content[0] = 5
        content[1] = 0x1B
        content[2] = 1
        content[3] = bodyLen.toByte()
        content[4] = (bodyLen shr 8).toByte()
        content[5] = (seq + 1).toByte()
        content[6] = ((seq + 1) shr 8).toByte()
        content[7] = inner.size.toByte()
        content[8] = (inner.size shr 8).toByte()
        System.arraycopy(inner, 0, content, 9, inner.size)
        return packA5(content)
    }

    /**
     * A5 协议的每包字节数：不小于 `maxLen − 2 × 每行字节数` 的最小整行倍数。
     * [maxLen] 为打印机上报的单包上限（命令 1,20），上报前按 4096 估算。
     */
    fun a5ChunkBytes(maxLen: Int): Int {
        var chunk = lineBytes
        while (chunk < maxLen - 2 * lineBytes) chunk += lineBytes
        return chunk
    }

    /** 打包一帧 Protocol_02：`02 | cmd | seq | len(2B 小端) | data | crc32(4B 小端) | 03`。 */
    fun pack(cmd: Int, seq: Int = 0, data: ByteArray = byteArrayOf(1)): ByteArray {
        val len = data.size
        val frame = ByteArray(len + 10)
        frame[0] = HEADER
        frame[1] = cmd.toByte()
        frame[2] = seq.toByte()
        frame[3] = len.toByte()
        frame[4] = (len shr 8).toByte()
        System.arraycopy(data, 0, frame, 5, len)
        put32(frame, 5 + len, crc32(data))
        frame[9 + len] = TAIL
        return frame
    }

    /** 走纸帧：数据域为行数（2 字节小端）。 */
    fun packFeed(lines: Int): ByteArray =
        pack(P02.FEED_LINE, 0, byteArrayOf(lines.toByte(), (lines shr 8).toByte()))

    /**
     * 位图转 1bpp 打印数据：先缩放到打印头宽度，再二值化。
     * 黑 = 1，最高位对应最左像素，每行 [lineBytes] 字节。
     *
     * @param dither true = Floyd–Steinberg 误差扩散（照片）；false = 阈值 128（文字、线条）。
     */
    fun to1bpp(src: Bitmap, dither: Boolean): ByteArray {
        val w = WIDTH_PX
        val h = maxOf(1, (src.height.toLong() * w / src.width).toInt())
        val scaled = if (src.width == w && src.height == h) src else Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        scaled.getPixels(px, 0, w, 0, 0, w, h)

        val stride = lineBytes
        val out = ByteArray(stride * h)
        var cur = FloatArray(w)
        var nxt = FloatArray(w)
        for (x in 0 until w) cur[x] = lum(px[x])
        for (y in 0 until h) {
            val above = y + 1 < h
            if (above) java.util.Arrays.fill(nxt, 0f)
            for (x in 0 until w) {
                val old = cur[x]
                val black = old < 128f
                if (black) out[y * stride + (x shr 3)] = (out[y * stride + (x shr 3)].toInt() or (0x80 shr (x and 7))).toByte()
                if (dither) {
                    val err = old - (if (old < 128f) 0f else 255f)
                    if (x + 1 < w) cur[x + 1] += err * 7f / 16f
                    if (above) {
                        if (x > 0) nxt[x - 1] += err * 3f / 16f
                        nxt[x] += err * 5f / 16f
                        if (x + 1 < w) nxt[x + 1] += err * 1f / 16f
                    }
                }
            }
            if (above) {
                for (x in 0 until w) nxt[x] += lum(px[(y + 1) * w + x])
                val t = cur
                cur = nxt
                nxt = t
            }
        }
        return out
    }

    private fun lum(c: Int): Float {
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        return (r * 299 + g * 587 + b * 114) / 1000f
    }

    /** 把 1bpp 数据按「每包 40 行」切块，编成整页帧序列（不含走纸）。 */
    fun buildPrintFrames(data: ByteArray): List<ByteArray> {
        val frames = ArrayList<ByteArray>()
        var seq = 0
        var off = 0
        while (off < data.size) {
            val end = minOf(off + packetBytes, data.size)
            frames += pack(P02.PRINT_DATA, seq and 0xFF, data.copyOfRange(off, end))
            seq++
            off = end
        }
        return frames
    }

    fun toHex(bytes: ByteArray, max: Int = 64): String {
        val n = minOf(bytes.size, max)
        val sb = StringBuilder()
        for (i in 0 until n) {
            if (i > 0) sb.append(' ')
            sb.append(String.format("%02X", bytes[i].toInt() and 0xFF))
        }
        if (bytes.size > max) sb.append(" …")
        return sb.toString()
    }
}

/**
 * 接收端拆帧：处理粘包、半包和脏字节（照打印机侧 `Protocol.analyseData` 的做法）。
 * 同时识别 `0x02`（帧尾 03）和 `0xA5`（帧尾 5A）两种帧。
 */
internal class PaperangFrameParser {
    private val buf = java.io.ByteArrayOutputStream()

    /** 喂入新收到的字节，返回目前已完整的帧。 */
    fun feed(chunk: ByteArray): List<ByteArray> {
        buf.write(chunk)
        val b = buf.toByteArray()
        val out = ArrayList<ByteArray>()
        var i = 0
        while (true) {
            while (i < b.size && (b[i] != 0x02.toByte() && b[i] != 0xA5.toByte())) i++
            if (i >= b.size) break
            val n = PaperangProtocol.frameLength(b, i)
            if (n <= 0) break
            if (b.size - i < n) break
            val frame = b.copyOfRange(i, i + n)
            val tailOk = (frame[0] == 0x02.toByte() && frame[n - 1] == 0x03.toByte()) ||
                (frame[0] == 0xA5.toByte() && frame[n - 1] == 0x5A.toByte())
            if (tailOk) {
                out += frame
                i += n
            } else {
                // 帧尾不对：这个字节不是帧头，跳过一字节重新找
                i++
            }
        }
        buf.reset()
        if (i < b.size) buf.write(b, i, b.size - i)
        return out
    }
}
