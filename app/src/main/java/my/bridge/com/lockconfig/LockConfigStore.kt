package my.bridge.com.lockconfig

import android.content.Context

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 配置从服务器本地存储（按方案隔离：门锁沿用原 SharedPreferences 实现升级零迁移，三轮车独立文件）。
 *
 * 每个方案保存：设备 → 原始覆盖项 settings、未保存（pending）设备列表、Web 地址选择、
 * 上次设备、最近刷新状态；全局运行偏好保存当前激活方案与本地服务用户意愿。
 * 三轮车方案首次访问自动预置默认设备 jinpengsanlunche 为「未保存」状态，
 * 该状态在本地服务器上返回 404，直到用户保存或刷新成功，避免默认空钥匙误清空板端。
 */
object LockConfigStore {

    private const val PREFS_DOOR = "bridge_lockconfig_store"
    private const val PREFS_RUNTIME = "bridge_lockconfig_runtime"
    private const val KEY_DEVICES = "devices"
    private const val KEY_PENDING = "pending_devices"
    private const val KEY_INITIALIZED = "initialized"
    private const val KEY_WEB_ADDR = "web_addr"
    private const val KEY_LAST_DEVICE = "last_device"
    private const val KEY_SERVER_ENABLED = "server_enabled"
    private const val KEY_LAST_REFRESH = "last_refresh"
    private const val KEY_ACTIVE_PROFILE = "active_profile"

    private val lock = Any()

    // 获取指定方案的 SharedPreferences（门锁后缀为空，沿用旧文件名）
    private fun prefs(context: Context, profile: LockConfigProfile) =
        context.applicationContext.getSharedPreferences(
            PREFS_DOOR + profile.storageSuffix,
            Context.MODE_PRIVATE,
        )

