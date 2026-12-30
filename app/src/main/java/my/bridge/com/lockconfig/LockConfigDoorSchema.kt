package my.bridge.com.lockconfig

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject

/** 门锁方案四个配置分组名称（与 PC Web 后台分组顺序一致）。 */
val DOOR_FIELD_GROUPS = listOf("基础与安全", "蓝牙钥匙与阈值", "扫描与日志调试", "输入时序（高级）")

/** 门锁方案 24 项可配置字段的界面描述表（顺序与 PC 端 EDITABLE_FIELDS 完全一致）。 */
val DOOR_FIELDS = listOf(
    LockFieldSpec("PASSWORD", "开门密码", LockFieldKind.PASSWORD, "必须 6 位数字", 0),
    LockFieldSpec("PASSWORD_TIMEOUT_S", "密码输入超时（秒）", LockFieldKind.INT, "5~3600", 0),
    LockFieldSpec("GRANT_WINDOW_S", "授权窗口（秒）", LockFieldKind.INT, "5~3600", 0),
    LockFieldSpec("UNLOCK_DELAY_S", "开锁后自动上锁延时（秒）", LockFieldKind.INT, "1~300", 0),
    LockFieldSpec("BLUETOOTH_KEYS", "蓝牙钥匙", LockFieldKind.KEYS, "最多 12 把，每把至少填写 MAC 或 UUID", 1),
    LockFieldSpec("RSSI_ON", "全局判近阈值（rssi_on）", LockFieldKind.INT, "-120~0；须大于全局 rssi_off", 1, allowNegative = true),
    LockFieldSpec("RSSI_OFF", "全局判远阈值（rssi_off）", LockFieldKind.INT, "-120~0", 1, allowNegative = true),
    LockFieldSpec("HIT_FRAMES", "判近连续帧数", LockFieldKind.INT, "1~50", 1),
    LockFieldSpec("FAR_FRAMES", "判远连续帧数", LockFieldKind.INT, "1~50", 1),
    LockFieldSpec("FAR_HOLD_S", "强帧超时判远（秒）", LockFieldKind.INT, "1~3600；须小于 LOSS_TIMEOUT_S", 1),
    LockFieldSpec("LOSS_TIMEOUT_S", "失联判离兜底（秒）", LockFieldKind.INT, "1~3600", 1),
    LockFieldSpec("RSSI_STALE_S", "RSSI 新鲜度（秒）", LockFieldKind.INT, "1~3600", 1),
    LockFieldSpec("SCAN_CYCLE_MS", "BLE 扫描周期（毫秒）", LockFieldKind.INT, "200~60000", 2),
    LockFieldSpec("DEBUG_FRAME", "逐帧调试日志", LockFieldKind.BOOL, "开=逐帧打印 BLE 广播", 2),
    LockFieldSpec("DEBUG_KEYS", "多钥匙全量日志", LockFieldKind.BOOL, "开=每轮打印全部钥匙状态", 2),
    LockFieldSpec("LOG_LEVEL", "日志级别", LockFieldKind.INT, "0=调试 1=信息 2=警告 3=错误", 2),
    LockFieldSpec("KEYPAD_ROW_SETTLE_US", "键盘行建立延时（微秒）", LockFieldKind.INT, "10~2000", 3),
    LockFieldSpec("KEYPAD_SAMPLE_GAP_US", "键盘同行采样间隔（微秒）", LockFieldKind.INT, "0~2000", 3),
    LockFieldSpec("KEYPAD_PRESS_CONFIRM_MS", "键盘按下确认（毫秒）", LockFieldKind.INT, "10~500", 3),
    LockFieldSpec("KEYPAD_RELEASE_CONFIRM_MS", "键盘松开确认（毫秒）", LockFieldKind.INT, "10~500", 3),
    LockFieldSpec("BUTTON_PRESS_CONFIRM_MS", "开门按钮按下确认（毫秒）", LockFieldKind.INT, "10~500", 3),
    LockFieldSpec("BUTTON_RELEASE_CONFIRM_MS", "开门按钮松开确认（毫秒）", LockFieldKind.INT, "10~500", 3),
    LockFieldSpec("KEY_SWITCH_ON_CONFIRM_MS", "钥匙 ON 确认（毫秒）", LockFieldKind.INT, "10~2000", 3),
    LockFieldSpec("KEY_SWITCH_OFF_CONFIRM_MS", "钥匙 OFF 确认（毫秒）", LockFieldKind.INT, "10~2000", 3),
)

