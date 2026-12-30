package my.bridge.com.lockconfig

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject

/** 三轮车方案三个配置分组名称（与 PC Web 后台分组顺序一致）。 */
val TRICYCLE_FIELD_GROUPS = listOf("蓝牙钥匙与识别阈值", "点火与扫描", "夜间深睡与日志")

/** 三轮车方案 14 项可配置字段的界面描述表（顺序与 PC 端 EDITABLE_FIELDS 完全一致）。 */
val TRICYCLE_FIELDS = listOf(
    LockFieldSpec("keys", "蓝牙钥匙", LockFieldKind.KEYS, "最多 10 把；名称必填且不能含空格；每把至少填 MAC 或 UUID", 0),
    LockFieldSpec("rssi_on", "全局点火阈值", LockFieldKind.INT, "-120~0；须大于断电阈值 rssi_off", 0, allowNegative = true),
    LockFieldSpec("rssi_off", "全局断电阈值", LockFieldKind.INT, "-120~0", 0, allowNegative = true),
    LockFieldSpec("hit_frames", "点火连续命中帧数", LockFieldKind.INT, "1~50", 0),
    LockFieldSpec("far_frames", "断电连续弱帧数", LockFieldKind.INT, "1~50", 0),
    LockFieldSpec("loss_timeout_s", "失联判离时间（秒）", LockFieldKind.INT, "1~3600；须小于断电延时 power_off_delay_s", 0),
    LockFieldSpec("power_off_delay_s", "断电延时（秒）", LockFieldKind.INT, "60~3600（安全红线下限 60，只许调大）", 1),
    LockFieldSpec("scan_mode", "扫描灵敏度", LockFieldKind.ENUM, "只能是 快 / 中 / 慢", 1, options = listOf("快", "中", "慢")),
    LockFieldSpec("scan_cycle_ms", "单轮扫描时长（毫秒）", LockFieldKind.INT, "200~60000", 1),
    LockFieldSpec("scan_interval_us", "扫描间隔（微秒）", LockFieldKind.INT, "1000~1000000", 1),
    LockFieldSpec("scan_window_us", "扫描窗口（微秒）", LockFieldKind.INT, "1000~1000000；须不大于扫描间隔 scan_interval_us", 1),
    LockFieldSpec("night_start", "夜间开始时间", LockFieldKind.TIME, "HH:MM 24 小时制，如 20:00", 2),
    LockFieldSpec("night_end", "夜间结束时间", LockFieldKind.TIME, "HH:MM 24 小时制，如 05:00", 2),
    LockFieldSpec("log_level", "日志级别", LockFieldKind.INT, "0=调试 1=信息 2=警告 3=错误", 2),
)

/**
 * 三轮车方案字段模式（espAutoUnlock，14 项全小写字段、3 组）。
 *
 * 与 PC 端 config_store.py 1:1：字段名小写敏感、默认值（keys 为空数组）、范围、
 * 三条跨字段约束、钥匙校验（名称必填且禁空白、UUID 精确 32 位无 * 通配、名称/MAC/UUID
 * 不允许重复、未填独立阈值不写入 JSON）与中文错误文案逐字一致。
 */
object TricycleConfigSchema : LockConfigSpec {

    /** 单设备最多允许的蓝牙钥匙数量。 */
    const val MAX_KEYS = 10

    override val profile: LockConfigProfile = LockConfigProfile.TRICYCLE

    override val groups: List<String> = TRICYCLE_FIELD_GROUPS

    override val fields: List<LockFieldSpec> = TRICYCLE_FIELDS

    override val maxKeys: Int = MAX_KEYS

    override val keyNamePlaceholder: String = "必填，不能含空格（用 - 分隔）"

    override val keyUuidPlaceholder: String = "32 位十六进制（可带连字符）"

    override val useKeyManagerDialog: Boolean = true

    override val keyUuidAutoPrefix: String? = null

    override val keyManagerRuleSummary: String =
        "名称必填且不能含空格（用 - 分隔）；MAC 与 UUID 不能同时为空；UUID 为 32 位十六进制（可带连字符，自动去连字符转小写）；名称/MAC/UUID 不允许重复；都填 rssi 时 rssi_on 必须大于 rssi_off；最多 10 把。"

