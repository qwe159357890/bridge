package my.bridge.com.paperang

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 喵喵机 P1S 的一次连接会话：经典蓝牙串口（SPP，免配对）+ 打印时序。
 *
 * 所有方法都是阻塞调用，必须在后台线程执行。连接后保持套接字，
 * [probe] 探测协议并查询设备信息，[print] 打印一张位图，页面关闭时调用 [close]。
 *
 * 协议有两种，连上后由 [detectProtocol] 判断，结果记在 [protocol]：
 * - `02`：Protocol_02（经典机型）。连接后先发注册帧登记校验密钥。
 * - `A5`：Protocol_A5（新机型）。官方 App 连上后的第一步就是发 A5 探测帧，有应答即按 A5 处理。
 *
 * 找设备：先在已配对设备里按名称 [TARGET_NAME] 找，找不到按已知地址 [TARGET_MAC] 直连，
 * 所以不需要蓝牙发现，也就不需要扫描权限。
 */
class PaperangSession(private val log: (String) -> Unit) : Closeable {

    companion object {
        const val TARGET_NAME = "Paperang_P1S"
        const val TARGET_MAC = "C8:48:8A:B2:2B:0D"

        /** 串口服务 UUID（标准 SPP）。 */
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")

        /** 读线程结束的标记（放一个空数组进队列，唤醒等待方）。 */
        private val EOF = ByteArray(0)

        /** 打印开头可以连着发送的行数（约 3 厘米）。 */
        const val BURST_ROWS = 240

        /**
         * 之后匀速发送的速度，行/秒，约 6 毫米/秒。
         * P1S 标称打印速度 8 毫米/秒，这里取得慢一些留出余量。这个值还没有在真机上标定过，
         * 如果长内容仍然打不全，把它调小。
         */
        const val PACE_ROWS_PER_SEC = 48

        /**
         * 打印 [totalRows] 行允许用的最长时间（毫秒），超出就认为打印机不再接收。
         * = 连发等待 + 按匀速算出的发送时间 + 收尾走纸的余量。
         */
        fun printBudgetMs(totalRows: Int): Long =
            BURST_ROWS * 1000L / PACE_ROWS_PER_SEC + totalRows * 1000L / PACE_ROWS_PER_SEC + 20_000L

        /** 取应用当前的蓝牙适配器；设备不支持蓝牙时返回 null。 */
        fun adapter(context: Context): BluetoothAdapter? =
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

        /**
         * 测试图（宽 384 像素）：文字 + 16 级灰阶条 + 实心条 + 边框，高 200 行（约 2.5 厘米）。
         * 灰阶条用来看二值化的阈值位置，实心条和边框用来看数据有没有丢包、错位。
         *
         * [withRuler] 为 true 时右侧带刻度（每格 40 行，数字即行号，图高 240 行）：用来量出纸口到打印头的
         * 距离——打完后看出纸口处最后可见的数字，图高减去它就是还留在机身里的行数。v0.3.099 定走纸参数时
         * 用的就是这个办法（见 `docs/dev/paperang-change-ledger.md` §5.6）。
         */
        fun buildTestBitmap(timeText: String, withRuler: Boolean = false): Bitmap {
            val w = PaperangProtocol.WIDTH_PX
            val h = if (withRuler) 240 else 200
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawColor(Color.WHITE)
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.color = Color.BLACK
            p.typeface = Typeface.DEFAULT_BOLD
            p.textSize = 30f
            c.drawText("喵喵机 P1S 打印测试", 16f, 36f, p)
            p.typeface = Typeface.DEFAULT
            p.textSize = 22f
            c.drawText("Bridge 喵喵机打印", 16f, 70f, p)
            c.drawText(timeText, 16f, 98f, p)
            // 16 级灰阶条：每级 19 像素宽
            for (i in 0 until 16) {
                p.color = Color.argb(255, i * 17, i * 17, i * 17)
                c.drawRect(16f + i * 19f, 110f, 16f + (i + 1) * 19f, 142f, p)
            }
            p.color = Color.BLACK
            c.drawRect(16f, 150f, 328f, 158f, p)
            p.textSize = 20f
            c.drawText("abcdefgh 0123456789", 16f, 188f, p)
            if (withRuler) {
                p.textSize = 16f
                c.drawText("右侧刻度：每格 40 行", 16f, 224f, p)
                // 右侧刻度：横线在 y = 40 的整数倍处，数字即该处的行号
                for (row in 40..200 step 40) {
                    c.drawText(row.toString(), 336f, (row - 5).toFloat(), p)
                    c.drawRect(336f, row.toFloat(), 376f, (row + 1).toFloat(), p)
                }
            }
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f
            c.drawRect(4f, 4f, (w - 4).toFloat(), (h - 4).toFloat(), p)
            return bmp
        }
    }

