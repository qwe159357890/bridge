package my.bridge.com.lockconfig

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject

/** 蓝牙门锁方案三个配置分组名称（与 PC Web 后台分组顺序一致）。 */
val BLE_LOCK_FIELD_GROUPS = listOf("蓝牙钥匙与识别阈值", "扫描参数", "门锁行为时序")

/** 蓝牙门锁方案 13 项可配置字段的界面描述表（顺序与 PC 端 EDITABLE_FIELDS 完全一致）。 */
val BLE_LOCK_FIELDS = listOf(
    LockFieldSpec("keys", "蓝牙钥匙", LockFieldKind.KEYS, "最多 10 把且至少保留 1 把；名称必填且不含空白；MAC 与 UUID 不能同时为空", 0),
    LockFieldSpec("rssi_on", "全局判近阈值", LockFieldKind.INT, "-120~0 整数，且 > rssi_off", 0, allowNegative = true),
    LockFieldSpec("rssi_off", "全局判远阈值", LockFieldKind.INT, "-120~0 整数", 0, allowNegative = true),
    LockFieldSpec("hit_frames", "连续强帧判近帧数", LockFieldKind.INT, "1~50 整数", 0),
    LockFieldSpec("far_frames", "连续弱帧判远帧数", LockFieldKind.INT, "1~50 整数", 0),
    LockFieldSpec("far_hold_s", "强帧超时判远秒数", LockFieldKind.INT, "1~3600 整数，且 < loss_timeout_s", 0),
    LockFieldSpec("loss_timeout_s", "失联判离秒数", LockFieldKind.INT, "1~3600 整数", 0),
    LockFieldSpec("scan_mode", "扫描灵敏度", LockFieldKind.ENUM, "只能是 快 / 中 / 慢", 1, options = listOf("快", "中", "慢")),
    LockFieldSpec("scan_cycle_ms", "单轮扫描时长（毫秒）", LockFieldKind.INT, "200~60000 整数", 1),
    LockFieldSpec("open_ms", "电机开锁通电时长（毫秒）", LockFieldKind.INT, "200~3000 整数；重要参数，点击修改需确认（默认 1000）", 2),
    LockFieldSpec("close_ms", "电机上锁通电时长（毫秒）", LockFieldKind.INT, "200~3000 整数；重要参数，点击修改需确认（默认 1000）", 2),
    LockFieldSpec("lock_delay_s", "判远后上锁延时（秒）", LockFieldKind.INT, "1~600 整数（判远后上锁防抖）", 2),
    LockFieldSpec("remote_auto_lock_s", "远程开锁自动上锁（秒）", LockFieldKind.INT, "5~3600 整数", 2),
)

/**
 * 蓝牙门锁方案字段模式（esp32BleUnlockAdapter，13 项全小写字段、3 组）。
 *
 * 与 PC 端 config_store.py 1:1：字段名小写敏感、出厂默认值（含 5 把真实默认钥匙）、
 * 整数范围、跨字段约束、钥匙校验（最多 10 把且至少保留 1 把、名称必填且禁空白、
 * UUID 8~32 位十六进制允许末尾单个 *、名称/MAC/UUID 去重、生效阈值 on > off）与中文错误文案逐字一致。
 */
object BleLockConfigSchema : LockConfigSpec {

    /** 单设备最多允许的蓝牙钥匙数量。 */
    const val MAX_KEYS = 10

    override val profile: LockConfigProfile = LockConfigProfile.BLE_LOCK

    override val groups: List<String> = BLE_LOCK_FIELD_GROUPS

    override val fields: List<LockFieldSpec> = BLE_LOCK_FIELDS

    override val maxKeys: Int = MAX_KEYS

    override val keyNamePlaceholder: String = "必填，不含空白，≤32 字符"

    override val keyUuidPlaceholder: String = "8~32 位十六进制，可末尾带 *"

    override val useKeyManagerDialog: Boolean = true

    override val keyUuidAutoPrefix: String = "627269646765000000000000000000"

