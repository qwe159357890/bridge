package my.bridge.com.lockconfig

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper

import androidx.core.content.ContextCompat

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

import my.bridge.com.core.common.DiagLog

/** 本地从服务器状态。 */
enum class LockConfigServerStatus { STOPPED, STARTING, RUNNING, STOPPING, ERROR }

/** 本地从服务器对外状态快照（状态、提示、端口、本机地址、启动时间、当前运行方案）。 */
data class LockConfigServerState(
    val status: LockConfigServerStatus = LockConfigServerStatus.STOPPED,
    val message: String = "未运行",
    val port: Int = 0,
    val addresses: List<String> = emptyList(),
    val startedAt: Long = 0L,
    val profile: LockConfigProfile = LockConfigProfile.DOOR,
)

/**
 * 配置从服务器状态机——对照 SshServerController 的启停编排范式，支持方案切换热重启。
 *
 * 用户意愿（LockConfigStore.serverEnabled）与运行事实（本状态机）分离：
 * START_STICKY 重建只看意愿；页面只改意愿并调启停；切换方案走 [restart] 热切换。
 */
object LockConfigServerController {

    private const val TAG = "LockCfg"

    private val _state = MutableStateFlow(LockConfigServerState())
    val state: StateFlow<LockConfigServerState> = _state.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())

    // 状态统一切主线程写（与 SshServerController 惯例一致）
    private fun publish(block: (LockConfigServerState) -> LockConfigServerState) {
        mainHandler.post { _state.value = block(_state.value) }
    }

    // 服务回调：进入启动中状态
    fun onStarting(port: Int, profile: LockConfigProfile) = publish {
        it.copy(
            status = LockConfigServerStatus.STARTING,
            message = "正在启动${profile.displayName}从服务器…",
            port = port,
            startedAt = 0L,
            profile = profile,
        )
    }

    // 服务回调：进入运行中状态并记录本机地址
    fun onStarted(port: Int, addresses: List<String>, profile: LockConfigProfile) = publish {
        it.copy(
            status = LockConfigServerStatus.RUNNING,
            message = "运行中",
            port = port,
            addresses = addresses,
            startedAt = System.currentTimeMillis(),
            profile = profile,
        )
    }

    // 服务回调：进入异常状态
    fun onError(message: String) = publish {
        it.copy(status = LockConfigServerStatus.ERROR, message = message)
    }

    // 服务回调：进入停止中状态
    fun onStopping() = publish {
        it.copy(status = LockConfigServerStatus.STOPPING, message = "正在停止…")
    }

    // 服务回调：回到未运行状态
    fun onStopped() = publish {
        it.copy(status = LockConfigServerStatus.STOPPED, message = "未运行", port = 0, addresses = emptyList(), startedAt = 0L)
    }

    // 启动本地服务（当前激活方案）：若已在运行同一方案直接返回；若运行的是其它方案则热切换为本方案
    fun start(context: Context): Boolean {
        val profile = LockConfigStore.activeProfile(context)
        val s = _state.value.status
        val activeNow = (s == LockConfigServerStatus.RUNNING || s == LockConfigServerStatus.STARTING) &&
            LockConfigServerService.isActive()
        LockConfigStore.setServerEnabled(context, true)
        if (activeNow) {
            if (_state.value.profile == profile) return true
            return requestSwitch(context, profile)
        }
        val intent = Intent(context, LockConfigServerService::class.java)
            .setAction(LockConfigServerService.ACTION_START)
        return try {
            ContextCompat.startForegroundService(context, intent)
            publish {
                it.copy(
                    status = LockConfigServerStatus.STARTING,
                    message = "正在启动${profile.displayName}从服务器…",
                    profile = profile,
                )
            }
            true
        } catch (e: Exception) {
            DiagLog.e(TAG, "startForegroundService 启动失败", e)
            LockConfigStore.setServerEnabled(context, false)
            publish {
                it.copy(
                    status = LockConfigServerStatus.ERROR,
                    message = "启动失败：${e.message}（请在前台操作）",
                )
            }
            false
        }
    }

    // 下发热切换动作：保持服务与通知不中断，按最新激活方案重新绑定端口
    private fun requestSwitch(context: Context, profile: LockConfigProfile): Boolean {
        return try {
            context.startService(
                Intent(context, LockConfigServerService::class.java)
                    .setAction(LockConfigServerService.ACTION_SWITCH)
            )
            publish {
                it.copy(
                    status = LockConfigServerStatus.STARTING,
                    message = "正在切换为${profile.displayName}…",
                    profile = profile,
                )
            }
            true
        } catch (e: Exception) {
            DiagLog.e(TAG, "切换方案重启服务失败", e)
            publish { it.copy(status = LockConfigServerStatus.ERROR, message = "切换方案失败：${e.message}") }
            false
        }
    }

    // 停止本地服务：清用户意愿并下发停止（未运行时不拉起空服务）
    fun stop(context: Context) {
        LockConfigStore.setServerEnabled(context, false)
        val s = _state.value.status
        if ((s == LockConfigServerStatus.STOPPED || s == LockConfigServerStatus.ERROR) &&
            !LockConfigServerService.isActive()
        ) {
            onStopped()
            return
        }
        onStopping()
        try {
            context.startService(
                Intent(context, LockConfigServerService::class.java)
                    .setAction(LockConfigServerService.ACTION_STOP)
            )
        } catch (e: Exception) {
            DiagLog.e(TAG, "下发停止失败", e)
            publish { it.copy(status = LockConfigServerStatus.ERROR, message = "停止失败：${e.message}") }
        }
    }
}
