package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "聚合监控[爱国者]"

/** 爱国者 PPCS 协议常量（移植自 cs2pppp_src/_protocol.py）。 */
private object WoseeCfg {
    const val MAGIC = 0xF1
    const val DIR_PORT = 32100
    const val MSG_HELLO = 0x00
    const val MSG_HELLO_ACK = 0x01
    const val MSG_P2P_REQ = 0x20
    const val MSG_P2P_REQ_ACK = 0x21
    const val MSG_PUNCH_TO = 0x40
    const val MSG_PUNCH_PKT = 0x41
    const val MSG_P2P_RDY = 0x42
    const val MSG_DRW = 0xD0
    const val MSG_DRW_ACK = 0xD1
    const val MSG_ALIVE = 0xE0
    const val MSG_ALIVE_ACK = 0xE1
    const val MSG_CLOSE = 0xF0
    const val DRW_MAGIC = 0xD1
    const val ACK_INTERVAL_MS = 20L
    const val ACK_BATCH = 17
    const val NO_VIDEO_TIMEOUT_MS = 30000L
    const val STALL_TIMEOUT_MS = 10000L
    const val PREDICT_SPAN_MAX = 64
    const val PREDICT_TRIES = 40
    const val PREDICT_STEP_MS = 250L
    const val PREDICT_DELAY_MS = 2500L
    val servers = listOf("8.133.176.72", "47.106.109.158", "8.140.211.129")
}

/** 爱国者底层工具：帧头、sockaddr、UID 打包。 */
private object WoseeCodec {

    /** 4 字节帧头 F1 | type | len(u16 BE)。 */
    fun header(type: Int, bodyLen: Int): ByteArray = byteArrayOf(
        WoseeCfg.MAGIC.toByte(), type.toByte(), ((bodyLen shr 8) and 0xFF).toByte(), (bodyLen and 0xFF).toByte(),
    )

    /** 小端 u16 写入。 */
    fun le16(v: Int): ByteArray = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())

    /** 小端 u32 写入。 */
    fun le32(v: Long): ByteArray = byteArrayOf(
        (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
        ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte(),
    )

    /** 小端 u16 读取。 */
    fun readLe16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    /** 小端 u32 读取。 */
    fun readLe32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xFF) or ((b[off + 1].toLong() and 0xFF) shl 8) or
            ((b[off + 2].toLong() and 0xFF) shl 16) or ((b[off + 3].toLong() and 0xFF) shl 24)

    /** 把设备 DID "PREFIX-serial-check" 打成 20 字节 UID。 */
    fun packUid(did: String): ByteArray {
        val parts = did.split("-")
        if (parts.size != 3) throw IllegalStateException("爱国者 DID 格式非法：$did")
        val prefix = parts[0].toByteArray(Charsets.US_ASCII).let {
            ByteArray(8).also { out -> System.arraycopy(it, 0, out, 0, minOf(8, it.size)) }
        }
        val check = parts[2].toByteArray(Charsets.US_ASCII).let {
            ByteArray(8).also { out -> System.arraycopy(it, 0, out, 0, minOf(8, it.size)) }
        }
        val serial = parts[1].toLongOrNull() ?: throw IllegalStateException("爱国者 DID 序列号非法：$did")
        val serialB = byteArrayOf(
            ((serial shr 24) and 0xFF).toByte(), ((serial shr 16) and 0xFF).toByte(),
            ((serial shr 8) and 0xFF).toByte(), (serial and 0xFF).toByte(),
        )
        return prefix + serialB + check
    }

    /** 打包 CS2 sockaddr（>H family=2 + <H port + 反向 IP + 8 字节填充）。 */
    fun packSockaddr(ip: String, port: Int): ByteArray {
        val addr = ip.split(".").map { it.toInt().toByte() }.toByteArray()
        val out = ByteArray(16)
        out[0] = 0
        out[1] = 2
        out[2] = (port and 0xFF).toByte()
        out[3] = ((port shr 8) and 0xFF).toByte()
        for (i in 0..3) out[4 + i] = addr[3 - i]
        return out
    }

    /** 解析 CS2 sockaddr。 */
    fun parseSockaddr(b: ByteArray, off: Int): Pair<String, Int> {
        if (off + 8 > b.size) return "0.0.0.0" to 0
        val port = readLe16(b, off + 2)
        val ip = (3 downTo 0).joinToString(".") { i -> (b[off + 4 + i].toInt() and 0xFF).toString() }
        return ip to port
    }
}