    private var socket: BluetoothSocket? = null
    private var out: OutputStream? = null
    private val inbox = LinkedBlockingQueue<ByteArray>()
    private val parser = PaperangFrameParser()
    private val pending = ArrayDeque<ByteArray>()

    @Volatile
    private var closed = false

    @Volatile
    private var eof = false

    /** 连接被对端意外断开时回调（在 reader 线程上触发）。主动调用 [close] 不会触发。 */
    var onDisconnect: (() -> Unit)? = null

    /** 当前是否保持连接。 */
    val isOpen: Boolean get() = out != null && !eof && !closed

    /** 本次连接的设备名（页面显示用）。 */
    var deviceName: String = ""
        private set

    /** 当前使用的协议：`02` 或 `A5`。连接后、探测前按 `02` 处理。 */
    var protocol: String = "02"
        private set

    /** 探测到的序列号（Protocol_02 时由 GET_SN 填充）。 */
    var serial: String = ""
        private set

    /** 探测到的固件版本（Protocol_02 时由 GET_VERSION 填充）。 */
    var firmware: String = ""
        private set

    /** Protocol_02 的注册帧是否得到应答。 */
    var registered: Boolean = false
        private set

    /** 本次连接期间是否收到过打印机的任何数据。 */
    var receivedAny: Boolean = false
        private set

    /** Protocol_A5 的单包上限，由打印机上报（命令 1,20）；上报前按 4096 估算。 */
    private var a5MaxLen = 4096