/**
 * 门锁方案字段模式（espS3_220unlock，24 项大写字段、4 组）。
 *
 * 与 PC 端 config.py / config_store.py 保持 1:1：字段名大小写敏感、默认值、范围、
 * 跨字段约束、蓝牙钥匙校验（UUID 支持末尾 * 前缀通配）与中文错误文案完全一致；
 * 保存时只写入与出厂默认不同的覆盖项 settings，空对象表示全部使用出厂默认。
 */
object DoorConfigSchema : LockConfigSpec {

    /** 单设备最多允许的蓝牙钥匙数量。 */
    const val MAX_BLE_KEYS = 12

    override val profile: LockConfigProfile = LockConfigProfile.DOOR

    override val groups: List<String> = DOOR_FIELD_GROUPS

    override val fields: List<LockFieldSpec> = DOOR_FIELDS

    override val maxKeys: Int = MAX_BLE_KEYS

    override val keyNamePlaceholder: String = "可留空，最多 32 字"

    override val keyUuidPlaceholder: String = "8~32 位十六进制，可末尾带 *"

    override val useKeyManagerDialog: Boolean = true

    override val keyUuidAutoPrefix: String = "627269646765000000000000000000"

    override val keyManagerRuleSummary: String =
        "MAC 与 UUID 至少填一项；都填 rssi 时 rssi_on 必须大于 rssi_off；名称不能作为凭据；最多 12 把。"

    override val minKeys: Int = 0

    override val criticalFieldWarnings: Map<String, String> = emptyMap()

    /** 全部可配置字段名（大小写敏感，与 PC 端 EDITABLE_FIELDS 完全一致）。 */
    val EDITABLE_FIELDS = listOf(
        "PASSWORD",
        "PASSWORD_TIMEOUT_S",
        "GRANT_WINDOW_S",
        "UNLOCK_DELAY_S",
        "BLUETOOTH_KEYS",
        "RSSI_ON",
        "RSSI_OFF",
        "HIT_FRAMES",
        "FAR_FRAMES",
        "FAR_HOLD_S",
        "LOSS_TIMEOUT_S",
        "RSSI_STALE_S",
        "SCAN_CYCLE_MS",
        "DEBUG_FRAME",
        "DEBUG_KEYS",
        "LOG_LEVEL",
        "KEYPAD_ROW_SETTLE_US",
        "KEYPAD_SAMPLE_GAP_US",
        "KEYPAD_PRESS_CONFIRM_MS",
        "KEYPAD_RELEASE_CONFIRM_MS",
        "BUTTON_PRESS_CONFIRM_MS",
        "BUTTON_RELEASE_CONFIRM_MS",
        "KEY_SWITCH_ON_CONFIRM_MS",
        "KEY_SWITCH_OFF_CONFIRM_MS",
    )

