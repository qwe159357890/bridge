package my.bridge.com.aggmonitor

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.SocketFactory

/**
 * 千里眼 relay RTSP 修正 SocketFactory。
 *
 * 问题：千里眼 relay 返回的 SDP 中 `a=range:npt=61.61` 缺少区间结束符 `-`，
 * Media3 的 RtspSessionTiming 严格正则（要求 `npt=xx-`）直接抛 ParserException
 * → 播放器显示 “Source error”。ffmpeg/VLC 对此较宽容所以 Python 参考端未暴露。
 *
 * 处理：在 RTSP 响应通道上做透明改写——识别 RTSP 文本消息（含 Content-Length 的 SDP 正文），
 * 把缺少 `-` 的 `a=range:npt=...` 行补成 `a=range:npt=...-` 并同步修正 Content-Length；
 * 对 `$` 开头的 TCP 交织二进制 RTP 帧原样透传，不破坏媒体数据。
 */
class QlySdpFixSocketFactory : SocketFactory() {

    // 建立到 relay 的 TCP 连接并套上 SDP 修正层
    override fun createSocket(host: String, port: Int): Socket {
        /** 连接指定 host:port 并返回修正后的 Socket
         *
         * :param host: 主机地址
         * :param port: 端口
         * :return: 带 SDP 修正的 Socket
         */
        val raw = Socket()
        raw.connect(InetSocketAddress(host, port), 8000)
        raw.tcpNoDelay = true
        return SdpFixSocket(raw)
    }

    // 带本地绑定的重载：忽略本地绑定即可满足 RTSP 客户端
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        createSocket(host, port)

    // InetAddress 版本重载
    override fun createSocket(address: InetAddress, port: Int): Socket =
        createSocket(address.hostAddress ?: "", port)

    // InetAddress + 本地绑定重载
    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        createSocket(address.hostAddress ?: "", port)

    // 无参重载（未连接占位）
    override fun createSocket(): Socket = Socket()
}

// 包装真实 Socket，只改写输入流中的 RTSP 文本消息
private class SdpFixSocket(private val delegate: Socket) : Socket() {

    private val fixedInput: InputStream by lazy { SdpFixInputStream(delegate.getInputStream()) }

    // 返回 SDP 修正输入流
    override fun getInputStream(): InputStream = fixedInput

    // 返回原始输出流
    override fun getOutputStream(): OutputStream = delegate.getOutputStream()

    // 关闭底层连接
    override fun close() = delegate.close()

    // 是否已关闭
    override fun isClosed(): Boolean = delegate.isClosed

    // 是否已连接
    override fun isConnected(): Boolean = delegate.isConnected

    // 设置读超时
    override fun setSoTimeout(timeout: Int) {
        delegate.soTimeout = timeout
    }

    // 读取读超时
    override fun getSoTimeout(): Int = delegate.soTimeout

    // 设置 TCP_NODELAY
    override fun setTcpNoDelay(on: Boolean) {
        delegate.tcpNoDelay = on
    }

    // 读取 TCP_NODELAY
    override fun getTcpNoDelay(): Boolean = delegate.tcpNoDelay

    // 对端地址
    override fun getInetAddress(): InetAddress? = delegate.inetAddress

    // 对端端口
    override fun getPort(): Int = delegate.port

    // 本端地址
    override fun getLocalAddress(): InetAddress? = delegate.localAddress

    // 本端端口
    override fun getLocalPort(): Int = delegate.localPort

    // 对端地址描述
    override fun getRemoteSocketAddress(): java.net.SocketAddress? = delegate.remoteSocketAddress

    // 本端地址描述
    override fun getLocalSocketAddress(): java.net.SocketAddress? = delegate.localSocketAddress

    // 关闭输出
    override fun shutdownOutput() = delegate.shutdownOutput()

    // 关闭输入
    override fun shutdownInput() = delegate.shutdownInput()
}

// RTSP 文本/交织二进制流解析与 SDP range 修正输入流
private class SdpFixInputStream(private val src: InputStream) : InputStream() {

    private var pending = ByteArray(0)
    private var pos = 0

    // 读取单字节
    override fun read(): Int {
        if (!ensure()) return -1
        return pending[pos++].toInt() and 0xFF
    }