/** 爱国者 UDP 打洞客户端（移植自 wosee_pull.WoseeClient + wosee_udp_pull.UdpClient）。 */
private class WoseeUdpClient(private val did: String, private val pwd: String) {

    private val uid = WoseeCodec.packUid(did)
    private val sock: DatagramSocket = DatagramSocket(null).apply {
        reuseAddress = true
        bind(java.net.InetSocketAddress(0))
        runCatching { receiveBufferSize = 4 * 1024 * 1024 }
    }
    private var peer: Pair<String, Int>? = null
    private var ourWan: Pair<String, Int>? = null
    private val punchTargets = mutableListOf<Pair<String, Int>>()
    private var drwIndex = 0

    /** 发送到指定地址。 */
    private fun send(data: ByteArray, addr: Pair<String, Int>) {
        runCatching {
            sock.send(DatagramPacket(data, data.size, InetAddress.getByName(addr.first), addr.second))
        }
    }

    /** 在给定时间内收集 UDP 回包。 */
    private fun recv(timeoutMs: Long): List<Pair<ByteArray, Pair<String, Int>>> {
        val out = mutableListOf<Pair<ByteArray, Pair<String, Int>>>()
        val deadline = System.currentTimeMillis() + timeoutMs
        sock.soTimeout = 50
        while (System.currentTimeMillis() < deadline) {
            try {
                val dp = DatagramPacket(ByteArray(65535), 65535)
                sock.receive(dp)
                out.add(dp.data.copyOf(dp.length) to (dp.address.hostAddress to dp.port))
            } catch (e: SocketTimeoutException) {
                // 继续轮询
            } catch (e: Exception) {
                break
            }
        }
        return out
    }

    /** 发送打洞包（向所有目标的端口 ±3 邻域发 PUNCH_PKT）。 */
    private fun sendPunches() {
        val pkt = WoseeCodec.header(WoseeCfg.MSG_PUNCH_PKT, 20) + uid
        for ((ip, port) in punchTargets) {
            for (d in -3..3) {
                val p = port + d
                if (p in 1..65535) send(pkt, ip to p)
            }
        }
    }

    /** 成功后又发 3 次 ALIVE（App 直连后不发 P2P_RDY）。 */
    private fun aliveBurst() {
        val p = peer ?: return
        repeat(3) { send(WoseeCodec.header(WoseeCfg.MSG_ALIVE, 0), p) }
    }

