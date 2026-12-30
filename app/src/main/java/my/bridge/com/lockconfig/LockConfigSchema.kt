package my.bridge.com.lockconfig

import com.google.gson.JsonElement
import com.google.gson.JsonObject

/** 表单字段控件类型（门锁/三轮车共用；ENUM/TIME 供三轮车等新方案使用）。 */
enum class LockFieldKind { PASSWORD, INT, BOOL, KEYS, ENUM, TIME }

/** 单个配置字段的描述（字段名、中文标签、控件类型、取值范围提示、分组、枚举选项、是否允许负数）。 */
data class LockFieldSpec(
    val key: String,
    val label: String,
    val kind: LockFieldKind,
    val hint: String,
    val group: Int,
    val options: List<String> = emptyList(),
    val allowNegative: Boolean = false,
)

/** 校验结果（完整生效值 + 中文错误列表）。 */
data class LockConfigValidationResult(val cleaned: JsonObject, val errors: List<String>)

/**
 * 单个对接项目的配置字段模式（门锁 / 三轮车各自实现）。
 *
 * 通用框架层（存储、本地 HTTP 服务、Web 刷新、页面表单）只依赖本接口，
 * 新对接项目只需新增实现并注册到 [LockConfigSchema.of]。
 */
interface LockConfigSpec {

    /** 所属方案。 */
    val profile: LockConfigProfile

    /** 页面分组名称列表。 */
    val groups: List<String>

    /** 全部可配置字段描述（顺序与 PC 端 EDITABLE_FIELDS 一致）。 */
    val fields: List<LockFieldSpec>

    /** 蓝牙钥匙数量上限。 */
    val maxKeys: Int

    /** 钥匙名称输入框占位提示。 */
    val keyNamePlaceholder: String

    /** 钥匙 UUID 输入框占位提示。 */
    val keyUuidPlaceholder: String

    /** 蓝牙钥匙是否使用独立管理窗口（增删改查弹窗，对齐 espS3 新版 Web 后台）。 */
    val useKeyManagerDialog: Boolean

    /** 「自动下一 UUID」按钮使用的固定 30 位前缀（null 表示不提供该按钮）。 */
    val keyUuidAutoPrefix: String?

    /** 钥匙管理窗口底部规则提示文案（按方案规则不同）。 */
    val keyManagerRuleSummary: String

    /** 钥匙列表最少需要保留的数量（0=允许清空；蓝牙门锁要求至少 1 把）。 */
    val minKeys: Int

    /** 需要点击修改前弹出重要警告的字段（字段名 → 警告正文）；非关键字段方案为空。 */
    val criticalFieldWarnings: Map<String, String>

    // 校验并规范化管理窗口提交的单把钥匙（成功返回规范化钥匙，失败返回中文错误）
    /**
     * 校验并规范化蓝牙钥匙管理窗口的表单输入。
     *
     * :param input: 表单当前值（名称/MAC/UUID/独立阈值原始文本）
     * :param list: 当前管理列表（用于方案级去重校验）
     * :param editIndex: 正在编辑的索引（新增为 -1，去重时跳过自身）
     * :param globalRssiOn: 当前表单全局 rssi_on 文本解析值（用于只填单边阈值时的生效阈值交叉校验，可为 null）
     * :param globalRssiOff: 当前表单全局 rssi_off 文本解析值（可为 null）
     * :return: Pair(规范化后的钥匙, 错误文案)；成功时错误为 null，失败时钥匙为 null
     */
    fun validateKeyInput(
        input: BleKeyDraft,
        list: List<BleKeyDraft>,
        editIndex: Int,
        globalRssiOn: Int?,
        globalRssiOff: Int?,
    ): Pair<BleKeyDraft?, String?>

    // 构造出厂默认完整配置（每次返回全新对象）
    /**
     * 返回出厂默认完整配置。
     *
     * :return: 含全部可配置字段的 JSON 对象副本
     */
    fun factoryDefaults(): JsonObject