    /** 整数参数范围（与 PC 端 INT_RANGES 一致）。 */
    val INT_RANGES: Map<String, IntRange> = linkedMapOf(
        "PASSWORD_TIMEOUT_S" to 5..3600,
        "GRANT_WINDOW_S" to 5..3600,
        "UNLOCK_DELAY_S" to 1..300,
        "RSSI_ON" to -120..0,
        "RSSI_OFF" to -120..0,
        "HIT_FRAMES" to 1..50,
        "FAR_FRAMES" to 1..50,
        "FAR_HOLD_S" to 1..3600,
        "LOSS_TIMEOUT_S" to 1..3600,
        "RSSI_STALE_S" to 1..3600,
        "SCAN_CYCLE_MS" to 200..60000,
        "LOG_LEVEL" to 0..3,
        "KEYPAD_ROW_SETTLE_US" to 10..2000,
        "KEYPAD_SAMPLE_GAP_US" to 0..2000,
        "KEYPAD_PRESS_CONFIRM_MS" to 10..500,
        "KEYPAD_RELEASE_CONFIRM_MS" to 10..500,
        "BUTTON_PRESS_CONFIRM_MS" to 10..500,
        "BUTTON_RELEASE_CONFIRM_MS" to 10..500,
        "KEY_SWITCH_ON_CONFIRM_MS" to 10..2000,
        "KEY_SWITCH_OFF_CONFIRM_MS" to 10..2000,
    )

    /** 布尔参数列表。 */
    val BOOL_FIELDS = listOf("DEBUG_FRAME", "DEBUG_KEYS")

