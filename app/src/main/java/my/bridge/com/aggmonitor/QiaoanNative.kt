package my.bridge.com.aggmonitor

import android.content.Context

/**
 * 乔安智联原生 SDK JNI 桥接（arm64-v8a）。
 *
 * 加载的官方 64 位库（app/src/main/jniLibs/arm64-v8a）：
 * - TUTK 老款：libTUTKGlobalAPIsT.so / libIOTCAPIsT.so / libAVAPIsT.so
 * - JaRTC/OVT 新款：librtcsdk.so / libja-rtc.so
 * - 自编译桥接：libqiaoan_jni.so（源码 app/src/main/cpp/qiaoan_jni.cpp）
 */
object QiaoanNative {

    @Volatile
    private var loaded = false

    /** 按依赖顺序加载全部原生库（幂等，失败抛出明确异常）。 */
    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        System.loadLibrary("TUTKGlobalAPIsT")
        System.loadLibrary("IOTCAPIsT")
        System.loadLibrary("AVAPIsT")
        runCatching { System.loadLibrary("json-c") }
        System.loadLibrary("rtcsdk")
        System.loadLibrary("ja-rtc")
        System.loadLibrary("qiaoan_jni")
        loaded = true
    }

    // ---------- TUTK（老款双镜头 H.264/AAC） ----------

    /** 初始化 TUTK SDK（SetLicenseKey + IOTC_Initialize2 + avInitialize）。成功返回 0。 */
    external fun tutkInit(license: String): Int

    /** 连接设备 UID，成功返回 session id（<0 失败）。 */
    external fun tutkConnect(uid: String): Int

    /** 打开指定通道的 AV 会话，成功返回 avIndex（<0 失败）。 */
    external fun tutkOpenChannel(sid: Int, ch: Int, user: String, pwd: String): Int

    /** 发送 IOCtrl 命令（payload 可为 null/空）。 */
    external fun tutkSendIoctrl(ai: Int, cmd: Int, payload: ByteArray?): Int

    /** 取一帧 H.264 数据写入 out，返回帧长；负数为错误码（-300 超时 / -301 断连等）。 */
    external fun tutkRecvFrame(ai: Int, out: ByteArray): Int

    /** 取一帧 AAC-ADTS 音频写入 out，返回帧长；负数为错误码。 */
    external fun tutkRecvAudio(ai: Int, out: ByteArray): Int

    /** 停止并释放指定 AV 通道。 */
    external fun tutkStopChannel(ai: Int, sid: Int, ch: Int)

    /** 关闭 IOTC 会话。 */
    external fun tutkCloseSession(sid: Int): Int

    /** 关闭自动唤醒（结束取流后的轻量清理）。 */
    external fun tutkDeinit()

    // ---------- JaRTC / OVT（新款 I420 视频回调） ----------

    /**
     * 初始化 JaRTC/OVT（配置证书与日志目录、注册回调），成功返回 0。
     * Android 版 RtcForappInitiate 需要 JavaVM + Context（对齐官方 rtcInitiate 签名）。
     */
    external fun ovtInit(context: Context, certDir: String, logDir: String): Int

    /** 发起 P2P 连接，成功返回会话句柄（<0 失败）。 */
    external fun ovtStartP2P(uid: String, pwd: String): Int

    /** 开启接收媒体数据（返回 >=0 表示成功）。 */
    external fun ovtSetShouldReceive(handle: Int): Int

    /** 开/关扬声器（取流播放由本地 ExoPlayer 负责，这里关闭 SDK 自身声音）。 */
    external fun ovtEnableSpeaker(handle: Int, on: Boolean): Int

    /** 开/关麦克风（对讲暂不使用，默认关闭）。 */
    external fun ovtEnableMic(handle: Int, on: Boolean): Int

    /** 发送用户数据帧（SDK 信令命令：511/767/66336 等）。 */
    external fun ovtSendUserData(handle: Int, data: ByteArray): Int

    /**
     * 取一帧 I420 原始画面（阻塞最多约 500ms）。
     *
     * @return 拷贝字节数（w*h*3/2）；-1 表示暂无新帧，-2 表示输出缓冲不足
     */
    external fun ovtRecvFrame(out: ByteArray, meta: IntArray): Int

    /**
     * 读取一包解密后的 OVT 音频 RTP（PT=100）写入 out。
     *
     * @return 包长度；0 表示队列暂无数据；-1 表示输出缓冲不足（该包已丢弃）
     */
    external fun ovtReadAudioRtp(out: ByteArray): Int

    /** OVT 音频 hook（SRTP 解密出口抓包）是否安装成功。 */
    external fun ovtAudioHookReady(): Boolean

    /** 读取 OVT 音频 hook 统计：[unprotect成功数, PT100包数, 已入队, 丢弃数]。 */
    external fun ovtAudioHookCounters(out: LongArray)

    /** 停止 P2P 连接。 */
    external fun ovtStopP2P(handle: Int): Int

    /** 结束 JaRTC/OVT 并清理全局资源。 */
    external fun ovtTerminate()
}
