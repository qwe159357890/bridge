package my.bridge.com.radio

import java.util.concurrent.atomic.AtomicBoolean

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper

import my.bridge.com.core.common.DiagLog

/**
 * 收音机网络状态监听。
 *
 * 仅在收音机播放/连接期间注册默认网络回调，网络断开/恢复时通知播放引擎；
 * 暂停、停止、释放时注销，避免常驻耗电。
 */
object RadioNetworkMonitor {

    private const val TAG = "收音机网络"
    private val mainHandler = Handler(Looper.getMainLooper())

    private var connectivityManager: ConnectivityManager? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var onLost: (() -> Unit)? = null
    private var onAvailable: (() -> Unit)? = null

    // 启动网络监听
    /**
     * 注册默认网络回调（幂等）
     *
     * @param context 应用上下文
     * @param onLost 网络断开回调（主线程）
     * @param onAvailable 网络恢复回调（主线程）
     */
    fun start(context: Context, onLost: () -> Unit, onAvailable: () -> Unit) {
        val app = context.applicationContext
        this.onLost = onLost
        this.onAvailable = onAvailable
        if (callback != null) return
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        val everLost = AtomicBoolean(false)
        val cb = object : ConnectivityManager.NetworkCallback() {
            // 默认网络可用
            /**
             * 默认网络恢复可用时触发主线程回调（仅真正断开后恢复才通知）
             *
             * @param network 可用网络
             */
            override fun onAvailable(network: Network) {
                if (!everLost.get()) return
                mainHandler.post {
                    if (!everLost.compareAndSet(true, false)) return@post
                    DiagLog.i(TAG, "[网络] 网络恢复可用")
                    this@RadioNetworkMonitor.onAvailable?.invoke()
                }
            }

            // 默认网络丢失
            /**
             * 默认网络断开时触发主线程回调
             *
             * @param network 丢失的网络
             */
            override fun onLost(network: Network) {
                mainHandler.post {
                    everLost.set(true)
                    DiagLog.w(TAG, "[网络] 网络已断开")
                    this@RadioNetworkMonitor.onLost?.invoke()
                }
            }
        }
        callback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }.onFailure {
            DiagLog.w(TAG, "[网络] 注册监听失败：${it.message}")
            callback = null
        }
    }

    // 停止网络监听
    /**
     * 注销默认网络回调（幂等）
     */
    fun stop() {
        val cm = connectivityManager
        val cb = callback
        callback = null
        connectivityManager = null
        onLost = null
        onAvailable = null
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }.onFailure {
                DiagLog.w(TAG, "[网络] 注销监听失败：${it.message}")
            }
        }
    }
}