    override val keyManagerRuleSummary: String =
        "名称必填且不含空白（用 - 分隔，≤32 字符）；MAC 与 UUID 不能同时为空；UUID 8~32 位十六进制可末尾带 *；" +
            "名称/MAC/UUID 不重复；生效判近阈值必须大于生效判远阈值；最多 10 把且至少保留 1 把；此处修改需点「应用到表单」再保存到本地。"

    override val minKeys: Int = 1

    override val criticalFieldWarnings: Map<String, String> = mapOf(
        "open_ms" to "open_ms（电机开锁通电时长）控制电机正转开锁的通电时间，对电机和锁体非常重要：\n" +
            "· 过短可能导致开锁不到位（锁舌未缩回到位）；\n" +
            "· 过长可能导致电机堵转发热甚至损坏电机。\n" +
            "默认 1000ms，允许范围 200~3000ms，请谨慎小幅调整；保存后需板子重新上电/复位拉取生效。\n\n" +
            "确定要继续调整 open_ms 吗？取消将保持原值。",
        "close_ms" to "close_ms（电机上锁通电时长）控制电机反转上锁的通电时间，对电机和锁体非常重要：\n" +
            "· 过短可能导致上锁不到位（锁舌未伸到位）；\n" +
            "· 过长可能导致电机堵转发热甚至损坏电机。\n" +
            "默认 1000ms，允许范围 200~3000ms，请谨慎小幅调整；保存后需板子重新上电/复位拉取生效。\n\n" +
            "确定要继续调整 close_ms 吗？取消将保持原值。",
    )

    /** 全部可配置字段名（与 PC 端 EDITABLE_FIELDS 完全一致）。 */
    val EDITABLE_FIELDS = listOf(
        "keys",
        "rssi_on",
        "rssi_off",
        "hit_frames",
        "far_frames",
        "far_hold_s",
        "loss_timeout_s",
        "scan_mode",
        "scan_cycle_ms",
        "open_ms",
        "close_ms",
        "lock_delay_s",
        "remote_auto_lock_s",
    )

    /** 整数参数范围（与 PC 端 INT_RANGES 一致）。 */
    val INT_RANGES: Map<String, IntRange> = linkedMapOf(
        "rssi_on" to -120..0,
        "rssi_off" to -120..0,
        "hit_frames" to 1..50,
        "far_frames" to 1..50,
        "far_hold_s" to 1..3600,
        "loss_timeout_s" to 1..3600,
        "scan_cycle_ms" to 200..60000,
        "open_ms" to 200..3000,
        "close_ms" to 200..3000,
        "lock_delay_s" to 1..600,
        "remote_auto_lock_s" to 5..3600,
    )

    /** 扫描灵敏度可选值（与板端三档一致）。 */
    val SCAN_MODES = listOf("快", "中", "慢")

    /** 字段中文名（校验报错提示用，与 PC 端 FIELD_LABELS 逐字一致）。 */
    private val FIELD_LABELS = mapOf(
        "keys" to "蓝牙钥匙列表 keys",
        "rssi_on" to "全局判近阈值 rssi_on",
        "rssi_off" to "全局判远阈值 rssi_off",
        "hit_frames" to "连续强帧判近帧数 hit_frames",
        "far_frames" to "连续弱帧判远帧数 far_frames",
        "far_hold_s" to "强帧超时判远秒数 far_hold_s",
        "loss_timeout_s" to "失联判离秒数 loss_timeout_s",
        "scan_mode" to "扫描灵敏度 scan_mode",
        "scan_cycle_ms" to "单轮扫描时长 scan_cycle_ms",
        "open_ms" to "电机开锁通电时长 open_ms",
        "close_ms" to "电机上锁通电时长 close_ms",
        "lock_delay_s" to "判远后上锁延时 lock_delay_s",
        "remote_auto_lock_s" to "远程开锁自动上锁秒数 remote_auto_lock_s",
    )

    // 归一化 UUID：去连字符、去首尾空白、转小写，末尾只保留单个 * 前缀通配
    /**
     * 归一化蓝牙门锁钥匙 UUID（与 PC 端 key_matcher.norm_uuid 一致）。
     *
     * :param raw: 原始 UUID 文本（可带连字符/大写/空白）
     * :return: 去掉连字符的小写十六进制文本（末尾保留单个 *）
     */
    fun normUuid(raw: String): String {
        var s = raw.replace("-", "").trim().lowercase()
        if (s.endsWith("*")) {
            s = s.trimEnd('*') + "*"
        }
        return s
    }

