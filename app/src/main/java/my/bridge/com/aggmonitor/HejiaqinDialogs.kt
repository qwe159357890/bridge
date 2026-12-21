package my.bridge.com.aggmonitor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

import my.bridge.com.core.common.DiagLog

private const val HEJIAQIN_DIALOG_TAG = "聚合监控"

/** 设备信息弹窗的一个分组（标题 + 若干键值行）。 */
data class AggInfoSection(
    val title: String,
    val rows: List<Pair<String, String>>,
)

/**
 * 分组键值信息弹窗（和家亲设备信息与凭证）。
 *
 * 对齐参考项目 `_kv_dialog(section_scroll=True)`：可滚动内容区、分组标题、
 * 复制全部按「【分组】+ 标签：值」格式输出。
 *
 * @param title 弹窗标题
 * @param sections 分组列表
 * @param onDismiss 关闭回调
 */
@Composable
fun AggSectionInfoDialog(
    title: String,
    sections: List<AggInfoSection>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                sections.forEachIndexed { si, sec ->
                    if (si > 0) Spacer(Modifier.height(10.dp))
                    Text(
                        sec.title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF0F766E),
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    sec.rows.forEach { (k, v) ->
                        Column(Modifier.padding(vertical = 3.dp)) {
                            Text(k, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(v, fontSize = 13.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val lines = mutableListOf<String>()
                sections.forEach { sec ->
                    lines.add("【${sec.title}】")
                    sec.rows.forEach { (k, v) -> lines.add("$k：$v") }
                }
                val text = lines.joinToString("\n")
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(title, text))
                Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                DiagLog.i(HEJIAQIN_DIALOG_TAG, "弹窗内容已复制到剪贴板：$title（${text.length} 字符）")
            }) { Text("复制全部") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/**
 * 和家亲设备类型库浏览弹窗（搜索 + 分类默认筛选 + 列表 + 复制当前结果）。
 *
 * 对齐参考项目 `TypeLibraryDialog`：留空默认展示安防监控类摄像头（分类 12 / 协议 5），
 * 输入关键字检索全库 3885 条；列表最多渲染前 1500 条，复制包含全部筛选命中记录。
 *
 * @param onDismiss 关闭回调
 */
@Composable
fun AggTypeLibraryDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var library by remember { mutableStateOf<HejiaqinTypeLibrary.Library?>(null) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val r = withContext(Dispatchers.IO) { runCatching { HejiaqinTypeLibrary.load(context) } }
        r.onSuccess { library = it }
        r.onFailure { loadError = it.message ?: "读取失败" }
        loading = false
    }

    val entries = library?.entries ?: emptyList()
    val rows = remember(entries, query) { filterTypeEntries(entries, query) }
    val shown = remember(rows) { rows.take(1500) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("和家亲设备类型库", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    "来源：${library?.source?.ifBlank { "未知" } ?: "加载中"}（全库 ${entries.size} 条）\n" +
                        "${library?.path.orEmpty()}\n" +
                        "留空仅显示安防监控类摄像头（分类 12 / 协议 5），输入关键字可检索全库。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("输入类型 ID / 型号 / 默认名 / 品牌 / 云栈 / 协议筛选", fontSize = 12.sp) },
                )
                Spacer(Modifier.height(6.dp))
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.width(16.dp).height(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("正在加载设备类型库…", fontSize = 12.sp)
                    }
                } else if (loadError != null || entries.isEmpty()) {
                    Text("未找到设备类型库文件：${loadError ?: "内置资源缺失"}", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                } else {
                    val extra = if (rows.size > shown.size) "（仅显示前 ${shown.size} 条，请输入更精确关键字）" else ""
                    Text(
                        "匹配 ${rows.size} 条 / 全库 ${entries.size} 条$extra",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 400.dp)
                            .background(Color(0xFFF6FAFE), RoundedCornerShape(10.dp))
                            .padding(4.dp),
                    ) {
                        items(shown) { e ->
                            Text(
                                formatTypeEntry(e),
                                fontSize = 11.sp,
                                color = Color(0xFF1F2937),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (rows.isNotEmpty()) {
                    val lines = mutableListOf("和家亲设备类型库（来源：${library?.source?.ifBlank { "未知" } ?: "未知"}）")
                    rows.forEach { lines.add(formatTypeEntry(it)) }
                    val text = lines.joinToString("\n")
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("和家亲设备类型库", text))
                    Toast.makeText(context, "已复制当前结果（${rows.size} 条）", Toast.LENGTH_SHORT).show()
                    DiagLog.i(HEJIAQIN_DIALOG_TAG, "设备类型库当前结果已复制：${rows.size} 条")
                }
            }) { Text("复制当前结果") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

/** 按关键字过滤类型库条目：留空显示安防监控类摄像头（分类 12 / 协议 5）。 */
private fun filterTypeEntries(
    entries: List<HejiaqinTypeLibrary.Entry>,
    query: String,
): List<HejiaqinTypeLibrary.Entry> {
    val kw = query.trim().lowercase()
    if (kw.isNotEmpty()) {
        return entries.filter { e ->
            listOf(
                e.id, e.name, e.defaultName, e.brand, e.cloud,
                e.protocol, e.mainCategory, e.subCategory,
            ).any { it.lowercase().contains(kw) }
        }
    }
    val security = entries.filter { it.mainCategory == "12" && it.protocol == "5" }
    return security.ifEmpty { entries.filter { it.mainCategory == "12" } }
}

/** 格式化单条设备类型记录（对齐参考项目 `_format_entry`）。 */
private fun formatTypeEntry(e: HejiaqinTypeLibrary.Entry): String {
    val parts = mutableListOf(
        "类型 ${e.id.ifBlank { "-" }}",
        "型号 ${e.name.ifBlank { "-" }}",
    )
    if (e.defaultName.isNotBlank() && e.defaultName != e.name) {
        parts.add("默认名 ${e.defaultName}")
    }
    parts.add("品牌 ${e.brand.ifBlank { "-" }}")
    if (e.cloud.isNotBlank()) parts.add("云栈 ${e.cloud}")
    if (e.protocol.isNotBlank()) parts.add("协议 ${e.protocol}")
    parts.add("分类 ${e.mainCategory.ifBlank { "-" }}/${e.subCategory.ifBlank { "-" }}")
    return parts.joinToString("  ｜  ")
}