    override val minKeys: Int = 0

    override val criticalFieldWarnings: Map<String, String> = emptyMap()

    /** 全部可配置字段名（与 PC 端 EDITABLE_FIELDS 完全一致）。 */
    val EDITABLE_FIELDS = listOf(
        "keys",
        "rssi_on",
        "rssi_off",
        "hit_frames",
        "far_frames",
        "loss_timeout_s",
        "power_off_delay_s",
        "scan_mode",
        "scan_cycle_ms",
        "scan_interval_us",
        "scan_window_us",
        "night_start",
        "night_end",
        "log_level",
    )

    /** 整数参数范围（与 PC 端 INT_RANGES 一致）。 */
    val INT_RANGES: Map<String, IntRange> = linkedMapOf(
        "rssi_on" to -120..0,
        "rssi_off" to -120..0,
        "hit_frames" to 1..50,
        "far_frames" to 1..50,
        "loss_timeout_s" to 1..3600,
        "power_off_delay_s" to 60..3600,
        "scan_cycle_ms" to 200..60000,
        "scan_interval_us" to 1000..1000000,
        "scan_window_us" to 1000..1000000,
        "log_level" to 0..3,
    )

    /** 扫描灵敏度可选值（与板端三档一致）。 */
    val SCAN_MODES = listOf("快", "中", "慢")

    /** 字段中文名（校验报错提示用，与 PC 端 FIELD_LABELS 逐字一致）。 */
    private val FIELD_LABELS = mapOf(
        "keys" to "蓝牙钥匙列表 keys",
        "rssi_on" to "全局点火阈值 rssi_on",
        "rssi_off" to "全局断电阈值 rssi_off",
        "hit_frames" to "判近连续帧数 hit_frames",
        "far_frames" to "判远连续帧数 far_frames",
        "loss_timeout_s" to "失联判离时间 loss_timeout_s",
        "power_off_delay_s" to "断电延时 power_off_delay_s",
        "scan_mode" to "扫描灵敏度 scan_mode",
        "scan_cycle_ms" to "单轮扫描时长 scan_cycle_ms",
        "scan_interval_us" to "扫描间隔 scan_interval_us",
        "scan_window_us" to "扫描窗口 scan_window_us",
        "night_start" to "夜间开始时间 night_start",
        "night_end" to "夜间结束时间 night_end",
        "log_level" to "日志级别 log_level",
    )

    // 归一化 UUID：去连字符、去首尾空白、转小写（三轮车不支持 * 前缀通配）
    /**
     * 归一化三轮车钥匙 UUID。
     *
     * :param raw: 原始 UUID 文本（可带连字符）
     * :return: 去掉连字符的小写十六进制文本
     */
    fun normUuid(raw: String): String {
        return raw.replace("-", "").trim().lowercase()
    }

    // 规范化 UUID 输入：去首尾空白、去连字符、转小写（三轮车不支持 * 前缀通配）
    /**
     * 规范化三轮车 UUID 输入。
     *
     * :param raw: 用户原始输入（可带连字符/大写/空白）
     * :return: 规范化后的 UUID 文本
     */
    fun normalizeUuidInput(raw: String): String = normUuid(raw.trim())

    // 校验已规范化 UUID：必须为 32 位小写十六进制（无 * 通配）
    /**
     * 校验规范化后的 UUID 是否合法。
     *
     * :param normalized: 已规范化的 UUID 文本
     * :return: true 表示 32 位小写十六进制
     */
    fun isValidUuidInput(normalized: String): Boolean {
        if (normalized.length != 32) return false
        return normalized.all { it in '0'..'9' || it in 'a'..'f' }
    }

    // 校验冒号分隔的 6 组两位十六进制 MAC
    private fun validMac(mac: String): Boolean {
        val parts = mac.split(":")
        if (parts.size != 6) return false
        return parts.all { p -> p.length == 2 && p.all { it in "0123456789abcdefABCDEF" } }
    }

    // 校验归一化后的 UUID 是否为 32 位小写十六进制
    private fun validUuid(uuid: String): Boolean {
        if (uuid.length != 32) return false
        return uuid.all { it in '0'..'9' || it in 'a'..'f' }
    }

