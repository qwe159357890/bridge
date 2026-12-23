package my.bridge.com.paperang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 喵喵机帧层测试（Protocol_02 与 Protocol_A5）。
 *
 * 期望值按官方 APK 的算法计算：CRC32（多项式 0xEDB88320），初值 0xCA896ADE
 * （`0x35769521 ^ 0xFFFFFFFF`，对应官方 `CRC32Util.crc32_calc(standardKey, …)`），只覆盖数据域。
 *
 * 初值以 2026-12-22 真机上官方 App 收到的 22 个应答帧为准（见 `realResponseFrame_crcIsValid`）。
 * 之前按普通 CRC32（初值全 1）生成的期望值是错的：校验不对的帧打印机直接丢弃、不回任何字节。
 */
class PaperangProtocolTest {

    private fun h(s: String): ByteArray = s.split(" ").filter { it.isNotEmpty() }
        .map { it.toInt(16).toByte() }.toByteArray()

    private fun hex(b: ByteArray): String = PaperangProtocol.toHex(b, max = Int.MAX_VALUE)

    // ---------- CRC ----------

    @Test
    fun realResponseFrame_crcIsValid() {
        // 真机上官方 App 查询协议版本（1,21）时打印机回的原帧：协议版本 00.00.08
        val frame = h("A5 01 10 00 01 15 02 0B 00 01 08 00 30 30 2E 30 30 2E 30 38 AF B5 93 ED 5A")
        val content = frame.copyOfRange(4, frame.size - 5)
        val crc = PaperangProtocol.crc32(content)
        for (i in 0 until 4) {
            assertEquals(frame[frame.size - 5 + i].toInt() and 0xFF, (crc shr (8 * i)).toInt() and 0xFF)
        }
    }

    // ---------- Protocol_02 ----------

    @Test
    fun crcKeyFrame_matchesReference() {
        val f = PaperangProtocol.pack(P02.SET_CRC_KEY, 0, byteArrayOf(0x21, 0x95.toByte(), 0x76, 0x35.toByte()))
        assertEquals("02 18 00 04 00 21 95 76 35 1C DF 44 21 03", hex(f))
    }

    @Test
    fun queryFrameAndFeedFrame_matchReference() {
        assertEquals("02 0A 00 01 00 01 D0 B9 59 E9 03", hex(PaperangProtocol.pack(P02.GET_SN)))
        assertEquals("02 1A 00 02 00 18 01 6E FD 3F B8 03", hex(PaperangProtocol.packFeed(280)))
    }

    @Test
    fun fullPacketFrame_matchesReference() {
        val data = ByteArray(1920) { ((it * 7) + 3).toByte() }
        val f = PaperangProtocol.pack(P02.PRINT_DATA, 3, data)
        assertEquals(1930, f.size)
        assertEquals("02 00 03 80 07 03 0A 11", hex(f.copyOfRange(0, 8)))
        assertEquals("7C B2 2B 2A B9 03", hex(f.copyOfRange(f.size - 6, f.size)))
        val parsed = PaperangProtocol.parse(f)
        assertEquals(0x02, parsed.head)
        assertEquals(P02.PRINT_DATA, parsed.key)
        assertTrue(parsed.payload.contentEquals(data))
    }

    @Test
    fun parser_handlesPartialConcatenatedAndGarbage_02() {
        val key = h("02 18 00 04 00 21 95 76 35 1C DF 44 21 03")
        val small = h("02 0B 00 04 00 50 31 53 00 9D F9 F6 92 03")
        val big = PaperangProtocol.pack(P02.PRINT_DATA, 3, ByteArray(1920))

        val parser = PaperangFrameParser()
        // 一整帧 + 半包：只应出注册帧（命令 0x18），后半帧留在缓冲里
        val first = parser.feed(key + small.copyOfRange(0, 5))
        assertEquals(listOf(P02.SET_CRC_KEY), first.map { it[1].toInt() and 0xFF })
        // 剩余半包 + 脏字节 + 一整帧大数据帧
        val second = parser.feed(small.copyOfRange(5, small.size) + byteArrayOf(0, 0xFF.toByte()) + big)
        assertEquals(listOf(P02.GET_SN + 1, P02.PRINT_DATA), second.map { it[1].toInt() and 0xFF })
        assertEquals(listOf(small.size, big.size), second.map { it.size })
    }

