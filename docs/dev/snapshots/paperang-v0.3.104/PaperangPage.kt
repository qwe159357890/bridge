package my.bridge.com.paperang

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** 喵喵机打印页顶层 UI 状态。 */
object PaperangUiState {
    var showPage by mutableStateOf(false)
}

/** 一次待确认/进行中的打印任务。 */
data class PaperangJob(
    val doc: PrintDoc,
    val name: String,
    val rows: Int,
    val ctxKind: String?,
    val ctxKey: String?,
)

private const val PAPER_W = 384f
private const val ROWS_PER_CM = 80f
private val Brand = Color(0xFF1A6EE8)
private val BrandSoft = Color(0xFFEAF1FD)
private val Green = Color(0xFF2E9E5B)
private val Orange = Color(0xFFE8862E)
private val Red = Color(0xFFE5484D)
private val Sub = Color(0xFF6B7280)
private val Muted = Color(0xFF8A919F)

/**
 * 「喵喵机打印」页（v0.3.101，按定档原型 v3 重写）：首页 + 多块编辑器 + 设置 + 记忆系统。
 * 只适配 Paperang_P1S（57mm 热敏纸 · 384 点 · 203dpi · Protocol_A5）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperangPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val memory = remember { PaperangMemory(context.applicationContext) }
    val ui = remember { PaperangUi(context.applicationContext, memory) }

    // 页面视图：home / editor / settings
    var view by remember { mutableStateOf("home") }
    // 当前编辑上下文：kind = new/tpl/hist；key 或 id
    var ctxKind by remember { mutableStateOf<String?>(null) }
    var ctxKey by remember { mutableStateOf<String?>(null) }
    var doc by remember { mutableStateOf<PrintDoc?>(null) }
    var sel by remember { mutableIntStateOf(-1) }
    var copies by remember { mutableIntStateOf(1) }
    // 底部面板
    var sheet by remember { mutableStateOf<String?>(null) }
    // 打印流程
    var job by remember { mutableStateOf<PaperangJob?>(null) }
    var printing by remember { mutableStateOf(false) }
    var printStep by remember { mutableIntStateOf(0) }
    var printed by remember { mutableStateOf(false) }
    var printDetail by remember { mutableStateOf("") }

    // 渲染预览（所见即所打）
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var rows by remember { mutableIntStateOf(0) }

    val state by memory.state.collectAsState()

    fun refreshPreview() {
        val d = doc ?: run { preview = null; rows = 0; return }
        scope.launch {
            val data = withContext(Dispatchers.Default) { PaperangDoc.render(d) }
            rows = data.size / PaperangProtocol.lineBytes
            preview = PaperangProtocol.toPreviewBitmap(data)
        }
    }

    LaunchedEffect(doc, sel, copies) { refreshPreview() }

    // 进入页面自动连接、开始电量刷新；离开页面断开并停止刷新
    DisposableEffect(Unit) {
        ui.enter()
        onDispose { ui.shutdown() }
    }

    fun openNew(key: String) {
        doc = deepCopy(memory.openDraft(key))
        ctxKind = "new"; ctxKey = key
        sel = if (doc?.blocks?.isNotEmpty() == true) 0 else -1; copies = 1
        view = "editor"
    }

    fun openTpl(key: String) {
        val t = memory.template(key) ?: return
        doc = deepCopy(t)
        ctxKind = "tpl"; ctxKey = key
        sel = if (doc?.blocks?.isNotEmpty() == true) 0 else -1; copies = 1
        view = "editor"
    }

    fun openHist(id: String) {
        val h = memory.historyEntry(id) ?: return
        doc = deepCopy(h.doc)
        ctxKind = "hist"; ctxKey = id
        sel = if (doc?.blocks?.isNotEmpty() == true) 0 else -1; copies = 1
        view = "editor"
    }

    fun store() {
        val d = doc ?: return
        when (ctxKind) {
            "new" -> ctxKey?.let { memory.saveDraft(it, d) }
            "tpl" -> ctxKey?.let { memory.updateTemplate(it, d) }
            "hist" -> ctxKey?.let { id ->
                val h = memory.historyEntry(id)
                if (h != null) memory.updateHistory(id, d, PaperangDoc.measureRows(d), h.copies)
            }
        }
    }

    fun goHome() {
        store()
        doc = null; ctxKind = null; ctxKey = null
        sel = -1; copies = 1; job = null; printing = false; printed = false
        view = "home"
    }

    fun confirmPrint(d: PrintDoc, name: String, kind: String?, key: String?) {
        copies = 1
        val r = PaperangDoc.measureRows(d)
        job = PaperangJob(deepCopy(d), name.ifEmpty { "打印" }, r, kind, key)
        sheet = "print"
    }

    /** 打印诊断页（测试页 / 走纸测量页）：直接打测试位图，不走文档渲染。 */
    fun printDiag(withRuler: Boolean) {
        scope.launch {
            try {
                ui.onPrintStarted()
                printing = true; printed = false; printStep = 0
                sheet = "prog"
                if (!ui.onConnected) {
                    ui.connect()
                    var waited = 0
                    while (ui.link == "connecting" && waited < 12000) {
                        kotlinx.coroutines.delay(200); waited += 200
                    }
                    if (ui.link != "on") { printing = false; sheet = null; return@launch }
                }
                printStep = 1
                val s = ui.session ?: run { printing = false; sheet = null; return@launch }
                withContext(Dispatchers.IO) {
                    s.printTestPage(withRuler)
                }
                printStep = 2
                printed = true
                ui.onPrintFinished()
                kotlinx.coroutines.delay(2200)
                goHome()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                printing = false; sheet = null
                Toast.makeText(context, "打印失败：${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun startPrint() {
        val j = job ?: return
        ui.onPrintStarted()
        printing = true
        printed = false
        printStep = 0
        printDetail = ""
        sheet = "prog"
        var aborted = false
        scope.launch {
            // 看门狗：超过预计时间还没发完，就断开连接让发送停下来
            val budget = PaperangSession.printBudgetMs(j.rows * copies)
            val watchdog = scope.launch {
                kotlinx.coroutines.delay(budget)
                aborted = true
                ui.append("✗ 超过 ${budget / 1000} 秒仍未发送完，中断本次打印")
                ui.abortPrint()
            }
            try {
                // 1. 连接
                if (!ui.onConnected) {
                    ui.connect()
                    // 等待连接（最多约 12 秒）
                    var waited = 0
                    while (ui.link == "connecting" && waited < 12000) {
                        kotlinx.coroutines.delay(200); waited += 200
                    }
                    if (ui.link != "on") { throw IllegalStateException("没有连上打印机") }
                }
                printStep = 1
                // 2. 发送打印数据（多份）
                val data = withContext(Dispatchers.Default) { PaperangDoc.render(j.doc) }
                val s = ui.session ?: throw IllegalStateException("打印机连接已断开")
                withContext(Dispatchers.IO) {
                    repeat(copies) { c ->
                        s.printData(data) { sent, total ->
                            printDetail = if (copies > 1) "第 ${c + 1} 份：已发送 $sent / $total 包" else "已发送 $sent / $total 包"
                        }
                    }
                }
                printStep = 2
                printDetail = ""
                // 3. 写入最近打印
                val r = j.rows
                if (j.ctxKind == "hist" && j.ctxKey != null) {
                    memory.updateHistory(j.ctxKey, j.doc, r, copies)
                } else {
                    memory.addHistory(j.doc, r, copies)
                }
                printed = true
                ui.onPrintFinished()
                // 2 秒后自动回首页
                kotlinx.coroutines.delay(2200)
                goHome()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                printing = false
                sheet = null
                val why = if (aborted) "打印机中途停止接收，内容可能没有打全。请确认打印机已装好纸、电量充足后重试" else e.message
                Toast.makeText(context, "打印失败：$why", Toast.LENGTH_LONG).show()
            } finally {
                watchdog.cancel()
            }
        }
    }

    // 返回键行为（原型 v3 表格）
    BackHandler {
        when {
            printing -> {}  // 打印中不响应
            sheet != null -> sheet = null
            job != null -> { job = null; sheet = null }  // 确认打印弹窗 = 返回修改
            view == "editor" || view == "settings" -> goHome()
            else -> PaperangUiState.showPage = false
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        when (view) {
            "home" -> HomeView(
                memory = memory, ui = ui, state = state,
                onSettings = { view = "settings" },
                onNew = { openNew(it) },
                onTpl = { openTpl(it) },
                onHist = { openHist(it) },
                onHistPrint = { h -> confirmPrint(h.doc, h.name, "hist", h.id) },
            )
            "editor" -> EditorView(
                doc = doc, sel = sel, copies = copies,
                preview = preview, rows = rows,
                ctxKind = ctxKind,
                onBack = { goHome() },
                onSelect = { sel = it },
                onSelChange = { sel = it },
                onCopies = { copies = it },
                onSheet = { sheet = it },
                onPrint = { d -> confirmPrint(d, d.name, ctxKind, ctxKey) },
                onMore = { sheet = "menu" },
                refresh = { refreshPreview() },
                store = { store() },
                onMutate = { doc = doc?.let { deepCopy(it) } },
            )
            "settings" -> SettingsView(
                memory = memory, ui = ui, state = state,
                onBack = { view = "home" },
                onDiagPrint = { withRuler -> printDiag(withRuler) },
            )
        }

        // 底部面板
        sheet?.let { s ->
            SheetHost(
                sheet = s,
                doc = doc, sel = sel,
                memory = memory,
                job = job, copies = copies,
                ctxKind = ctxKind, ctxKey = ctxKey,
                printing = printing, printStep = printStep, printed = printed, detail = printDetail,
                onClose = { sheet = null },
                onSelChange = { sel = it },
                onDocChange = { d -> doc = deepCopy(d); store() },
                onSheet = { sheet = it },
                onCopies = { copies = it },
                onConfirm = { startPrint() },
                onBackToEditor = {
                    val j = job
                    job = null; sheet = null
                    if (j?.ctxKind == "hist" && j.ctxKey != null && ctxKey != j.ctxKey) {
                        openHist(j.ctxKey)
                    }
                },
                onAgain = { startPrint() },
                onDone = { goHome() },
            )
        }

        // Toast
        ui.toastText?.let {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp)
                    .background(Color(0xE617181C), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 9.dp)
            ) { Text(it, color = Color.White, fontSize = 13.sp) }
        }
    }
}

/** 深拷贝一个文档（避免直接改到记忆里的引用）。 */
private fun deepCopy(d: PrintDoc): PrintDoc = PrintDoc(
    d.name,
    d.blocks.map { b ->
        when (b.type) {
            BlockType.LIST -> b.copy(items = b.items.map { it.copy() })
            else -> b.copy()
        }
    }.toMutableList(),
)

// ======================================================================
// 首页
// ======================================================================

@Composable
private fun HomeView(
    memory: PaperangMemory,
    ui: PaperangUi,
    state: PaperangMemory.MemoryState,
    onSettings: () -> Unit,
    onNew: (String) -> Unit,
    onTpl: (String) -> Unit,
    onHist: (String) -> Unit,
    onHistPrint: (HistoryEntry) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("喵喵机打印", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onSettings) {
                Text("设置", color = Brand, fontSize = 14.sp)
            }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            PrinterCard(ui, state)
            SectionTitle("新建打印", "内容自动存草稿，下次接着改")
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                listOf(
                    Triple("text", "文字", "T"),
                    Triple("image", "图片", "图"),
                    Triple("mix", "图文", "文"),
                    Triple("qr", "二维码", "码"),
                ).forEach { (k, n, ico) ->
                    Column(
                        Modifier.weight(1f).clickable { onNew(k) }.padding(vertical = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(54.dp).background(Color.White, RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text(ico, color = Brand, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                        Spacer(Modifier.height(8.dp))
                        Text(n, fontSize = 13.sp)
                    }
                }
            }
            SectionTitle("常用模板", "改内容和格式都会自动保存")
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                val keys = state.templates.keys.filter { it != "test" }
                keys.forEach { k ->
                    val t = state.templates[k]!!
                    Column(
                        Modifier.width(104.dp).clickable { onTpl(k) }.padding(end = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(92.dp).background(Color(0xFFEDEFF2), RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center,
                        ) { TemplateThumb(t) }
                        Spacer(Modifier.height(8.dp))
                        Text(t.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
            SectionTitle("最近打印", if (state.history.isEmpty()) "" else "保留最近 ${state.history.size} 条")
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                if (state.history.isEmpty()) {
                    Text("还没有打印记录。打印过的内容会保存在这里，可以直接再打一张，也可以修改后再打。", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(vertical = 18.dp))
                } else {
                    state.history.forEachIndexed { i, h ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onHist(h.id) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.width(36.dp).height(46.dp).background(Color(0xFFEDEFF2), RoundedCornerShape(5.dp)),
                                contentAlignment = Alignment.Center,
                            ) { HistoryThumb(h.doc) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(h.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(
                                    "${fmtTime(h.time)} · 约 ${fmtCm(h.rows)} 厘米" + (if (h.copies > 1) " · ${h.copies} 份" else ""),
                                    fontSize = 12.sp, color = Sub,
                                )
                            }
                            TextButton(onClick = { onHist(h.id) }) { Text("修改", fontSize = 12.sp) }
                            TextButton(onClick = { onHistPrint(h) }) { Text("再打印", fontSize = 12.sp, color = Brand) }
                        }
                        if (i < state.history.size - 1) HorizontalDivider(color = Color(0xFFE5E7EB))
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PrinterCard(ui: PaperangUi, state: PaperangMemory.MemoryState) {
    val meta: String
    val right: @Composable () -> Unit
    when (ui.link) {
        "connecting" -> {
            meta = "正在连接打印机…"
            right = { Pill("连接中…", wait = true) }
        }
        "on" -> {
            meta = (if (ui.battery != null) "${ui.battery}% · " else "") +
                (if (ui.batteryAt > 0) "${fmtHms(ui.batteryAt)} 更新 · " else "") + "固件 ${ui.firmware.ifEmpty { "—" }}"
            right = { Pill("已连接") }
        }
        "fail" -> {
            meta = "没连上，请确认打印机已开机并在附近"
            right = { LinkBtn("重试") { ui.connect() } }
        }
        else -> {
            meta = "57mm 热敏纸 · 未连接"
            right = { LinkBtn("连接") { ui.connect() } }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .background(Color.White, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).background(BrandSoft, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            Text("🖨️", fontSize = 22.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Paperang_P1S", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(meta, fontSize = 12.sp, color = Sub)
        }
        right()
    }
}

@Composable
private fun SectionTitle(title: String, sub: String) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = Sub)
    }
}

@Composable
private fun Pill(text: String, wait: Boolean = false) {
    Box(
        Modifier.background(
            if (wait) Color(0xFFEEF0F3) else Color(0xFFE8F6EE),
            RoundedCornerShape(12.dp),
        ).padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (wait) Sub else Green)
    }
}

@Composable
private fun LinkBtn(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clickable(onClick = onClick).background(Brand, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) { Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
}

@Composable
private fun TemplateThumb(doc: PrintDoc) {
    val bmp = remember(doc) {
        try {
            val data = PaperangDoc.render(doc)
            PaperangProtocol.toPreviewBitmap(data)
        } catch (e: Exception) { null }
    }
    if (bmp != null) {
        Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit, filterQuality = FilterQuality.None)
    }
}

@Composable
private fun HistoryThumb(doc: PrintDoc) {
    val bmp = remember(doc) {
        try {
            val data = PaperangDoc.render(doc)
            PaperangProtocol.toPreviewBitmap(data)
        } catch (e: Exception) { null }
    }
    if (bmp != null) {
        Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize().padding(2.dp), contentScale = ContentScale.Fit, filterQuality = FilterQuality.None)
    }
}

// ======================================================================
// 编辑器
// ======================================================================

@Composable
private fun EditorView(
    doc: PrintDoc?,
    sel: Int,
    copies: Int,
    preview: Bitmap?,
    rows: Int,
    ctxKind: String?,
    onBack: () -> Unit,
    onSelect: (Int) -> Unit,
    onSelChange: (Int) -> Unit,
    onCopies: (Int) -> Unit,
    onSheet: (String?) -> Unit,
    onPrint: (PrintDoc) -> Unit,
    onMore: () -> Unit,
    refresh: () -> Unit,
    store: () -> Unit,
    onMutate: () -> Unit,
) {
    val d = doc
    if (d == null) return
    Column(Modifier.fillMaxSize().background(Color(0xFFE9EBEE))) {
        // 顶栏
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Text("‹", fontSize = 26.sp, color = Color.Black) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(d.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    when (ctxKind) {
                        "new" -> "草稿自动保存，下次接着改"
                        "tpl" -> "模板 · 改动自动保存"
                        "hist" -> "来自最近打印 · 改动会保存回这一条"
                        else -> ""
                    },
                    fontSize = 11.sp, color = Muted, maxLines = 1,
                )
            }
            IconButton(onClick = onMore) { Text("⋯", fontSize = 20.sp, color = Color.Black) }
        }
        // 纸张预览
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.width(244.dp)
                    // 以 d 本身作 key：内容改过之后 d 会换成新对象，点击命中要用新内容重新量行数
                    .pointerInput(d) {
                        detectTapGestures { offset ->
                            // offset 与 size 的单位是像素：按「纸张显示宽度多少像素对应 384 点」换算
                            val yDots = (offset.y * PAPER_W / size.width).toInt()
                            var acc = PaperangDoc.TOP_PAD
                            var hit = -1
                            for (i in d.blocks.indices) {
                                val h = PaperangDoc.blockRows(d.blocks[i])
                                if (yDots < acc + h) { if (yDots >= acc) hit = i; break }
                                acc += h
                            }
                            onSelect(hit)
                        }
                    },
            ) {
                if (preview != null && rows > 0) {
                    Column {
                        preview!!.asImageBitmap().let {
                            Image(it, null, Modifier.fillMaxWidth().aspectRatio(PAPER_W / rows.coerceAtLeast(1)), contentScale = ContentScale.FillWidth, filterQuality = FilterQuality.None)
                        }
                    }
                    // 选中高亮：先整体下移到该块顶部，再给出高度、画底色
                    if (sel >= 0 && sel < d.blocks.size) {
                        val selRows = blockTopRows(d, sel)
                        val selH = PaperangDoc.blockRows(d.blocks[sel])
                        val scale = 244f / PAPER_W
                        Box(
                            Modifier.fillMaxWidth()
                                .offset(y = (selRows * scale).dp)
                                .height((selH * scale).dp)
                                .background(Brand.copy(alpha = 0.14f), RoundedCornerShape(3.dp))
                                .border(1.dp, Brand, RoundedCornerShape(3.dp)),
                        )
                    }
                } else {
                    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        Text("点下方按钮添加内容", fontSize = 13.sp, color = Muted)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("约 ${fmtCm(rows)} 厘米 · $rows 行", fontSize = 12.sp, color = Sub)
            Spacer(Modifier.height(20.dp))
        }
        // 底部工具条 + 打印栏
        Column(Modifier.fillMaxWidth().background(Color.White)) {
            ToolsBar(doc = d, sel = sel, onSelChange = onSelChange, onSheet = onSheet, refresh = refresh, store = store, onMutate = onMutate)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StepCounter(copies, onCopies)
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = { onPrint(d) },
                    enabled = d.blocks.isNotEmpty(),
                    modifier = Modifier.weight(1f).height(46.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Brand),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("打印")
                        Text("约 ${fmtCm(rows)} 厘米", fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
                    }
                }
            }
        }
    }
}

/** 第 [sel] 块顶部在纸上的行数。 */
private fun blockTopRows(doc: PrintDoc, sel: Int): Int =
    PaperangDoc.TOP_PAD + (0 until sel).sumOf { PaperangDoc.blockRows(doc.blocks[it]) }

@Composable
private fun StepCounter(copies: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier.background(Color.White, RoundedCornerShape(14.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = { onChange((copies - 1).coerceAtLeast(1)) }) { Text("−", fontSize = 20.sp) }
        Text("$copies 份", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        TextButton(onClick = { onChange((copies + 1).coerceAtMost(20)) }) { Text("+", fontSize = 20.sp) }
    }
}

@Composable
private fun ToolsBar(
    doc: PrintDoc,
    sel: Int,
    onSelChange: (Int) -> Unit,
    onSheet: (String?) -> Unit,
    refresh: () -> Unit,
    store: () -> Unit,
    onMutate: () -> Unit,
) {
    val b = if (sel >= 0 && sel < doc.blocks.size) doc.blocks[sel] else null
    if (b == null) {
        // 无选中：显示插入按钮
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf(
                Triple("text", "文字", "T"),
                Triple("image", "图片", "图"),
                Triple("qr", "二维码", "码"),
                Triple("box", "边框", "框"),
                Triple("list", "清单", "单"),
                Triple("divider", "分割线", "—"),
                Triple("spacer", "留白", "空"),
            ).forEach { (k, n, _) ->
                Chip(n) {
                    // 在末尾追加对应块
                    when (k) {
                        "text" -> { doc.blocks.add(DocBlock(BlockType.TEXT, text = "")); onSelChange(doc.blocks.size - 1); onSheet("text") }
                        "image" -> { doc.blocks.add(DocBlock(BlockType.IMAGE)); onSelChange(doc.blocks.size - 1); onSheet("image") }
                        "qr" -> { doc.blocks.add(DocBlock(BlockType.QR, qrText = "")); onSelChange(doc.blocks.size - 1); onSheet("qr") }
                        "box" -> { doc.blocks.add(DocBlock(BlockType.BOX, title = true, text = "标题\n第二行内容")); onSelChange(doc.blocks.size - 1); onSheet("box") }
                        "list" -> { doc.blocks.add(DocBlock(BlockType.LIST, items = mutableListOf(DocListItem("新的一项", false)))); onSelChange(doc.blocks.size - 1); onSheet("list") }
                        "divider" -> { doc.blocks.add(DocBlock(BlockType.DIVIDER, style = "solid")); onSelChange(doc.blocks.size - 1); refresh(); store() }
                        "spacer" -> { doc.blocks.add(DocBlock(BlockType.SPACER, rows = 24)); onSelChange(doc.blocks.size - 1); refresh(); store() }
                    }
                    onMutate(); refresh(); store()
                }
            }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (b.type) {
            BlockType.TEXT -> {
                TextButton(onClick = { onSheet("text") }) { Text("文字", color = Brand, fontWeight = FontWeight.SemiBold) }
                TextButton(onClick = { b.size = (b.size - 1).coerceAtLeast(7); onMutate(); refresh(); store() }) { Text("A−", fontWeight = FontWeight.Bold) }
                TextButton(onClick = { onSheet("text") }) { Text("${b.size}", fontWeight = FontWeight.Bold) }
                TextButton(onClick = { b.size = (b.size + 1).coerceAtMost(32); onMutate(); refresh(); store() }) { Text("A+", fontWeight = FontWeight.Bold) }
                TextButton(onClick = { b.bold = !b.bold; onMutate(); refresh(); store() }) {
                    Text("B", fontWeight = if (b.bold) FontWeight.ExtraBold else FontWeight.Normal, color = if (b.bold) Brand else Color.Black)
                }
                listOf("left" to "左", "center" to "中", "right" to "右").forEach { (a, n) ->
                    TextButton(onClick = { b.align = a; onMutate(); refresh(); store() }) {
                        Text(n, color = if (b.align == a) Brand else Color.Black)
                    }
                }
            }
            BlockType.IMAGE -> {
                TextButton(onClick = { b.align = if (b.align == "center") "left" else "center"; onMutate(); refresh(); store() }) { Text(if (b.align == "center") "左对齐" else "居中") }
                TextButton(onClick = { onSheet("image") }) { Text("${b.widthPct}%", fontWeight = FontWeight.Bold) }
                TextButton(onClick = { b.dither = !b.dither; onMutate(); refresh(); store() }) {
                    Text(if (b.dither) "抖动" else "黑白", color = if (b.dither) Brand else Color.Black)
                }
            }
            BlockType.SPACER -> {
                TextButton(onClick = { b.rows = (b.rows - 12).coerceAtLeast(12); onMutate(); refresh(); store() }) { Text("−") }
                TextButton(onClick = { onSheet("spacer") }) { Text("${b.rows / 8} 毫米", fontWeight = FontWeight.Bold) }
                TextButton(onClick = { b.rows = (b.rows + 12).coerceAtMost(96); onMutate(); refresh(); store() }) { Text("+") }
            }
            else -> {
                TextButton(onClick = { onSheet(blockSheet(b.type)) }) { Text("编辑内容") }
            }
        }
        Spacer(Modifier.width(6.dp))
        // 上移/下移/删除
        TextButton(onClick = { moveBlock(doc, sel, -1); onMutate(); onSelChange((sel - 1).coerceAtLeast(0)); refresh(); store() }, enabled = sel > 0) { Text("↑") }
        TextButton(onClick = { moveBlock(doc, sel, 1); onMutate(); onSelChange((sel + 1).coerceAtMost(doc.blocks.size - 1)); refresh(); store() }, enabled = sel < doc.blocks.size - 1) { Text("↓") }
        TextButton(onClick = {
            doc.blocks.removeAt(sel); onMutate(); onSelChange(-1); refresh(); store()
        }) { Text("删除", color = Red) }
    }
}

private fun blockSheet(type: BlockType): String = when (type) {
    BlockType.TEXT -> "text"
    BlockType.IMAGE -> "image"
    BlockType.QR -> "qr"
    BlockType.BOX -> "box"
    BlockType.LIST -> "list"
    else -> "text"
}

private fun moveBlock(doc: PrintDoc, i: Int, dir: Int) {
    val j = i + dir
    if (j < 0 || j >= doc.blocks.size) return
    val t = doc.blocks[i]; doc.blocks[i] = doc.blocks[j]; doc.blocks[j] = t
}

@Composable
private fun Chip(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clickable(onClick = onClick).background(Color(0xFFF1F3F5), RoundedCornerShape(10.dp))
            .padding(horizontal = 11.dp, vertical = 8.dp),
    ) { Text(text, fontSize = 13.sp) }
}

// ======================================================================
// 设置页
// ======================================================================

@Composable
private fun SettingsView(
    memory: PaperangMemory,
    ui: PaperangUi,
    state: PaperangMemory.MemoryState,
    onBack: () -> Unit,
    onDiagPrint: (Boolean) -> Unit,
) {
    val d = state.defaults
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Text("‹", fontSize = 26.sp, color = Color.Black) }
            Text("打印设置", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            SectionTitle("记住的格式", "你改过的参数，下次自动沿用")
            Card {
                SettingRow("文字", "${d.textSize} 号${PaperangProtocol.SIZE_NAME[d.textSize]?.let { "（$it）" } ?: ""} · ${if (d.textBold) "加粗" else "常规"} · ${alignName(d.textAlign)}")
                SettingRow("图片", "宽度 ${d.imageWidthPct}% · ${alignName(d.imageAlign)} · ${if (d.imageDither) "抖动" else "纯黑白"}")
                SettingRow("二维码", "${qrSizeName(d.qrSize)} · ${d.qrSize} 点")
                TextButton(onClick = { memory.resetDefaults() }) { Text("恢复初始格式", color = Brand, fontSize = 13.sp) }
            }
            Text("在这里新增内容时，会按上面记住的格式来。点「恢复初始格式」可以全部还原。", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

            SectionTitle("打印", "")
            Card {
                SegRow("打印浓度", listOf("light" to "浅", "standard" to "标准", "dark" to "深"), state.settings.density) {
                    memory.setDensity(it)
                }
                Text("新图片默认处理", fontSize = 13.sp, color = Sub, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                SegRow("", listOf("dither" to "抖动（照片）", "plain" to "纯黑白（截图）"), if (d.imageDither) "dither" else "plain") {
                    memory.rememberImage(d.imageWidthPct, d.imageAlign, it == "dither")
                }
            }

            SectionTitle("打印机", "")
            Card {
                SegRow("打开页面时自动连接", listOf("0" to "关闭", "1" to "开启"), if (state.settings.autoConnect) "1" else "0") {
                    memory.setAutoConnect(it == "1")
                }
                SegRow("电量自动刷新", listOf("0" to "关闭", "15" to "15 秒", "30" to "30 秒", "60" to "60 秒"), state.settings.battInterval.toString()) {
                    memory.setBattInterval(it.toInt()); ui.timerSync()
                }
                SegRow("低电量提醒", listOf("10" to "10%", "20" to "20%", "30" to "30%", "40" to "40%", "50" to "50%"), state.settings.lowWarn.toString()) {
                    memory.setLowWarn(it.toInt())
                }
            }
            Text("连接和电量刷新只在打印工具页面内进行，离开页面立即停止刷新并断开打印机。电量降到提醒值时提示一次，之后每再降 10% 再提示一次。", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

            Card {
                SettingRow("型号", "Paperang_P1S")
                SettingRow("状态", linkText(ui.link))
                SettingRow("电量", if (ui.battery != null) "${ui.battery}%" else "电量未知")
                SettingRow("固件版本", ui.firmware.ifEmpty { "—" })
                SettingRow("序列号", ui.serial.ifEmpty { "—" })
            }

            SectionTitle("工具与诊断", "")
            Card {
                ClickRow("打印测试页", "文字 · 灰阶 · 边框") {
                    onDiagPrint(false)
                }
                ClickRow("走纸测量页", "带刻度") {
                    onDiagPrint(true)
                }
            }

            SectionTitle("关于", "")
            Card {
                SettingRow("适配机型", "Paperang_P1S")
                SettingRow("纸张", "57mm 热敏纸 · 384 点 · 203dpi")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            .background(Color.White, RoundedCornerShape(16.dp)),
    ) { content() }
}

@Composable
private fun SettingRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 13.sp, color = Sub)
    }
}

@Composable
private fun ClickRow(label: String, value: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 15.sp)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 13.sp, color = Sub)
    }
}