    // 校验 24 小时制 HH:MM 时间字符串
    private fun validHhmm(raw: String): Boolean {
        if (raw.length != 5 || raw[2] != ':') return false
        val hh = raw.substring(0, 2).toIntOrNull() ?: return false
        val mm = raw.substring(3, 5).toIntOrNull() ?: return false
        if (!raw.substring(0, 2).all { it.isDigit() } || !raw.substring(3, 5).all { it.isDigit() }) return false
        return hh in 0..23 && mm in 0..59
    }

    // 判断独立阈值是否视为留空（缺省、null 或空字符串）
    private fun isEmptyRssi(el: JsonElement?): Boolean {
        if (el == null || el.isJsonNull) return true
        return el.isJsonPrimitive && el.asJsonPrimitive.isString && el.asJsonPrimitive.asString == ""
    }

    // 把原始值格式化为校验报错提示中的“当前值”
    private fun formatRaw(el: JsonElement?): String {
        if (el == null || el.isJsonNull) return "None"
        if (!el.isJsonPrimitive) return el.toString()
        val p = el.asJsonPrimitive
        return when {
            p.isBoolean -> if (p.asBoolean) "True" else "False"
            else -> p.asString
        }
    }

    // 校验蓝牙钥匙数组，返回 (清洗后数组, 中文错误列表)
    private fun validateKeys(rawEl: JsonElement?): Pair<JsonArray, List<String>> {
        val errors = mutableListOf<String>()
        val out = JsonArray()
        if (rawEl == null || rawEl.isJsonNull) return Pair(out, errors)
        if (!rawEl.isJsonArray) return Pair(JsonArray(), listOf("蓝牙钥匙 keys 必须是数组"))
        val items = rawEl.asJsonArray
        val seenNames = HashMap<String, Int>()
        val seenUuids = HashMap<String, Int>()
        val seenMacs = HashMap<String, Int>()
        for (i in 0 until items.size()) {
            val item = items.get(i)
            if (item == null || !item.isJsonObject) {
                errors.add("蓝牙钥匙第 ${i + 1} 项必须是对象")
                continue
            }
            val obj = item.asJsonObject
            val name = jsonStringPrimitiveOrNull(obj.get("name"))?.trim() ?: ""
            val mac = jsonStringPrimitiveOrNull(obj.get("mac"))?.trim()?.uppercase() ?: ""
            val uuid = normUuid(jsonStringPrimitiveOrNull(obj.get("uuid")) ?: "")
            val rawOn = obj.get("rssi_on")
            val rawOff = obj.get("rssi_off")
            val onBlank = isEmptyRssi(rawOn)
            val offBlank = isEmptyRssi(rawOff)

            // 整项全空（空槽）跳过
            if (name.isEmpty() && mac.isEmpty() && uuid.isEmpty() && onBlank && offBlank) continue
            if (out.size() >= MAX_KEYS) {
                errors.add("蓝牙钥匙最多 $MAX_KEYS 把，超出部分未保存")
                break
            }
            val slot = out.size() + 1
            if (name.isEmpty()) {
                errors.add("蓝牙钥匙第 $slot 项：名称不能为空")
                continue
            }
            if (name.contains(' ') || name.contains('\t') || name.contains('\u3000')) {
                errors.add("蓝牙钥匙第 $slot 项：名称不能包含空格（需要分隔请用 -，如 手机-03）")
                continue
            }
            if (mac.isEmpty() && uuid.isEmpty()) {
                errors.add("蓝牙钥匙第 $slot 项（$name）：MAC 与 UUID 不能同时为空")
                continue
            }
            if (mac.isNotEmpty() && !validMac(mac)) {
                errors.add("蓝牙钥匙第 $slot 项（$name）：MAC 格式不对，应为 AA:BB:CC:DD:EE:FF")
                continue
            }
            if (uuid.isNotEmpty() && !validUuid(uuid)) {
                errors.add("蓝牙钥匙第 $slot 项（$name）：UUID 应为 32 位十六进制（可带连字符）")
                continue
            }
            var rssiOn: Int? = null
            var rssiOff: Int? = null
            if (!onBlank) {
                val v = jsonStrictIntOrNull(rawOn)
                if (v == null || v < -120 || v > 0) {
                    errors.add("蓝牙钥匙第 $slot 项（$name）：点火阈值必须是 -120 ~ 0 的整数")
                    continue
                }
                rssiOn = v
            }
            if (!offBlank) {
                val v = jsonStrictIntOrNull(rawOff)
                if (v == null || v < -120 || v > 0) {
                    errors.add("蓝牙钥匙第 $slot 项（$name）：断电阈值必须是 -120 ~ 0 的整数")
                    continue
                }
                rssiOff = v
            }
            if (rssiOn != null && rssiOff != null && rssiOn <= rssiOff) {
                errors.add("蓝牙钥匙第 $slot 项（$name）：点火阈值（$rssiOn）必须大于断电阈值（$rssiOff）")
                continue
            }
            val dupName = seenNames[name]
            if (dupName != null) {
                errors.add("蓝牙钥匙第 $slot 项：名称「$name」与第 $dupName 项重复")
                continue
            }
            if (uuid.isNotEmpty()) {
                val dupUuid = seenUuids[uuid]
                if (dupUuid != null) {
                    errors.add("蓝牙钥匙第 $slot 项（$name）：UUID 与第 $dupUuid 项重复")
                    continue
                }
            }
            if (mac.isNotEmpty()) {
                val dupMac = seenMacs[mac]
                if (dupMac != null) {
                    errors.add("蓝牙钥匙第 $slot 项（$name）：MAC 与第 $dupMac 项重复")
                    continue
                }
            }
            seenNames[name] = slot
            if (uuid.isNotEmpty()) seenUuids[uuid] = slot
            if (mac.isNotEmpty()) seenMacs[mac] = slot

            // 未填写的独立阈值不写入记录（与 PC 端一致）
            val rec = JsonObject()
            rec.addProperty("name", name)
            rec.addProperty("mac", mac)
            rec.addProperty("uuid", uuid)
            if (rssiOn != null) rec.addProperty("rssi_on", rssiOn)
            if (rssiOff != null) rec.addProperty("rssi_off", rssiOff)
            out.add(rec)
        }
        return Pair(out, errors)
    }

