package my.bridge.com.aggmonitor

import android.content.Context
import my.bridge.com.core.common.DiagLog
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "聚合监控[Wosee]"

/** Wosee PPCS 协议常量（移植自 cs2pppp_src/_protocol.py）。 */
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
    const val MSG_LIST_REQ1 = 0x67
    const val MSG_LIST_REQ = 0x68
    const val MSG_LIST_REQ_ACK = 0x69
    const val MSG_RLY_HELLO = 0x70
    const val MSG_RLY_PORT = 0x72
    const val MSG_RLY_PORT_ACK = 0x73
    const val MSG_RLY_REQ = 0x80
    const val MSG_RLY_REQ_ACK = 0x81
    const val MSG_RLY_TO = 0x82
    const val MSG_RLY_PKT = 0x83
    const val MSG_RLY_RDY = 0x84
    const val MSG_DRW = 0xD0
    const val MSG_DRW_ACK = 0xD1
    const val MSG_ALIVE = 0xE0
    const val MSG_ALIVE_ACK = 0xE1
    const val MSG_CLOSE = 0xF0
    const val MSG_REPORT_SESSION_RDY = 0xF9
    const val DRW_MAGIC = 0xD1
    const val SESSION_RDY_BODY_LEN = 0x54
    const val CS2_SESSION_KEY = "SSD@cs2-network."
    const val DIRECT_TIMEOUT_MS = 6000L
    const val RELAY_TIMEOUT_MS = 25000L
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

