package my.bridge.com.bus.amap

import android.content.Context
import android.os.Build

import my.bridge.com.BuildConfig
import my.bridge.com.bus.BusPrefs

/**
 * 高德配置：内置 Key 默认值、运行期覆盖、包名/签名指纹展示与 ABI 检查。
 * Android 平台 Key 与 Web 服务 Key 两槽严格分开，互不回落。
 */
object BusAmapConfig {

    const val PACKAGE_NAME = "my.bridge.com"
    const val SIGN_SHA1 = "5F:54:71:64:3D:58:EB:A3:7C:04:63:EE:C1:85:05:68:5A:86:0B:AB"
    const val SIGN_SHA256 = "6F:49:78:44:FD:93:C8:AB:FB:36:AA:63:46:DF:42:AF:6A:87:07:33:4C:90:4F:0F:D5:A6:2F:A8:AA:D9:59:7E"

    // 获取生效的 Android 平台 Key
    /**
     * 获取生效的高德 Android 平台 Key（运行期覆盖优先，否则用构建内置值）
     *
     * @param context 应用上下文
     * @return Key 字符串；无则空串
     */
    fun androidKey(context: Context): String {
        val override = BusPrefs.amapAndroidKeyOverride(context)
        return override.ifBlank { BuildConfig.AMAP_ANDROID_KEY }.trim()
    }

    // 获取生效的 Web 服务 Key
    /**
     * 获取生效的高德 Web 服务 Key（运行期覆盖优先，否则用构建内置值）
     *
     * @param context 应用上下文
     * @return Key 字符串；无则空串
     */
    fun webKey(context: Context): String {
        val override = BusPrefs.amapWebKeyOverride(context)
        return override.ifBlank { BuildConfig.AMAP_WEB_KEY }.trim()
    }

    // 判断设备 ABI 是否支持高德原生库
    /**
     * 判断当前设备 ABI 是否支持高德 3D 地图原生库（仅 arm64-v8a / armeabi-v7a）
     *
     * @return true 表示支持
     */
    fun isAbiSupported(): Boolean {
        return Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "armeabi-v7a" }
    }

    // 当前设备 ABI 描述文本
    /**
     * 获取当前设备 ABI 描述文本（用于诊断页展示）
     *
     * @return 以斜杠分隔的 ABI 列表
     */
    fun abisText(): String = Build.SUPPORTED_ABIS.joinToString("/")

    // Key 掩码
    /**
     * 对 Key 做掩码展示（仅保留末 4 位）
     *
     * @param key 原始 Key
     * @return 掩码文本
     */
    fun maskKey(key: String): String {
        if (key.isBlank()) return ""
        if (key.length <= 4) return "****"
        return "****" + key.takeLast(4)
    }
}
