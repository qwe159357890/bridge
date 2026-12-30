package my.bridge.com.lockconfig

import android.content.Context

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

import com.google.gson.JsonObject

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

import my.bridge.com.core.common.DiagLog

/**
 * 配置从服务器页面状态与业务编排（按当前方案切换字段模式、存储与服务）。
 *
 * 页面只读本状态机字段渲染；所有持久化与网络操作经 LockConfigStore /
 * LockConfigWebClient 完成，失败与校验错误统一写入中文提示字段。
 * 方案切换时自动加载该方案的设备、Web 地址、刷新状态与拉取记录；本地服务若在运行则热重启。
 */
class LockConfigPageState(private val appContext: Context) {

    /** 当前选中的配置方案（门锁/三轮车）。 */
    var profile by mutableStateOf(LockConfigStore.activeProfile(appContext))

    /** 当前方案的设备 ID 列表（含未保存设备）。 */
    var deviceIds by mutableStateOf<List<String>>(emptyList())

    /** 当前方案的未保存（本地服务器返回 404）设备 ID 列表。 */
    var pendingIds by mutableStateOf<List<String>>(emptyList())

    /** 当前选中的设备 ID（空串表示尚未添加设备）。 */
    var currentDevice by mutableStateOf("")

    /** 当前设备是否处于未保存（pending）状态。 */
    var currentPending by mutableStateOf(false)

    /** 当前设备配置表单草稿。 */
    var draft by mutableStateOf(LockConfigDraft())

    /** 当前选中的 Web 同步地址。 */
    var webAddress by mutableStateOf(LockConfigSchema.WEB_ADDRESSES.first())

    /** 最近一次刷新状态。 */
    var refreshStatus by mutableStateOf(RefreshStatus())

    /** 保存校验错误列表（中文文案，与 PC 端一致）。 */
    var errors by mutableStateOf<List<String>>(emptyList())

    /** 页面提示消息（保存/刷新/设备操作结果）。 */
    var message by mutableStateOf("")

    /** 是否正在从 Web 刷新。 */
    var refreshing by mutableStateOf(false)

    /** 最近一条板子拉取记录（当前方案任意设备，用于服务状态卡展示）。 */
    var latestPull by mutableStateOf<PullRecord?>(null)

    /** 当前设备的板子拉取记录列表（最新在前）。 */
    var pullRecords by mutableStateOf<List<PullRecord>>(emptyList())

    /** 平台标识不匹配弹窗文案（null 表示不显示；由页面 AlertDialog 展示）。 */
    var platformMismatchMessage by mutableStateOf<String?>(null)

    // 获取当前方案对应的字段模式
    private fun spec(): LockConfigSpec = LockConfigSchema.of(profile)

    // 首次进入页面：加载当前方案的设备列表、Web 地址、刷新状态并选中上次设备
    fun load() {
        reloadProfile()
    }

    // 按当前方案重新加载全部页面数据（设备、Web 地址、刷新状态、拉取记录）
    private fun reloadProfile() {
        val sp = spec()
        webAddress = LockConfigStore.selectedWebAddress(appContext, profile)
        refreshStatus = LockConfigStore.readRefreshStatus(appContext, profile)
        deviceIds = LockConfigStore.deviceIds(appContext, profile)
        pendingIds = LockConfigStore.pendingIds(appContext, profile)
        val last = LockConfigStore.lastDevice(appContext, profile)
        val initial = when {
            last != null && deviceIds.contains(last) -> last
            deviceIds.isNotEmpty() -> deviceIds.first()
            else -> ""
        }
        if (initial.isEmpty()) {
            currentDevice = ""
            currentPending = false
            draft = sp.displayDraft(null)
            errors = emptyList()
            reloadPullRecords()
        } else {
            selectDevice(initial, persist = false)
        }
    }

    // 切换配置方案（刷新进行中不允许切换；本地服务在运行时自动热重启为新方案）
    fun changeProfile(newProfile: LockConfigProfile) {
        if (newProfile == profile) return
        if (refreshing) {
            message = "正在刷新，请稍后再切换方案"
            return
        }
        LockConfigStore.setActiveProfile(appContext, newProfile)
        profile = newProfile
        errors = emptyList()
        message = ""
        platformMismatchMessage = null
        reloadProfile()
        val server = LockConfigServerController.state.value
        val active = server.status == LockConfigServerStatus.RUNNING ||
            server.status == LockConfigServerStatus.STARTING
        if (active && server.profile != newProfile) {
            message = "已切换为${newProfile.displayName}（本地服务当前仍为${server.profile.displayName}运行中，" +
                "本方案未对外服务；如需服务本方案请点击「切换并启动」）"
        } else if (active) {
            message = "已切换为${newProfile.displayName}（本地服务正在运行本方案）"
        } else {
            message = "已切换为${newProfile.displayName}（本地服务未运行）"
        }
    }