/** Wosee底层工具：帧头、sockaddr、UID 打包。 */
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
        if (parts.size != 3) throw IllegalStateException("Wosee DID 格式非法：$did")
        val prefix = parts[0].toByteArray(Charsets.US_ASCII).let {
            ByteArray(8).also { out -> System.arraycopy(it, 0, out, 0, minOf(8, it.size)) }
        }
        val check = parts[2].toByteArray(Charsets.US_ASCII).let {
            ByteArray(8).also { out -> System.arraycopy(it, 0, out, 0, minOf(8, it.size)) }
        }
        val serial = parts[1].toLongOrNull() ?: throw IllegalStateException("Wosee DID 序列号非法：$did")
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

    /** 把会话密钥揉成 4 个有效状态字节（对齐 prop_select4key）。 */
    fun propSelect4Key(key: ByteArray): IntArray {
        var s = 0
        var n = 0
        var x = 0
        for (b in key) {
            val v = b.toInt() and 0xFF
            s = (s + v) and 0xFF
            n = (n - v) and 0xFF
            x = x xor v
        }
        var t = 0
        for (b in key) {
            val v = b.toInt() and 0xFF
            t = (t + ((v * 0xAB) shr 9)) and 0xFF
        }
        return intArrayOf(s, n, t, x and 0xFF)
    }

    /** CS2 会话表加密（对齐 prop_enc）。 */
    fun propEnc(data: ByteArray, key: ByteArray, table: ByteArray): ByteArray {
        val out = ByteArray(data.size)
        if (data.isEmpty()) return out
        val k = propSelect4Key(key)
        out[0] = ((table[k[0]].toInt() and 0xFF) xor (data[0].toInt() and 0xFF)).toByte()
        for (i in 1 until data.size) {
            val prev = out[i - 1].toInt() and 0xFF
            val t = table[(k[prev and 3] + prev) and 0xFF].toInt() and 0xFF
            out[i] = (t xor (data[i].toInt() and 0xFF)).toByte()
        }
        return out
    }

    /** CS2 会话表解密（对齐 prop_dec）。 */
    fun propDec(data: ByteArray, key: ByteArray, table: ByteArray): ByteArray {
        val out = ByteArray(data.size)
        if (data.isEmpty()) return out
        val k = propSelect4Key(key)
        out[0] = ((table[k[0]].toInt() and 0xFF) xor (data[0].toInt() and 0xFF)).toByte()
        for (i in 1 until data.size) {
            val prev = data[i - 1].toInt() and 0xFF
            val t = table[(k[prev and 3] + prev) and 0xFF].toInt() and 0xFF
            out[i] = (t xor (data[i].toInt() and 0xFF)).toByte()
        }
        return out
    }

    /** 在字节数组里查找子序列起始下标（未找到返回 -1）。 */
    fun indexOfBytes(hay: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || needle.size > hay.size) return -1
        outer@ for (i in 0..hay.size - needle.size) {
            for (j in needle.indices) {
                if (hay[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}

/** Wosee UDP 打洞客户端（移植自 wosee_pull.WoseeClient + wosee_udp_pull.UdpClient + cs2pppp relay）。 */
private class WoseeUdpClient(
    private val did: String,
    private val pwd: String,
    private val propTable: ByteArray? = null,
) {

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
    private var via: String = ""
    private var loopback: Boolean = false
    private var rsrMarker: ByteArray? = null
    private var lastError: String = ""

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
        DiagLog.i(TAG, "[Wosee] 本地 UDP 端口=${sock.localPort} 公网=${wan.first}:${wan.second} 对称NAT=$symmetric 观测端口=$ports")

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
                    DiagLog.i(TAG, "[Wosee] 对称 NAT 启用端口预测：从 $q 起扫描 ${WoseeCfg.PREDICT_TRIES} 个")
                } else {
                    DiagLog.w(TAG, "[Wosee] 随机端口型对称 NAT：无法预测，直连打洞失败（需 relay 兜底）")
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
                    if (data[4].toInt() == 0) DiagLog.i(TAG, "[Wosee] 打洞服务返回设备在线（via ${addr.first}）")
                } else if (t == WoseeCfg.MSG_PUNCH_TO && data.size >= 20) {
                    val ep = WoseeCodec.parseSockaddr(data, 4)
                    if (ep !in punchTargets) {
                        punchTargets.add(ep)
                        DiagLog.i(TAG, "[Wosee] 收到 PUNCH_TO 目标：${ep.first}:${ep.second}")
                    }
                } else if (t == WoseeCfg.MSG_PUNCH_PKT || t == WoseeCfg.MSG_P2P_RDY ||
                    t == WoseeCfg.MSG_ALIVE || t == WoseeCfg.MSG_DRW
                ) {
                    peer = addr
                    if (qSent != null) ourWan = wan.first to qSent!!
                    DiagLog.i(
                        TAG,
                        "[Wosee] 打洞成功 peer=${addr.first}:${addr.second} type=0x${t.toString(16)}（${if (qSent != null) "端口预测 $qSent" else "常规打洞"}）",
                    )
                    aliveBurst()
                    return true
                }
            }
        }
        DiagLog.w(TAG, "[Wosee] 打洞超时 targets=${punchTargets.joinToString { "${it.first}:${it.second}" }}")
        return false
    }

    /** 完整建链：优先直连打洞，失败自动转 relay 兜底（对齐 open_any）。 */
    fun openAny(directTimeoutMs: Long, relayTimeoutMs: Long): Boolean {
        lastError = ""
        if (open(directTimeoutMs)) {
            via = "direct"
            loopback = false
            return true
        }
        DiagLog.w(TAG, "[Wosee] 直连打洞失败，转 relay 兜底路径")
        ensureHello()
        if (!openRelay(relayTimeoutMs)) return false
        if (loopback) {
            lastError = "relay 会话是回声（loopback），非真实设备会话"
            DiagLog.e(TAG, "[Wosee] $lastError")
            return false
        }
        return true
    }

    /** 建链通道（direct / relay）。 */
    fun getVia(): String = via

    /** relay 会话是否为 loopback 回声。 */
    fun isLoopback(): Boolean = loopback

    /** 最近一次建链失败原因。 */
    fun getLastError(): String = lastError

    /** 仅当尚未取得公网映射时重新跑一次目录 HELLO 握手。 */
    private fun ensureHello() {
        if (ourWan != null) return
        for (ip in WoseeCfg.servers) send(WoseeCodec.header(WoseeCfg.MSG_HELLO, 0), ip to WoseeCfg.DIR_PORT)
        val end = System.currentTimeMillis() + 1500
        while (System.currentTimeMillis() < end && ourWan == null) {
            for ((data, addr) in recv(300)) {
                if (data.size >= 20 && (data[0].toInt() and 0xFF) == WoseeCfg.MAGIC &&
                    (data[1].toInt() and 0xFF) == WoseeCfg.MSG_HELLO_ACK
                ) {
                    ourWan = WoseeCodec.parseSockaddr(data, 4)
                    DiagLog.i(
                        TAG,
                        "[Wosee] relay 建链取得公网映射 ${ourWan!!.first}:${ourWan!!.second}（via ${addr.first}）",
                    )
                    break
                }
            }
        }
    }

    /** 发 P2P_REQ 唤醒设备，等待期间收集 PUNCH_TO 并补发打洞包（对齐 _wake_device）。 */
    private fun wakeDevice(localPort: Int, waitMs: Long) {
        val sa = ourWan?.let { WoseeCodec.packSockaddr(it.first, it.second) }
            ?: WoseeCodec.packSockaddr("0.0.0.0", localPort)
        val req = WoseeCodec.header(WoseeCfg.MSG_P2P_REQ, 36) + uid + sa
        for (ip in WoseeCfg.servers) send(req, ip to WoseeCfg.DIR_PORT)
        DiagLog.i(TAG, "[Wosee] relay 前唤醒设备（P2P_REQ）")
        val deadline = System.currentTimeMillis() + waitMs
        while (System.currentTimeMillis() < deadline) {
            for ((data, addr) in recv(350)) {
                if (data.size < 2 || (data[0].toInt() and 0xFF) != WoseeCfg.MAGIC) continue
                val t = data[1].toInt() and 0xFF
                if (t == WoseeCfg.MSG_P2P_REQ_ACK && data.size >= 5) {
                    DiagLog.i(
                        TAG,
                        "[Wosee] 唤醒应答 result=0x${(data[4].toInt() and 0xFF).toString(16)}（via ${addr.first}）",
                    )
                } else if (t == WoseeCfg.MSG_PUNCH_TO && data.size >= 20) {
                    val ep = WoseeCodec.parseSockaddr(data, 4)
                    if (ep !in punchTargets) {
                        punchTargets.add(ep)
                        DiagLog.i(TAG, "[Wosee] 收到 PUNCH_TO 目标：${ep.first}:${ep.second}")
                    }
                    sendPunches()
                }
            }
            if (punchTargets.isNotEmpty()) sendPunches()
        }
    }

    /** 走 directory relay 建链（对齐 PpppSession._open_relay）。 */
    private fun openRelay(timeoutMs: Long): Boolean {
        wakeDevice(sock.localPort, 3000)
        for (ip in WoseeCfg.servers) {
            send(WoseeCodec.header(WoseeCfg.MSG_LIST_REQ1, 20) + uid, ip to WoseeCfg.DIR_PORT)
            send(WoseeCodec.header(WoseeCfg.MSG_LIST_REQ, 0), ip to WoseeCfg.DIR_PORT)
        }
        val relays = mutableListOf<Pair<String, Int>>()
        for ((data, addr) in recv(3000)) {
            if (data.size < 2 || (data[0].toInt() and 0xFF) != WoseeCfg.MAGIC) continue
            val t = data[1].toInt() and 0xFF
            if (t == WoseeCfg.MSG_LIST_REQ_ACK && data.size >= 8) {
                val n = data[4].toInt() and 0xFF
                var off = 8
                for (i in 0 until n) {
                    if (off + 16 > data.size) break
                    val ep = WoseeCodec.parseSockaddr(data, off)
                    if (ep !in relays) relays.add(ep)
                    off += 16
                }
            } else if (t == WoseeCfg.MSG_RLY_TO && data.size >= 20) {
                val ep = WoseeCodec.parseSockaddr(data, 4)
                if (ep !in relays) relays.add(ep)
            }
        }
        DiagLog.i(
            TAG,
            "[Wosee] relay 列表：${relays.size} 个 ${relays.joinToString { "${it.first}:${it.second}" }}",
        )
        if (relays.isEmpty()) {
            lastError = "relay 目录未返回可用中继"
            DiagLog.w(TAG, "[Wosee] $lastError")
            return false
        }
        val deadline = System.currentTimeMillis() + timeoutMs
        val errors = mutableListOf<String>()
        for (allowLoopback in listOf(false, true)) {
            for (rel in relays) {
                if (System.currentTimeMillis() > deadline) break
                if (tryOneRelay(rel, deadline, allowLoopback, errors)) {
                    via = "relay"
                    return true
                }
            }
        }
        lastError = "全部 relay 建链失败（${errors.take(8).joinToString("; ")}）"
        DiagLog.w(TAG, "[Wosee] $lastError")
        return false
    }

    /** 尝试单个 relay 节点（对齐 PpppSession._try_one_relay）。 */
    private fun tryOneRelay(
        rel: Pair<String, Int>,
        deadline: Long,
        allowLoopback: Boolean,
        errors: MutableList<String>,
    ): Boolean {
        val rip = rel.first
        val rport = rel.second
        send(WoseeCodec.header(WoseeCfg.MSG_RLY_HELLO, 0), rip to rport)
        send(WoseeCodec.header(WoseeCfg.MSG_RLY_PORT, 0), rip to rport)
        var magic: ByteArray? = null
        var aport = 0
        for ((data, addr) in recv(2000)) {
            if (data.size >= 12 && (data[0].toInt() and 0xFF) == WoseeCfg.MAGIC &&
                (data[1].toInt() and 0xFF) == WoseeCfg.MSG_RLY_PORT_ACK && addr.first == rip
            ) {
                magic = data.copyOfRange(4, 8)
                aport = ((data[8].toInt() and 0xFF) shl 8) or (data[9].toInt() and 0xFF)
                DiagLog.i(TAG, "[Wosee] RLY_PORT_ACK $rip aport=$aport")
                break
            }
        }
        val m = magic
        if (m == null || aport == 0) {
            errors.add("$rip:$rport:lb=$allowLoopback:no RLY_PORT_ACK")
            DiagLog.w(TAG, "[Wosee] relay $rip:$rport 未返回 RLY_PORT_ACK")
            return false
        }
        val body = uid + WoseeCodec.packSockaddr(rip, rport) + m
        val bodyAport = uid + WoseeCodec.packSockaddr(rip, aport) + m
        for (ip in WoseeCfg.servers) {
            send(WoseeCodec.header(WoseeCfg.MSG_RLY_REQ, 40) + body, ip to WoseeCfg.DIR_PORT)
            send(WoseeCodec.header(WoseeCfg.MSG_RLY_REQ, 40) + bodyAport, ip to WoseeCfg.DIR_PORT)
        }
        var ok = false
        for ((data, addr) in recv(2500)) {
            if (data.size < 2 || (data[0].toInt() and 0xFF) != WoseeCfg.MAGIC) continue
            val t = data[1].toInt() and 0xFF
            if (t == WoseeCfg.MSG_RLY_REQ_ACK && data.size >= 5 && data[4].toInt() == 0) {
                ok = true
                DiagLog.i(TAG, "[Wosee] RLY_REQ_ACK 成功（via ${addr.first}）")
            }
            if (t == WoseeCfg.MSG_RLY_RDY && addr.first == rip) {
                peer = addr
                via = "relay"
                loopback = false
                DiagLog.i(TAG, "[Wosee] 中继提前就绪（RLY_RDY）peer=${addr.first}:${addr.second}")
                relayAliveBurst()
                return true
            }
        }
        if (!ok) {
            errors.add("$rip:$rport:lb=$allowLoopback:RLY_REQ failed")
            DiagLog.w(TAG, "[Wosee] relay $rip:$rport RLY_REQ 失败")
            return false
        }
        val phases = mutableListOf<Triple<List<Int>, Long, Boolean>>()
        phases.add(Triple(listOf(0), 8000L, false))
        if (allowLoopback) phases.add(Triple(listOf(0, 1), 3000L, true))
        for ((flags, wait, loopbackPhase) in phases) {
            if (System.currentTimeMillis() >= deadline) break
            val phaseName = if (loopbackPhase) "loopback" else "client"
            DiagLog.i(TAG, "[Wosee] RLY_PKT 阶段=$phaseName flags=$flags")
            val t0 = System.currentTimeMillis()
            var lastReq = 0L
            while (System.currentTimeMillis() < minOf(deadline, t0 + wait)) {
                for (flag in flags) {
                    val pkt = m + uid + byteArrayOf(flag.toByte(), 0, 0, 0)
                    send(WoseeCodec.header(WoseeCfg.MSG_RLY_PKT, 28) + pkt, rip to rport)
                    send(WoseeCodec.header(WoseeCfg.MSG_RLY_PKT, 28) + pkt, rip to aport)
                }
                val now = System.currentTimeMillis()
                if (now - lastReq > 1500) {
                    for (ip in WoseeCfg.servers) {
                        send(WoseeCodec.header(WoseeCfg.MSG_RLY_REQ, 40) + body, ip to WoseeCfg.DIR_PORT)
                    }
                    lastReq = now
                }
                for ((data, addr) in recv(250)) {
                    if (data.size < 2 || (data[0].toInt() and 0xFF) != WoseeCfg.MAGIC) continue
                    val t = data[1].toInt() and 0xFF
                    if (t == WoseeCfg.MSG_RLY_TO || t == WoseeCfg.MSG_RLY_PORT_ACK ||
                        t == WoseeCfg.MSG_RLY_REQ_ACK
                    ) continue
                    if (t == WoseeCfg.MSG_RLY_RDY && addr.first == rip) {
                        peer = addr
                        via = "relay"
                        loopback = loopbackPhase
                        DiagLog.i(
                            TAG,
                            "[Wosee] 中继就绪 peer=${addr.first}:${addr.second} 阶段=$phaseName loopback=$loopbackPhase",
                        )
                        relayAliveBurst()
                        return true
                    }
                    if ((t == WoseeCfg.MSG_PUNCH_PKT || t == WoseeCfg.MSG_P2P_RDY ||
                            t == WoseeCfg.MSG_ALIVE || t == WoseeCfg.MSG_DRW ||
                            t == WoseeCfg.MSG_REPORT_SESSION_RDY) && addr.first == rip
                    ) {
                        peer = addr
                        via = "relay"
                        loopback = loopbackPhase
                        DiagLog.i(
                            TAG,
                            "[Wosee] 中继对端已响应 type=0x${t.toString(16)} peer=${addr.first}:${addr.second} " +
                                "阶段=$phaseName loopback=$loopbackPhase",
                        )
                        relayAliveBurst()
                        return true
                    }
                }
            }
        }
        errors.add("$rip:$rport:lb=$allowLoopback:timeout waiting RLY_RDY")
        DiagLog.w(
            TAG,
            "[Wosee] relay $rip:$rport 等待 RLY_RDY 超时（loopback=${if (allowLoopback) "已尝试" else "未尝试"}）",
        )
        return false
    }

    /** 构造加密的 REPORT_SESSION_RDY 帧（对齐 _build_report_session_rdy）。 */
    private fun buildReportSessionRdy(): ByteArray {
        val body = ByteArray(WoseeCfg.SESSION_RDY_BODY_LEN)
        System.arraycopy(uid, 0, body, 0, minOf(uid.size, 20))
        ourWan?.let {
            System.arraycopy(WoseeCodec.packSockaddr(it.first, it.second), 0, body, 0x28, 16)
        }
        peer?.let {
            System.arraycopy(WoseeCodec.packSockaddr(it.first, it.second), 0, body, 0x38, 16)
        }
        var marker = rsrMarker
        if (marker == null) {
            val ts = ((System.currentTimeMillis() / 1000L) and 0xFFFFFFFFL).toInt()
            marker = byteArrayOf(
                ((ts shr 24) and 0xFF).toByte(), ((ts shr 16) and 0xFF).toByte(),
                ((ts shr 8) and 0xFF).toByte(), (ts and 0xFF).toByte(),
            )
            rsrMarker = marker
        }
        System.arraycopy(marker, 0, body, 0x50, 4)
        val table = propTable
        val ct = if (table != null && table.size == 256) {
            WoseeCodec.propEnc(body, WoseeCfg.CS2_SESSION_KEY.toByteArray(Charsets.US_ASCII), table)
        } else {
            DiagLog.w(TAG, "[Wosee] 缺少有效的 prop_table，RSR 未加密（relay 可能无法通过校验）")
            body
        }
        return WoseeCodec.header(WoseeCfg.MSG_REPORT_SESSION_RDY, ct.size) + ct
    }

    /** relay 建链后的握手收敛（对齐 PpppSession._alive_burst）。 */
    private fun relayAliveBurst() {
        val p = peer ?: return
        send(WoseeCodec.header(WoseeCfg.MSG_RLY_RDY, 20) + uid, p)
        send(WoseeCodec.header(WoseeCfg.MSG_P2P_RDY, 20) + uid, p)
        send(WoseeCodec.header(WoseeCfg.MSG_PUNCH_PKT, 20) + uid, p)
        val rsr = buildReportSessionRdy()
        send(rsr, p)
        DiagLog.i(TAG, "[Wosee] 已发送 REPORT_SESSION_RDY（${rsr.size}B），开始 relay 握手收敛")
        repeat(8) { send(WoseeCodec.header(WoseeCfg.MSG_ALIVE, 0), p) }
        var answeredRdy = false
        var peerRsr = false
        var aliveAcks = 0
        var lastRsr = System.currentTimeMillis()
        val deadline = lastRsr + 6000
        val key = WoseeCfg.CS2_SESSION_KEY.toByteArray(Charsets.US_ASCII)
        while (System.currentTimeMillis() < deadline) {
            val now = System.currentTimeMillis()
            if (now - lastRsr > 2000) {
                send(rsr, p)
                send(WoseeCodec.header(WoseeCfg.MSG_ALIVE, 0), p)
                lastRsr = now
            }
            for ((data, addr) in recv(350)) {
                if (data.size < 2 || (data[0].toInt() and 0xFF) != WoseeCfg.MAGIC) continue
                val t = data[1].toInt() and 0xFF
                when {
                    t == WoseeCfg.MSG_ALIVE -> send(WoseeCodec.header(WoseeCfg.MSG_ALIVE_ACK, 0), addr)
                    t == WoseeCfg.MSG_ALIVE_ACK -> aliveAcks++
                    t == WoseeCfg.MSG_REPORT_SESSION_RDY -> {
                        val table = propTable
                        val pt = if (table != null && table.size == 256) {
                            runCatching { WoseeCodec.propDec(data.copyOfRange(4, data.size), key, table) }.getOrNull()
                        } else {
                            null
                        }
                        val marker = rsrMarker
                        if (pt != null && marker != null && WoseeCodec.indexOfBytes(pt, marker) >= 0) {
                            loopback = true
                            DiagLog.w(TAG, "[Wosee] 收到含本端标记的 REPORT_SESSION_RDY，判定为 loopback 回声")
                        } else {
                            peerRsr = true
                        }
                        send(rsr, addr)
                    }
                    (t == WoseeCfg.MSG_RLY_RDY || t == WoseeCfg.MSG_P2P_RDY) && !answeredRdy -> {
                        send(WoseeCodec.header(WoseeCfg.MSG_RLY_RDY, 20) + uid, addr)
                        send(WoseeCodec.header(WoseeCfg.MSG_P2P_RDY, 20) + uid, addr)
                        answeredRdy = true
                    }
                    t == WoseeCfg.MSG_PUNCH_PKT -> {
                        send(WoseeCodec.header(WoseeCfg.MSG_PUNCH_PKT, 20) + uid, addr)
                        send(WoseeCodec.header(WoseeCfg.MSG_P2P_RDY, 20) + uid, addr)
                    }
                }
            }
        }
        DiagLog.i(TAG, "[Wosee] relay 握手收敛：peer_rsr=$peerRsr alive_acks=$aliveAcks loopback=$loopback")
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
                    DiagLog.i(TAG, "[Wosee] 设备 HELLO_ACK ${addr.first}:${addr.second}")
                    return true
                }
            }
        }
        DiagLog.w(TAG, "[Wosee] 未收到设备 HELLO_ACK（继续尝试）")
        return false
    }

    /** 构造 DRW ch0 IOCTRL 命令帧。 */
    fun sendIoctrl(cmd: Int, payload: ByteArray = ByteArray(0)) {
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
        DiagLog.i(TAG, "[Wosee] 已发送 32770 登录密码包")
    }

    /** 768 开声音（必须在 511 启流前发）。 */
    fun sendStartAudio() {
        sendIoctrl(768, WoseeCodec.le32(1) + WoseeCodec.le32(0))
        DiagLog.i(TAG, "[Wosee] 已发送 768 开声音")
    }

    /** 511 启流（channel=2, mode=0）。 */
    fun sendStartVideo() {
        sendIoctrl(511, WoseeCodec.le32(2) + WoseeCodec.le32(0))
        DiagLog.i(TAG, "[Wosee] 已发送 511 启流")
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

    /** 发送对讲上行 ch5 DRW 帧（a-law 8kHz，与验证脚本字节级一致）。 */
    fun sendTalkFrame(seq: Int, alaw: ByteArray, tsMs: Long) {
        /** 封装并发送一帧 ch5 对讲上行音频
         *
         * :param seq: ch5 帧序号（会话内延续，不回零）
         * :param alaw: G.711 A-law 音频帧（352 字节 = 44ms）
         * :param tsMs: 会话相对毫秒时间戳
         * :return: 无
         */
        val p = peer ?: return
        val hdr = concatBytes(
            byteArrayOf(0x8A.toByte(), 0x00, 0x02, 0x05),
            intToLe4(0),
            intToLe4(alaw.size.toLong()),
            intToLe4(tsMs),
        )
        val body = concatBytes(
            byteArrayOf(WoseeCfg.DRW_MAGIC.toByte(), 0x05),
            intToBe2(seq),
            hdr,
            alaw,
        )
        send(WoseeCodec.header(WoseeCfg.MSG_DRW, body.size) + body, p)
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

/** Wosee视频帧重组器（移植 wosee_udp_pull.UdpVideoFramer）。 */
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

/** Wosee音频重组器（移植 wosee_udp_pull.AudioAssembler）。 */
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
 * Wosee实时直播会话：云端取连接密钥→UDP 打洞→32770 登录→768/511 启流→DRW 收流重组
 * → HEVC AnnexB + G.711A → 本地 MPEG-TS HTTP（ExoPlayer 播放）。
 */
class WoseeLiveSession(private val context: Context, private val device: AggDevice) {

    private val buffer = GstStreamBuffer()
    private val server = GstLocalTsServer(buffer)
    private val muxer = GstTsMuxer(buffer)
    private val recorder = LiveFrameRecorder(videoH264 = false)
    private var encoder: GstAudioEncoder? = null
    private var client: WoseeUdpClient? = null
    @Volatile
    private var stopped = false
    private var streamThread: Thread? = null
    @Volatile
    private var firstVideoSeen = false
    @Volatile
    private var talkActive = false
    private var talkMic: TalkMic? = null
    private var talkThread: Thread? = null
    private var talkStop: AtomicBoolean? = null
    private var talkSeq = 0
    @Volatile
    private var connWallMs = System.currentTimeMillis()
    // 云台命令发送节流（对齐参考端 0.47s：按住 500ms 心跳，吞掉过密的首条重复）
    private val ptzLock = Any()
    private var lastPtzAt = 0L

    /** 同步建立Wosee直播会话并返回本地 TS 地址。 */
    fun start(): String {
        try {
            val adapter = AggMonitorStore.adapter(AggPlatform.WOSEE) as? WoseeAdapter
                ?: throw IllegalStateException("Wosee适配器不可用")
            DiagLog.i(TAG, "[Wosee] 开始建立直播会话：${device.name}（${device.deviceId}）")
            val info = adapter.getConnectionInfo(context, device.deviceId)
            val pwd = info.optString("pwd")
            if (pwd.isBlank()) throw IllegalStateException("Wosee连接信息缺少登录密钥")
            val ppcs = info.optJSONObject("ppcs")
            val p2pid = ppcs?.optString("p2pid").orEmpty().substringBefore(",").trim()
            if (p2pid.isBlank()) throw IllegalStateException("Wosee连接信息缺少 ppcs.p2pid")
            DiagLog.i(TAG, "[Wosee] 已获取连接信息：DID=$p2pid 密钥长度=${pwd.length}")
            val propTable = runCatching {
                context.assets.open("wosee_prop_table.bin").use { it.readBytes() }
            }.getOrNull()
            if (propTable == null || propTable.size != 256) {
                DiagLog.w(TAG, "[Wosee] 读取 prop_table 失败或长度非 256（${propTable?.size ?: -1}），relay RSR 可能无法加密")
            }
            val c = WoseeUdpClient(p2pid, pwd, propTable)
            client = c
            if (!c.openAny(WoseeCfg.DIRECT_TIMEOUT_MS, WoseeCfg.RELAY_TIMEOUT_MS)) {
                val reason = c.getLastError().ifBlank { "直连打洞与 relay 兜底均超时" }
                throw IllegalStateException("Wosee P2P 建链失败：$reason")
            }
            val peerAddr = c.getPeer()?.let { "${it.first}:${it.second}" } ?: "未知"
            DiagLog.i(TAG, "[Wosee] 建链成功：通道=${c.getVia()} peer=$peerAddr loopback=${c.isLoopback()}")
            if (c.getVia() == "direct") c.hello(1500)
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
            DiagLog.i(TAG, "[Wosee] 本地 TS 播放地址：$url")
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
                    throw IllegalStateException("Wosee登录后 30 秒仍未收到视频")
                }
                if (firstVideo != 0L && now - lastRx > WoseeCfg.STALL_TIMEOUT_MS) {
                    throw IllegalStateException("Wosee连接中断（10 秒没有收到设备数据）")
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
                                firstVideoSeen = true
                                DiagLog.i(TAG, "[Wosee] 收到首个视频包，开始收流")
                            }
                            for (frame in framer.feed(seq, payload, lastRx)) {
                                muxer.writeVideo(frame.data, frame.tsMs, frame.key)
                                recorder.onVideoFrame(frame.data, frame.tsMs, frame.key)
                            }
                        } else if (ch == 1) {
                            audioPkts++
                            audio.feed(payload)
                        } else if (ch == 0 && loginStatus == null && payload.size >= 12 &&
                            WoseeCodec.readLe32(payload, 0) == 32771L
                        ) {
                            loginStatus = WoseeCodec.readLe32(payload, 8)
                            DiagLog.i(TAG, "[Wosee] 设备登录应答 status=$loginStatus")
                            if (loginStatus == 0L) {
                                connWallMs = System.currentTimeMillis()
                                c.sendStartAudio()
                                c.sendStartVideo()
                            } else {
                                throw IllegalStateException("Wosee设备拒绝登录（status=$loginStatus，密钥可能已轮换）")
                            }
                        }
                        if (videoPkts > 0 && videoPkts % 200 == 0 && audioPkts % 200 == 0) {
                            DiagLog.i(TAG, "[Wosee] 直播转发中：视频包 $videoPkts 音频包 $audioPkts（${framer.stats()} ${audio.stats()}）")
                        }
                    }
                    WoseeCfg.MSG_CLOSE -> {
                        DiagLog.w(TAG, "[Wosee] 设备发送 CLOSE 关闭会话")
                        throw IllegalStateException("Wosee设备关闭了会话")
                    }
                }
            }
        } catch (e: Exception) {
            if (!stopped) DiagLog.e(TAG, "[Wosee] 直播流异常：${e.message}", e)
        } finally {
            runCatching { stopTalk() }
            runCatching { c.close() }
            DiagLog.i(TAG, "[Wosee] 直播流结束：视频包 $videoPkts 音频包 $audioPkts ack包 $ackPkts")
            buffer.close()
            runCatching { encoder?.stop() }
            runCatching { server.stop() }
        }
    }

    /** 开始云对讲：818 启流 → 48k 采集降噪转 8k A-law → ch5 44ms 定拍上行。 */
    fun startTalk(onEvent: (Boolean, String) -> Unit, onLevel: (Float) -> Unit): Boolean {
        /** 启动Wosee对讲上行线程
         *
         * :param onEvent: 对讲状态回调（true=已开始，false=失败/结束）
         * :param onLevel: 麦克风电平回调（0~1）
         * :return: 是否受理本次启动请求
         */
        if (stopped) {
            onEvent(false, "直播会话已结束")
            return false
        }
        val c = client
        if (c == null) {
            onEvent(false, "直播会话未就绪")
            return false
        }
        if (talkActive) {
            onEvent(false, "对讲已在进行中")
            return false
        }
        if (!firstVideoSeen) {
            onEvent(false, "画面还没出来，等看到画面再对讲")
            return false
        }
        val queue = LinkedBlockingQueue<ByteArray>(8)
        val stop = AtomicBoolean(false)
        val mic = TalkMic(
            context = context,
            frameSamples = 352,
            gain = 1f,
            onFrame = { frame -> queue.poll(); queue.offer(frame) },
            onLevel = onLevel,
            onError = { msg -> onEvent(false, msg) },
        )
        try {
            mic.start()
        } catch (e: Exception) {
            onEvent(false, e.message ?: "麦克风打开失败")
            return false
        }
        talkMic = mic
        talkStop = stop
        talkActive = true
        val t = Thread({
            try {
                // 与参考端同序：32818 麦克风状态查询 → 250ms → 818 [5][0] 开对讲
                c.sendIoctrl(32818, byteArrayOf(0x00))
                Thread.sleep(250)
                c.sendIoctrl(818, concatBytes(WoseeCodec.le32(5), WoseeCodec.le32(0)))
                if (stopped || stop.get()) return@Thread
                DiagLog.i(TAG, "[Wosee] 对讲已开始：818 [5][0] 已发出，开始上行麦克风")
                onEvent(true, "")
                // 首帧延迟 400ms：等设备对讲缓冲就绪，避免立即灌帧破音
                Thread.sleep(400)
                var next = System.currentTimeMillis()
                val silence = ByteArray(352) { 0xD5.toByte() }
                while (!stop.get() && !stopped) {
                    val now = System.currentTimeMillis()
                    if (now < next) {
                        Thread.sleep(minOf(20L, next - now))
                        continue
                    }
                    val frame = queue.poll() ?: silence
                    val ts = System.currentTimeMillis() - connWallMs
                    c.sendTalkFrame(talkSeq, frame, ts)
                    talkSeq = (talkSeq + 1) and 0xFFFF
                    next += 44
                    if (now - next > 200) next = now + 44
                }
            } catch (e: Exception) {
                if (!stopped && !stop.get()) {
                    DiagLog.w(TAG, "[Wosee] 对讲发送失败：${e.message}")
                    onEvent(false, "对讲发送失败：${e.message ?: "未知错误"}")
                }
            } finally {
                talkActive = false
                runCatching { mic.stop() }
                talkMic = null
                if (talkStop === stop) talkStop = null
                runCatching {
                    repeat(3) {
                        c.sendIoctrl(849, concatBytes(WoseeCodec.le32(0), WoseeCodec.le32(0)))
                        Thread.sleep(50)
                    }
                    DiagLog.i(TAG, "[Wosee] 对讲已结束，849 收尾完成")
                }.onFailure { DiagLog.w(TAG, "[Wosee] 对讲 849 发送失败：${it.message}") }
                onEvent(false, "")
            }
        }, "wosee-talk").apply {
            isDaemon = true
            start()
        }
        talkThread = t
        return true
    }

    // 结束对讲（置停止位并等待发送线程发出 849 收尾）
    fun stopTalk() {
        /** 请求结束Wosee对讲并等待收尾
         *
         * :return: 无
         */
        talkStop?.set(true)
        val t = talkThread
        if (t != null && t !== Thread.currentThread()) {
            runCatching { t.join(1200) }
        }
        talkThread = null
    }

    // 发送Wosee云台方向命令（4096 短命令；按住心跳，松手停发后设备自动停转）
    fun sendPtz(h: Int, v: Int): Boolean {
        /** 构造并发送 Wosee 4096 云台短命令
         *
         * :param h: 水平速度（正值向右，负值向左，界面固定 ±5）
         * :param v: 垂直速度（正值向上，负值向下，界面固定 ±5）
         * :return: 是否已发出（会话未就绪返回 false；节流吞掉也算已受理）
         */
        if (stopped) return false
        // Wosee 协议无显式停止命令：松手停发即可（(0,0) 直接忽略）
        if (h == 0 && v == 0) return true
        val c = client ?: return false
        val now = System.currentTimeMillis()
        synchronized(ptzLock) {
            if (now - lastPtzAt < 470) return true
            lastPtzAt = now
        }
        return runCatching {
            val payload = ByteArray(20)
            System.arraycopy(WoseeCodec.le32(h.toLong()), 0, payload, 0, 4)
            System.arraycopy(WoseeCodec.le32(v.toLong()), 0, payload, 4, 4)
            synchronized(c) { c.sendIoctrl(4096, payload) }
            DiagLog.i(TAG, "[Wosee] 已发送云台命令 4096：h=$h v=$v")
            true
        }.getOrElse {
            DiagLog.w(TAG, "[Wosee] 云台命令发送失败：${it.message}")
            false
        }
    }

    /** 判断会话是否已被取消/停止（供管理器在阻塞启动返回后校验）。 */
    fun isStopped(): Boolean = stopped

    /** 开始录像：帧级旁路写独立 TS 文件（补参数集，不与直播缓冲竞争）。 */
    fun startRecord(path: String): Boolean = recorder.start(path)

    /** 结束录像，返回原始 TS 文件路径（未在录像返回 null）。 */
    fun stopRecord(): String? = recorder.stop()

    /** 停止会话并释放资源（幂等）。 */
    fun stop() {
        if (stopped) return
        stopped = true
        runCatching { recorder.stop() }
        DiagLog.i(TAG, "[Wosee] 停止直播会话：${device.name}（${device.deviceId}）")
        runCatching { stopTalk() }
        runCatching { client?.close() }
        buffer.close()
        runCatching { encoder?.stop() }
        runCatching { server.stop() }
        runCatching { streamThread?.interrupt() }
    }
}