    // 规范化 UUID 输入（界面弹窗与提交候选共用）
    /**
     * 规范化 UUID 输入。
     *
     * :param raw: 用户原始输入（可带连字符/大写/空白）
     * :return: 规范化后的 UUID 文本
     */
    fun normalizeUuidInput(raw: String): String = normUuid(raw.trim())

    // 校验已规范化 UUID：8~32 位小写十六进制，允许末尾单个 *
    /**
     * 校验规范化后的 UUID 是否合法。
     *
     * :param normalized: 已规范化的 UUID 文本
     * :return: true 表示合法（8~32 位十六进制，允许末尾单个 *）
     */
    fun isValidUuidInput(normalized: String): Boolean {
        if (normalized.isEmpty()) return false
        val base = if (normalized.endsWith("*")) normalized.dropLast(1) else normalized
        if (base.length !in 8..32) return false
        return base.all { it in '0'..'9' || it in 'a'..'f' }
    }

    // 判断独立阈值是否视为留空（缺省、null 或空字符串）
    private fun isEmptyRssi(el: JsonElement?): Boolean {
        if (el == null || el.isJsonNull) return true
        return el.isJsonPrimitive && el.asJsonPrimitive.isString && el.asJsonPrimitive.asString == ""
    }

    // 把原始值格式化为校验报错提示中的「当前值」
    private fun formatRaw(el: JsonElement?): String {
        if (el == null || el.isJsonNull) return "None"
        if (!el.isJsonPrimitive) return el.toString()
        val p = el.asJsonPrimitive
        return when {
            p.isBoolean -> if (p.asBoolean) "True" else "False"
            else -> p.asString
        }
    }

    // 构造出厂默认 5 把蓝牙钥匙（与板端 config.py 当前版本逐字段一致）
    private fun defaultKeys(): JsonArray {
        val arr = JsonArray()
        arr.add(defaultKey("一加9Plus", "", "62726964676500000000000000000003", -78, -88))
        arr.add(defaultKey("爷爷", "", "62726964676500000000000000000001", -78, -88))
        arr.add(defaultKey("胡乃莲", "", "62726964676500000000000000000002", -78, -88))
        arr.add(defaultKey("其他App手机", "", "627269646765000000000000000000*", -78, -88))
        arr.add(defaultKey("荣耀手环", "42:80:D8:27:CD:B4", "", -70, -80))
        return arr
    }

    // 构造单把默认钥匙 JSON 对象
    private fun defaultKey(name: String, mac: String, uuid: String, rssiOn: Int, rssiOff: Int): JsonObject {
        val o = JsonObject()
        o.addProperty("name", name)
        o.addProperty("mac", mac)
        o.addProperty("uuid", uuid)
        o.addProperty("rssi_on", rssiOn)
        o.addProperty("rssi_off", rssiOff)
        return o
    }

    override fun factoryDefaults(): JsonObject {
        val obj = JsonObject()
        obj.add("keys", defaultKeys())
        obj.addProperty("rssi_on", -80)
        obj.addProperty("rssi_off", -90)
        obj.addProperty("hit_frames", 1)
        obj.addProperty("far_frames", 3)
        obj.addProperty("far_hold_s", 8)
        obj.addProperty("loss_timeout_s", 15)
        obj.addProperty("scan_mode", "快")
        obj.addProperty("scan_cycle_ms", 2000)
        obj.addProperty("open_ms", 1000)
        obj.addProperty("close_ms", 1000)
        obj.addProperty("lock_delay_s", 5)
        obj.addProperty("remote_auto_lock_s", 30)
        return obj
    }