    @Test
    fun buildPrintFrames_splitsByPacketAndNumbersFromZero() {
        val data = ByteArray(PaperangProtocol.packetBytes * 2 + 5) { 1 }
        val frames = PaperangProtocol.buildPrintFrames(data)
        assertEquals(3, frames.size)
        assertEquals(listOf(0, 1, 2), frames.map { it[2].toInt() })
        assertEquals(listOf(1920, 1920, 5), frames.map { it.size - 10 })
    }

    // ---------- Protocol_A5 ----------

    @Test
    fun a5CommandFrames_matchReference() {
        assertEquals("A5 01 05 00 01 15 01 00 00 41 D2 35 19 5A", hex(PaperangProtocol.packA5Cmd(1, 21)))
        assertEquals("A5 01 05 00 05 19 01 00 00 39 CB 63 A6 5A", hex(PaperangProtocol.packA5Cmd(5, 25)))
        assertEquals("A5 01 07 00 05 16 01 02 00 18 01 8F F0 A8 ED 5A", hex(PaperangProtocol.packA5Cmd(5, 22, byteArrayOf(0x18, 0x01))))
    }

    @Test
    fun a5DataChunk_matchesReference() {
        val chunk = PaperangProtocol.buildA5Chunk(byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte()), 6)
        assertEquals(
            "A5 01 15 00 05 1B 01 10 00 07 00 0C 00 01 30 00 00 00 00 04 00 DE AD BE EF 72 4C FA 9F 5A",
            hex(chunk),
        )
    }

    @Test
    fun a5ChunkBytes_isSmallestWholeLinesAboveLimit() {
        // 不小于 4096 − 2×48 = 4000 的最小 48 的倍数是 48×84 = 4032
        assertEquals(4032, PaperangProtocol.a5ChunkBytes(4096))
        // 上限很小时至少是一整行
        assertEquals(48, PaperangProtocol.a5ChunkBytes(96))
    }

    @Test
    fun parse_readsA5Response() {
        // 应答：func=1，child=8，type=2，参数长 3，内容 "P1S"
        val frame = PaperangProtocol.packA5(h("01 08 02 03 00 50 31 53"))
        val f = PaperangProtocol.parse(frame)
        assertEquals(0xA5, f.head)
        assertEquals(8, f.key)
        assertEquals(2, f.type)
        assertEquals("P1S", String(f.payload, Charsets.US_ASCII))
    }

    @Test
    fun parser_handlesBothProtocolsPartialAndGarbage() {
        val ver = h("A5 01 05 00 01 15 01 00 00 41 D2 35 19 5A")
        val key = h("02 18 00 04 00 21 95 76 35 1C DF 44 21 03")
        val parser = PaperangFrameParser()
        assertTrue(parser.feed(ver.copyOfRange(0, 3)).isEmpty())
        val frames = parser.feed(ver.copyOfRange(3, ver.size) + byteArrayOf(0, 0xFF.toByte()) + key)
        assertEquals(listOf("A5", "02"), frames.map { String.format("%02X", it[0].toInt() and 0xFF) })
        assertEquals(listOf(ver.size, key.size), frames.map { it.size })
    }

    /** 裁空白行：上下空白被裁掉只留 6 行白边，中间的空白行必须保留。 */
    @Test
    fun trimBlankRows_keepsMarginAndInnerBlank() {
        val lb = PaperangProtocol.lineBytes
        val data = ByteArray(lb * 40)
        // 第 15 行画一个黑点
        data[15 * lb] = 0x80.toByte()
        val out = PaperangProtocol.trimBlankRows(data)
        // 内容在第 15 行：上留 6 行 → 从第 9 行开始；下面留 6 行 → 到第 22 行（不含）
        assertEquals((22 - 9) * lb, out.size)
        assertTrue(out.copyOfRange(0, 6 * lb).contentEquals(ByteArray(6 * lb)))
        assertTrue(out[6 * lb].toInt() == 0x80.toByte().toInt())
        // 内容靠近顶端：白边不足时从 0 开始，不越界
        val top = ByteArray(lb * 40)
        top[2 * lb] = 0x80.toByte()
        assertEquals((9 - 0) * lb, PaperangProtocol.trimBlankRows(top).size)
        // 全空白：原样返回
        assertEquals(lb * 40, PaperangProtocol.trimBlankRows(ByteArray(lb * 40)).size)
    }
}