    /** 锥型/顺序型对称 NAT 打洞（移植 _open_predictive）。 */
    fun open(timeoutMs: Long): Boolean {
        for (ip in WoseeCfg.servers) send(WoseeCodec.header(WoseeCfg.MSG_HELLO, 0), ip to WoseeCfg.DIR_PORT)
        val seen = linkedMapOf<String, Pair<String, Int>>()
        val helloEnd = System.currentTimeMillis() + 1500
        while (System.currentTimeMillis() < helloEnd && seen.size < WoseeCfg.servers.size) {
            for ((data, addr) in recv(300)) {
                if (data.size >= 20 && (data[0].toInt() and 0xFF) == WoseeCfg.MAGIC &&
                    (data[1].toInt() and 0xFF) == WoseeCfg.MSG_HELLO_ACK
                ) {
                    val wan = WoseeCodec.parseSockaddr(data, 4)
                    seen[addr.first] = wan
                    if (ourWan == null) lastWan = wan
                }
            }
        }
        val wan = ourWan ?: seen.values.firstOrNull() ?: return false
        ourWan = wan
        val ports = seen.values.map { it.second }.sorted()
        val symmetric = ports.distinct().size > 1
        DiagLog.i(TAG, "[爱国者] 本地 UDP 端口=${sock.localPort} 公网=${wan.first}:${wan.second} 对称NAT=$symmetric 观测端口=$ports")

        fun sendReq(port: Int) {
            val sa = WoseeCodec.packSockaddr(wan.first, port)
            val req = WoseeCodec.header(WoseeCfg.MSG_P2P_REQ, 36) + uid + sa
            for (ip in WoseeCfg.servers) send(req, ip to WoseeCfg.DIR_PORT)
        }
        sendReq(wan.second)
        val deadline = System.currentTimeMillis() + timeoutMs
        var gotTargetsAt = 0L
        var lastPunch = 0L
        var predicted = false
        var q: Int? = null
        var qSent: Int? = null
        var qEnd = 0L
        while (System.currentTimeMillis() < deadline) {
            val now = System.currentTimeMillis()
            if (punchTargets.isNotEmpty() && now - lastPunch > 250) {
                sendPunches()
                lastPunch = now
                if (gotTargetsAt == 0L) gotTargetsAt = now
            }
            if (symmetric && !predicted && gotTargetsAt > 0 && now - gotTargetsAt > WoseeCfg.PREDICT_DELAY_MS) {
                predicted = true
                if (ports.last() - ports.first() <= WoseeCfg.PREDICT_SPAN_MAX) {
                    q = ports.last() + 1
                    DiagLog.i(TAG, "[爱国者] 对称 NAT 启用端口预测：从 $q 起扫描 ${WoseeCfg.PREDICT_TRIES} 个")
                } else {
                    DiagLog.w(TAG, "[爱国者] 随机端口型对称 NAT：无法预测，直连打洞失败（需 relay 兜底）")
                    return false
                }
            }
            val curQ = q
            if (curQ != null && now >= qEnd && curQ <= ports.last() + WoseeCfg.PREDICT_TRIES) {
                sendReq(curQ)
                sendPunches()
                lastPunch = now
                qSent = curQ
                q = curQ + 1
                qEnd = now + WoseeCfg.PREDICT_STEP_MS
            }
            for ((data, addr) in recv(100)) {
                if (data.size < 2 || (data[0].toInt() and 0xFF) != WoseeCfg.MAGIC) continue
                val t = data[1].toInt() and 0xFF
                if (t == WoseeCfg.MSG_P2P_REQ_ACK && data.size >= 5) {
                    if (data[4].toInt() == 0) DiagLog.i(TAG, "[爱国者] 打洞服务返回设备在线（via ${addr.first}）")
                } else if (t == WoseeCfg.MSG_PUNCH_TO && data.size >= 20) {
                    val ep = WoseeCodec.parseSockaddr(data, 4)
                    if (ep !in punchTargets) {
                        punchTargets.add(ep)
                        DiagLog.i(TAG, "[爱国者] 收到 PUNCH_TO 目标：${ep.first}:${ep.second}")
                    }
                } else if (t == WoseeCfg.MSG_PUNCH_PKT || t == WoseeCfg.MSG_P2P_RDY ||
                    t == WoseeCfg.MSG_ALIVE || t == WoseeCfg.MSG_DRW
                ) {
                    peer = addr
                    if (qSent != null) ourWan = wan.first to qSent!!
                    DiagLog.i(
                        TAG,
                        "[爱国者] 打洞成功 peer=${addr.first}:${addr.second} type=0x${t.toString(16)}（${if (qSent != null) "端口预测 $qSent" else "常规打洞"}）",
                    )
                    aliveBurst()
                    return true
                }
            }
        }
        DiagLog.w(TAG, "[爱国者] 打洞超时 targets=${punchTargets.joinToString { "${it.first}:${it.second}" }}")
        return false
    }

    // 兼容记录 HELLO_ACK 首次 WAN
    private var lastWan: Pair<String, Int>? = null