    /** 建立串口连接；成功返回 true。失败原因会写进日志。 */
    @SuppressLint("MissingPermission") // 调用前已检查 BLUETOOTH_CONNECT（Android 12+）
    fun connect(adapter: BluetoothAdapter): Boolean {
        close()
        closed = false
        val bonded = try {
            adapter.bondedDevices ?: emptySet()
        } catch (e: Exception) {
            emptySet()
        }
        val names = bonded.mapNotNull { it.name }
        log("已配对设备：${if (names.isEmpty()) "无" else names.joinToString("、")}")
        val device = bonded.firstOrNull { it.name == TARGET_NAME }
            ?: bonded.firstOrNull { it.name?.startsWith("Paperang") == true }
            ?: adapter.getRemoteDevice(TARGET_MAC).also {
                log("已配对列表里没有 $TARGET_NAME，按已知地址 $TARGET_MAC 直连")
            }
        deviceName = try {
            device.name ?: TARGET_MAC
        } catch (e: Exception) {
            TARGET_MAC
        }
        log("连接 $deviceName（${device.address}）…")

        adapter.cancelDiscovery()
        var s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
        try {
            s.connect()
        } catch (e: IOException) {
            try {
                s.close()
            } catch (_: Exception) {
            }
            if (closed) throw e
            log("标准串口通道连接失败（$e），改用通道 1 重试…")
            s = channel1Socket(device)
            try {
                s.connect()
            } catch (e2: IOException) {
                try {
                    s.close()
                } catch (_: Exception) {
                }
                throw e2
            }
        }

        if (closed) {
            try {
                s.close()
            } catch (_: Exception) {
            }
            throw IOException("已取消")
        }
        socket = s
        out = s.outputStream
        eof = false
        registered = false
        receivedAny = false
        protocol = "02"
        inbox.clear()
        pending.clear()
        val sock = s
        Thread({
            val buf = ByteArray(4096)
            try {
                val input = sock.inputStream
                while (!closed) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) inbox.offer(buf.copyOf(n))
                }
            } catch (e: IOException) {
                // 调用 close() 关闭套接字时 read 会抛异常，属正常退出
            } finally {
                eof = true
                inbox.offer(EOF)
                // 不是我们主动 close 时，说明是对端断开（空闲超时、官方 App 抢占等），通知上层
                if (!closed) onDisconnect?.invoke()
            }
        }, "paperang-reader").apply {
            isDaemon = true
            start()
        }
        log("✓ 已连接")
        // 刚连上时给打印机一点准备时间
        SystemClock.sleep(300)
        return true
    }

    override fun close() {
        if (closed && socket == null) return
        closed = true
        val s = socket
        socket = null
        out = null
        if (s != null) {
            try {
                s.close()
            } catch (_: Exception) {
            }
            log("已断开")
        }
        inbox.offer(EOF)
    }

    /**
     * 探测协议（官方 App 连接后的第一步）：发 A5 协议版本查询（命令 1,21），
     * 1.5 秒内收到 A5 应答即为 `A5`，否则按 `02` 处理。结果写入 [protocol]。
     */
    fun detectProtocol(): String {
        log("① 发 A5 协议版本探测帧")
        send(PaperangProtocol.packA5Cmd(1, 21))
        val f = recv(1500)
        protocol = if (f != null && f.head == 0xA5) "A5" else "02"
        return protocol
    }

    /**
     * 连接后的探测与查询。返回 true 表示打印机已就绪（确认了协议，Protocol_02 时注册帧也得到了应答）。
     * 单项查询失败不中断，只记日志。
     */
    fun probe(): Boolean {
        if (detectProtocol() == "A5") {
            log("✓ 打印机应答了 A5 探测帧，使用 Protocol_A5")
            queryA5(1, 1, "设备信息")
            queryA5(1, 2, "序列号")
            queryA5(1, 8, "机型")
            queryA5(1, 7, "软件版本")
            queryA5(1, 20, "单包上限")?.let {
                // 应答数据域 = 结果码(1) + 长度(2B 小端) + 值；值是 2 字节小端的字节数
                if (it.size >= 2) {
                    le16(it.copyOfRange(it.size - 2, it.size)).takeIf { v -> v > 0 }?.let { v -> a5MaxLen = v }
                }
            }
            log("单包上限按 $a5MaxLen 字节处理")
            log("查询完成")
            return true
        }
        log("A5 探测帧没有应答，按 Protocol_02 处理")

        log("② 注册 CRC 密钥（最多试 3 次）")
        val key = byteArrayOf(0x21, 0x95.toByte(), 0x76, 0x35.toByte())
        for (attempt in 1..3) {
            send(PaperangProtocol.pack(P02.SET_CRC_KEY, 0, key))
            val f = recv(2000)
            when {
                f == null -> log("  第 $attempt 次：2000 毫秒内没有应答")
                f.head == 0x02 && f.key == P02.SET_CRC_KEY -> {
                    val status = if (f.payload.size >= 4) le32(f.payload) else 0L
                    if (status == 0L) {
                        registered = true
                        log("  ✓ 注册成功，打印机使用 Protocol_02")
                    } else {
                        log("  ✗ 打印机要求 Protocol_07（状态 = $status），本功能只支持 Protocol_02")
                    }
                }
                else -> log("  第 $attempt 次收到意外应答：帧头 ${hex(f.head)}、命令 ${hex(f.key)}")
            }
            if (f != null) break
        }
        if (registered) {
            log("③ 查序列号")
            query02(P02.GET_SN)?.let { serial = ascii(it); log("  序列号：$serial") }
            log("④ 设浓度 ${PaperangProtocol.DENSITY}")
            query02(P02.SET_DENSITY, expect = P02.SET_DENSITY, params = byteArrayOf(PaperangProtocol.DENSITY.toByte()))
            log("⑤ 查机型")
            query02(P02.GET_MODEL)?.let { log("  机型：${ascii(it)}") }
            log("⑥ 查电量")
            query02(P02.GET_BATTERY)?.let { logRaw("电量", it) }
            log("⑦ 查固件版本")
            query02(P02.GET_VERSION)?.let { firmware = ascii(it); log("  版本原始数据：${PaperangProtocol.toHex(it)}  文本：$firmware") }
            log("⑧ 查打印里程")
            query02(P02.GET_PRINTED_LINES)?.let { logRaw("里程", it) }
            log("⑨ 查是否空闲")
            query02(P02.GET_IDLE)?.let { logRaw("空闲状态", it) }
            log("⑩ 设连续纸")
            query02(P02.SET_PAPER_TYPE, expect = P02.SET_PAPER_TYPE, params = byteArrayOf(0))
            log("查询完成")
            return true
        }

        log("注册帧 3 次都没有应答。不经注册直接查询，看打印机是否回应")
        log("③ 查序列号")
        query02(P02.GET_SN, waitMs = 2500)?.let { log("  序列号：${ascii(it)}") }
        log("④ 查机型")
        query02(P02.GET_MODEL, waitMs = 2500)?.let { log("  机型：${ascii(it)}") }
        log("⑤ 查是否空闲")
        query02(P02.GET_IDLE, waitMs = 2500)?.let { logRaw("空闲状态", it) }
        log(if (receivedAny) "打印机有回应，但不应答注册帧" else "打印机对查询命令也没有任何回应")
        return false
    }

    // 设置打印浓度
    /**
     * 设置打印浓度（仅 Protocol_02；A5 浓度机制不同，暂不处理）。
     *
     * 由 PC 端下发的浓度字节直接透传，PC 端浅/标准/深分别对应 55/75/95。
     *
     * @param density 浓度字节 0–255
     */
    fun setDensity(density: Int) {
        if (protocol != "02") return
        query02(P02.SET_DENSITY, expect = P02.SET_DENSITY, params = byteArrayOf(density.toByte()))
    }

    /**
     * 打印测试页。回归测试用：改动协议、分包、位图转换或走纸之后打一张，
     * 看文字是否清晰、实心条有没有缺口（缺包）、边框是否完整、最后一行是否已送出出纸口。
     */
    fun printTestPage(withRuler: Boolean = false) {
        val bmp = buildTestBitmap(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date()), withRuler)
        print(bmp, dither = false)
    }

    /** 打印一张位图：适配、二值化、裁空白行 → 按当前协议分包写出 → 走纸。 */
    fun print(bitmap: Bitmap, dither: Boolean) = printData(PaperangProtocol.render(bitmap, dither).data)

    /**
     * 打印一份已经渲染好的 1bpp 数据（每行 [PaperangProtocol.lineBytes] 字节，宽 384 像素）。
     *
     * 打印机边接收边打印，能缓存的数据有限。开头 [BURST_ROWS] 行连着发，之后每发一包都等打印机
     * 把多出来的部分打完再发下一包。不这样做的后果是内容稍长时缓存塞满，打印机不再接收，
     * 只打出一部分，发送也一直结束不了。
     *
     * @param onProgress 每发完一包回调（已发包数， 总包数），在发送线程上执行。
     */
    fun printData(data: ByteArray, onProgress: ((Int, Int) -> Unit)? = null) {
        val rows = data.size / PaperangProtocol.lineBytes
        val o = out ?: throw IOException("未连接")
        val t0 = SystemClock.elapsedRealtime()
        // 每一项是「一帧 + 这一帧含多少行」
        val units: List<Pair<ByteArray, Int>>
        if (protocol == "A5") {
            val chunkBytes = PaperangProtocol.a5ChunkBytes(a5MaxLen)
            val list = ArrayList<Pair<ByteArray, Int>>()
            var seq = 0
            var off = 0
            while (off < data.size) {
                val end = minOf(off + chunkBytes, data.size)
                list += PaperangProtocol.buildA5Chunk(data.copyOfRange(off, end), seq) to ((end - off) / PaperangProtocol.lineBytes)
                seq++
                off = end
            }
            units = list
        } else {
            units = PaperangProtocol.buildPrintFrames(data).map { it to PaperangProtocol.LINES_PER_PACKET }
        }
        val isA5 = protocol == "A5"
        log("位图：宽 ${PaperangProtocol.WIDTH_PX}、高 $rows 行，共 ${data.size} 字节；Protocol_${if (isA5) "A5" else "02"}，分 ${units.size} 包")
        if (isA5) send(PaperangProtocol.packA5Cmd(5, 25))

        var sentRows = 0
        for ((i, u) in units.withIndex()) {
            val ahead = sentRows - BURST_ROWS
            if (ahead > 0) {
                val wait = ahead * 1000L / PACE_ROWS_PER_SEC - (SystemClock.elapsedRealtime() - t0)
                if (wait > 0) SystemClock.sleep(wait)
            }
            o.write(u.first)
            o.flush()
            sentRows += u.second
            onProgress?.invoke(i + 1, units.size)
            if (i % 10 == 0 || i == units.lastIndex) log("  已发送 ${i + 1}/${units.size} 包")
        }
        if (isA5) {
            send(PaperangProtocol.packA5Cmd(5, 26))
            val feed = PaperangProtocol.FEED_PARAM_A5
            send(PaperangProtocol.packA5Cmd(5, 22, byteArrayOf(feed.toByte(), (feed shr 8).toByte())))
            log("✓ 已发送完毕（Protocol_A5），结束走纸参数 $feed，用时 ${SystemClock.elapsedRealtime() - t0} 毫秒")
        } else {
            send(PaperangProtocol.packFeed(PaperangProtocol.FEED_LINES_02))
            log("✓ 已发送完毕（Protocol_02）并走纸 ${PaperangProtocol.FEED_LINES_02} 行，用时 ${SystemClock.elapsedRealtime() - t0} 毫秒")
        }
    }

    /** 通道 1 的套接字。按通道号建套接字的方法都不在公开接口里（官方 SDK 也是走通道 1 兜底），
     * 所以用反射：先试不安全（免配对）的，再试加密的；都不可用时抛出异常，由调用方处理。 */
    @SuppressLint("MissingPermission", "PrivateApi")
    private fun channel1Socket(device: android.bluetooth.BluetoothDevice): BluetoothSocket {
        for (name in listOf("createInsecureRfcommSocket", "createRfcommSocket")) {
            try {
                val m = android.bluetooth.BluetoothDevice::class.java.getMethod(name, Int::class.javaPrimitiveType)
                return m.invoke(device, 1) as BluetoothSocket
            } catch (e: Exception) {
                log("$name 不可用（$e）")
            }
        }
        throw IOException("无法建立通道 1 的串口连接")
    }

    /** 发一帧 Protocol_02 命令并等应答；返回数据域，失败返回 null。 */
    private fun query02(cmd: Int, expect: Int = cmd + 1, params: ByteArray = byteArrayOf(1), waitMs: Long = 1500): ByteArray? {
        send(PaperangProtocol.pack(cmd, 0, params))
        val f = recv(waitMs)
        if (f == null) {
            log("  命令 ${hex(cmd)}：${waitMs} 毫秒内没有应答")
            return null
        }
        if (f.head != 0x02 || f.key != expect) {
            log("  命令 ${hex(cmd)}：应答不符（收到帧头 ${hex(f.head)}、命令 ${hex(f.key)}，期望命令 ${hex(expect)}）")
            return null
        }
        return f.payload
    }

    /** 发一条 Protocol_A5 命令并等应答（应答的子命令字应与请求一致）；返回参数域，失败返回 null。 */
    private fun queryA5(func: Int, child: Int, title: String): ByteArray? {
        send(PaperangProtocol.packA5Cmd(func, child))
        val f = recv(1500)
        if (f == null) {
            log("  $title：1500 毫秒内没有应答")
            return null
        }
        if (f.head != 0xA5 || f.key != child) {
            log("  $title：应答不符（收到帧头 ${hex(f.head)}、子命令 ${hex(f.key)}）")
            return null
        }
        log("  $title：${PaperangProtocol.toHex(f.payload)}  文本：${ascii(f.payload)}")
        return f.payload
    }

    private fun send(frame: ByteArray) {
        val o = out ?: throw IOException("未连接")
        log("→ ${PaperangProtocol.toHex(frame)}")
        o.write(frame)
        o.flush()
    }

    /**
     * 查询电量（Protocol_A5，命令 1,11）。返回整数电量（百分比），不应答返回 null。
     * 依据：官方 App `Protocol_A5.getSystemDeviceBattery` + `Protocol_A5.parse`，
     * 应答参数域 = 结果码(1) + 长度(2B 小端) + 值(长度字节、小端整数)，值除以 10 即百分比
     * （真机原始值 1000 → 100%，见台账 §十一）。
     */
    fun queryBattery(): Int? {
        return if (protocol == "A5") {
            queryBatteryA5()
        } else {
            query02(P02.GET_BATTERY)?.let { if (it.isNotEmpty()) it[0].toInt() and 0xFF else null }
        }
    }

    // 查询电量（Protocol_A5 命令 1,11，跳过异步状态帧，按 2 字节小端值除以 10 得百分比）
    private fun queryBatteryA5(): Int? {
        send(PaperangProtocol.packA5Cmd(1, 11))
        val deadline = SystemClock.elapsedRealtime() + 1500L
        while (true) {
            val left = deadline - SystemClock.elapsedRealtime()
            if (left <= 0) {
                log("  电量查询：1500 毫秒内没有收到匹配应答")
                return null
            }
            val f = recv(left) ?: return null
            // 打印状态等异步帧（子命令 0x16~0x1B）会插在应答前，跳过继续等电量帧
            if (f.head != 0xA5 || f.key != 11) {
                log("  电量查询：跳过异步帧（帧头 ${hex(f.head)}、子命令 ${hex(f.key)}）")
                continue
            }
            // 应答参数域 = 结果码(1) + 长度(2B 小端) + 值；结果码 1 为成功，其余视为失败
            val p = f.payload
            if (p.size < 4) {
                log("  电量查询：应答过短（${PaperangProtocol.toHex(p)}）")
                return null
            }
            val result = p[0].toInt() and 0xFF
            if (result != 1) {
                log("  电量查询：打印机返回失败码 $result（${PaperangProtocol.toHex(p)}）")
                return null
            }
            val valueLen = (p[1].toInt() and 0xFF) or ((p[2].toInt() and 0xFF) shl 8)
            if (valueLen <= 0 || p.size < 3 + valueLen) {
                log("  电量查询：长度字段异常（$valueLen，原始 ${PaperangProtocol.toHex(p)}）")
                return null
            }
            var raw = 0L
            for (i in 0 until valueLen) raw = raw or ((p[3 + i].toLong() and 0xFF) shl (8 * i))
            val percent = (raw / 10L).toInt().coerceIn(0, 100)
            log("  电量查询：原始 ${PaperangProtocol.toHex(p)}，原始值 $raw，换算为 $percent%")
            return percent
        }
    }

    /** 取下一帧完整应答（02 或 A5）；超时或连接断开返回 null。 */
    private fun recv(timeoutMs: Long): PaperangProtocol.Frame? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            pending.removeFirstOrNull()?.let { return PaperangProtocol.parse(it) }
            if (eof) return null
            val left = deadline - SystemClock.elapsedRealtime()
            if (left <= 0) return null
            val chunk = inbox.poll(left, TimeUnit.MILLISECONDS) ?: return null
            if (chunk.isEmpty()) {
                log("连接已被对端关闭")
                return null
            }
            receivedAny = true
            log("← 收到 ${chunk.size} 字节：${PaperangProtocol.toHex(chunk)}")
            pending.addAll(parser.feed(chunk))
        }
    }

    private fun logRaw(title: String, b: ByteArray) {
        log("  ${title}原始数据：${PaperangProtocol.toHex(b)}")
        if (b.size >= 2) log("  ${title}按 2 字节小端解读：${le16(b)}")
        if (b.isNotEmpty()) log("  ${title}首字节：${b[0].toInt() and 0xFF}")
    }

    private fun le16(b: ByteArray): Int =
        (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8)

    private fun le32(b: ByteArray): Long =
        (b[0].toLong() and 0xFF) or ((b[1].toLong() and 0xFF) shl 8) or
            ((b[2].toLong() and 0xFF) shl 16) or ((b[3].toLong() and 0xFF) shl 24)

    private fun ascii(b: ByteArray): String =
        b.toString(Charsets.US_ASCII).trimEnd('\u0000').trim { it <= ' ' }

    private fun hex(v: Int): String = String.format("0x%02X", v and 0xFF)
}