/** Wosee直播会话管理器（同时只保留一路）。 */
object WoseeLiveManager {

    private val lock = Any()
    private var session: WoseeLiveSession? = null

    /** 启动某设备的Wosee直播会话并返回本地 TS URL。 */
    fun start(context: Context, device: AggDevice): String {
        val s = WoseeLiveSession(context.applicationContext, device)
        val old: WoseeLiveSession?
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

    /** 开始当前Wosee会话的云对讲。 */
    fun startTalk(
        onEvent: (Boolean, String) -> Unit,
        onLevel: (Float) -> Unit,
    ): Boolean {
        /** 将启动对讲请求转发给当前直播会话
         *
         * :param onEvent: 对讲状态回调
         * :param onLevel: 麦克风电平回调
         * :return: 是否受理
         */
        val s = synchronized(lock) { session }
        if (s == null) {
            onEvent(false, "直播会话未就绪")
            return false
        }
        return s.startTalk(onEvent, onLevel)
    }

    // 结束当前Wosee会话的对讲
    fun stopTalk() {
        /** 停止当前直播会话的云对讲
         *
         * :return: 无
         */
        synchronized(lock) { session }?.stopTalk()
    }

    // 发送当前Wosee会话的云台方向命令
    fun sendPtz(h: Int, v: Int): Boolean {
        /** 将云台命令转发给当前 Wosee 直播会话
         *
         * :param h: 水平速度（正右负左）
         * :param v: 垂直速度（正上负下）
         * :return: 是否已发出
         */
        val s = synchronized(lock) { session } ?: return false
        return s.sendPtz(h, v)
    }

    /** 开始当前Wosee直播会话录像（把本地 TS 字节旁路写入文件）。 */
    fun startRecord(path: String): Boolean {
        val s = synchronized(lock) { session } ?: return false
        return s.startRecord(path)
    }

    /** 结束当前Wosee直播会话录像，返回原始 TS 文件路径。 */
    fun stopRecord(): String? {
        val s = synchronized(lock) { session } ?: return null
        return s.stopRecord()
    }

    /** 停止当前Wosee直播会话。 */
    fun stop() {
        val s = synchronized(lock) {
            val cur = session
            session = null
            cur
        }
        runCatching { s?.stop() }
    }
}

/** 本地 ByteArray 输出流（避免额外导入）。 */
private class ByteArrayOutputStream : java.io.ByteArrayOutputStream()