    // 计算钥匙列表的比较签名（忽略缺省阈值与 null 的差异）
    private fun keysSignature(el: JsonElement?): JsonArray {
        val out = JsonArray()
        if (el == null || !el.isJsonArray) return out
        for (item in el.asJsonArray) {
            if (!item.isJsonObject) continue
            val o = item.asJsonObject
            val rec = JsonObject()
            rec.addProperty("name", jsonStrOf(o.get("name")))
            rec.addProperty("mac", jsonStrOf(o.get("mac")).uppercase())
            rec.addProperty("uuid", normUuid(jsonStrOf(o.get("uuid"))))
            val on = jsonStrictIntOrNull(o.get("rssi_on"))
            if (on != null) rec.addProperty("rssi_on", on) else rec.add("rssi_on", JsonNull.INSTANCE)
            val off = jsonStrictIntOrNull(o.get("rssi_off"))
            if (off != null) rec.addProperty("rssi_off", off) else rec.add("rssi_off", JsonNull.INSTANCE)
            out.add(rec)
        }
        return out
    }

    override fun factoryDefaults(): JsonObject {
        val obj = JsonObject()
        obj.add("keys", JsonArray())
        // v0.10.006：对齐 espAutoUnlock 2026-12-30 出厂默认值调整（与实车板当前值一致）
        obj.addProperty("rssi_on", -80)
        obj.addProperty("rssi_off", -90)
        obj.addProperty("hit_frames", 3)
        obj.addProperty("far_frames", 2)
        obj.addProperty("loss_timeout_s", 15)
        obj.addProperty("power_off_delay_s", 60)
        obj.addProperty("scan_mode", "中")
        obj.addProperty("scan_cycle_ms", 2000)
        obj.addProperty("scan_interval_us", 100000)
        obj.addProperty("scan_window_us", 60000)
        obj.addProperty("night_start", "20:00")
        obj.addProperty("night_end", "05:00")
        obj.addProperty("log_level", 0)
        return obj
    }

