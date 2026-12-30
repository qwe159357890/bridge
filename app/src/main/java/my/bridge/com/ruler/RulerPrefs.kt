package my.bridge.com.ruler

import android.content.Context

import my.bridge.com.core.common.DiagLog

/**
 * 尺子本机配置持久化（SharedPreferences）。
 *
 * 保存屏幕尺单位与校准比例、摄像头测距的端点大小、水平吸附范围、
 * 当前参照物以及用户自定义参照物名称与尺寸；仅存本机，不联网、不申请额外权限。
 */
object RulerPrefs {

    /** 日志标签。 */
    private const val TAG = "尺子"

    /** SharedPreferences 文件名。 */
    private const val PREF_NAME = "bridge_ruler_store"

    /** 屏幕尺单位键（cm / inch）。 */
    private const val KEY_UNIT = "unit"

    /** 屏幕尺校准比例键（相对系统默认比例）。 */
    private const val KEY_CALIBRATION_SCALE = "calibration_scale"

    /** 是否已手动校准键。 */
    private const val KEY_CALIBRATED = "calibrated"

    /** 摄像头端点大小键（dp）。 */
    private const val KEY_HANDLE_SIZE_DP = "handle_size_dp"

    /** 水平吸附范围键（dp，0 表示关闭）。 */
    private const val KEY_SNAP_RANGE_DP = "snap_range_dp"

    /** 当前参照物名称键。 */
    private const val KEY_REF_NAME = "ref_name"

    /** 当前参照物尺寸键（毫米）。 */
    private const val KEY_REF_MM = "ref_mm"

    /** 自定义参照物名称键。 */
    private const val KEY_CUSTOM_REF_NAME = "custom_ref_name"

    /** 自定义参照物尺寸键（毫米）。 */
    private const val KEY_CUSTOM_REF_MM = "custom_ref_mm"

    /** 端点大小默认值（dp）。 */
    const val DEFAULT_HANDLE_SIZE_DP = 26f

    /** 端点大小最小值（dp）。 */
    const val MIN_HANDLE_SIZE_DP = 14f

    /** 端点大小最大值（dp）。 */
    const val MAX_HANDLE_SIZE_DP = 46f

    /** 吸附范围默认值（dp）。 */
    const val DEFAULT_SNAP_RANGE_DP = 7f

    /** 吸附范围最小值（dp，0 表示关闭）。 */
    const val MIN_SNAP_RANGE_DP = 0f

    /** 吸附范围最大值（dp）。 */
    const val MAX_SNAP_RANGE_DP = 16f

    /** 屏幕尺校准比例最小值。 */
    const val MIN_CALIBRATION_SCALE = 0.7f

    /** 屏幕尺校准比例最大值。 */
    const val MAX_CALIBRATION_SCALE = 1.3f

    /**
     * 尺子全部用户配置。
     *
     * @property unit 屏幕尺单位（"cm" 或 "inch"）
     * @property calibrationScale 屏幕尺校准比例（相对系统默认 xdpi 比例）
     * @property calibrated 是否已完成手动校准
     * @property handleSizeDp 摄像头端点圆点视觉直径（dp）
     * @property snapRangeDp 水平吸附范围（dp，0 表示关闭）
     * @property refName 当前参照物名称
     * @property refMm 当前参照物尺寸（毫米）
     * @property customRefName 自定义参照物名称
     * @property customRefMm 自定义参照物尺寸（毫米）
     */
    data class Settings(
        val unit: String = "cm",
        val calibrationScale: Float = 1f,
        val calibrated: Boolean = false,
        val handleSizeDp: Float = DEFAULT_HANDLE_SIZE_DP,
        val snapRangeDp: Float = DEFAULT_SNAP_RANGE_DP,
        val refName: String = "银行卡",
        val refMm: Double = 85.6,
        val customRefName: String = "",
        val customRefMm: Double = 0.0,
    )

    // 读取尺子配置
    /**
     * 从本机读取尺子配置，非法或越界数值自动回退默认值。
     *
     * @param context 任意上下文（内部使用 applicationContext）
     * @return 尺子配置
     */
    fun load(context: Context): Settings {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val unit = if (prefs.getString(KEY_UNIT, "cm") == "inch") "inch" else "cm"
        val scale = prefs.getFloat(KEY_CALIBRATION_SCALE, 1f)
            .coerceIn(MIN_CALIBRATION_SCALE, MAX_CALIBRATION_SCALE)
        val calibrated = prefs.getBoolean(KEY_CALIBRATED, false)
        val handleSize = prefs.getFloat(KEY_HANDLE_SIZE_DP, DEFAULT_HANDLE_SIZE_DP)
            .coerceIn(MIN_HANDLE_SIZE_DP, MAX_HANDLE_SIZE_DP)
        val snapRange = prefs.getFloat(KEY_SNAP_RANGE_DP, DEFAULT_SNAP_RANGE_DP)
            .coerceIn(MIN_SNAP_RANGE_DP, MAX_SNAP_RANGE_DP)
        val savedRefName = prefs.getString(KEY_REF_NAME, "银行卡") ?: "银行卡"
        val savedRefMm = prefs.getFloat(KEY_REF_MM, 85.6f).toDouble()
        val refName = if (savedRefName.isNotBlank()) savedRefName else "银行卡"
        val refMm = if (savedRefMm in 0.1..100000.0) savedRefMm else 85.6
        val customName = prefs.getString(KEY_CUSTOM_REF_NAME, "") ?: ""
        val savedCustomMm = prefs.getFloat(KEY_CUSTOM_REF_MM, 0f).toDouble()
        val customMm = if (savedCustomMm in 0.1..100000.0) savedCustomMm else 0.0
        return Settings(
            unit = unit,
            calibrationScale = scale,
            calibrated = calibrated,
            handleSizeDp = handleSize,
            snapRangeDp = snapRange,
            refName = refName,
            refMm = refMm,
            customRefName = customName,
            customRefMm = customMm,
        )
    }

    // 保存尺子配置
    /**
     * 把尺子配置保存到本机。
     *
     * @param context 任意上下文
     * @param settings 尺子配置
     */
    fun save(context: Context, settings: Settings) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        runCatching {
            prefs.edit()
                .putString(KEY_UNIT, settings.unit)
                .putFloat(
                    KEY_CALIBRATION_SCALE,
                    settings.calibrationScale.coerceIn(MIN_CALIBRATION_SCALE, MAX_CALIBRATION_SCALE),
                )
                .putBoolean(KEY_CALIBRATED, settings.calibrated)
                .putFloat(
                    KEY_HANDLE_SIZE_DP,
                    settings.handleSizeDp.coerceIn(MIN_HANDLE_SIZE_DP, MAX_HANDLE_SIZE_DP),
                )
                .putFloat(
                    KEY_SNAP_RANGE_DP,
                    settings.snapRangeDp.coerceIn(MIN_SNAP_RANGE_DP, MAX_SNAP_RANGE_DP),
                )
                .putString(KEY_REF_NAME, settings.refName)
                .putFloat(KEY_REF_MM, settings.refMm.toFloat())
                .putString(KEY_CUSTOM_REF_NAME, settings.customRefName)
                .putFloat(KEY_CUSTOM_REF_MM, settings.customRefMm.toFloat())
                .apply()
        }.onFailure {
            DiagLog.w(TAG, "[存储] 保存尺子配置失败：${it.message}")
        }
    }
}