    /** 与设备互发 HELLO/HELLO_ACK（对齐 UdpClient.hello）。 */
    fun hello(waitMs: Long = 1500): Boolean {
        val p = peer ?: return false
        send(WoseeCodec.header(WoseeCfg.MSG_HELLO, 0), p)
        val end = System.currentTimeMillis() + waitMs
        while (System.currentTimeMillis() < end) {
            for ((data, addr) in recv(300)) {
                if (data.size >= 2 && (data[0].toInt() and 0xFF) == WoseeCfg.MAGIC &&
                    (data[1].toInt() and 0xFF) == WoseeCfg.MSG_HELLO_ACK
                ) {
                    peer = addr
                    DiagLog.i(TAG, "[爱国者] 设备 HELLO_ACK ${addr.first}:${addr.second}")
                    return true
                }
            }
        }
        DiagLog.w(TAG, "[爱国者] 未收到设备 HELLO_ACK（继续尝试）")
        return false
    }

    /** 构造 DRW ch0 IOCTRL 命令帧。 */
    private fun sendIoctrl(cmd: Int, payload: ByteArray = ByteArray(0)) {
        val p = peer ?: return
        val full = ByteArray(12 + payload.size)
        full[0] = WoseeCfg.DRW_MAGIC.toByte()
        full[1] = 0x00
        full[2] = ((drwIndex shr 8) and 0xFF).toByte()
        full[3] = (drwIndex and 0xFF).toByte()
        System.arraycopy(WoseeCodec.le32(cmd.toLong()), 0, full, 4, 4)
        System.arraycopy(WoseeCodec.le32(payload.size.toLong()), 0, full, 8, 4)
        System.arraycopy(payload, 0, full, 12, payload.size)
        drwIndex = (drwIndex + 1) and 0xFFFF
        val pkt = WoseeCodec.header(WoseeCfg.MSG_DRW, full.size) + full
        send(pkt, p)
    }

    /** 32770 登录密码包：8B 零 + 48B 密码（ASCII 补零）。 */
    fun sendPassword() {
        val pwdBytes = pwd.toByteArray(Charsets.US_ASCII).let { b ->
            ByteArray(48).also { out -> System.arraycopy(b, 0, out, 0, minOf(48, b.size)) }
        }
        sendIoctrl(32770, ByteArray(8) + pwdBytes)
        DiagLog.i(TAG, "[爱国者] 已发送 32770 登录密码包")
    }

    /** 768 开声音（必须在 511 启流前发）。 */
    fun sendStartAudio() {
        sendIoctrl(768, WoseeCodec.le32(1) + WoseeCodec.le32(0))
        DiagLog.i(TAG, "[爱国者] 已发送 768 开声音")
    }

    /** 511 启流（channel=2, mode=0）。 */
    fun sendStartVideo() {
        sendIoctrl(511, WoseeCodec.le32(2) + WoseeCodec.le32(0))
        DiagLog.i(TAG, "[爱国者] 已发送 511 启流")
    }

    /** 发送 ALIVE 保活。 */
    fun sendAlive(target: Pair<String, Int>? = peer) {
        if (target != null) send(WoseeCodec.header(WoseeCfg.MSG_ALIVE, 0), target)
    }

    /** 发送 ALIVE_ACK。 */
    fun sendAliveAck(addr: Pair<String, Int>) {
        send(WoseeCodec.header(WoseeCfg.MSG_ALIVE_ACK, 0), addr)
    }

    /** 发送批量 DRW ACK（每包最多 17 个序号）。 */
    fun sendDrwAck(ch: Int, seqs: List<Int>) {
        val p = peer ?: return
        for (part in seqs.chunked(WoseeCfg.ACK_BATCH)) {
            val body = ByteArrayOutputStream()
            body.write(WoseeCfg.DRW_MAGIC)
            body.write(ch)
            body.write(0x00)
            body.write(part.size)
            for (s in part) {
                body.write((s shr 8) and 0xFF)
                body.write(s and 0xFF)
            }
            val b = body.toByteArray()
            send(WoseeCodec.header(WoseeCfg.MSG_DRW_ACK, b.size) + b, p)
        }
    }

    /** 关闭会话并向设备发送 CLOSE。 */
    fun close() {
        val p = peer
        if (p != null) send(WoseeCodec.header(WoseeCfg.MSG_CLOSE, 0), p)
        runCatching { sock.close() }
    }