    // 归一化 UUID：去连字符、去首尾空白、转小写，末尾连续星号收敛为单个前缀通配
    /**
     * 归一化门锁钥匙 UUID（支持末尾 * 前缀通配）。
     *
     * :param raw: 原始 UUID 文本
     * :return: 归一化后的 UUID 文本
     */
    fun normUuid(raw: String): String {
        var s = raw.replace("-", "").trim().lowercase()
        if (s.endsWith("*")) {
            s = s.trimEnd('*') + "*"
        }
        return s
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
    fun normalizeMac(raw: String): String? = normalizeMacInput(raw)

    // 规范化 UUID 输入：去首尾空白、去连字符、转小写并保留末尾单个 * 前缀通配
    /**
     * 规范化 UUID 输入（与 PC 端 key_matcher.norm_uuid 一致）。
     *
     * :param raw: 用户原始输入（可带连字符/大写/空白）
     * :return: 规范化后的 UUID 文本
     */
    fun normalizeUuidInput(raw: String): String = normUuid(raw.trim())

    // 校验已规范化 UUID：8~32 位小写十六进制，可末尾带 * 表示前缀匹配
    /**
     * 校验规范化后的 UUID 是否合法。
     *
     * :param normalized: 已通过 normalizeUuidInput 规范化的 UUID 文本
     * :return: true 表示合法
     */
    fun isValidUuidInput(normalized: String): Boolean {
        val core = if (normalized.endsWith("*")) normalized.dropLast(1) else normalized
        if (core.length !in 8..32) return false
        return core.all { it in '0'..'9' || it in 'a'..'f' }
    }

    // 构造出厂默认蓝牙钥匙列表（5 把，与 PC 端 config.py 逐字段一致）
    /**
     * 生成默认蓝牙钥匙数组。
     *
     * :return: 含 5 把默认钥匙的 JSON 数组
     */
    fun defaultKeys(): JsonArray {
        val arr = JsonArray()
        arr.add(buildKey("一加9Plus", "", "62726964676500000000000000000003", -85, -95))
        arr.add(buildKey("爷爷", "", "62726964676500000000000000000001", -85, -95))
        arr.add(buildKey("胡乃莲", "", "62726964676500000000000000000002", -85, -95))
        arr.add(buildKey("其他App手机", "", "627269646765000000000000000000*", -85, -95))
        arr.add(buildKey("荣耀手环", "42:80:D8:27:CD:B4", "", -80, -90))
        return arr
    }

    // 构造单把规范蓝牙钥匙对象（字段顺序 name/mac/uuid/rssi_on/rssi_off）
    private fun buildKey(
        name: String,
        mac: String,
        uuid: String,
        rssiOn: Int?,
        rssiOff: Int?,
    ): JsonObject {
        val obj = JsonObject()
        obj.addProperty("name", name)
        obj.addProperty("mac", mac)
        obj.addProperty("uuid", uuid)
        if (rssiOn != null) obj.addProperty("rssi_on", rssiOn) else obj.add("rssi_on", JsonNull.INSTANCE)
        if (rssiOff != null) obj.addProperty("rssi_off", rssiOff) else obj.add("rssi_off", JsonNull.INSTANCE)
        return obj
    }

    override fun factoryDefaults(): JsonObject {
        val obj = JsonObject()
        obj.addProperty("PASSWORD", "951753")
        obj.addProperty("PASSWORD_TIMEOUT_S", 60)
        obj.addProperty("GRANT_WINDOW_S", 60)
        obj.addProperty("UNLOCK_DELAY_S", 10)
        obj.add("BLUETOOTH_KEYS", defaultKeys())
        obj.addProperty("RSSI_ON", -80)
        obj.addProperty("RSSI_OFF", -90)
        obj.addProperty("HIT_FRAMES", 1)
        obj.addProperty("FAR_FRAMES", 3)
        obj.addProperty("FAR_HOLD_S", 8)
        obj.addProperty("LOSS_TIMEOUT_S", 15)
        obj.addProperty("RSSI_STALE_S", 3)
        obj.addProperty("SCAN_CYCLE_MS", 2000)
        obj.addProperty("DEBUG_FRAME", false)
        obj.addProperty("DEBUG_KEYS", false)
        obj.addProperty("LOG_LEVEL", 1)
        obj.addProperty("KEYPAD_ROW_SETTLE_US", 100)
        obj.addProperty("KEYPAD_SAMPLE_GAP_US", 30)
        obj.addProperty("KEYPAD_PRESS_CONFIRM_MS", 50)
        obj.addProperty("KEYPAD_RELEASE_CONFIRM_MS", 30)
        obj.addProperty("BUTTON_PRESS_CONFIRM_MS", 30)
        obj.addProperty("BUTTON_RELEASE_CONFIRM_MS", 30)
        obj.addProperty("KEY_SWITCH_ON_CONFIRM_MS", 200)
        obj.addProperty("KEY_SWITCH_OFF_CONFIRM_MS", 50)
        return obj
    }

    // 判断钥匙的 rssi_on / rssi_off 是否视为留空（缺省、null 或空字符串）
    private fun isEmptyRssi(el: JsonElement?): Boolean {
        if (el == null || el.isJsonNull) return true
        return el.isJsonPrimitive && el.asJsonPrimitive.isString && el.asJsonPrimitive.asString == ""
    }

    // 校验单把蓝牙钥匙对象，返回 (清洗后对象或空, 错误列表, 是否整行空白可跳过)
    private fun validateOneKey(
        item: JsonElement?,
        idx: Int,
    ): Triple<JsonObject?, List<String>, Boolean> {
        val errors = mutableListOf<String>()
        if (item == null || !item.isJsonObject) {
            return Triple(null, listOf("第 $idx 把钥匙格式错误"), false)
        }
        val obj = item.asJsonObject

        // 名称 / MAC / UUID 必须是文本
        var name = ""
        val nameEl = obj.get("name")
        if (nameEl != null && !nameEl.isJsonNull) {
            val p = jsonStringPrimitiveOrNull(nameEl)
            if (p == null) errors.add("第 $idx 把钥匙名称必须是文本") else name = p
        }
        var macRaw = ""
        val macEl = obj.get("mac")
        if (macEl != null && !macEl.isJsonNull) {
            val p = jsonStringPrimitiveOrNull(macEl)
            if (p == null) errors.add("第 $idx 把钥匙 MAC 必须是文本") else macRaw = p
        }
        var uuidRaw = ""
        val uuidEl = obj.get("uuid")
        if (uuidEl != null && !uuidEl.isJsonNull) {
            val p = jsonStringPrimitiveOrNull(uuidEl)
            if (p == null) errors.add("第 $idx 把钥匙 UUID 必须是文本") else uuidRaw = p
        }

        name = name.trim()
        val mac = macRaw.trim().uppercase()
        val uuid = normUuid(uuidRaw.trim())

        // 名称长度、MAC 格式、UUID 格式校验
        if (name.length > 32) errors.add("第 $idx 把钥匙名称不能超过 32 个字符")
        if (mac.isNotEmpty()) {
            val parts = mac.split(":")
            val macOk = parts.size == 6 && parts.all { p ->
                p.length == 2 && p.all { ch -> ch in "0123456789ABCDEF" }
            }
            if (!macOk) errors.add("第 $idx 把钥匙 MAC 格式错误（应如 AA:BB:CC:DD:EE:FF）")
        }
        if (uuid.isNotEmpty()) {
            val core = if (uuid.endsWith("*")) uuid.dropLast(1) else uuid
            val uuidOk = core.length in 8..32 && core.all { ch -> ch in '0'..'9' || ch in 'a'..'f' }
            if (!uuidOk) errors.add("第 $idx 把钥匙 UUID 格式错误（8~32 位十六进制，可末尾带 *）")
        }

        // 每把钥匙可选独立阈值；空值 = 使用全局默认
        val onEl = obj.get("rssi_on")
        val offEl = obj.get("rssi_off")
        val onBlank = isEmptyRssi(onEl)
        val offBlank = isEmptyRssi(offEl)
        var cleanOn: Int? = null
        var cleanOff: Int? = null
        if (!onBlank) {
            val v = jsonStrictIntOrNull(onEl)
            if (v == null || v < -120 || v > 0) {
                errors.add("第 $idx 把钥匙 rssi_on 必须是 -120~0 的整数或留空")
            } else {
                cleanOn = v
            }
        }
        if (!offBlank) {
            val v = jsonStrictIntOrNull(offEl)
            if (v == null || v < -120 || v > 0) {
                errors.add("第 $idx 把钥匙 rssi_off 必须是 -120~0 的整数或留空")
            } else {
                cleanOff = v
            }
        }
        if (cleanOn != null && cleanOff != null && cleanOn <= cleanOff) {
            errors.add("第 $idx 把钥匙 rssi_on 必须大于 rssi_off")
        }

        // 整行全空：当作空槽位跳过
        if (name.isEmpty() && mac.isEmpty() && uuid.isEmpty() && onBlank && offBlank) {
            return Triple(null, errors, true)
        }

        // 凭据唯一化要求：至少填 UUID 或 MAC，name 不能作凭据
        if (mac.isEmpty() && uuid.isEmpty()) {
            errors.add("第 $idx 把钥匙必须至少填写 UUID 或 MAC（设备名不能作为凭据）")
        }

        return Triple(buildKey(name, mac, uuid, cleanOn, cleanOff), errors, false)
    }

    // 校验蓝牙钥匙列表，返回 (清洗后数组, 错误列表)
    private fun validateKeys(keysEl: JsonElement?): Pair<JsonArray, List<String>> {
        if (keysEl == null || !keysEl.isJsonArray) {
            return Pair(JsonArray(), listOf("BLUETOOTH_KEYS 必须是钥匙列表"))
        }
        val errors = mutableListOf<String>()
        val out = JsonArray()
        val items = keysEl.asJsonArray
        for (i in 0 until items.size()) {
            val (clean, errs, blank) = validateOneKey(items.get(i), i + 1)
            errors.addAll(errs)
            if (blank) continue
            if (clean != null) out.add(clean)
        }
        if (out.size() > MAX_BLE_KEYS) {
            errors.add("蓝牙钥匙最多 $MAX_BLE_KEYS 把（当前 ${out.size()} 把）")
        }
        return Pair(out, errors)
    }

    override fun validateSettings(raw: JsonObject, base: JsonObject): LockConfigValidationResult {
        val errors = mutableListOf<String>()
        val cleaned = JsonObject()
        val candidate = JsonObject()
        for (name in EDITABLE_FIELDS) {
            val value = if (raw.has(name)) raw.get(name) else base.get(name)
            if (value != null) candidate.add(name, value)
        }

        // 开门密码：强制 6 位数字
        val pw = jsonStringPrimitiveOrNull(candidate.get("PASSWORD"))
        val pwOk = pw != null && pw.length == 6 && pw.all { it in '0'..'9' }
        if (!pwOk) {
            errors.add("PASSWORD（开门密码）必须是 6 位数字")
            cleaned.add("PASSWORD", base.get("PASSWORD"))
        } else {
            cleaned.addProperty("PASSWORD", pw)
        }

        // 蓝牙钥匙列表
        val keyResult = validateKeys(candidate.get("BLUETOOTH_KEYS"))
        val keys = keyResult.first
        val keyErrors = keyResult.second
        errors.addAll(keyErrors)
        if (keyErrors.isNotEmpty()) {
            cleaned.add("BLUETOOTH_KEYS", base.get("BLUETOOTH_KEYS"))
        } else {
            cleaned.add("BLUETOOTH_KEYS", keys)
        }

        // 整数参数（逐项范围校验）
        for ((name, range) in INT_RANGES) {
            val v = jsonStrictIntOrNull(candidate.get(name))
            if (v == null || v !in range) {
                errors.add("$name 必须是 ${range.first}~${range.last} 的整数")
                cleaned.add(name, base.get(name))
            } else {
                cleaned.addProperty(name, v)
            }
        }

        // 布尔参数
        for (name in BOOL_FIELDS) {
            val b = jsonBoolOrNull(candidate.get(name))
            if (b == null) {
                errors.add("$name 必须是布尔值")
                cleaned.add(name, base.get(name))
            } else {
                cleaned.addProperty(name, b)
            }
        }

        // 跨字段约束：迟滞带要求判近阈值大于判远阈值
        val rssiOn = jsonStrictIntOrNull(cleaned.get("RSSI_ON"))
        val rssiOff = jsonStrictIntOrNull(cleaned.get("RSSI_OFF"))
        if (rssiOn != null && rssiOff != null && rssiOn <= rssiOff) {
            errors.add("RSSI_ON（判近阈值）必须大于 RSSI_OFF（判远阈值）")
        }

        // 跨字段约束：强帧超时须小于失联兜底
        val farHold = jsonStrictIntOrNull(cleaned.get("FAR_HOLD_S"))
        val lossTimeout = jsonStrictIntOrNull(cleaned.get("LOSS_TIMEOUT_S"))
        if (farHold != null && lossTimeout != null && farHold >= lossTimeout) {
            errors.add("FAR_HOLD_S 必须小于 LOSS_TIMEOUT_S")
        }

        return LockConfigValidationResult(cleaned, errors)
    }

    override fun diffFromDefaults(cleaned: JsonObject, defaults: JsonObject): JsonObject {
        val diff = JsonObject()
        for (name in EDITABLE_FIELDS) {
            val value = cleaned.get(name) ?: continue
            val def = defaults.get(name)
            if (def == null || value != def) {
                diff.add(name, value)
            }
        }
        return diff
    }

    override fun toDraft(cleaned: JsonObject): LockConfigDraft {
        val texts = LinkedHashMap<String, String>()
        val bools = LinkedHashMap<String, Boolean>()
        for (spec in fields) {
            when (spec.kind) {
                LockFieldKind.BOOL -> bools[spec.key] = jsonBoolOrNull(cleaned.get(spec.key)) ?: false
                LockFieldKind.KEYS -> Unit
                else -> texts[spec.key] = jsonStrOf(cleaned.get(spec.key))
            }
        }
        return LockConfigDraft(
            texts = texts,
            bools = bools,
            keys = parseBleKeyDrafts(cleaned.get("BLUETOOTH_KEYS")),
        )
    }

    override fun displayDraft(overrides: JsonObject?): LockConfigDraft {
        val defaults = factoryDefaults()
        val merged = factoryDefaults()
        if (overrides != null) {
            for (name in EDITABLE_FIELDS) {
                if (overrides.has(name)) merged.add(name, overrides.get(name))
            }
        }
        val result = validateSettings(merged, defaults)
        return toDraft(result.cleaned)
    }

    // 把整数文本写入候选对象（无法解析为整数时保留原文本，由校验器给出范围错误）
    private fun addIntText(obj: JsonObject, key: String, text: String) {
        val trimmed = text.trim()
        val v = trimmed.toIntOrNull()
        if (v != null) obj.addProperty(key, v) else obj.addProperty(key, trimmed)
    }

    // 把钥匙阈值文本写入候选对象（空白写入 null，非法文本原样写入触发校验错误）
    private fun addRssiText(obj: JsonObject, key: String, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            obj.add(key, JsonNull.INSTANCE)
            return
        }
        val v = trimmed.toIntOrNull()
        if (v != null) obj.addProperty(key, v) else obj.addProperty(key, trimmed)
    }