    // 获取全局运行偏好 SharedPreferences（当前激活方案与服务开关）
    private fun runtimePrefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_RUNTIME, Context.MODE_PRIVATE)

    // 读取设备覆盖配置映射（deviceId -> 原始覆盖 settings 对象，保持添加顺序）
    private fun readDevicesLocked(context: Context, profile: LockConfigProfile): LinkedHashMap<String, JsonObject> {
        val out = LinkedHashMap<String, JsonObject>()
        val raw = prefs(context, profile).getString(KEY_DEVICES, null) ?: return out
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() ?: return out
        if (!root.isJsonObject) return out
        for ((id, el) in root.asJsonObject.entrySet()) {
            if (el != null && el.isJsonObject) out[id] = el.asJsonObject
        }
        return out
    }

    // 写入设备覆盖配置映射（同步提交落盘）
    private fun writeDevicesLocked(
        context: Context,
        profile: LockConfigProfile,
        devices: Map<String, JsonObject>,
    ) {
        val root = JsonObject()
        for ((id, settings) in devices) {
            root.add(id, settings)
        }
        prefs(context, profile).edit().putString(KEY_DEVICES, root.toString()).commit()
    }

    // 读取未保存（pending）设备 ID 列表
    private fun readPendingLocked(context: Context, profile: LockConfigProfile): MutableList<String> {
        val out = mutableListOf<String>()
        val raw = prefs(context, profile).getString(KEY_PENDING, null) ?: return out
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() ?: return out
        if (!root.isJsonArray) return out
        for (el in root.asJsonArray) {
            if (el != null && el.isJsonPrimitive) {
                val id = el.asString
                if (id.isNotEmpty() && !out.contains(id)) out.add(id)
            }
        }
        return out
    }

    // 写入未保存（pending）设备 ID 列表（同步提交落盘）
    private fun writePendingLocked(context: Context, profile: LockConfigProfile, pending: List<String>) {
        val arr = JsonArray()
        for (id in pending) arr.add(id)
        prefs(context, profile).edit().putString(KEY_PENDING, arr.toString()).commit()
    }

    // 首次访问方案时初始化（带 defaultDeviceId 的方案预置未保存的默认设备：三轮车 jinpengsanlunche、蓝牙门锁 ruhumen302）
    private fun ensureInitializedLocked(context: Context, profile: LockConfigProfile) {
        val p = prefs(context, profile)
        if (p.getBoolean(KEY_INITIALIZED, false)) return
        val defaultId = profile.defaultDeviceId
        if (defaultId != null && !p.contains(KEY_DEVICES) && !p.contains(KEY_PENDING)) {
            val arr = JsonArray()
            arr.add(defaultId)
            p.edit().putBoolean(KEY_INITIALIZED, true).putString(KEY_PENDING, arr.toString()).commit()
        } else {
            p.edit().putBoolean(KEY_INITIALIZED, true).commit()
        }
    }

    // 读取已保存的设备 ID 列表（未保存设备在前，其次已配置设备，按稳定顺序）
    fun deviceIds(context: Context, profile: LockConfigProfile): List<String> {
        synchronized(lock) {
            ensureInitializedLocked(context, profile)
            val devices = readDevicesLocked(context, profile)
            val pending = readPendingLocked(context, profile)
            val out = mutableListOf<String>()
            for (id in pending) {
                if (!devices.containsKey(id) && !out.contains(id)) out.add(id)
            }
            for (id in devices.keys) {
                if (!out.contains(id)) out.add(id)
            }
            return out
        }
    }

    // 读取未保存（未配置）设备 ID 列表
    fun pendingIds(context: Context, profile: LockConfigProfile): List<String> {
        synchronized(lock) {
            ensureInitializedLocked(context, profile)
            val devices = readDevicesLocked(context, profile)
            return readPendingLocked(context, profile).filter { !devices.containsKey(it) }
        }
    }

    // 判断设备是否为未保存状态（本地服务器对其返回 404）
    fun isPending(context: Context, profile: LockConfigProfile, deviceId: String): Boolean {
        synchronized(lock) {
            ensureInitializedLocked(context, profile)
            val devices = readDevicesLocked(context, profile)
            if (devices.containsKey(deviceId)) return false
            return readPendingLocked(context, profile).contains(deviceId)
        }
    }

    // 读取指定设备的原始覆盖配置（未配置或未保存状态返回 null）
    fun settingsFor(context: Context, profile: LockConfigProfile, deviceId: String): JsonObject? {
        synchronized(lock) {
            ensureInitializedLocked(context, profile)
            val devices = readDevicesLocked(context, profile)
            val settings = devices[deviceId] ?: return null
            return settings
        }
    }

    // 保存指定设备的覆盖配置（整份替换并解除未保存状态）
    fun saveOverrides(context: Context, profile: LockConfigProfile, deviceId: String, overrides: JsonObject) {
        synchronized(lock) {
            ensureInitializedLocked(context, profile)
            val devices = readDevicesLocked(context, profile)
            devices[deviceId] = overrides
            writeDevicesLocked(context, profile, devices)
            val pending = readPendingLocked(context, profile)
            if (pending.remove(deviceId)) {
                writePendingLocked(context, profile, pending)
            }
        }
    }

    // 添加设备（门锁：直接写入空覆盖项 {} 为已配置；三轮车/蓝牙门锁：先置为未保存状态待填钥匙并保存）
    fun addDevice(context: Context, profile: LockConfigProfile, deviceId: String) {
        synchronized(lock) {
            ensureInitializedLocked(context, profile)
            if (profile.defaultDeviceId != null) {
                val devices = readDevicesLocked(context, profile)
                if (!devices.containsKey(deviceId)) {
                    val pending = readPendingLocked(context, profile)
                    if (!pending.contains(deviceId)) {
                        pending.add(deviceId)
                        writePendingLocked(context, profile, pending)
                    }
                }
            } else {
                saveOverrides(context, profile, deviceId, JsonObject())
            }
        }
    }

    // 删除本地设备记录（仅删手机本地，不影响 Web；同时清理未保存标记）
    fun removeDevice(context: Context, profile: LockConfigProfile, deviceId: String) {
        synchronized(lock) {
            ensureInitializedLocked(context, profile)
            val devices = readDevicesLocked(context, profile)
            if (devices.remove(deviceId) != null) {
                writeDevicesLocked(context, profile, devices)
            }
            val pending = readPendingLocked(context, profile)
            if (pending.remove(deviceId)) {
                writePendingLocked(context, profile, pending)
            }
            if (prefs(context, profile).getString(KEY_LAST_DEVICE, null) == deviceId) {
                prefs(context, profile).edit().remove(KEY_LAST_DEVICE).commit()
            }
        }
    }

    // 重命名本地设备记录（保持原有覆盖配置与未保存状态；目标 ID 已存在返回 false）
    fun renameDevice(context: Context, profile: LockConfigProfile, oldId: String, newId: String): Boolean {
        synchronized(lock) {
            ensureInitializedLocked(context, profile)
            val devices = readDevicesLocked(context, profile)
            val pending = readPendingLocked(context, profile)
            val inDevices = devices.containsKey(oldId)
            val inPending = pending.contains(oldId)
            if (!inDevices && !inPending) return false
            if (devices.containsKey(newId) || pending.contains(newId)) return false
            if (inDevices) {
                val rebuilt = LinkedHashMap<String, JsonObject>()
                for ((id, value) in devices) {
                    if (id == oldId) rebuilt[newId] = value else rebuilt[id] = value
                }
                writeDevicesLocked(context, profile, rebuilt)
            }
            if (inPending) {
                val idx = pending.indexOf(oldId)
                if (idx >= 0) pending[idx] = newId
                writePendingLocked(context, profile, pending)
            }
            if (prefs(context, profile).getString(KEY_LAST_DEVICE, null) == oldId) {
                prefs(context, profile).edit().putString(KEY_LAST_DEVICE, newId).commit()
            }
            return true
        }
    }

    // 读取下拉选中的 Web 同步地址（未选择或非法时回落默认第一项）
    fun selectedWebAddress(context: Context, profile: LockConfigProfile): String {
        val addr = prefs(context, profile).getString(KEY_WEB_ADDR, null)
        return if (addr != null && LockConfigSchema.WEB_ADDRESSES.contains(addr)) {
            addr
        } else {
            LockConfigSchema.WEB_ADDRESSES.first()
        }
    }

    // 保存下拉选中的 Web 同步地址
    fun setSelectedWebAddress(context: Context, profile: LockConfigProfile, address: String) {
        prefs(context, profile).edit().putString(KEY_WEB_ADDR, address).commit()
    }

    // 读取上次选中的设备 ID
    fun lastDevice(context: Context, profile: LockConfigProfile): String? {
        return prefs(context, profile).getString(KEY_LAST_DEVICE, null)
    }

    // 保存上次选中的设备 ID
    fun setLastDevice(context: Context, profile: LockConfigProfile, deviceId: String) {
        prefs(context, profile).edit().putString(KEY_LAST_DEVICE, deviceId).commit()
    }

    // 读取最近一次刷新状态（无记录返回空状态）
    fun readRefreshStatus(context: Context, profile: LockConfigProfile): RefreshStatus {
        val raw = prefs(context, profile).getString(KEY_LAST_REFRESH, null) ?: return RefreshStatus()
        val root = runCatching { JsonParser.parseString(raw) }.getOrNull() ?: return RefreshStatus()
        if (!root.isJsonObject) return RefreshStatus()
        val o = root.asJsonObject
        return RefreshStatus(
            time = o.get("time")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
            ok = o.get("ok")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: false,
            message = o.get("message")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
            address = o.get("address")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
            deviceId = o.get("device_id")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
        )
    }

    // 保存最近一次刷新状态
    fun writeRefreshStatus(context: Context, profile: LockConfigProfile, status: RefreshStatus) {
        val o = JsonObject()
        o.addProperty("time", status.time)
        o.addProperty("ok", status.ok)
        o.addProperty("message", status.message)
        o.addProperty("address", status.address)
        o.addProperty("device_id", status.deviceId)
        prefs(context, profile).edit().putString(KEY_LAST_REFRESH, o.toString()).commit()
    }

    // 读取本地前台服务的用户意愿（全局；升级时回退旧门锁配置里的旧键）
    fun serverEnabled(context: Context): Boolean {
        val rp = runtimePrefs(context)
        if (rp.contains(KEY_SERVER_ENABLED)) {
            return rp.getBoolean(KEY_SERVER_ENABLED, false)
        }
        val p = context.applicationContext.getSharedPreferences(PREFS_DOOR, Context.MODE_PRIVATE)
        return p.getBoolean(KEY_SERVER_ENABLED, false)
    }

    // 保存本地前台服务的用户意愿（全局）
    fun setServerEnabled(context: Context, enabled: Boolean) {
        runtimePrefs(context).edit().putBoolean(KEY_SERVER_ENABLED, enabled).commit()
    }

    // 读取当前激活的配置方案（默认门锁）
    fun activeProfile(context: Context): LockConfigProfile {
        return LockConfigProfile.fromName(runtimePrefs(context).getString(KEY_ACTIVE_PROFILE, null))
    }

    // 保存当前激活的配置方案
    fun setActiveProfile(context: Context, profile: LockConfigProfile) {
        runtimePrefs(context).edit().putString(KEY_ACTIVE_PROFILE, profile.name).commit()
    }
}