    /** 对外暴露接收接口给流循环。 */
    fun receivePacket(timeoutMs: Int = 20): Pair<ByteArray, Pair<String, Int>>? {
        return try {
            sock.soTimeout = timeoutMs
            val dp = DatagramPacket(ByteArray(65535), 65535)
            sock.receive(dp)
            dp.data.copyOf(dp.length) to (dp.address.hostAddress to dp.port)
        } catch (e: SocketTimeoutException) {
            null
        } catch (e: Exception) {
            null
        }
    }

    /** 当前对端。 */
    fun getPeer(): Pair<String, Int>? = peer
}

/** 爱国者视频帧重组器（移植 wosee_udp_pull.UdpVideoFramer）。 */
private class WoseeVideoFramer(private val waitMs: Long = 1500) {

    data class Frame(val tsMs: Long, val data: ByteArray, val key: Boolean)

    private val buf = mutableMapOf<Int, Pair<ByteArray, Long>>()
    private var nextSeq: Int? = null
    private var acc = ByteArray(0)
    private var curTotal = -1
    private var curData = ByteArray(0)
    private var curSeq = 0
    private var curArrived = 0L
    private var curTs = 0L
    private var synced = false
    private var needSync = true
    private var bad = 0
    private var dropped = 0
    private var dups = 0

    private val keyNals = setOf(19, 20, 21, 32, 33, 34)
    private val head = byteArrayOf(0x50, 0x00)

    /** 喂入一条记录，返回本次完成的帧列表。 */
    fun feed(seq: Int, payload: ByteArray, now: Long): List<Frame> {
        if (buf.containsKey(seq) || (nextSeq != null && ((nextSeq!! - 1 - seq) and 0xFFFF) < 0x8000)) {
            dups++
            return emptyList()
        }
        if (nextSeq == null) nextSeq = seq
        buf[seq] = payload to now
        return drain(now)
    }

    private fun drain(now: Long): List<Frame> {
        val out = mutableListOf<Frame>()
        while (nextSeq != null && buf.containsKey(nextSeq!!)) {
            val seq = nextSeq!!
            val (payload, t) = buf.remove(seq)!!
            nextSeq = (seq + 1) and 0xFFFF
            acc = acc + payload
            out.addAll(parse(seq, t))
        }
        val ns = nextSeq
        if (buf.isNotEmpty() && ns != null && !buf.containsKey(ns)) {
            val first = buf.keys.minByOrNull { (it - ns) and 0xFFFF }
            if (first != null && now - buf.getValue(first).second > waitMs) {
                giveUp()
                out.addAll(drain(now))
            }
        }
        return out
    }

    private fun lose() {
        if (curTotal >= 0) {
            bad++
            curTotal = -1
            curData = ByteArray(0)
        }
        needSync = true
    }

    private fun findHead(b: ByteArray): Int {
        var i = indexOf(b, head, 0)
        while (i >= 0) {
            if (i + 20 <= b.size && b[i + 16] == 0.toByte() && b[i + 17] == 0.toByte() &&
                b[i + 18] == 0.toByte() && b[i + 19] == 1.toByte()
            ) {
                return i
            }
            i = indexOf(b, head, i + 1)
        }
        return -1
    }

    private fun indexOf(b: ByteArray, pat: ByteArray, from: Int): Int {
        var i = from
        while (i + pat.size <= b.size) {
            var ok = true
            for (j in pat.indices) if (b[i + j] != pat[j]) {
                ok = false
                break
            }
            if (ok) return i
            i++
        }
        return -1
    }

