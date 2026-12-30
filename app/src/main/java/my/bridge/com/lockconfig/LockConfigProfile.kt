package my.bridge.com.lockconfig

/**
 * 配置从服务器支持的对接项目方案。
 *
 * 同一套从服务器框架（本地 HTTP 服务、保活、刷新全部与发现、拉取记录与中转上报）
 * 通过方案切换不同的字段模式、校验规则、存储命名空间、/health 服务名与页面文案：
 * - DOOR：espS3_220unlock 门锁（24 项大写字段、4 组、原存储与行为零迁移）；
 * - TRICYCLE：espAutoUnlock 三轮车（14 项小写字段、3 组、预置未保存默认设备）；
 * - BLE_LOCK：esp32BleUnlockAdapter 蓝牙门锁（11 项小写字段、3 组、预置未保存默认设备 ruhumen302）。
 */
enum class LockConfigProfile(
    /** 存储命名空间后缀（门锁方案为空串，沿用旧 SharedPreferences 文件名实现升级零迁移）。 */
    val storageSuffix: String,
    /** 页面顶栏/弹窗展示的完整名称。 */
    val displayName: String,
    /** 页面顶部方案切换按钮上的短名称。 */
    val shortName: String,
    /** 被服务板子的中文简称（用于说明与通知文案）。 */
    val boardLabel: String,
    /** 本地服务器 /health 返回的 service 字段（与该方案 PC 主服务器保持一致）。 */
    val serviceName: String,
    /** 多项目平台标识 platform（响应体 platform 字段与 X-Platform 响应头精确值，区分大小写）。 */
    val platform: String,
    /** 前台服务通知标题。 */
    val notificationTitle: String,
    /** 首次进入该方案时预置的默认设备 ID（未保存状态；null 表示不预置）。 */
    val defaultDeviceId: String?,
) {
    DOOR(
        storageSuffix = "",
        displayName = "门锁配置",
        shortName = "门锁",
        boardLabel = "门锁板",
        serviceName = "espS3-remote-config",
        platform = "espS3_220unlock",
        notificationTitle = "门锁配置从服务器运行中",
        defaultDeviceId = null,
    ),
    TRICYCLE(
        storageSuffix = "_tricycle",
        displayName = "三轮车配置",
        shortName = "三轮车",
        boardLabel = "三轮车板",
        serviceName = "espAutoUnlock-remote-config",
        platform = "espAutoUnlock",
        notificationTitle = "三轮车配置从服务器运行中",
        defaultDeviceId = "jinpengsanlunche",
    ),
    BLE_LOCK(
        storageSuffix = "_blelock",
        displayName = "蓝牙门锁配置",
        shortName = "蓝牙门锁",
        boardLabel = "蓝牙门锁板",
        serviceName = "esp32BleUnlockAdapter-remote-config",
        platform = "esp32BleUnlockAdapter",
        notificationTitle = "蓝牙门锁配置从服务器运行中",
        defaultDeviceId = "ruhumen302",
    ),
    ;

    companion object {
        // 按存储里的枚举名恢复方案（未知或为空时回落门锁方案）
        /**
         * 把持久化的方案名转换为方案枚举。
         *
         * :param name: 方案枚举名（可能为空或旧值）
         * :return: 对应的方案枚举，未知值回落 [DOOR]
         */
        fun fromName(name: String?): LockConfigProfile {
            return values().firstOrNull { it.name == name } ?: DOOR
        }
    }
}