    // 重新读取本地板子拉取记录（当前设备列表与最近一条；数据无变化时不触发重组）
    fun reloadPullRecords() {
        val latest = LockConfigPullLog.latest(appContext, profile)
        if (latest != latestPull) latestPull = latest
        val list = if (currentDevice.isEmpty()) {
            emptyList()
        } else {
            LockConfigPullLog.recordsFor(appContext, profile, currentDevice)
        }
        if (list != pullRecords) pullRecords = list
    }

    // 清空当前方案的全部本地板子拉取记录并刷新页面展示（不影响 Web 主服务器历史）
    fun clearPullRecords() {
        LockConfigPullLog.clear(appContext, profile)
        reloadPullRecords()
        message = "已清空${profile.displayName}本地板子拉取记录"
    }

    // 刷新设备列表与当前设备的未保存状态
    private fun refreshDeviceMeta() {
        deviceIds = LockConfigStore.deviceIds(appContext, profile)
        pendingIds = LockConfigStore.pendingIds(appContext, profile)
        currentPending = currentDevice.isNotEmpty() &&
            LockConfigStore.isPending(appContext, profile, currentDevice)
    }

    // 切换当前设备并加载其本地覆盖配置（不存在于本地列表时忽略）
    fun selectDevice(deviceId: String, persist: Boolean = true) {
        val ids = LockConfigStore.deviceIds(appContext, profile)
        if (!ids.contains(deviceId)) return
        deviceIds = ids
        pendingIds = LockConfigStore.pendingIds(appContext, profile)
        currentDevice = deviceId
        if (persist) LockConfigStore.setLastDevice(appContext, profile, deviceId)
        currentPending = LockConfigStore.isPending(appContext, profile, deviceId)
        val stored = LockConfigStore.settingsFor(appContext, profile, deviceId)
        draft = spec().displayDraft(stored)
        errors = emptyList()
        message = ""
        reloadPullRecords()
    }

    // 添加新设备 ID（格式不合法或已存在返回中文错误，成功返回 null 并自动切换）
    fun addDevice(rawId: String): String? {
        val id = rawId.trim()
        if (!LockConfigSchema.isValidDeviceId(id)) return "设备 ID 格式不合法（1~32 位字母/数字/_/-）"
        if (deviceIds.contains(id)) return "设备 ID 已存在"
        LockConfigStore.addDevice(appContext, profile, id)
        deviceIds = LockConfigStore.deviceIds(appContext, profile)
        pendingIds = LockConfigStore.pendingIds(appContext, profile)
        selectDevice(id)
        message = if (currentPending) {
            "已添加设备 $id（未保存状态：本地服务器暂返回 404，请填好配置后保存或刷新获取）"
        } else {
            "已添加设备 $id（本地配置当前全部使用出厂默认值）"
        }
        DiagLog.i("LockCfg", "[${profile.displayName}] 已添加本地设备：device_id=$id pending=$currentPending")
        return null
    }

    // 删除本地设备记录（仅本地，不影响 Web）；当前设备被删时切到剩余第一个设备
    fun deleteDevice(deviceId: String) {
        LockConfigStore.removeDevice(appContext, profile, deviceId)
        deviceIds = LockConfigStore.deviceIds(appContext, profile)
        pendingIds = LockConfigStore.pendingIds(appContext, profile)
        if (currentDevice == deviceId) {
            if (deviceIds.isNotEmpty()) {
                selectDevice(deviceIds.first())
            } else {
                currentDevice = ""
                currentPending = false
                draft = spec().displayDraft(null)
                errors = emptyList()
                reloadPullRecords()
            }
        }
        message = "已删除本地设备 $deviceId（不影响 Web 主服务器）"
        DiagLog.i("LockCfg", "[${profile.displayName}] 已删除本地设备：device_id=$deviceId")
    }

    // 重命名本地设备（格式不合法或目标 ID 已存在返回中文错误，成功返回 null）
    fun renameDevice(oldId: String, rawNewId: String): String? {
        val newId = rawNewId.trim()
        if (newId == oldId) return null
        if (!LockConfigSchema.isValidDeviceId(newId)) return "设备 ID 格式不合法（1~32 位字母/数字/_/-）"
        if (deviceIds.contains(newId)) return "设备 ID 已存在"
        if (!LockConfigStore.renameDevice(appContext, profile, oldId, newId)) return "重命名失败"
        deviceIds = LockConfigStore.deviceIds(appContext, profile)
        pendingIds = LockConfigStore.pendingIds(appContext, profile)
        if (currentDevice == oldId) {
            currentDevice = newId
            LockConfigStore.setLastDevice(appContext, profile, newId)
            refreshDeviceMeta()
        }
        message = "已重命名 $oldId → $newId"
        DiagLog.i("LockCfg", "[${profile.displayName}] 已重命名本地设备：$oldId → $newId")
        return null
    }