    private fun parse(seq: Int, now: Long): List<Frame> {
        val out = mutableListOf<Frame>()
        while (true) {
            if (needSync) {
                val i = findHead(acc)
                if (i < 0) {
                    if (acc.size > 20) acc = acc.copyOfRange(acc.size - 20, acc.size)
                    return out
                }
                acc = acc.copyOfRange(i, acc.size)
                needSync = false
            }
            if (curTotal < 0) {
                if (acc.size < 18) return out
                val isHead = acc[0] == 0x50.toByte() && acc[1] == 0x00.toByte()
                if (!isHead) {
                    val isKeyHead = acc[16] == 0x50.toByte() && acc[17] == 0x00.toByte()
                    if (!isKeyHead) {
                        lose()
                        continue
                    }
                    acc = acc.copyOfRange(16, acc.size)
                }
                val total = WoseeCodec.readLe32(acc, 8)
                if (total < 4 || total > 8 * 1024 * 1024) {
                    lose()
                    continue
                }
                curTotal = total.toInt()
                curData = ByteArray(0)
                curSeq = seq
                curArrived = now
                curTs = WoseeCodec.readLe32(acc, 12)
                acc = acc.copyOfRange(16, acc.size)
            }
            val need = curTotal - curData.size
            val take = minOf(need, acc.size)
            if (take > 0) {
                curData = curData + acc.copyOfRange(0, take)
                acc = acc.copyOfRange(take, acc.size)
            }
            if (curData.size < curTotal) return out
            out.addAll(pop())
        }
    }

    private fun pop(): List<Frame> {
        val data = curData
        curTotal = -1
        curData = ByteArray(0)
        if (data.size < 6) return emptyList()
        val nalType = ((data[4].toInt() and 0xFF) shr 1) and 0x3F
        if ((data[4] == 0x40.toByte() && data[5] == 0x01.toByte()) || nalType in keyNals) {
            synced = true
        }
        if (!synced) {
            dropped++
            return emptyList()
        }
        val key = nalType in keyNals
        return listOf(Frame(curTs, data, key))
    }

    private fun giveUp() {
        lose()
        val ns = nextSeq ?: return
        val first = buf.keys.minByOrNull { (it - ns) and 0xFFFF } ?: return
        nextSeq = first
    }

    /** 调试统计文本。 */
    fun stats(): String = "bad=$bad dropped=$dropped dups=$dups"
}

/** 爱国者音频重组器（移植 wosee_udp_pull.AudioAssembler）。 */
private class WoseeAudioAssembler(private val onBlock: (Long, ByteArray) -> Unit) {

    private val buf = mutableMapOf<Int, Pair<Long, ByteArray>>()
    private var next: Int? = null
    private var blocks = 0
    private var dups = 0
    private var lost = 0
    private val blockSize = 336
    private val mod = 256

    private fun ahead(seq: Int, ref: Int): Boolean = ((seq - ref) % mod) < mod / 2

    /** 喂入一条 ch1 记录内容（可能内含 1~2 个 336B 音频块）。 */
    fun feed(payload: ByteArray) {
        var i = 0
        while (i + blockSize <= payload.size) {
            val blk = payload.copyOfRange(i, i + blockSize)
            val seq = blk[5].toInt() and 0xFF
            val ts = WoseeCodec.readLe32(blk, 12)
            val n = WoseeCodec.readLe16(blk, 8)
            val dataLen = minOf(n, blockSize - 16)
            val data = blk.copyOfRange(16, 16 + dataLen)
            if (next != null && !ahead(seq, next!!)) {
                if (!buf.containsKey(seq)) {
                    dups++
                    i += blockSize
                    continue
                }
            }
            buf[seq] = ts to data
            if (next == null) next = seq
            drain()
            i += blockSize
        }
    }

    private fun drain() {
        while (next != null && buf.containsKey(next!!)) {
            val (ts, data) = buf.remove(next!!)!!
            blocks++
            onBlock(ts, data)
            next = (next!! + 1) % mod
        }
        if (buf.size >= 32) {
            val ref = next ?: return
            next = buf.keys.minByOrNull { (it - ref) % mod }
            lost++
        }
    }

    /** 统计文本。 */
    fun stats(): String = "blocks=$blocks dups=$dups lost=$lost"
}

/**
 * 爱国者实时直播会话：云端取连接密钥→UDP 打洞→32770 登录→768/511 启流→DRW 收流重组
 * → HEVC AnnexB + G.711A → 本地 MPEG-TS HTTP（ExoPlayer 播放）。
 */