    // 校验蓝牙钥匙数组并做单钥匙生效阈值交叉校验
    private fun validateKeys(
        rawEl: JsonElement?,
        globalOn: Int?,
        globalOff: Int?,
    ): Pair<JsonArray, List<String>> {
        val errors = mutableListOf<String>()
        val out = JsonArray()
        if (rawEl == null || rawEl.isJsonNull) return Pair(out, errors)
        if (!rawEl.isJsonArray) return Pair(JsonArray(), listOf("蓝牙钥匙 keys 必须是数组"))
        val items = rawEl.asJsonArray
        val seenNames = HashMap<String, Int>()
        val seenUuids = HashMap<String, Int>()
        val seenMacs = HashMap<String, Int>()
        for (idx in 0 until items.size()) {
            val item = items.get(idx)
            if (item == null || !item.isJsonObject) {
                errors.add("蓝牙钥匙第 ${idx + 1} 项必须是对象")
                continue
            }
            val o = item.asJsonObject
            val name = jsonStringPrimitiveOrNull(o.get("name"))?.trim() ?: ""
            val macStr = jsonStringPrimitiveOrNull(o.get("mac"))?.trim() ?: ""
            val mac = if (macStr.isNotEmpty()) normalizeMacInput(macStr) ?: "" else ""
            val uuid = normUuid(jsonStringPrimitiveOrNull(o.get("uuid")) ?: "")
            val rawOn = o.get("rssi_on")
            val rawOff = o.get("rssi_off")
            val onBlank = isEmptyRssi(rawOn)
            val offBlank = isEmptyRssi(rawOff)
            // 整项全空（空槽）跳过
            if (name.isEmpty() && macStr.isEmpty() && uuid.isEmpty() && onBlank && offBlank) continue
            if (out.size() >= MAX_KEYS) {
                errors.add("蓝牙钥匙最多 $MAX_KEYS 把，超出部分未保存")
                break
            }
            val slot = out.size() + 1
            if (name.isEmpty()) {
                errors.add("蓝牙钥匙第 $slot 项：名称不能为空")
                continue
            }
            if (name.length > 32) {
                errors.add("蓝牙钥匙第 $slot 项：名称不能超过 32 个字符")
                continue
            }
            if (name.contains(' ') || name.contains('\t') || name.contains('\n') || name.contains('\u3000')) {
                errors.add("蓝牙钥匙第 $slot 项：名称不能包含空白字符（需要分隔请用 -，如 手机-03）")
                continue
            }
            if (macStr.isNotEmpty() && mac.isEmpty()) {
                errors.add("蓝牙钥匙第 $slot 项（$name）：MAC 格式不对，应为 AA:BB:CC:DD:EE:FF")
                continue
            }
            if (mac.isEmpty() && uuid.isEmpty()) {
                errors.add("蓝牙钥匙第 $slot 项（$name）：MAC 与 UUID 不能同时为空")
                continue
            }
            if (uuid.isNotEmpty() && !isValidUuidInput(uuid)) {
                errors.add("蓝牙钥匙第 $slot 项（$name）：UUID 应为 8~32 位十六进制（可带连字符，允许末尾 *）")
                continue
            }
            var rssiOn: Int? = null
            var rssiOff: Int? = null
            if (!onBlank) {
                val v = jsonStrictIntOrNull(rawOn)
                if (v == null || v < -120 || v > 0) {
                    errors.add("蓝牙钥匙第 $slot 项（$name）：判近阈值必须是 -120 ~ 0 的整数")
                    continue
                }
                rssiOn = v
            }
            if (!offBlank) {
                val v = jsonStrictIntOrNull(rawOff)
                if (v == null || v < -120 || v > 0) {
                    errors.add("蓝牙钥匙第 $slot 项（$name）：判远阈值必须是 -120 ~ 0 的整数")
                    continue
                }
                rssiOff = v
            }
            val effOn = rssiOn ?: globalOn
            val effOff = rssiOff ?: globalOff
            if (effOn != null && effOff != null && effOn <= effOff) {
                errors.add("蓝牙钥匙第 $slot 项（$name）：生效判近阈值（$effOn）必须大于生效判远阈值（$effOff）")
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

    override fun validateSettings(raw: JsonObject, base: JsonObject): LockConfigValidationResult {
        val defaults = base
        val errors = mutableListOf<String>()
        val cleaned = JsonObject()
        // 先校验标量字段（保证钥匙生效阈值比较使用校验后的全局阈值）
        for (name in EDITABLE_FIELDS) {
            if (name == "keys") continue
            val el = if (raw.has(name)) raw.get(name) else defaults.get(name)
            if (name == "scan_mode") {
                val s = jsonStringPrimitiveOrNull(el)
                if (s == null || !SCAN_MODES.contains(s)) {
                    errors.add("${FIELD_LABELS[name]} 只能是 快 / 中 / 慢（当前值：${formatRaw(el)}）")
                    cleaned.add(name, defaults.get(name)?.deepCopy() ?: JsonNull.INSTANCE)
                } else {
                    cleaned.addProperty(name, s)
                }
            } else {
                val range = INT_RANGES[name]
                val v = jsonStrictIntOrNull(el)
                if (range == null || v == null || v !in range) {
                    val lo = range?.first ?: 0
                    val hi = range?.last ?: 0
                    errors.add("${FIELD_LABELS[name] ?: name} 必须是 $lo ~ $hi 的整数（当前值：${formatRaw(el)}）")
                    cleaned.add(name, defaults.get(name)?.deepCopy() ?: JsonNull.INSTANCE)
                } else {
                    cleaned.addProperty(name, v)
                }
            }
        }
        val globalOn = jsonStrictIntOrNull(cleaned.get("rssi_on"))
        val globalOff = jsonStrictIntOrNull(cleaned.get("rssi_off"))
        if (globalOn != null && globalOff != null && globalOn <= globalOff) {
            errors.add("全局判近阈值 rssi_on（$globalOn）必须大于判远阈值 rssi_off（$globalOff）")
        }
        val farHold = jsonStrictIntOrNull(cleaned.get("far_hold_s"))
        val lossTimeout = jsonStrictIntOrNull(cleaned.get("loss_timeout_s"))
        if (farHold != null && lossTimeout != null && farHold >= lossTimeout) {
            errors.add("强帧超时判远 far_hold_s（$farHold）必须小于失联判离 loss_timeout_s（$lossTimeout）")
        }
        val rawKeysEl = if (raw.has("keys")) raw.get("keys") else defaults.get("keys")
        val keyResult = validateKeys(rawKeysEl, globalOn, globalOff)
        errors.addAll(keyResult.second)
        if (keyResult.second.isNotEmpty()) {
            cleaned.add("keys", defaults.get("keys")?.deepCopy() ?: JsonArray())
        } else {
            cleaned.add("keys", keyResult.first)
        }
        val cleanedKeys = cleaned.get("keys")
        if (cleanedKeys == null || !cleanedKeys.isJsonArray || cleanedKeys.asJsonArray.size() == 0) {
            errors.add("蓝牙钥匙 keys 至少保留 1 把（防止清空后无法蓝牙开锁）")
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
                        // 提交前自动格式化：MAC 去分隔符转大写并分组、UUID 去连字符转小写（保留末尾 *）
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
        if (name.length > 32) return Pair(null, "名称不能超过 32 个字符")
        if (name.contains(' ') || name.contains('\t') || name.contains('\n') || name.contains('\u3000')) {
            return Pair(null, "名称不能包含空白字符（需要分隔请用 -，如 手机-03）")
        }
        val macStr = input.mac.trim()
        val mac = if (macStr.isEmpty()) {
            ""
        } else {
            normalizeMacInput(macStr)
                ?: return Pair(null, "MAC 格式不对，应为 AA:BB:CC:DD:EE:FF（支持任意冒号/短横线/空格分隔）")
        }
        val uuid = normalizeUuidInput(input.uuid)
        if (mac.isEmpty() && uuid.isEmpty()) return Pair(null, "MAC 与 UUID 不能同时为空")
        if (uuid.isNotEmpty() && !isValidUuidInput(uuid)) {
            return Pair(null, "UUID 应为 8~32 位十六进制（可带连字符，允许末尾 *）")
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
        val effOn = onVal ?: globalRssiOn ?: -80
        val effOff = offVal ?: globalRssiOff ?: -90
        if (effOn <= effOff) {
            return Pair(null, "生效判近阈值（$effOn）必须大于生效判远阈值（$effOff）")
        }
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
            return "蓝牙钥匙至少保留 1 把，否则板子无法蓝牙开锁，请先填好钥匙并保存"
        }
        return null
    }
}
