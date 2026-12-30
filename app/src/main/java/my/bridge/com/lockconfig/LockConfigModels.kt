package my.bridge.com.lockconfig

import com.google.gson.JsonObject

/** 蓝牙钥匙草稿（界面编辑态，独立阈值用文本保存，空文本表示留空使用全局默认）。 */
data class BleKeyDraft(
    val name: String = "",
    val mac: String = "",
    val uuid: String = "",
    val rssiOn: String = "",
    val rssiOff: String = "",
)

/**
 * 配置表单通用草稿（按当前方案的字段描述读写，不再写死某个项目的具名字段）。
 *
 * - texts：整数、密码、枚举、HH:MM 时间等单值文本（键为方案字段名）；
 * - bools：开关字段布尔值（键为方案字段名，如门锁的 DEBUG_FRAME/DEBUG_KEYS）；
 * - keys：蓝牙钥匙卡片列表（门锁 BLUETOOTH_KEYS / 三轮车 keys 共用编辑模型）。
 */
data class LockConfigDraft(
    val texts: Map<String, String> = emptyMap(),
    val bools: Map<String, Boolean> = emptyMap(),
    val keys: List<BleKeyDraft> = emptyList(),
) {
    // 读取指定字段的文本值（不存在返回空串）
    /**
     * 读取文本字段值。
     *
     * :param key: 字段名
     * :return: 当前文本值，不存在时返回空串
     */
    fun text(key: String): String = texts[key] ?: ""

    // 读取指定字段的布尔值（不存在返回 false）
    /**
     * 读取布尔字段值。
     *
     * :param key: 字段名
     * :return: 当前布尔值，不存在时返回 false
     */
    fun bool(key: String): Boolean = bools[key] ?: false

    // 写入文本字段并返回新的草稿副本
    /**
     * 写入一个文本字段。
     *
     * :param key: 字段名
     * :param value: 新的文本值
     * :return: 替换该字段后的新草稿
     */
    fun withText(key: String, value: String): LockConfigDraft = copy(texts = texts + (key to value))

    // 写入布尔字段并返回新的草稿副本
    /**
     * 写入一个布尔字段。
     *
     * :param key: 字段名
     * :param value: 新的布尔值
     * :return: 替换该字段后的新草稿
     */
    fun withBool(key: String, value: Boolean): LockConfigDraft = copy(bools = bools + (key to value))

    // 替换蓝牙钥匙列表并返回新的草稿副本
    /**
     * 替换蓝牙钥匙草稿列表。
     *
     * :param list: 新的钥匙草稿列表
     * :return: 替换钥匙列表后的新草稿
     */
    fun withKeys(list: List<BleKeyDraft>): LockConfigDraft = copy(keys = list)
}

/** 最近一次刷新状态（持久化后用于页面展示上次刷新时间、结果与来源地址）。 */
data class RefreshStatus(
    val time: String = "",
    val ok: Boolean = false,
    val message: String = "",
    val address: String = "",
    val deviceId: String = "",
)

/** Web 主服务器设备列表拉取结果（/api/admin/devices，用于刷新时自动发现新设备）。 */
sealed class DeviceListOutcome {

    /** 成功：返回 Web 已配置的全部设备 ID（按 Web 返回顺序、已去重与过滤非法 ID）。 */
    data class Success(val deviceIds: List<String>) : DeviceListOutcome()

    /** 平台标识不匹配或缺失（actual=null 表示服务器未返回标识）：整次刷新必须中止，不修改本地任何数据。 */
    data class PlatformMismatch(val actual: String?) : DeviceListOutcome()

    /** 失败：网络异常/超时/非 200/返回格式异常（调用方回退为仅刷新本地设备）。 */
    data class Failure(val message: String) : DeviceListOutcome()
}

/** Web 主服务器手动拉取结果。 */
sealed class RefreshOutcome {

    /** 刷新成功：返回 Web 主服务器的覆盖项 settings 对象（整份覆盖本地）。 */
    data class Success(val overrides: JsonObject) : RefreshOutcome()

    /** Web 未配置该设备（404 或 found=false）：保留本地配置不变。 */
    data class NotFound(val message: String) : RefreshOutcome()

    /** 平台标识不匹配或缺失（actual=null 表示服务器未返回标识）：不覆盖本地配置，中止刷新并弹窗。 */
    data class PlatformMismatch(val actual: String?) : RefreshOutcome()

    /** 网络异常/超时/非 200：保留本地配置不变并提示失败原因。 */
    data class Failure(val message: String) : RefreshOutcome()
}