    // 切换并持久化当前方案的 Web 同步地址（仅影响刷新目标，不影响本地服务器）
    fun changeWebAddress(address: String) {
        if (!LockConfigSchema.WEB_ADDRESSES.contains(address)) return
        webAddress = address
        LockConfigStore.setSelectedWebAddress(appContext, profile, address)
    }

    // 校验并保存当前设备的本地修改（仅写本地差量覆盖项，不触发任何网络上传）
    fun saveLocal(): Boolean {
        if (currentDevice.isEmpty()) {
            message = "请先添加并选择设备 ID"
            return false
        }
        val sp = spec()
        val candidate = sp.draftToCandidateJson(draft)
        val defaults = sp.factoryDefaults()
        val result = sp.validateSettings(candidate, defaults)
        errors = result.errors
        if (result.errors.isNotEmpty()) {
            message = "保存失败：请先修正以下错误"
            return false
        }
        val diff = sp.diffFromDefaults(result.cleaned, defaults)
        LockConfigStore.saveOverrides(appContext, profile, currentDevice, diff)
        draft = sp.toDraft(result.cleaned)
        refreshDeviceMeta()
        message = "已保存到本地（覆盖项 ${diff.size()} 项，不自动上传 Web）"
        DiagLog.i(
            "LockCfg",
            "[${profile.displayName}] 已保存本地配置：device_id=$currentDevice 覆盖项=${diff.size()} 项",
        )
        return true
    }

