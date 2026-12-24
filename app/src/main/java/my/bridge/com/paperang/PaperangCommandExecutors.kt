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
 * 喵喵打印机命令执行器：把 PC 下发的 paperang_open / paperang_status / paperang_print /
 * paperang_close 翻译成 PaperangSessionManager 的常驻会话操作，回执走 CommandResult。
 *
 * 与极空 BMS（jikong_*）同类，均通过 CommandModule 的 CommandExecutor 表分发；
 * 连接由 PaperangSessionManager 单例跨命令持有（常驻会话，不再每次用完即关）。
 */
object PaperangCommandExecutors {

    private val gson = Gson()

    /** paperang_open：连接 + 探测 + 保持会话 + 启动保活，回执为设备信息 JSON。 */
    @SuppressLint("MissingPermission")
    suspend fun open(context: Context, command: Command): CommandResult {
        val id = command.commandId
        val name = command.command
        if (!hasBluetoothConnect(context)) {
            return CommandResult(id, name, false, "缺少蓝牙权限，请在系统设置授予后重试")
        }
        return try {
            val info = PaperangSessionManager.open(context)
            CommandResult(id, name, true, gson.toJson(info))
        } catch (e: Exception) {
            Timber.e(e, "命令 paperang_open 执行失败")
            CommandResult(id, name, false, "连接失败：${e.message}")
        }
    }

    /** paperang_status：返回当前连接状态与电量快照，供 PC 端轮询刷新绿灯/红灯/电量。 */
    suspend fun status(context: Context, command: Command): CommandResult {
        val id = command.commandId
        val name = command.command
        val info = PaperangSessionManager.status()
        return CommandResult(id, name, true, gson.toJson(info))
    }

    /** paperang_print：复用常驻会话打印 N 份；会话已断则先重连再打印，打印后保持连接。 */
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

        return try {
            // 会话已断则先重建（等价 resetIfBroken + 重连）
            val session = PaperangSessionManager.currentSession() ?: run {
                PaperangSessionManager.open(context)
                PaperangSessionManager.currentSession()
                    ?: return CommandResult(id, name, false, "无法建立连接")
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
        }
        // 注意：不 close，保持常驻会话供下次复用
    }

    /** paperang_close：断开连接并停止保活定时器（PC 端关闭工具窗口时调用）。 */
    suspend fun close(context: Context, command: Command): CommandResult {
        val id = command.commandId
        val name = command.command
        PaperangSessionManager.close()
        return CommandResult(id, name, true, "已断开并停止保活")
    }

    private fun hasBluetoothConnect(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else true
}