    // 合并并校验配置（返回清洗后的完整值 + 中文错误列表）
    /**
     * 校验配置字典。
     *
     * :param raw: 覆盖项或完整配置字典
     * :param base: 基准默认值（默认取出厂默认）
     * :return: 完整生效值与中文错误列表
     */
    fun validateSettings(raw: JsonObject, base: JsonObject = factoryDefaults()): LockConfigValidationResult

    // 把校验后的完整配置与出厂默认比较，仅返回不同的覆盖项
    /**
     * 计算差量覆盖项。
     *
     * :param cleaned: 校验后的完整配置
     * :param defaults: 出厂默认值
     * :return: 仅含与默认不同字段的覆盖项字典
     */
    fun diffFromDefaults(cleaned: JsonObject, defaults: JsonObject = factoryDefaults()): JsonObject

    // 把已验证的完整配置转换为界面草稿
    /**
     * 完整配置转界面草稿。
     *
     * :param cleaned: 校验后的完整配置
     * :return: 通用界面草稿
     */
    fun toDraft(cleaned: JsonObject): LockConfigDraft

    // 计算某设备覆盖配置的界面展示值（默认 + 覆盖项合并后校验，非法项回落默认）
    /**
     * 覆盖配置转界面展示草稿。
     *
     * :param overrides: 本地保存的原始覆盖项（null 表示无覆盖项，全部默认）
     * :return: 合并出厂默认并校验后的界面草稿
     */
    fun displayDraft(overrides: JsonObject?): LockConfigDraft

    // 把界面草稿转换为待校验的完整候选配置
    /**
     * 界面草稿转候选配置字典。
     *
     * :param draft: 界面草稿
     * :return: 含全部可配置字段的候选 JSON（不合法文本原样保留以触发校验错误）
     */
    fun draftToCandidateJson(draft: LockConfigDraft): JsonObject

    // 计算当前草稿需要展示的特别警告（如三轮车空钥匙清空风险；null 表示无警告）
    /**
     * 返回当前草稿的特别警告文案。
     *
     * :param draft: 界面草稿
     * :return: 需要显著提示的中文警告；无则返回 null
     */
    fun emptyKeysWarning(draft: LockConfigDraft): String?
}

/**
 * 配置从服务器公共常量与方案注册表。
 *
 * 设备 ID 正则、端口、Web 地址列表两项目完全一致；具体字段/校验按方案取 [LockConfigSpec]。
 */
object LockConfigSchema {

    /** 本地从服务器监听端口（与 PC 主服务器一致）。 */
    const val LOCAL_SERVER_PORT = 15167

    /** 设备 ID 格式（1~32 位字母/数字/下划线/短横线）。 */
    private val DEVICE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,32}$")

    /** Web 同步地址下拉固定三项（第一项为默认）。 */
    val WEB_ADDRESSES = listOf(
        "039039.xyz:15167",
        "86.74.128.226:15167",
        "100.86.74.226:1567",
    )

    // 判断设备 ID 是否符合格式要求（字母/数字/下划线/短横线，1~32 位）
    /**
     * 校验设备 ID 格式。
     *
     * :param deviceId: 设备 ID 字符串
     * :return: true 表示合法
     */
    fun isValidDeviceId(deviceId: String): Boolean {
        return DEVICE_ID_REGEX.matches(deviceId)
    }

    // 按方案取得对应字段模式实现
    /**
     * 获取方案对应的字段模式。
     *
     * :param profile: 配置方案
     * :return: 该方案的模式实现（门锁/三轮车）
     */
    fun of(profile: LockConfigProfile): LockConfigSpec = when (profile) {
        LockConfigProfile.DOOR -> DoorConfigSchema
        LockConfigProfile.TRICYCLE -> TricycleConfigSchema
        LockConfigProfile.BLE_LOCK -> BleLockConfigSchema
    }
}

// 提取 JSON 字符串原始值（非字符串/空值返回 null，用于类型校验）
/**
 * 仅当元素为 JSON 字符串时返回其文本。
 *
 * :param el: JSON 元素
 * :return: 字符串值；非字符串或空返回 null
 */