    // 手动刷新全部设备：先校验平台标识并发现 Web 全部设备，再逐个拉取（两阶段：全部校验通过后才写本地）
    fun refresh(scope: CoroutineScope) {
        if (refreshing) return
        refreshing = true
        message = ""
        platformMismatchMessage = null
        val address = webAddress
        val sp = spec()
        val p = profile
        val expectedPlatform = p.platform
        scope.launch {
            val localIds = LockConfigStore.deviceIds(appContext, p)
            val targets = mutableListOf<String>()
            var listNote = ""
            when (val webList = LockConfigWebClient.fetchDeviceList(address, expectedPlatform)) {
                is DeviceListOutcome.Success -> {
                    targets.addAll(webList.deviceIds)
                    for (id in localIds) {
                        if (!targets.contains(id)) targets.add(id)
                    }
                }
                is DeviceListOutcome.PlatformMismatch -> {
                    // 平台不匹配：整次刷新立即中止，不修改本地任何设备与配置，弹窗告知用户
                    val msg = buildPlatformMismatchMessage(p, webList.actual)
                    platformMismatchMessage = msg
                    val result = "平台不匹配，本次刷新已取消（本地配置未修改）"
                    updateRefreshResult(address, "全部设备（未开始）", false, result)
                    message = result
                    DiagLog.w(
                        "LockCfg",
                        "[${p.displayName}] 刷新中止：设备列表平台不匹配 期望=${expectedPlatform} " +
                            "实际=${webList.actual ?: "（缺失）"} 来源=$address",
                    )
                    refreshing = false
                    return@launch
                }
                is DeviceListOutcome.Failure -> {
                    targets.addAll(localIds)
                    listNote = "（Web 设备列表获取失败：${webList.message}，改为仅刷新本地设备）"
                }
            }
            if (targets.isEmpty()) {
                val failMessage = "刷新失败：没有可刷新的设备$listNote"
                updateRefreshResult(address, "全部设备（共 0 台）", false, failMessage)
                message = failMessage
                refreshing = false
                return@launch
            }
            // 第一阶段：逐个拉取并校验平台标识；任一设备平台不匹配立即中止整次刷新（尚未写任何本地数据）
            val fetched = mutableListOf<Pair<String, RefreshOutcome>>()
            for (deviceId in targets) {
                val outcome = LockConfigWebClient.fetch(address, deviceId, expectedPlatform)
                if (outcome is RefreshOutcome.PlatformMismatch) {
                    platformMismatchMessage = buildPlatformMismatchMessage(p, outcome.actual)
                    val result = "平台不匹配，本次刷新已取消（本地配置未修改）"
                    updateRefreshResult(address, "全部设备（共 ${targets.size} 台）", false, result)
                    message = result
                    DiagLog.w(
                        "LockCfg",
                        "[${p.displayName}] 刷新中止：设备 $deviceId 平台不匹配 期望=$expectedPlatform " +
                            "实际=${outcome.actual ?: "（缺失）"} 来源=$address",
                    )
                    refreshing = false
                    return@launch
                }
                fetched.add(deviceId to outcome)
            }
            // 第二阶段：平台一致，按原有 200/404/失败逻辑写入本地并汇总结果
            var okCount = 0
            var addedCount = 0
            var notFoundCount = 0
            var failCount = 0
            var firstFailReason = ""
            for ((deviceId, outcome) in fetched) {
                val isNew = !localIds.contains(deviceId)
                when (outcome) {
                    is RefreshOutcome.Success -> {
                        LockConfigStore.saveOverrides(appContext, p, deviceId, outcome.overrides)
                        okCount++
                        if (isNew) addedCount++
                        DiagLog.i(
                            "LockCfg",
                            "[${p.displayName}] 刷新成功：device_id=$deviceId 来源=$address 覆盖项=${outcome.overrides.size()} 项" +
                                if (isNew) "（新增本地设备）" else "",
                        )
                    }
                    is RefreshOutcome.NotFound -> {
                        notFoundCount++
                        DiagLog.w("LockCfg", "[${p.displayName}] 刷新未配置：device_id=$deviceId 来源=$address")
                    }
                    is RefreshOutcome.Failure -> {
                        failCount++
                        if (firstFailReason.isEmpty()) firstFailReason = "设备 $deviceId ${outcome.message}"
                        DiagLog.w(
                            "LockCfg",
                            "[${p.displayName}] 刷新失败：device_id=$deviceId 来源=$address 原因=${outcome.message}",
                        )
                    }
                    is RefreshOutcome.PlatformMismatch -> {
                        // 第一阶段已拦截，这里仅做密封类穷举兜底
                    }
                }
            }
            deviceIds = LockConfigStore.deviceIds(appContext, p)
            pendingIds = LockConfigStore.pendingIds(appContext, p)
            if (currentDevice.isEmpty() && deviceIds.isNotEmpty()) {
                selectDevice(deviceIds.first())
            } else if (currentDevice.isNotEmpty() && targets.contains(currentDevice)) {
                draft = sp.displayDraft(LockConfigStore.settingsFor(appContext, p, currentDevice))
                errors = emptyList()
            }
            refreshDeviceMeta()
            reloadPullRecords()
            val summary = buildString {
                append("刷新完成（共 ${targets.size} 台）：成功 $okCount 台")
                if (addedCount > 0) append("（新增 $addedCount 台）")
                if (notFoundCount > 0) append("，Web 未配置 $notFoundCount 台（保留本地）")
                if (failCount > 0) append("，失败 $failCount 台")
                if (firstFailReason.isNotEmpty()) append("；$firstFailReason")
                append(listNote)
            }
            val allOk = okCount > 0 && failCount == 0 && notFoundCount == 0
            updateRefreshResult(address, "全部设备（共 ${targets.size} 台）", allOk, summary)
            message = if (allOk) "已从 Web 主服务器同步全部设备配置（成功 $okCount 台）" else summary
            refreshing = false
        }
    }

    // 关闭平台标识不匹配弹窗
    fun dismissPlatformMismatch() {
        platformMismatchMessage = null
    }

    // 构造平台标识不匹配弹窗文案（区分缺失 platform 与连接到其它项目服务器两种情况）
    private fun buildPlatformMismatchMessage(profile: LockConfigProfile, actual: String?): String {
        val expectedText = "${profile.platform}（${profile.shortName}）"
        if (actual.isNullOrBlank()) {
            return "当前服务器未返回项目标识（platform），无法确认是否属于本页面项目，本次刷新已取消，本地配置未修改。请升级对应项目的配置服务器后重试。"
        }
        val actualText = when (actual) {
            "espS3_220unlock" -> "espS3_220unlock（门锁）"
            "espAutoUnlock" -> "espAutoUnlock（三轮车）"
            "esp32BleUnlockAdapter" -> "esp32BleUnlockAdapter（蓝牙门锁）"
            else -> actual
        }
        return "当前连接到的服务器项目是「$actualText」，不是本页面需要的「$expectedText」。\n" +
            "本次刷新已取消，本地配置未修改。\n" +
            "请确认电脑上运行的是哪个项目的配置服务器。"
    }

    // 写入并持久化当前方案的最近一次刷新结果（时间/结果/来源地址/设备标签）
    private fun updateRefreshResult(address: String, deviceLabel: String, ok: Boolean, result: String) {
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
        val status = RefreshStatus(now, ok, result, address, deviceLabel)
        refreshStatus = status
        LockConfigStore.writeRefreshStatus(appContext, profile, status)
    }
}