    override fun validateSettings(raw: JsonObject, base: JsonObject): LockConfigValidationResult {
        val errors = mutableListOf<String>()
        val cleaned = JsonObject()
        for (name in EDITABLE_FIELDS) {
            val el = if (raw.has(name)) raw.get(name) else base.get(name)
            when (name) {
                "keys" -> {
                    val keyResult = validateKeys(el)
                    errors.addAll(keyResult.second)
                    if (keyResult.second.isNotEmpty()) {
                        cleaned.add("keys", base.get("keys"))
                    } else {
                        cleaned.add("keys", keyResult.first)
                    }
                }
                "scan_mode" -> {
                    val s = jsonStringPrimitiveOrNull(el)
                    if (s == null || !SCAN_MODES.contains(s)) {
                        errors.add("${FIELD_LABELS[name]} 只能是 快 / 中 / 慢（当前值：${formatRaw(el)}）")
                        cleaned.add(name, base.get(name))
                    } else {
                        cleaned.addProperty(name, s)
                    }
                }
                "night_start", "night_end" -> {
                    val s = jsonStringPrimitiveOrNull(el)
                    if (s == null || !validHhmm(s)) {
                        errors.add("${FIELD_LABELS[name]} 必须是 HH:MM 格式（00:00 ~ 23:59，当前值：${formatRaw(el)}）")
                        cleaned.add(name, base.get(name))
                    } else {
                        cleaned.addProperty(name, s)
                    }
                }
                else -> {
                    val range = INT_RANGES[name]
                    val v = jsonStrictIntOrNull(el)
                    if (range == null || v == null || v !in range) {
                        val lo = range?.first ?: 0
                        val hi = range?.last ?: 0
                        errors.add("${FIELD_LABELS[name] ?: name} 必须是 $lo ~ $hi 的整数（当前值：${formatRaw(el)}）")
                        cleaned.add(name, base.get(name))
                    } else {
                        cleaned.addProperty(name, v)
                    }
                }
            }
        }

        // 跨字段约束校验（与 PC 端文案逐字一致）
        val rssiOn = jsonStrictIntOrNull(cleaned.get("rssi_on"))
        val rssiOff = jsonStrictIntOrNull(cleaned.get("rssi_off"))
        if (rssiOn != null && rssiOff != null && rssiOn <= rssiOff) {
            errors.add("全局点火阈值 rssi_on（$rssiOn）必须大于断电阈值 rssi_off（$rssiOff）")
        }
        val lossTimeout = jsonStrictIntOrNull(cleaned.get("loss_timeout_s"))
        val powerOff = jsonStrictIntOrNull(cleaned.get("power_off_delay_s"))
        if (lossTimeout != null && powerOff != null && lossTimeout >= powerOff) {
            errors.add("失联判离时间 loss_timeout_s（$lossTimeout）必须小于断电延时 power_off_delay_s（$powerOff）")
        }
        val scanWindow = jsonStrictIntOrNull(cleaned.get("scan_window_us"))
        val scanInterval = jsonStrictIntOrNull(cleaned.get("scan_interval_us"))
        if (scanWindow != null && scanInterval != null && scanWindow > scanInterval) {
            errors.add("扫描窗口 scan_window_us（$scanWindow）不能大于扫描间隔 scan_interval_us（$scanInterval）")
        }
        return LockConfigValidationResult(cleaned, errors)
    }

    override fun diffFromDefaults(cleaned: JsonObject, defaults: JsonObject): JsonObject {
        val diff = JsonObject()
        for (name in EDITABLE_FIELDS) {
            val value = cleaned.get(name) ?: continue
            val def = defaults.get(name)
            if (name == "keys") {
                if (keysSignature(value) != keysSignature(def)) {
                    diff.add(name, value)
                }
            } else if (def == null || value != def) {
                diff.add(name, value)
            }
        }
        return diff
    }