    override fun draftToCandidateJson(draft: LockConfigDraft): JsonObject {
        val obj = JsonObject()
        for (spec in fields) {
            when (spec.kind) {
                LockFieldKind.PASSWORD -> obj.addProperty(spec.key, draft.text(spec.key))
                LockFieldKind.INT -> addIntText(obj, spec.key, draft.text(spec.key))
                LockFieldKind.BOOL -> obj.addProperty(spec.key, draft.bool(spec.key))
                LockFieldKind.KEYS -> {
                    val arr = JsonArray()
                    for (k in draft.keys) {
                        val o = JsonObject()
                        // 与 PC Web 后台提交前 normalizeKeysArray 一致：提交前自动格式化 MAC/UUID/名称
                        val macNorm = normalizeMac(k.mac)
                        o.addProperty("name", k.name.trim())
                        o.addProperty("mac", macNorm ?: k.mac.trim())
                        o.addProperty("uuid", normalizeUuidInput(k.uuid))
                        addRssiText(o, "rssi_on", k.rssiOn)
                        addRssiText(o, "rssi_off", k.rssiOff)
                        arr.add(o)
                    }
                    obj.add(spec.key, arr)
                }
                else -> Unit
            }
        }
        return obj
    }

    override fun emptyKeysWarning(draft: LockConfigDraft): String? = null