class WoseeLiveSession(private val context: Context, private val device: AggDevice) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val muxer = GstTsMuxer(buffer)
    private var encoder: GstAudioEncoder? = null
    private var client: WoseeUdpClient? = null
    @Volatile
    private var stopped = false
    private var streamThread: Thread? = null

    /** 同步建立爱国者直播会话并返回本地 TS 地址。 */
    fun start(): String {
        try {
            val adapter = AggMonitorStore.adapter(AggPlatform.WOSEE) as? WoseeAdapter
                ?: throw IllegalStateException("爱国者适配器不可用")
            DiagLog.i(TAG, "[爱国者] 开始建立直播会话：${device.name}（${device.deviceId}）")
            val info = adapter.getConnectionInfo(context, device.deviceId)
            val pwd = info.optString("pwd")
            if (pwd.isBlank()) throw IllegalStateException("爱国者连接信息缺少登录密钥")
            val ppcs = info.optJSONObject("ppcs")
            val p2pid = ppcs?.optString("p2pid").orEmpty().substringBefore(",").trim()
            if (p2pid.isBlank()) throw IllegalStateException("爱国者连接信息缺少 ppcs.p2pid")
            DiagLog.i(TAG, "[爱国者] 已获取连接信息：DID=$p2pid 密钥长度=${pwd.length}")
            val c = WoseeUdpClient(p2pid, pwd)
            client = c
            if (!c.open(15000)) {
                throw IllegalStateException("爱国者 P2P 打洞失败（对称 NAT 需 relay 兜底，暂未接入）")
            }
            c.hello(1500)
            val enc = GstAudioEncoder(muxer)
            if (enc.start()) {
                encoder = enc
                muxer.audioEnabled = true
            } else {
                muxer.audioEnabled = false
            }
            val port = server.start()
            val url = "http://127.0.0.1:$port/live.ts"
            DiagLog.i(TAG, "[爱国者] 本地 TS 播放地址：$url")
            streamThread = Thread({ streamLoop(c) }, "wosee-live").apply {
                isDaemon = true
                start()
            }
            return url
        } catch (e: Exception) {
            stop()
            throw e
        }
    }

    /** 收流主循环：27ms 定时确认、保活、登录后启流、帧重组写 TS。 */
    private fun streamLoop(c: WoseeUdpClient) {
        val framer = WoseeVideoFramer()
        val audio = WoseeAudioAssembler { ts, data ->
            if (muxer.isStarted) encoder?.feed(data, ts)
        }
        val pending = mutableMapOf<Int, MutableList<Int>>()
        val start = System.currentTimeMillis()
        var lastAlive = start
        var lastAck = start
        var firstVideo = 0L
        var lastRx = start
        var loginStatus: Long? = null
        var videoPkts = 0
        var audioPkts = 0
        var ackPkts = 0
        c.sendPassword()
        try {
            while (!stopped) {
                val now = System.currentTimeMillis()
                if (firstVideo == 0L && now - start > WoseeCfg.NO_VIDEO_TIMEOUT_MS) {
                    throw IllegalStateException("爱国者登录后 30 秒仍未收到视频")
                }
                if (firstVideo != 0L && now - lastRx > WoseeCfg.STALL_TIMEOUT_MS) {
                    throw IllegalStateException("爱国者连接中断（10 秒没有收到设备数据）")
                }
                if (now - lastAlive >= 1000) {
                    lastAlive = now
                    c.sendAlive()
                }
                val needFlush = pending.values.any { it.isNotEmpty() } &&
                    (now - lastAck >= WoseeCfg.ACK_INTERVAL_MS || pending.values.any { it.size >= WoseeCfg.ACK_BATCH })
                if (needFlush) {
                    lastAck = now
                    for ((ch, seqs) in pending) {
                        if (seqs.isNotEmpty()) {
                            ackPkts += (seqs.size + WoseeCfg.ACK_BATCH - 1) / WoseeCfg.ACK_BATCH
                            c.sendDrwAck(ch, seqs.toList())
                            seqs.clear()
                        }
                    }
                }
                val pkt = c.receivePacket(20) ?: continue
                val (data, addr) = pkt
                if (data.size < 4 || (data[0].toInt() and 0xFF) != WoseeCfg.MAGIC) continue
                lastRx = System.currentTimeMillis()
                val t = data[1].toInt() and 0xFF
                when (t) {
                    WoseeCfg.MSG_ALIVE -> c.sendAliveAck(addr)
                    WoseeCfg.MSG_DRW -> {
                        val ln = ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
                        val bodyEnd = minOf(4 + ln, data.size)
                        if (bodyEnd - 4 < 4) continue
                        val body = data.copyOfRange(4, bodyEnd)
                        val ch = body[1].toInt() and 0xFF
                        val seq = ((body[2].toInt() and 0xFF) shl 8) or (body[3].toInt() and 0xFF)
                        val payload = body.copyOfRange(4, body.size)
                        pending.getOrPut(ch) { mutableListOf() }.add(seq)
                        if (ch == 2) {
                            videoPkts++
                            if (firstVideo == 0L) {
                                firstVideo = lastRx
                                DiagLog.i(TAG, "[爱国者] 收到首个视频包，开始收流")
                            }
                            for (frame in framer.feed(seq, payload, lastRx)) {
                                muxer.writeVideo(frame.data, frame.tsMs, frame.key)
                            }
                        } else if (ch == 1) {
                            audioPkts++
                            audio.feed(payload)
                        } else if (ch == 0 && loginStatus == null && payload.size >= 12 &&
                            WoseeCodec.readLe32(payload, 0) == 32771L
                        ) {
                            loginStatus = WoseeCodec.readLe32(payload, 8)
                            DiagLog.i(TAG, "[爱国者] 设备登录应答 status=$loginStatus")
                            if (loginStatus == 0L) {
                                c.sendStartAudio()
                                c.sendStartVideo()
                            } else {
                                throw IllegalStateException("爱国者设备拒绝登录（status=$loginStatus，密钥可能已轮换）")
                            }
                        }
                        if (videoPkts > 0 && videoPkts % 200 == 0 && audioPkts % 200 == 0) {
                            DiagLog.i(TAG, "[爱国者] 直播转发中：视频包 $videoPkts 音频包 $audioPkts（${framer.stats()} ${audio.stats()}）")
                        }
                    }
                    WoseeCfg.MSG_CLOSE -> {
                        DiagLog.w(TAG, "[爱国者] 设备发送 CLOSE 关闭会话")
                        throw IllegalStateException("爱国者设备关闭了会话")
                    }
                }
            }
        } catch (e: Exception) {
            if (!stopped) DiagLog.e(TAG, "[爱国者] 直播流异常：${e.message}", e)
        } finally {
            runCatching { c.close() }
            DiagLog.i(TAG, "[爱国者] 直播流结束：视频包 $videoPkts 音频包 $audioPkts ack包 $ackPkts")
            buffer.close()
            runCatching { encoder?.stop() }
            runCatching { server.stop() }
        }
    }

    /** 停止会话并释放资源（幂等）。 */
    fun stop() {
        if (stopped) return
        stopped = true
        DiagLog.i(TAG, "[爱国者] 停止直播会话：${device.name}（${device.deviceId}）")
        runCatching { client?.close() }
        buffer.close()
        runCatching { encoder?.stop() }
        runCatching { server.stop() }
        runCatching { streamThread?.interrupt() }
    }
}

/** 爱国者直播会话管理器（同时只保留一路）。 */
object WoseeLiveManager {

    private val lock = Any()
    private var session: WoseeLiveSession? = null

    /** 启动某设备的爱国者直播会话并返回本地 TS URL。 */
    fun start(context: Context, device: AggDevice): String {
        synchronized(lock) {
            runCatching { session?.stop() }
            session = null
            val s = WoseeLiveSession(context.applicationContext, device)
            val url = s.start()
            session = s
            return url
        }
    }

    /** 停止当前爱国者直播会话。 */
    fun stop() {
        synchronized(lock) {
            runCatching { session?.stop() }
            session = null
        }
    }
}

/** 本地 ByteArray 输出流（避免额外导入）。 */
private class ByteArrayOutputStream : java.io.ByteArrayOutputStream()
