package my.bridge.com.paperang

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import com.google.gson.Gson
import my.bridge.com.core.network.ws.Command
import my.bridge.com.core.network.ws.CommandResult
import timber.log.Timber

/**
 * 喵喵打印机命令执行器：把 PC 下发的 paperang_connect / paperang_print
 * 翻译成 PaperangSession 的蓝牙操作，回执走 CommandResult。
 *
 * 与页面内交互（PaperangPage）相互独立：本执行器每次命令新建会话（connect-per-command），用完即关。
 * 与极空 BMS（jikong_*）同类，均通过 CommandModule 的 CommandExecutor 表分发。
 */
object PaperangCommandExecutors {

    private val gson = Gson()

    // 连接打印机并探测设备信息
    /**
     * paperang_connect：连接 + 探测 + 查电量，回执为 JSON 设备信息。
     *
     * 每次命令独立建立蓝牙会话，探测完成后立即关闭，避免跨命令持有长连接。
     *
     * @param context 应用上下文（用于取蓝牙适配器与校验权限）
     * @param command 下发的命令（无参数）
     * @return 成功时 message 为 JSON 设备信息，失败时 message 为失败原因
     */
    @SuppressLint("MissingPermission")
    suspend fun connect(context: Context, command: Command): CommandResult {
        val id = command.commandId
        val name = command.command
        if (!hasBluetoothConnect(context)) {
            return CommandResult(id, name, false, "缺少蓝牙权限，请在系统设置授予后重试")
        }
        val adapter = PaperangSession.adapter(context)
            ?: return CommandResult(id, name, false, "设备不支持蓝牙")
        val session = PaperangSession { log -> Timber.i("paperang: %s", log) }
        return try {
            if (!session.connect(adapter)) {
                return CommandResult(id, name, false, "蓝牙连接失败（详见设备日志）")
            }
            val probed = session.probe()
            if (!probed) {
                return CommandResult(id, name, false, "打印机未响应（探测失败，详见设备日志）")
            }
            val battery = session.queryBattery()
            val info = mapOf(
                "device_name" to session.deviceName,
                "protocol" to session.protocol,
                "firmware" to session.firmware,
                "serial" to session.serial,
                "battery" to battery,
            )
            CommandResult(id, name, true, gson.toJson(info))
        } catch (e: Exception) {
            Timber.e(e, "命令 paperang_connect 执行失败")
            CommandResult(id, name, false, "连接探测失败：${e.message}")
        } finally {
            session.close()
        }
    }

    // 解码位图并按浓度份数打印
    /**
     * paperang_print：解码位图 → 设浓度 → 打印 N 份。
     *
     * 位图数据由 PC 端按 384 点宽、每行 48 字节、1=黑、最高位=最左像素渲染后做 base64 编码；
     * 这里只做长度校验与透传，不再裁剪空白行。
     *
     * @param context 应用上下文（用于取蓝牙适配器与校验权限）
     * @param command 下发的命令（data / density / copies）
     * @return 成功时 message 为打印结果说明，失败时 message 为失败原因
     */
    @SuppressLint("MissingPermission")
    suspend fun print(context: Context, command: Command): CommandResult {
        val id = command.commandId
        val name = command.command
        if (!hasBluetoothConnect(context)) {
            return CommandResult(id, name, false, "缺少蓝牙权限，请在系统设置授予后重试")
        }
        val dataB64 = command.params.get("data")?.asString?.trim().orEmpty()
        if (dataB64.isEmpty()) {
            return CommandResult(id, name, false, "缺少位图数据参数 data")
        }
        val data = try {
            Base64.decode(dataB64, Base64.DEFAULT)
        } catch (e: Exception) {
            return CommandResult(id, name, false, "位图数据 base64 解码失败：${e.message}")
        }
        if (data.isEmpty() || data.size % PaperangProtocol.lineBytes != 0) {
            return CommandResult(id, name, false, "位图数据长度非法（每行 ${PaperangProtocol.lineBytes} 字节）")
        }
        val density = command.params.get("density")?.asInt?.coerceIn(0, 255) ?: 75
        val copies = command.params.get("copies")?.asInt?.coerceIn(1, 20) ?: 1

        val adapter = PaperangSession.adapter(context)
            ?: return CommandResult(id, name, false, "设备不支持蓝牙")
        val session = PaperangSession { log -> Timber.i("paperang: %s", log) }
        return try {
            if (!session.connect(adapter)) {
                return CommandResult(id, name, false, "蓝牙连接失败（详见设备日志）")
            }
            if (!session.probe()) {
                return CommandResult(id, name, false, "打印机未响应（探测失败）")
            }
            session.setDensity(density)
            val rows = data.size / PaperangProtocol.lineBytes
            repeat(copies) { session.printData(data) }
            CommandResult(
                id, name, true,
                "已打印 $copies 份（宽 384 点、高 $rows 行、约 ${"%.1f".format(PaperangProtocol.rowsToCm(rows) * copies)} 厘米）",
            )
        } catch (e: Exception) {
            Timber.e(e, "命令 paperang_print 执行失败")
            CommandResult(id, name, false, "打印失败：${e.message}")
        } finally {
            session.close()
        }
    }

    // 检查是否已授予蓝牙连接权限
    /**
     * 检查蓝牙连接权限（Android 12+ 需要 BLUETOOTH_CONNECT 运行时权限）。
     *
     * @param context 应用上下文
     * @return 已授予或系统低于 Android 12 时返回 true
     */
    private fun hasBluetoothConnect(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else true
}