    override fun validateKeyInput(
        input: BleKeyDraft,
        list: List<BleKeyDraft>,
        editIndex: Int,
        globalRssiOn: Int?,
        globalRssiOff: Int?,
    ): Pair<BleKeyDraft?, String?> {
        val name = input.name.trim()
        if (name.length > 32) return Pair(null, "名称不能超过 32 个字符")
        val mac = normalizeMacInput(input.mac)
            ?: return Pair(null, "MAC 需为 12 位十六进制字符（可任意穿插冒号，如 AA:BB:CC:DD:EE:FF）")
        val uuid = normalizeUuidInput(input.uuid)
        if (uuid.isNotEmpty() && !isValidUuidInput(uuid)) {
            return Pair(null, "UUID 必须是 8~32 位小写十六进制（可末尾带 *，如 62726964676500000000000000000001）")
        }
        val onText = input.rssiOn.trim()
        val offText = input.rssiOff.trim()
        var onVal: Int? = null
        var offVal: Int? = null
        if (onText.isNotEmpty()) {
            val parsed = onText.toIntOrNull()
            if (parsed == null || parsed < -120 || parsed > 0) {
                return Pair(null, "rssi_on 必须是 -120~0 的整数或留空")
            }
            onVal = parsed
        }
        if (offText.isNotEmpty()) {
            val parsed = offText.toIntOrNull()
            if (parsed == null || parsed < -120 || parsed > 0) {
                return Pair(null, "rssi_off 必须是 -120~0 的整数或留空")
            }
            offVal = parsed
        }
        if (onVal != null && offVal != null && onVal <= offVal) {
            return Pair(null, "rssi_on 必须大于 rssi_off")
        }
        if (mac.isEmpty() && uuid.isEmpty()) {
            return Pair(null, "必须至少填写 MAC 或 UUID（名称不能作为凭据）")
        }
        val key = BleKeyDraft(
            name = name,
            mac = mac,
            uuid = uuid,
            rssiOn = onVal?.toString() ?: "",
            rssiOff = offVal?.toString() ?: "",
        )
        return Pair(key, null)
    }
}