    override fun toDraft(cleaned: JsonObject): LockConfigDraft {
        val texts = LinkedHashMap<String, String>()
        for (spec in fields) {
            if (spec.kind == LockFieldKind.KEYS) continue
            texts[spec.key] = jsonStrOf(cleaned.get(spec.key))
        }
        return LockConfigDraft(
            texts = texts,
            bools = emptyMap(),
            keys = parseBleKeyDrafts(cleaned.get("keys")),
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

    // 把钥匙独立阈值文本写入候选对象（空白不写入表示跟随全局，非法文本原样写入触发校验错误）
    private fun addOptionalRssiText(obj: JsonObject, key: String, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        val v = trimmed.toIntOrNull()
        if (v != null) obj.addProperty(key, v) else obj.addProperty(key, trimmed)
    }

    override fun draftToCandidateJson(draft: LockConfigDraft): JsonObject {
        val obj = JsonObject()
        for (spec in fields) {
            when (spec.kind) {
                LockFieldKind.INT -> addIntText(obj, spec.key, draft.text(spec.key))
                LockFieldKind.KEYS -> {
                    val arr = JsonArray()
                    for (k in draft.keys) {
                        val o = JsonObject()
                        // 提交前自动格式化（与门锁/Web 端 normalizeKeysArray 对齐）：MAC 去冒号转大写分组、UUID 去连字符转小写
                        val macNorm = normalizeMacInput(k.mac)
                        o.addProperty("name", k.name.trim())
                        o.addProperty("mac", macNorm ?: k.mac.trim())
                        o.addProperty("uuid", normUuid(k.uuid))
                        addOptionalRssiText(o, "rssi_on", k.rssiOn)
                        addOptionalRssiText(o, "rssi_off", k.rssiOff)
                        arr.add(o)
                    }
                    obj.add(spec.key, arr)
                }
                else -> obj.addProperty(spec.key, draft.text(spec.key))
            }
        }
        return obj
    }

    override fun validateKeyInput(
        input: BleKeyDraft,
        list: List<BleKeyDraft>,
        editIndex: Int,
        globalRssiOn: Int?,
        globalRssiOff: Int?,
    ): Pair<BleKeyDraft?, String?> {
        val name = input.name.trim()
        if (name.isEmpty()) return Pair(null, "名称不能为空")
        if (name.contains(' ') || name.contains('\t') || name.contains('\u3000')) {
            return Pair(null, "名称不能包含空格（需要分隔请用 -，如 手机-03）")
        }
        val mac = normalizeMacInput(input.mac)
            ?: return Pair(null, "MAC 需为 12 位十六进制字符（可任意穿插冒号，如 AA:BB:CC:DD:EE:FF）")
        val uuid = normalizeUuidInput(input.uuid)
        if (uuid.isNotEmpty() && !isValidUuidInput(uuid)) {
            return Pair(null, "UUID 必须为 32 位十六进制（可带连字符，自动去连字符转小写）")
        }
        if (mac.isEmpty() && uuid.isEmpty()) return Pair(null, "MAC 与 UUID 不能同时为空")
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
        // 方案级唯一性：名称 / MAC / UUID 在列表内不允许重复（编辑时跳过自身）
        list.forEachIndexed { i, other ->
            if (i == editIndex) return@forEachIndexed
            if (other.name.trim() == name) {
                return Pair(null, "名称「$name」与第 ${i + 1} 项重复")
            }
        }
        if (uuid.isNotEmpty()) {
            list.forEachIndexed { i, other ->
                if (i == editIndex) return@forEachIndexed
                if (normalizeUuidInput(other.uuid) == uuid) {
                    return Pair(null, "UUID 与第 ${i + 1} 项重复")
                }
            }
        }
        if (mac.isNotEmpty()) {
            list.forEachIndexed { i, other ->
                if (i == editIndex) return@forEachIndexed
                if (normalizeMacInput(other.mac) == mac) {
                    return Pair(null, "MAC 与第 ${i + 1} 项重复")
                }
            }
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

    override fun emptyKeysWarning(draft: LockConfigDraft): String? {
        if (draft.keys.isEmpty()) {
            return "出厂默认蓝牙钥匙 keys 为空（空数组）：板子拉取后会把板端钥匙清空。首次使用请先在下方填好蓝牙钥匙并点「保存到本地」，再让三轮车板上电拉取。"
        }
        return null
    }
}