internal fun jsonStringPrimitiveOrNull(el: JsonElement?): String? {
    if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
    val p = el.asJsonPrimitive
    return if (p.isString) p.asString else null
}

// 提取严格整数（排除布尔、小数、字符串，超出 Int 返回 null）
/**
 * 仅当元素为严格整数时返回 Int。
 *
 * :param el: JSON 元素
 * :return: 整数值；布尔/小数/字符串/越界返回 null
 */
internal fun jsonStrictIntOrNull(el: JsonElement?): Int? {
    if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
    val p = el.asJsonPrimitive
    if (!p.isNumber || p.isBoolean) return null
    return p.asString.toIntOrNull()
}

// 提取严格布尔值（排除数字 0/1 与字符串）
/**
 * 仅当元素为 JSON 布尔值时返回布尔。
 *
 * :param el: JSON 元素
 * :return: 布尔值；否则返回 null
 */
internal fun jsonBoolOrNull(el: JsonElement?): Boolean? {
    if (el == null || el.isJsonNull || !el.isJsonPrimitive) return null
    val p = el.asJsonPrimitive
    return if (p.isBoolean) p.asBoolean else null
}

// 读取 JSON 字符串值（空值/非原生返回空串）
/**
 * 读取文本（用于界面展示）。
 *
 * :param el: JSON 元素
 * :return: 字符串值；空值返回空串
 */
internal fun jsonStrOf(el: JsonElement?): String {
    if (el == null || el.isJsonNull) return ""
    return if (el.isJsonPrimitive) el.asString else ""
}

// 读取 JSON 整数文本（空值返回空串）
/**
 * 读取整数文本（用于界面展示）。
 *
 * :param el: JSON 元素
 * :return: 整数字符串；空值/非整数返回空串
 */
internal fun jsonIntTextOf(el: JsonElement?): String {
    return jsonStrictIntOrNull(el)?.toString() ?: ""
}

// 规范化 MAC 输入：去掉所有空白与冒号、转大写，要求 12 位十六进制后每两位插入冒号（空输入返回空串，非法返回 null）
/**
 * 规范化 MAC 输入（对齐 espS3 Web 后台 normalizeMacInput）。
 *
 * 支持任意穿插冒号/空白的 12 位十六进制输入（如 aabbccddeeff、aabb:ccdd:eeff），
 * 统一转为 AA:BB:CC:DD:EE:FF；空输入返回空串；非法返回 null。
 *
 * :param raw: 用户原始输入
 * :return: 规范化后的 MAC（空输入为空串），非法时为 null
 */
internal fun normalizeMacInput(raw: String): String? {
    val stripped = raw.replace(Regex("\\s+"), "").replace(":", "").replace("-", "").uppercase()
    if (stripped.isEmpty()) return ""
    if (stripped.length != 12) return null
    if (stripped.any { it !in "0123456789ABCDEF" }) return null
    return stripped.chunked(2).joinToString(":")
}

// 解析蓝牙钥匙数组为界面草稿列表（兼容缺失或 null 的独立阈值）
/**
 * 解析钥匙 JSON 数组。
 *
 * :param el: keys / BLUETOOTH_KEYS 的 JSON 元素
 * :return: 钥匙草稿列表（损坏项跳过）
 */
internal fun parseBleKeyDrafts(el: JsonElement?): List<BleKeyDraft> {
    val out = mutableListOf<BleKeyDraft>()
    if (el == null || !el.isJsonArray) return out
    for (item in el.asJsonArray) {
        if (!item.isJsonObject) continue
        val o = item.asJsonObject
        out.add(
            BleKeyDraft(
                name = jsonStrOf(o.get("name")),
                mac = jsonStrOf(o.get("mac")),
                uuid = jsonStrOf(o.get("uuid")),
                rssiOn = jsonIntTextOf(o.get("rssi_on")),
                rssiOff = jsonIntTextOf(o.get("rssi_off")),
            )
        )
    }
    return out
}