@Composable
private fun SegRow(label: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    if (label.isNotEmpty()) {
        Text(label, fontSize = 15.sp, modifier = Modifier.padding(start = 14.dp, top = 12.dp, bottom = 4.dp))
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { (v, n) ->
            Box(
                Modifier.clickable { onSelect(v) }
                    .background(if (v == selected) BrandSoft else Color(0xFFF1F3F5), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) { Text(n, fontSize = 13.sp, color = if (v == selected) Brand else Sub, fontWeight = if (v == selected) FontWeight.SemiBold else FontWeight.Normal) }
        }
    }
}

private fun alignName(a: String) = when (a) { "center" -> "居中"; "right" -> "右对齐"; else -> "左对齐" }
private fun qrSizeName(s: Int) = when (s) { 88 -> "小"; 152 -> "大"; else -> "中" }
private fun linkText(l: String) = when (l) { "connecting" -> "连接中…"; "on" -> "已连接"; "fail" -> "连接失败"; else -> "未连接" }

// ======================================================================
// 底部面板
// ======================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetHost(
    sheet: String,
    doc: PrintDoc?,
    sel: Int,
    memory: PaperangMemory,
    job: Any?,
    copies: Int,
    ctxKind: String?,
    ctxKey: String?,
    printing: Boolean,
    printStep: Int,
    printed: Boolean,
    detail: String,
    onClose: () -> Unit,
    onSelChange: (Int) -> Unit,
    onDocChange: (PrintDoc) -> Unit,
    onSheet: (String?) -> Unit,
    onCopies: (Int) -> Unit,
    onConfirm: () -> Unit,
    onBackToEditor: () -> Unit,
    onAgain: () -> Unit,
    onDone: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheetState) {
        when (sheet) {
            "text" -> TextSheet(doc, sel, memory, onDocChange, onSelChange)
            "image" -> ImageSheet(doc, sel, memory, onDocChange, onSelChange)
            "qr" -> QrSheet(doc, sel, memory, onDocChange, onSelChange)
            "box" -> BoxSheet(doc, sel, memory, onDocChange)
            "list" -> ListSheet(doc, sel, memory, onDocChange)
            "spacer" -> SpacerSheet(doc, sel, memory, onDocChange)
            "menu" -> MenuSheet(doc, ctxKind, ctxKey, memory, onSheet, onDocChange, onSelChange)
            "save" -> SaveSheet(doc, memory, onSheet)
            "print" -> ConfirmSheet(job, copies, onCopies, onBackToEditor, onConfirm)
            "prog" -> ProgressSheet(printing, printStep, printed, detail, onAgain, onDone)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun TextSheet(doc: PrintDoc?, sel: Int, memory: PaperangMemory, onDocChange: (PrintDoc) -> Unit, onSelChange: (Int) -> Unit) {
    val b = doc?.blocks?.getOrNull(sel) ?: return
    var text by remember(sel) { mutableStateOf(b.text) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text("文字", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text("字号、加粗、对齐会记住，下次新增文字时沿用", fontSize = 12.sp, color = Muted)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(value = text, onValueChange = { text = it; b.text = it; onDocChange(doc) }, modifier = Modifier.fillMaxWidth().heightIn(min = 92.dp), placeholder = { Text("输入要打印的文字") })
        Spacer(Modifier.height(10.dp))
        Text("快捷样式", fontSize = 12.sp, color = Sub)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                Triple("正文", 12, false to "left"),
                Triple("标题", 18, true to "left"),
                Triple("居中标题", 18, true to "center"),
                Triple("横幅", 26, true to "center"),
                Triple("小字", 9, false to "left"),
            ).forEach { (n, size, ba) ->
                val (bold, align) = ba
                val active = b.size == size && b.bold == bold && b.align == align
                Box(Modifier.clickable {
                    b.size = size; b.bold = bold; b.align = align
                    memory.rememberText(size, bold, align); onDocChange(doc)
                }.background(if (active) BrandSoft else Color(0xFFF1F3F5), RoundedCornerShape(10.dp)).padding(horizontal = 11.dp, vertical = 8.dp)) {
                    Text(n, fontSize = 13.sp, color = if (active) Brand else Color.Black, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("字号", fontSize = 12.sp, color = Sub)
            Spacer(Modifier.width(10.dp))
            TextButton(onClick = { b.size = (b.size - 1).coerceAtLeast(7); memory.rememberText(b.size, b.bold, b.align); onDocChange(doc) }) { Text("−") }
            Text("${b.size}${PaperangProtocol.SIZE_NAME[b.size]?.let { " · $it" } ?: ""}", fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { b.size = (b.size + 1).coerceAtMost(32); memory.rememberText(b.size, b.bold, b.align); onDocChange(doc) }) { Text("+") }
            Spacer(Modifier.width(6.dp))
            PaperangProtocol.SIZE_CHIPS.forEach { v ->
                Box(Modifier.clickable { b.size = v; memory.rememberText(b.size, b.bold, b.align); onDocChange(doc) }
                    .background(if (b.size == v) BrandSoft else Color(0xFFF1F3F5), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text("$v", fontSize = 12.sp, color = if (b.size == v) Brand else Color.Black)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = b.bold, onCheckedChange = { b.bold = it; memory.rememberText(b.size, b.bold, b.align); onDocChange(doc) })
                Text("加粗", fontSize = 14.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("left" to "左", "center" to "中", "right" to "右").forEach { (a, n) ->
                    Box(Modifier.clickable { b.align = a; memory.rememberText(b.size, b.bold, b.align); onDocChange(doc) }
                        .background(if (b.align == a) BrandSoft else Color(0xFFF1F3F5), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Text(n, fontSize = 13.sp, color = if (b.align == a) Brand else Color.Black)
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageSheet(doc: PrintDoc?, sel: Int, memory: PaperangMemory, onDocChange: (PrintDoc) -> Unit, onSelChange: (Int) -> Unit) {
    val b = doc?.blocks?.getOrNull(sel) ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val request = ImageRequest.Builder(context).data(uri).size(1600).allowHardware(false).build()
                val drawable = context.imageLoader.execute(request).drawable
                val bmp = (drawable as? BitmapDrawable)?.bitmap ?: drawable?.toBitmap()
                if (bmp != null) {
                    b.src = bmp
                    memory.rememberImage(b.widthPct, b.align, b.dither)
                    onDocChange(doc)
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Toast.makeText(context, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text("添加图片", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text("宽度、对齐和抖动会记住", fontSize = 12.sp, color = Muted)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(110.dp).clickable { picker.launch("image/*") }
            .background(Color(0xFFF5F6F8), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Text("＋ 从相册选择", color = Brand, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        Text("添加后可在下方工具栏调整宽度、对齐，并切换抖动或纯黑白。", fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun QrSheet(doc: PrintDoc?, sel: Int, memory: PaperangMemory, onDocChange: (PrintDoc) -> Unit, onSelChange: (Int) -> Unit) {
    val b = doc?.blocks?.getOrNull(sel) ?: return
    var text by remember(sel) { mutableStateOf(b.qrText) }
    var size by remember(sel) { mutableIntStateOf(b.qrSize) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text("二维码", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text("打印出来后，用手机相机或微信「扫一扫」对着纸上的二维码即可识别", fontSize = 12.sp, color = Muted)
        Spacer(Modifier.height(12.dp))
        Text("内容（网址或文字）", fontSize = 12.sp, color = Sub)
        OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("https://") }, singleLine = true)
        Spacer(Modifier.height(10.dp))
        Text("尺寸", fontSize = 12.sp, color = Sub)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(88 to "小", 120 to "中", 152 to "大").forEach { (v, n) ->
                Box(Modifier.clickable { size = v }
                    .background(if (size == v) BrandSoft else Color(0xFFF1F3F5), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)) {
                    Text(n, fontSize = 13.sp, color = if (size == v) Brand else Color.Black)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = {
            b.qrText = text.ifEmpty { " " }; b.qrSize = size
            memory.rememberQr(size); onDocChange(doc)
        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Brand)) { Text("添加") }
    }
}

@Composable
private fun BoxSheet(doc: PrintDoc?, sel: Int, memory: PaperangMemory, onDocChange: (PrintDoc) -> Unit) {
    val b = doc?.blocks?.getOrNull(sel) ?: return
    var text by remember(sel) { mutableStateOf(b.text) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text("边框卡片", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(value = text, onValueChange = { text = it; b.text = it; onDocChange(doc) }, modifier = Modifier.fillMaxWidth().heightIn(min = 92.dp), placeholder = { Text("每行一条，例如名称、编号、日期") })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = b.title, onCheckedChange = { b.title = it; onDocChange(doc) })
            Text("第一行作为标题", fontSize = 14.sp)
        }
    }
}

@Composable
private fun ListSheet(doc: PrintDoc?, sel: Int, memory: PaperangMemory, onDocChange: (PrintDoc) -> Unit) {
    val b = doc?.blocks?.getOrNull(sel) ?: return
    var title by remember(sel) { mutableStateOf(b.text) }
    var itemsText by remember(sel) { mutableStateOf(b.items.joinToString("\n") { (if (it.done) "x " else "") + it.text }) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text("清单", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Text("标题（可不填）", fontSize = 12.sp, color = Sub)
        OutlinedTextField(value = title, onValueChange = { title = it; b.text = it; onDocChange(doc) }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("例如：今日待办") }, singleLine = true)
        Spacer(Modifier.height(10.dp))
        Text("每行一项，行首写 x 表示已完成", fontSize = 12.sp, color = Sub)
        OutlinedTextField(value = itemsText, onValueChange = {
            itemsText = it
            b.items = it.split('\n').filter { s -> s.isNotBlank() }.map { s ->
                val d = s.startsWith("x ") || s.startsWith("x　")
                DocListItem(s.removePrefix("x ").removePrefix("x　"), d)
            }
            onDocChange(doc)
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 92.dp))
    }
}

@Composable
private fun SpacerSheet(doc: PrintDoc?, sel: Int, memory: PaperangMemory, onDocChange: (PrintDoc) -> Unit) {
    val b = doc?.blocks?.getOrNull(sel) ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text("留白", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("高度", fontSize = 12.sp, color = Sub)
            Spacer(Modifier.width(10.dp))
            TextButton(onClick = { b.rows = (b.rows - 12).coerceAtLeast(12); onDocChange(doc) }) { Text("−") }
            Text("${b.rows / 8} 毫米", fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { b.rows = (b.rows + 12).coerceAtMost(96); onDocChange(doc) }) { Text("+") }
        }
    }
}

@Composable
private fun MenuSheet(
    doc: PrintDoc?,
    ctxKind: String?,
    ctxKey: String?,
    memory: PaperangMemory,
    onSheet: (String?) -> Unit,
    onDocChange: (PrintDoc) -> Unit,
    onSelChange: (Int) -> Unit,
) {
    val d = doc ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text("更多操作", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp))
        MenuItem("另存为新模板", "把当前的内容和格式存成一个新模板") { onSheet("save") }
        if (ctxKind == "tpl" && ctxKey != null) {
            MenuItem("恢复模板原样", "放弃在这个模板里的全部修改") {
                val restored = memory.restoreTemplate(ctxKey)
                if (restored != null) onDocChange(restored)
                onSheet(null)
            }
        }
        if (ctxKind != "hist") {
            MenuItem("清空内容", "之后可以用下方按钮重新添加", warn = true) {
                d.blocks.clear()
                onDocChange(d); onSelChange(-1); onSheet(null)
            }
        }
    }
}

@Composable
private fun MenuItem(title: String, sub: String, warn: Boolean = false, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(title, fontSize = 15.sp, color = if (warn) Red else Color.Black)
        Text(sub, fontSize = 12.sp, color = Muted)
    }
}

@Composable
private fun SaveSheet(doc: PrintDoc?, memory: PaperangMemory, onSheet: (String?) -> Unit) {
    val d = doc ?: return
    var name by remember { mutableStateOf(if (d.name.isNotEmpty()) "${d.name} 副本" else "我的模板") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text("存为新模板", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Text("模板名称", fontSize = 12.sp, color = Sub)
        OutlinedTextField(value = name, onValueChange = { if (it.length <= 12) name = it }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Spacer(Modifier.height(8.dp))
        Text("保存后会出现在首页「常用模板」里，以后改格式也会自动保存。", fontSize = 12.sp, color = Muted)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { onSheet(null) }, modifier = Modifier.weight(1f)) { Text("取消") }
            Button(onClick = {
                if (name.isBlank()) { return@Button }
                memory.saveTemplate(name.trim(), d)
                onSheet(null)
            }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Brand)) { Text("保存") }
        }
    }
}

@Composable
private fun ConfirmSheet(job: Any?, copies: Int, onCopies: (Int) -> Unit, onBackToEditor: () -> Unit, onConfirm: () -> Unit) {
    val j = job as? PaperangJob ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Text("确认打印", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("内容", fontSize = 13.sp, color = Sub)
                Text(j.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("长度", fontSize = 13.sp, color = Sub)
                Text("约 ${fmtCm(j.rows)} 厘米", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text("预计用纸", fontSize = 13.sp, color = Sub)
                Text("约 ${String.format(java.util.Locale.CHINA, "%.1f", j.rows * copies / ROWS_PER_CM)} 厘米", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("份数", fontSize = 13.sp, color = Sub)
                StepCounter(copies, onCopies)
            }
        }
        if (j.rows * copies / ROWS_PER_CM > 30) {
            Box(Modifier.fillMaxWidth().background(Color(0xFFFDF3E7), RoundedCornerShape(10.dp)).padding(10.dp)) {
                Text("内容较长，这一单大约要用 ${(j.rows * copies / ROWS_PER_CM).toInt()} 厘米纸。可以先在预览里删减内容，或减少份数。", fontSize = 12.sp, color = Color(0xFFA85A12))
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onBackToEditor, modifier = Modifier.weight(1f)) { Text("返回修改") }
            Button(onClick = onConfirm, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Brand)) { Text("打印") }
        }
    }
}

@Composable
private fun ProgressSheet(printing: Boolean, step: Int, printed: Boolean, detail: String, onAgain: () -> Unit, onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        if (!printed) {
            Text("正在打印", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            listOf("连接打印机", "发送打印数据", "走纸").forEachIndexed { i, n ->
                val state = when {
                    i < step -> "ok"
                    i == step -> "doing"
                    else -> ""
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                    Text(if (state == "ok") "✓" else if (state == "doing") "○" else "·", color = when (state) { "ok" -> Green; "doing" -> Brand; else -> Color(0xFFD5D8DD) }, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Text(n, fontSize = 14.sp, color = if (state == "") Muted else Color.Black)
                }
            }
            Spacer(Modifier.height(12.dp))
            // 内容较长时按打印机速度匀速发送，这里显示发送进度，让人看得出还在走
            Text(detail.ifEmpty { "请保持打印机开机，不要离开本页。" }, fontSize = 12.sp, color = if (detail.isEmpty()) Muted else Sub)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.size(64.dp).background(Color(0xFFE8F6EE), RoundedCornerShape(32.dp)), contentAlignment = Alignment.Center) { Text("✓", color = Green, fontSize = 32.sp) }
                Spacer(Modifier.height(10.dp))
                Text("打印完成", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onAgain, modifier = Modifier.weight(1f)) { Text("再打一张") }
                    Button(onClick = onDone, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Brand)) { Text("完成") }
                }
                Spacer(Modifier.height(10.dp))
                Text("即将返回首页…", fontSize = 12.sp, color = Muted)
            }
        }
    }
}

// ======================================================================
// 工具函数
// ======================================================================

private fun fmtCm(rows: Int): String {
    val cm = rows / ROWS_PER_CM
    return if (cm % 1f == 0f) cm.toInt().toString() else String.format(java.util.Locale.CHINA, "%.1f", cm)
}

private fun fmtTime(ts: Long): String {
    val d = java.util.Date(ts)
    val now = java.util.Date()
    val hm = String.format(java.util.Locale.CHINA, "%02d:%02d", d.hours, d.minutes)
    return if (d.year == now.year && d.month == now.month && d.date == now.date) hm
    else "${d.month + 1}月${d.date}日 $hm"
}

private fun fmtHms(ts: Long): String {
    val d = java.util.Date(ts)
    return String.format(java.util.Locale.CHINA, "%02d:%02d:%02d", d.hours, d.minutes, d.seconds)
}
