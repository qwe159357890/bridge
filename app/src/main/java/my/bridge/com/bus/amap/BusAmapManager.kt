package my.bridge.com.bus.amap

import android.content.Context

import com.amap.api.location.AMapLocationClient
import com.amap.api.maps.MapsInitializer
import com.amap.api.services.core.ServiceSettings
import timber.log.Timber

/**
 * 高德 SDK 管理器：隐私合规声明、Android 平台 Key 注入、ABI 与失败状态管理。
 * 所有 SDK 调用均用 Throwable 兜底，任何失败都不允许拖垮页面，统一走降级路径。
 */
object BusAmapManager {

    @Volatile
    private var privacyInitialized = false

    @Volatile
    private var appliedKey: String? = null

    @Volatile
    private var lastError: String? = null

    // 完成高德 SDK 隐私合规声明
    /**
     * 完成高德地图/搜索/定位 SDK 隐私合规声明（必须在创建任何 SDK 实例前调用）
     *
     * @param context 应用上下文
     * @return true 表示声明成功
     */
    fun ensurePrivacyCompliance(context: Context): Boolean {
        if (privacyInitialized) return true
        if (!BusAmapConfig.isAbiSupported()) return false
        return try {
            val app = context.applicationContext
            MapsInitializer.updatePrivacyShow(app, true, true)
            MapsInitializer.updatePrivacyAgree(app, true)
            ServiceSettings.updatePrivacyShow(app, true, true)
            ServiceSettings.updatePrivacyAgree(app, true)
            AMapLocationClient.updatePrivacyShow(app, true, true)
            AMapLocationClient.updatePrivacyAgree(app, true)
            privacyInitialized = true
            Timber.i("[实时公交] 高德 SDK 隐私合规声明完成")
            true
        } catch (t: Throwable) {
            lastError = "高德 SDK 初始化失败：${t.javaClass.simpleName}"
            Timber.w("[实时公交] $lastError", t)
            false
        }
    }

    // 注入高德 Android 平台 Key
    /**
     * 向高德地图/搜索/定位 SDK 注入 Android 平台 Key（已声明隐私合规；失败记录原因）
     *
     * @param context 应用上下文
     * @return true 表示 Key 注入成功且 SDK 可用于地图/算路
     */
    fun applyKey(context: Context): Boolean {
        if (!BusAmapConfig.isAbiSupported()) {
            lastError = "当前设备 ABI（${BusAmapConfig.abisText()}）不支持高德地图 SDK，仅支持 arm64-v8a / armeabi-v7a"
            Timber.w("[实时公交] $lastError")
            return false
        }
        if (!ensurePrivacyCompliance(context)) {
            return false
        }
        val key = BusAmapConfig.androidKey(context)
        if (key.isBlank()) {
            lastError = "未配置高德 Android 平台 Key"
            return false
        }
        if (key == appliedKey) return true
        return try {
            val app = context.applicationContext
            MapsInitializer.setApiKey(key)
            ServiceSettings.getInstance().setApiKey(key)
            AMapLocationClient.setApiKey(key)
            appliedKey = key
            lastError = null
            Timber.i("[实时公交] 高德 Android Key 已注入（${BusAmapConfig.maskKey(key)}）")
            true
        } catch (t: Throwable) {
            lastError = "高德 SDK Key 注入失败：${t.javaClass.simpleName}"
            Timber.w("[实时公交] $lastError", t)
            false
        }
    }

    // 记录 SDK 鉴权失败（供地图/算路回调调用）
    /**
     * 记录高德 SDK 运行时鉴权失败，便于诊断页展示与自动降级
     *
     * @param message 失败原因
     */
    fun reportAuthFailure(message: String) {
        lastError = message
        Timber.w("[实时公交] 高德 SDK 鉴权失败：$message")
    }

    // 获取最近一次初始化错误
    /**
     * 获取最近一次高德 SDK 初始化/注入错误
     *
     * @return 错误文案；无错误返回 null
     */
    fun lastError(): String? = lastError

    // 地图不可用原因
    /**
     * 判断高德 SDK 地图当前不可用的原因；返回 null 表示可用
     *
     * @param context 应用上下文
     * @return 中文原因或 null
     */
    fun mapUnavailableReason(context: Context): String? {
        if (!BusAmapConfig.isAbiSupported()) {
            return "当前设备 ABI（${BusAmapConfig.abisText()}）不支持高德地图 SDK（仅支持 arm64-v8a / armeabi-v7a）"
        }
        if (BusAmapConfig.androidKey(context).isBlank()) {
            return "未配置高德 Android 平台 Key，无法加载地图底图"
        }
        if (!ensurePrivacyCompliance(context)) {
            return lastError ?: "高德 SDK 初始化失败"
        }
        lastError?.let { return it }
        return null
    }
}