    // 批量读取
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (!ensure()) return -1
        val n = minOf(len, pending.size - pos)
        System.arraycopy(pending, pos, b, off, n)
        pos += n
        return n
    }

    // 可读字节估计
    override fun available(): Int {
        val remain = pending.size - pos
        return remain + runCatching { src.available() }.getOrDefault(0)
    }

    // 关闭底层流
    override fun close() = src.close()

    // 确保 pending 有数据可读
    private fun ensure(): Boolean {
        if (pos < pending.size) return true
        pending = ByteArray(0)
        pos = 0
        val msg = readOneMessage() ?: return false
        pending = msg
        return true
    }

    // 解析下一条 RTSP 文本消息或交织二进制帧
    private fun readOneMessage(): ByteArray? {
        val first = src.read()
        if (first < 0) return null
        // TCP 交织二进制帧：$ + channel + 2B big-endian length + payload
        if (first == 0x24) {
            val ch = src.read()
            val hi = src.read()
            val lo = src.read()
            if (ch < 0 || hi < 0 || lo < 0) return null
            val len = ((hi and 0xFF) shl 8) or (lo and 0xFF)
            val out = ByteArray(4 + len)
            out[0] = 0x24
            out[1] = ch.toByte()
            out[2] = hi.toByte()
            out[3] = lo.toByte()
            readFully(out, 4, len)
            return out
        }
        // RTSP 文本响应：读取到空行（\r\n\r\n 或 \n\n）
        val head = ByteArrayOutputStream()
        head.write(first)
        while (true) {
            val b = src.read()
            if (b < 0) {
                val partial = head.toByteArray()
                return if (partial.isEmpty()) null else partial
            }
            head.write(b)
            val arr = head.toByteArray()
            val n = arr.size
            if (n >= 4 && arr[n - 4] == '\r'.code.toByte() && arr[n - 3] == '\n'.code.toByte() &&
                arr[n - 2] == '\r'.code.toByte() && arr[n - 1] == '\n'.code.toByte()
            ) break
            if (n >= 2 && arr[n - 2] == '\n'.code.toByte() && arr[n - 1] == '\n'.code.toByte()) break
            if (n > 65536) break
        }
        val headerBytes = head.toByteArray()
        val headerText = String(headerBytes, Charsets.ISO_8859_1)
        var contentLen = 0
        for (rawLine in headerText.split('\n')) {
            val line = rawLine.trimEnd('\r')
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLen = line.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        val body = if (contentLen > 0) {
            val b = ByteArray(contentLen)
            val got = readFully(b, 0, contentLen)
            if (got < contentLen) b.copyOf(got) else b
        } else {
            ByteArray(0)
        }
        val fixedBody = fixRangeLines(body)
        val headerOut = rewriteHeader(
            headerText,
            if (fixedBody.size != body.size) fixedBody.size else null,
        ).toByteArray(Charsets.ISO_8859_1)
        val out = ByteArray(headerOut.size + fixedBody.size)
        System.arraycopy(headerOut, 0, out, 0, headerOut.size)
        System.arraycopy(fixedBody, 0, out, headerOut.size, fixedBody.size)
        return out
    }

    // 读满指定长度（返回实际读到字节数）
    private fun readFully(buf: ByteArray, off: Int, len: Int): Int {
        var got = 0
        while (got < len) {
            val n = src.read(buf, off + got, len - got)
            if (n < 0) break
            got += n
        }
        return got
    }

    // 修正 SDP 中缺少 '-' 的 a=range:npt=... 行
    private fun fixRangeLines(body: ByteArray): ByteArray {
        if (body.isEmpty()) return body
        val text = String(body, Charsets.ISO_8859_1)
        if (!text.contains("a=range:")) return body
        val parts = text.split('\n')
        var changed = false
        val sb = StringBuilder(text.length + 16)
        for ((idx, part) in parts.withIndex()) {
            if (idx > 0) sb.append('\n')
            val hasCr = part.endsWith("\r")
            var line = if (hasCr) part.dropLast(1) else part
            if (line.startsWith("a=range:")) {
                val value = line.trimEnd().substringAfter("a=range:")
                val isNpt = value.startsWith("npt=") || value.startsWith("npt:")
                if (isNpt && !value.contains('-')) {
                    line = line.trimEnd() + "-"
                    changed = true
                }
            }
            sb.append(line)
            if (hasCr) sb.append('\r')
        }
        return if (changed) sb.toString().toByteArray(Charsets.ISO_8859_1) else body
    }

    // 同步修正 RTSP 头里的 Content-Length 与 PLAY 响应的 Range 头（npt=xx 缺 '-'）
    private fun rewriteHeader(headerText: String, newContentLength: Int?): String {
        val parts = headerText.split('\n')
        val sb = StringBuilder(headerText.length + 16)
        for ((idx, part) in parts.withIndex()) {
            if (idx > 0) sb.append('\n')
            val hasCr = part.endsWith("\r")
            var line = if (hasCr) part.dropLast(1) else part
            if (newContentLength != null && line.startsWith("Content-Length:", ignoreCase = true)) {
                line = line.substringBefore(':') + ": " + newContentLength
            }
            if (line.startsWith("Range:", ignoreCase = true)) {
                val value = line.substringAfter(':').trim()
                if ((value.startsWith("npt=") || value.startsWith("npt:")) && !value.contains('-')) {
                    line = line.trimEnd() + "-"
                }
            }
            sb.append(line)
            if (hasCr) sb.append('\r')
        }
        return sb.toString()
    }
}
