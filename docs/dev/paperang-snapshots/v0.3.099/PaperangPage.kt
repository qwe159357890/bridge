package my.bridge.com.paperang

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 喵喵机打印页顶层 UI 状态（项目惯例：无 NavHost，状态驱动覆盖层）。 */
object PaperangUiState {
    /** 是否显示喵喵机打印页。 */
    var showPage by mutableStateOf(false)
}

/**
 * 「喵喵机打印」页（v0.3.096，最小验证版）。
 *
 * 工具页「🖨️ 喵喵机打印」宫格进入。本版只用来在真机上验证协议：
 * 「① 连接并查询」建立串口连接并走一遍查询时序，「② 打印测试图」打印一张自带的测试图。
 * 页面日志同时写入应用日志（标签 `Paperang`），便于远程查看。
 *
 * 协议尚未在真机上验证过；验证通过后，本页再替换为正式的选图打印界面。
 */
@Composable
fun PaperangPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 日志用整体替换的字符串（不用列表）：后台线程追加时界面可能正在读取，整体替换不会有并发问题
    var log by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    // 权限授予后自动继续：pendingAction 记住用户刚才想做的动作（1 = 连接并查询，2 = 打印测试图），
    // grantTick 在授权成功时加一，用来触发下面的 LaunchedEffect。
    var pendingAction by remember { mutableStateOf(0) }
    var grantTick by remember { mutableIntStateOf(0) }

    val append: (String) -> Unit = { line ->
        log = (log + line + "\n").takeLast(8000)
        Timber.tag("Paperang").i("[Paperang] %s", line)
    }
    val session = remember { PaperangSession(append) }

    // 离开页面即断开连接
    DisposableEffect(Unit) {
        onDispose { session.close() }
    }

    BackHandler { PaperangUiState.showPage = false }

    fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) {
            grantTick++
        } else {
            pendingAction = 0
            Toast.makeText(context, "需要「蓝牙连接」权限才能连接打印机", Toast.LENGTH_LONG).show()
        }
    }

    fun ensurePermission(action: Int): Boolean {
        if (hasConnectPermission()) return true
        pendingAction = action
        permLauncher.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT))
        return false
    }

    fun run(action: Int) {
        if (busy) return
        if (!ensurePermission(action)) return
        busy = true
        scope.launch(Dispatchers.Main) {
            fun printTest() {
                append("开始打印测试图…")
                session.print(
                    PaperangSession.buildTestBitmap(
                        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date())
                    ),
                    dither = false,
                )
            }
            try {
                withContext(Dispatchers.IO) {
                    // 「连接并查询」每次都重新连接；其余按钮只在未连接时才连接
                    if (action == 1 || !session.isOpen) {
                        val adapter = PaperangSession.adapter(context)
                        if (adapter == null || !adapter.isEnabled) {
                            append("✗ 蓝牙没有开启，请先打开蓝牙")
                            return@withContext
                        }
                        if (!session.connect(adapter)) return@withContext
                    }
                    if (action == 3) {
                        // 诊断用：只探测协议，不做 Protocol_02 的注册，直接打印。
                        // 用来判断注册帧是不是打印的前提。
                        val p = session.detectProtocol()
                        append("当前协议：${if (p == "A5") "Protocol_A5" else "Protocol_02"}；不经注册直接打印…")
                        printTest()
                    } else {
                        // 注册帧可能在打印之前必须完成（打印机靠它校验数据），所以先走一遍探测与查询
                        val ready = session.probe()
                        if (ready && action == 2) {
                            printTest()
                        } else if (!ready) {
                            append("✗ 打印机没有就绪，未执行打印。可以试「③ 不注册直接打印」")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                append("✗ 出错：$e")
            } finally {
                busy = false
                connected = session.isOpen
            }
        }
    }

    // 权限刚授予时自动继续刚才的动作（必须放在 run 之后：局部函数先声明后使用）
    LaunchedEffect(grantTick) {
        if (grantTick > 0 && pendingAction != 0 && hasConnectPermission() && !busy) {
            val action = pendingAction
            pendingAction = 0
            run(action)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // 顶部工具条：返回箭头 + 标题
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { PaperangUiState.showPage = false }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                "喵喵机打印",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { log = "" },
                enabled = !busy,
            ) { Text("清空日志") }
        }

        // 状态行 + 操作按钮
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(
                if (busy) "处理中…（连接最长约需 12 秒）" else if (connected) "已连接 ${session.deviceName}" else "未连接",
                fontSize = 13.sp,
                color = if (connected) Color(0xFF1A9E4B) else MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { run(1) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("① 连接并查询", maxLines = 1)
                }
                Button(onClick = { run(2) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("② 打印测试图", maxLines = 1)
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { run(3) },
                    enabled = !busy,
                    modifier = Modifier.weight(2f),
                ) { Text("③ 不注册直接打印", maxLines = 1) }
                OutlinedButton(
                    onClick = {
                        session.close()
                        connected = false
                    },
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                ) { Text("断开", maxLines = 1) }
            }
        }

        // 日志区
        Text(
            if (log.isEmpty()) "点「① 连接并查询」开始。请先给打印机开机，并断开官方 App。\n如果提示打印机无应答，再点「③ 不注册直接打印」试一次。" else log,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
        )
    }
}
