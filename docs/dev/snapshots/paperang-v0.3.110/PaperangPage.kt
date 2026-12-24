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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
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
import kotlinx.coroutines.delay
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

/** 修改后隔这么久再把文档存起来，连续输入时不会每按一个键都写一次。 */
private const val SAVE_DELAY_MS = 600L

/**
 * 「喵喵机打印」页：首页 + 编辑器 + 设置 + 记忆系统。
 * 只适配 Paperang_P1S（57mm 热敏纸 · 384 点 · 203dpi · Protocol_A5）。
 *
 * 编辑中的文档只保存在 [PaperangEditor] 里。这里不保留文档的副本，
 * 所有修改都通过 [dispatch] 交给它处理，界面按它给出的状态显示。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperangPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val memory = remember { PaperangMemory(context.applicationContext) }
    val ui = remember { PaperangUi(context.applicationContext, memory) }

    // 进入页面自动连接、开始电量刷新与保活；离开页面断开并停止刷新、释放资源。
    // （v0.3.105 编辑器重写时整段丢失，v0.3.109 恢复：此前自动连接/保活/电量刷新/退出释放全部失效）
    DisposableEffect(Unit) {
        ui.enter()
        onDispose { ui.shutdown() }
    }

    // 页面视图：home / editor / settings
    var view by remember { mutableStateOf("home") }
    // 当前编辑的内容来自哪里：kind = new/tpl/hist；key 或 id
    var ctxKind by remember { mutableStateOf<String?>(null) }
    var ctxKey by remember { mutableStateOf<String?>(null) }
    var copies by remember { mutableIntStateOf(1) }
    // 底部弹窗：menu / save / print / prog
    var sheet by remember { mutableStateOf<String?>(null) }
    // 打印流程
    var job by remember { mutableStateOf<PaperangJob?>(null) }
    var printing by remember { mutableStateOf(false) }
    var printStep by remember { mutableIntStateOf(0) }
    var printed by remember { mutableStateOf(false) }
    var printDetail by remember { mutableStateOf("") }

    // 编辑器：进入编辑时创建，回到首页时清掉
    var editor by remember { mutableStateOf<PaperangEditor?>(null) }
    /** 「把光标放进输入框」的请求次数。每加一表示请求一次。 */
    var focusSeq by remember { mutableIntStateOf(0) }
    val ed = editor
    val eState = ed?.state?.collectAsState()?.value

    val state by memory.state.collectAsState()

    /** 把文档存回它来的地方（草稿 / 模板 / 最近打印）。 */
    fun store(d: PrintDoc) {
        when (ctxKind) {
            "new" -> ctxKey?.let { memory.saveDraft(it, d) }
            "tpl" -> ctxKey?.let { memory.updateTemplate(it, d) }
            "hist" -> ctxKey?.let { id ->
                val h = memory.historyEntry(id)
                if (h != null) memory.updateHistory(id, d, PaperangDoc.measureRows(d), h.copies)
            }
        }
    }

    val editedDoc = eState?.doc
    val revision = eState?.revision
    // 内容改动后稍等片刻再保存：连续输入时合并成一次
    LaunchedEffect(ed, revision) {
        if (ed != null && editedDoc != null) {
            delay(SAVE_DELAY_MS)
            store(editedDoc)
        }
    }

    /** 所有编辑操作都从这里进入编辑器。 */
    fun dispatch(e: EditEvent) {
        val x = ed ?: return
        x.dispatch(e)
        // 改了文字、图片、二维码的样式时，把它记为下次新增内容沿用的格式。输入文字不算。
        when (e) {
            is EditEvent.StepTextSize, is EditEvent.SetTextBold, is EditEvent.SetTextAlign,
            is EditEvent.ApplyTextStyle, is EditEvent.SetQrSize, is EditEvent.SetImage,
            is EditEvent.SetImageWidth, is EditEvent.SetImageDither,
            -> {
                x.current.selected?.let { memory.syncDefaults(it) }
                // 记下改完之后各部分的样式；真机上如果出现「改一部分、另一部分也变了」，可以拿来对照
                runCatching { Timber.tag("Paperang").i("[Paperang] 样式 %s", describeStyles(x.current.selected)) }
            }
            else -> {}
        }
    }

    fun openEditor(kind: String, key: String, doc: PrintDoc) {
        editor = PaperangEditor(doc)
        ctxKind = kind; ctxKey = key
        copies = 1; focusSeq = 0
        view = "editor"
    }

    fun goHome() {
        // 离开前把还没来得及保存的内容存下来
        ed?.current?.doc?.let { store(it) }
        editor = null; ctxKind = null; ctxKey = null
        copies = 1; job = null; printing = false; printed = false; printStep = 0; printDetail = ""
        sheet = null
        view = "home"
    }

    fun confirmPrint(d: PrintDoc) {
        copies = 1
        val r = PaperangDoc.measureRows(d)
        job = PaperangJob(d, d.name.ifEmpty { "打印" }, r, ctxKind, ctxKey)
        sheet = "print"
    }

    /** 打印诊断页（测试页 / 走纸测量页）：直接打测试位图，不走文档渲染。 */
    fun printDiag(withRuler: Boolean) {
        scope.launch {
            try {
                ui.onPrintStarted()
                printing = true; printed = false; printStep = 0
                sheet = "prog"
                ui.resetIfBroken()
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
                // 1. 连接（界面显示已连接但底层已断时，先复位再重连）
                ui.resetIfBroken()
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
                onNew = { k -> openEditor("new", k, memory.openDraft(k)) },
                onTpl = { k -> memory.template(k)?.let { openEditor("tpl", k, it) } },
                onHist = { id -> memory.historyEntry(id)?.let { openEditor("hist", id, it.doc) } },
                onHistPrint = { h -> confirmPrint(h.doc) },
            )
            "editor" -> {
                val st = eState
                if (ed != null && st != null) {
                    EditorView(
                        st = st, defaults = state.defaults, ctxKind = ctxKind, copies = copies,
                        focusSeq = focusSeq,
                        onBack = { goHome() },
                        onDispatch = { dispatch(it) },
                        onFocusInput = { focusSeq++ },
                        onMore = { sheet = "menu" },
                        onCopies = { copies = it },
                        onPrint = { confirmPrint(st.doc) },
                    )
                }
            }
            "settings" -> SettingsView(
                memory = memory, ui = ui, state = state,
                onBack = { view = "home" },
                onDiagPrint = { withRuler -> printDiag(withRuler) },
            )
        }

        // 底部弹窗：只用于菜单、存模板、确认打印、打印进度。编辑内容不弹窗。
        sheet?.let { s ->
            SheetHost(
                sheet = s,
                doc = eState?.doc,
                ctxKind = ctxKind, ctxKey = ctxKey,
                memory = memory,
                job = job, copies = copies,
                printing = printing, printStep = printStep, printed = printed, detail = printDetail,
                onClose = { sheet = null },
                onDispatch = { dispatch(it) },
                onSheet = { sheet = it },
                onCopies = { copies = it },
                onConfirm = { startPrint() },
                onBackToEditor = {
                    val j = job
                    job = null; sheet = null
                    if (j?.ctxKind == "hist" && j.ctxKey != null && ctxKey != j.ctxKey) {
                        memory.historyEntry(j.ctxKey)?.let { openEditor("hist", it.id, it.doc) }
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

private fun BlockType.label(): String = when (this) {
    BlockType.TEXT -> "文字"
    BlockType.IMAGE -> "图片"
    BlockType.QR -> "二维码"
    BlockType.BOX -> "边框卡片"
    BlockType.LIST -> "清单"
    BlockType.DIVIDER -> "分割线"
    BlockType.SPACER -> "留白"
}

private val ChipBg = Color(0xFFF1F3F5)
private val InkDisabled = Color(0xFFC5C9CE)
private val Hint = Color(0xFFAEB4BC)

/**
 * 编辑器：上面是纸张，中间是随选中内容变化的工具面板，下面是份数和打印。
 *
 * 纸张上的每个内容块是一个独立的元素，点哪块就是哪块，不需要按坐标换算。
 * 这个函数和下面的面板都不保存文档，只显示 [st]，并把操作交给 [onDispatch]。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorView(
    st: EditorState,
    defaults: Defaults,
    ctxKind: String?,
    copies: Int,
    focusSeq: Int,
    onBack: () -> Unit,
    onDispatch: (EditEvent) -> Unit,
    onFocusInput: () -> Unit,
    onMore: () -> Unit,
    onCopies: (Int) -> Unit,
    onPrint: () -> Unit,
) {
    val rows = remember(st.doc) { PaperangDoc.measureRows(st.doc) }
    Column(Modifier.fillMaxSize().background(Color(0xFFE9EBEE)).imePadding()) {
        // 顶栏
        Row(
            Modifier.fillMaxWidth().height(48.dp).background(Color.White).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Text("‹", fontSize = 26.sp, color = Color.Black) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(st.doc.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(
                    when (ctxKind) {
                        "new" -> "改动自动保存，下次接着改"
                        "tpl" -> "模板 · 改动自动保存"
                        "hist" -> "来自最近打印 · 改动会保存回这一条"
                        else -> ""
                    },
                    fontSize = 11.sp, color = Muted, maxLines = 1,
                )
            }
            IconButton(onClick = { onDispatch(EditEvent.Undo) }, enabled = st.canUndo) {
                Text("↶", fontSize = 22.sp, color = if (st.canUndo) Color.Black else InkDisabled)
            }
            IconButton(onClick = { onDispatch(EditEvent.Redo) }, enabled = st.canRedo) {
                Text("↷", fontSize = 22.sp, color = if (st.canRedo) Color.Black else InkDisabled)
            }
            IconButton(onClick = onMore) { Text("⋯", fontSize = 20.sp, color = Color.Black) }
        }

        // 纸张。点纸上的空白处取消选中。
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {
                    onDispatch(EditEvent.Select(-1))
                }
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            val dpPerDot = maxWidth / PAPER_W
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(3.dp))) {
                    Column(Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(dpPerDot * PaperangDoc.TOP_PAD))
                        if (st.doc.blocks.isEmpty()) {
                            Text(
                                "还没有内容。点下方按钮添加",
                                fontSize = 13.sp, color = Muted,
                                modifier = Modifier.padding(vertical = 46.dp).align(Alignment.CenterHorizontally),
                            )
                        }
                        st.doc.blocks.forEachIndexed { i, b ->
                            key(i) {
                                PaperBlock(
                                    block = b,
                                    selected = i == st.sel,
                                    dpPerDot = dpPerDot,
                                    onTap = { if (i == st.sel) onFocusInput() else onDispatch(EditEvent.Select(i)) },
                                )
                            }
                        }
                        Spacer(Modifier.height(dpPerDot * PaperangDoc.BOTTOM_PAD + 8.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "约 ${fmtCm(rows)} 厘米 · ${st.doc.blocks.size} 项内容",
                    fontSize = 12.sp, color = Sub,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }

        EditorPanel(st = st, defaults = defaults, copies = copies, focusSeq = focusSeq, onDispatch = onDispatch, onCopies = onCopies, onPrint = onPrint)
    }
}

/** 纸张上的一个内容块：显示这一块的打印预览，选中时有蓝色边框和名称标签。 */
@Composable
private fun PaperBlock(block: Block, selected: Boolean, dpPerDot: Dp, onTap: () -> Unit) {
    val rows = remember(block) { PaperangDoc.blockRows(block).coerceAtLeast(1) }
    val bmp = remember(block) { runCatching { PaperangDoc.renderBlock(block) }.getOrNull() }
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier.fillMaxWidth().padding(vertical = 1.dp).height(dpPerDot * rows)
            .then(
                if (selected) Modifier.border(1.5.dp, Brand, shape).background(Brand.copy(alpha = 0.10f), shape)
                else Modifier,
            )
            .clip(shape).clickable(onClick = onTap),
    ) {
        if (bmp != null) {
            Image(
                bmp.asImageBitmap(), null,
                Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.None,
            )
        }
        // 下面两种提示只在编辑器里显示，不会被打印
        if (block is SpacerBlock && !selected) {
            Text("留白 ${block.rows / 8} 毫米", fontSize = 11.sp, color = Hint, modifier = Modifier.align(Alignment.Center))
        }
        if (block is TextBlock && block.text.isEmpty() && !selected) {
            Text("（空文字）", fontSize = 12.sp, color = Hint, modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp))
        }
        if (block is ImageBlock && block.src == null && !selected) {
            Text("（还没有图片，点这里选择）", fontSize = 12.sp, color = Hint, modifier = Modifier.align(Alignment.Center))
        }
        if (selected) {
            Text(
                block.type.label(), color = Color.White, fontSize = 10.sp, lineHeight = 13.sp,
                modifier = Modifier.align(Alignment.TopEnd)
                    .background(Brand, RoundedCornerShape(bottomStart = 6.dp))
                    .padding(horizontal = 7.dp, vertical = 1.dp),
            )
        }
    }
}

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

// ----------------------------------------------------------------------
// 底部工具面板
// ----------------------------------------------------------------------

/**
 * 底部工具面板。没有选中内容时显示「添加内容」；选中后显示这种内容的修改工具。
 * 修改工具和纸上的预览在同一个画面里，改一步就能看到一步。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorPanel(
    st: EditorState,
    defaults: Defaults,
    copies: Int,
    focusSeq: Int,
    onDispatch: (EditEvent) -> Unit,
    onCopies: (Int) -> Unit,
    onPrint: () -> Unit,
) {
    val rows = remember(st.doc) { PaperangDoc.measureRows(st.doc) }
    val b = st.selected
    val i = st.sel
    // 键盘弹出时面板矮一些，给纸张多留位置
    val maxH = if (WindowInsets.isImeVisible) 232.dp else 300.dp
    Column(Modifier.fillMaxWidth().background(Color.White)) {
        HorizontalDivider(color = Color(0xFFE3E6EA))
        Column(
            Modifier.fillMaxWidth().heightIn(max = maxH).verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            if (b == null || i < 0) {
                Text("添加内容", fontSize = 12.sp, color = Muted)
                Text("点纸上的内容可以修改它；点空白处取消选中", fontSize = 12.sp, color = Hint)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BlockType.entries.forEach { k ->
                        Chip(k.label()) { onDispatch(EditEvent.Insert(freshBlock(k, defaults))) }
                    }
                }
            } else {
                // 换了一块（序号或类型变了）就重建面板，输入框和滚动位置从头开始
                key(i, b::class) {
                    when (b) {
                        is TextBlock -> TextPanel(i, b, focusSeq, autoFocus = st.inserted, onDispatch)
                        is ListBlock -> ListPanel(i, b, focusSeq, autoFocus = st.inserted, onDispatch)
                        is BoxBlock -> BoxPanel(i, b, focusSeq, autoFocus = st.inserted, onDispatch)
                        is QrBlock -> QrPanel(i, b, focusSeq, autoFocus = st.inserted, onDispatch)
                        is ImageBlock -> ImagePanel(i, b, onDispatch)
                        is DividerBlock -> DividerPanel(i, b, onDispatch)
                        is SpacerBlock -> SpacerPanel(i, b, onDispatch)
                    }
                    Spacer(Modifier.height(8.dp))
                    CommonRow(i, st, onDispatch)
                }
            }
        }
        // 份数和打印
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepCounter(copies, onCopies)
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = onPrint,
                enabled = st.doc.blocks.isNotEmpty(),
                modifier = Modifier.weight(1f).height(46.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Brand),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            ) {
                // 「打印」和长度放在同一行。按钮高度是固定的，分两行会放不下
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text("打印", maxLines = 1, softWrap = false)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "约 ${fmtCm(rows)} 厘米", fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 输入框什么时候获得焦点：选中一块时不自动弹键盘；
 * 再点一次纸上的这块内容，或者这块是刚添加的，才把光标放进输入框。
 */
@Composable
private fun FocusOnRequest(requester: FocusRequester, focusSeq: Int, autoFocus: Boolean) {
    // 记住这块的面板出现时的请求次数；之后的请求才是冲着它来的
    val entry = remember { focusSeq }
    LaunchedEffect(focusSeq) { if (focusSeq != entry) requester.requestFocus() }
    LaunchedEffect(Unit) { if (autoFocus) requester.requestFocus() }
}

private val FieldText = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, color = Color.Black)

/**
 * 输入框里文字的样式：对齐、加粗和纸上保持一致，字号跟着纸上放大或缩小。
 * 纸上的字号是按打印机算的（12 号到 32 号），直接搬到屏幕上会太大或太小，
 * 所以按比例换算，并限制在 14 到 24 之间。
 */
private fun fieldStyle(st: TextStyleSpec): TextStyle {
    val sp = (st.size * 1.25f).coerceIn(14f, 24f)
    return FieldText.copy(
        fontSize = sp.sp,
        lineHeight = (sp * 1.4f).sp,
        fontWeight = if (st.bold) FontWeight.Bold else FontWeight.Normal,
        textAlign = when (st.align) {
            Align.LEFT -> TextAlign.Start
            Align.CENTER -> TextAlign.Center
            Align.RIGHT -> TextAlign.End
        },
    )
}

/** 输入框里的提示文字。跟着文字的对齐方式走，空内容时也看得出当前是左对齐、居中还是右对齐。 */
private fun placeholderAlign(st: TextStyleSpec): Alignment = when (st.align) {
    Align.LEFT -> Alignment.CenterStart
    Align.CENTER -> Alignment.Center
    Align.RIGHT -> Alignment.CenterEnd
}

/**
 * 样式按钮：字号减、字号加、加粗、左对齐、居中、右对齐；[quick] 为真时下面再加一行快捷样式。
 * [part] 指明改的是选中内容里的哪一部分（边框卡片、清单的标题或内容）。
 */
@Composable
private fun StyleRow(
    i: Int, part: Part, st: TextStyleSpec,
    quick: Boolean = false,
    active: Boolean = true,
    onDispatch: (EditEvent) -> Unit,
) {
    // 只高亮当前输入的那一部分的样式按钮，另一部分的调淡，避免改错
    Column(Modifier.alpha(if (active) 1f else 0.55f)) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SmallBtn("A−", enabled = st.size > MIN_TEXT_SIZE) { onDispatch(EditEvent.StepTextSize(i, -1, part)) }
        Text(
            "${st.size}" + (PaperangProtocol.SIZE_NAME[st.size]?.let { " $it" } ?: ""),
            fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.Black,
            modifier = Modifier.widthIn(min = 44.dp), textAlign = TextAlign.Center,
        )
        SmallBtn("A+", enabled = st.size < MAX_TEXT_SIZE) { onDispatch(EditEvent.StepTextSize(i, +1, part)) }
        ToggleChip("B", on = st.bold, strong = true) { onDispatch(EditEvent.SetTextBold(i, !st.bold, part)) }
        ToggleChip("左", on = st.align == Align.LEFT) { onDispatch(EditEvent.SetTextAlign(i, Align.LEFT, part)) }
        ToggleChip("中", on = st.align == Align.CENTER) { onDispatch(EditEvent.SetTextAlign(i, Align.CENTER, part)) }
        ToggleChip("右", on = st.align == Align.RIGHT) { onDispatch(EditEvent.SetTextAlign(i, Align.RIGHT, part)) }
    }
    }
    if (!quick) return
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("快捷样式", fontSize = 12.sp, color = Sub)
        QUICK_STYLES.forEach { q ->
            val on = st.size == q.second.first && st.bold == q.second.second && st.align == q.third
            ToggleChip(q.first, on = on) { onDispatch(EditEvent.ApplyTextStyle(i, q.second.first, q.second.second, q.third, part)) }
        }
    }
}

/**
 * 面板里的一个部分（边框卡片的「标题」「内容」，清单的「标题」「条目」）。
 * 输入框和它自己的样式按钮放在同一张卡片里；正在这一部分输入时卡片描边高亮。
 * 这样能直接看出每一组样式按钮属于哪一部分。
 */
@Composable
private fun PartCard(label: String, active: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(if (active) Brand.copy(alpha = 0.07f) else ChipBg, RoundedCornerShape(12.dp))
            .border(1.dp, if (active) Brand else Color.Transparent, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (active) Brand else Color.Black)
            Spacer(Modifier.width(8.dp))
            Text("下面的样式按钮只改这部分", fontSize = 11.sp, color = Sub)
        }
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun SmallBtn(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text, fontSize = 14.sp,
        color = if (enabled) Color.Black else InkDisabled,
        modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(ChipBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

/** 可以处于「选中」状态的按钮，用来显示当前生效的选项。 */
@Composable
private fun ToggleChip(text: String, on: Boolean, danger: Boolean = false, strong: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text, fontSize = 14.sp,
        color = when {
            !enabled -> InkDisabled
            on -> Brand
            danger -> Red
            else -> Color.Black
        },
        fontWeight = if (on || strong) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.clip(RoundedCornerShape(9.dp))
            .background(if (on) BrandSoft else ChipBg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

@Composable
private fun Chip(text: String, onClick: () -> Unit) {
    Text(
        text, fontSize = 14.sp, color = Color.Black,
        modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(ChipBg)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/** 每种内容都有的操作：上移、下移、复制、删除。 */
@Composable
private fun CommonRow(i: Int, st: EditorState, onDispatch: (EditEvent) -> Unit) {
    val last = st.doc.blocks.lastIndex
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ToggleChip("上移", on = false, enabled = i > 0) { onDispatch(EditEvent.Move(i, -1)) }
        ToggleChip("下移", on = false, enabled = i < last) { onDispatch(EditEvent.Move(i, +1)) }
        ToggleChip("复制", on = false) { onDispatch(EditEvent.Duplicate(i)) }
        ToggleChip("删除", on = false, danger = true) { onDispatch(EditEvent.Delete(i)) }
    }
}

/** 文字：内容和样式放在一起。 */
@Composable
private fun TextPanel(i: Int, b: TextBlock, focusSeq: Int, autoFocus: Boolean, onDispatch: (EditEvent) -> Unit) {
    val fr = remember { FocusRequester() }
    FocusOnRequest(fr, focusSeq, autoFocus)
    OutlinedTextField(
        value = b.text,
        onValueChange = { onDispatch(EditEvent.SetText(i, it)) },
        modifier = Modifier.fillMaxWidth().focusRequester(fr),
        placeholder = {
            Box(Modifier.fillMaxWidth(), contentAlignment = placeholderAlign(TextStyleSpec(b.size, b.bold, b.align))) {
                Text("输入要打印的文字")
            }
        },
        textStyle = fieldStyle(TextStyleSpec(b.size, b.bold, b.align)),
    )
    Spacer(Modifier.height(8.dp))
    StyleRow(i, Part.MAIN, TextStyleSpec(b.size, b.bold, b.align), quick = true, onDispatch = onDispatch)
}

/** 快捷样式：名称、（字号、加粗）、对齐。 */
private val QUICK_STYLES: List<Triple<String, Pair<Int, Boolean>, Align>> = listOf(
    Triple("正文", 12 to false, Align.LEFT),
    Triple("标题", 18 to true, Align.LEFT),
    Triple("居中标题", 18 to true, Align.CENTER),
    Triple("横幅", 26 to true, Align.CENTER),
    Triple("小字", 9 to false, Align.LEFT),
)

/**
 * 清单：分成「标题」「条目」两部分，各自的输入框和样式按钮放在同一张卡片里，
 * 改哪一部分的样式只影响这一部分。
 */
@Composable
private fun ListPanel(i: Int, b: ListBlock, focusSeq: Int, autoFocus: Boolean, onDispatch: (EditEvent) -> Unit) {
    val fr = remember { FocusRequester() }
    // 当前正在输入的部分：对应卡片的样式按钮高亮
    var active by remember { mutableStateOf<Part?>(null) }
    FocusOnRequest(fr, focusSeq, autoFocus)
    PartCard("标题", active == Part.TITLE) {
        OutlinedTextField(
            value = b.title,
            onValueChange = { onDispatch(EditEvent.SetListTitle(i, it)) },
            modifier = Modifier.fillMaxWidth().focusRequester(fr).onFocusChanged { if (it.isFocused) active = Part.TITLE },
            placeholder = {
                Box(Modifier.fillMaxWidth(), contentAlignment = placeholderAlign(b.titleStyle)) { Text("标题（可不填）") }
            },
            textStyle = fieldStyle(b.titleStyle),
        )
        Spacer(Modifier.height(8.dp))
        StyleRow(i, Part.TITLE, b.titleStyle, active = active == Part.TITLE, onDispatch = onDispatch)
    }
    Spacer(Modifier.height(10.dp))
    PartCard("条目", active == Part.MAIN) {
        if (b.items.isEmpty()) {
            Text("还没有条目，点下方「添加一项」", fontSize = 12.sp, color = Hint, modifier = Modifier.padding(vertical = 4.dp))
        }
        b.items.forEachIndexed { k, item ->
            key(k) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = item.done, onCheckedChange = { onDispatch(EditEvent.ToggleItem(i, k)) })
                    BasicTextField(
                        value = item.text,
                        onValueChange = { onDispatch(EditEvent.SetItemText(i, k, it)) },
                        modifier = Modifier.weight(1f).background(Color.White, RoundedCornerShape(8.dp))
                            .onFocusChanged { if (it.isFocused) active = Part.MAIN }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        // 样式跟着纸上走；勾选为完成后，文字变淡并加删除线
                        textStyle = fieldStyle(b.itemStyle).copy(
                            color = if (item.done) Muted else Color.Black,
                            textDecoration = if (item.done) TextDecoration.LineThrough else null,
                        ),
                        cursorBrush = SolidColor(Brand),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "×", fontSize = 20.sp, color = Muted,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onDispatch(EditEvent.RemoveItem(i, k)) }.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        TextButton(onClick = { onDispatch(EditEvent.AddItem(i)) }) { Text("+ 添加一项", color = Brand, fontSize = 14.sp) }
        StyleRow(i, Part.MAIN, b.itemStyle, active = active == Part.MAIN, onDispatch = onDispatch)
    }
}

/**
 * 边框卡片：分成「标题」「内容」两部分，各自的输入框和样式按钮放在同一张卡片里，
 * 改哪一部分的样式只影响这一部分。
 */
@Composable
private fun BoxPanel(i: Int, b: BoxBlock, focusSeq: Int, autoFocus: Boolean, onDispatch: (EditEvent) -> Unit) {
    val fr = remember { FocusRequester() }
    // 当前正在输入的部分：对应卡片的样式按钮高亮
    var active by remember { mutableStateOf<Part?>(null) }
    FocusOnRequest(fr, focusSeq, autoFocus)
    PartCard("标题", active == Part.TITLE) {
        OutlinedTextField(
            value = b.title,
            onValueChange = { onDispatch(EditEvent.SetBoxTitle(i, it)) },
            modifier = Modifier.fillMaxWidth().focusRequester(fr).onFocusChanged { if (it.isFocused) active = Part.TITLE },
            placeholder = {
                Box(Modifier.fillMaxWidth(), contentAlignment = placeholderAlign(b.titleStyle)) { Text("标题") }
            },
            textStyle = fieldStyle(b.titleStyle),
        )
        Spacer(Modifier.height(8.dp))
        StyleRow(i, Part.TITLE, b.titleStyle, active = active == Part.TITLE, onDispatch = onDispatch)
    }
    Spacer(Modifier.height(10.dp))
    PartCard("内容", active == Part.MAIN) {
        OutlinedTextField(
            value = b.body,
            onValueChange = { onDispatch(EditEvent.SetBoxBody(i, it)) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).onFocusChanged { if (it.isFocused) active = Part.MAIN },
            placeholder = {
                Box(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(vertical = 16.dp), contentAlignment = placeholderAlign(b.bodyStyle)) {
                    Text("内容，可以换行")
                }
            },
            textStyle = fieldStyle(b.bodyStyle),
        )
        Spacer(Modifier.height(8.dp))
        StyleRow(i, Part.MAIN, b.bodyStyle, active = active == Part.MAIN, onDispatch = onDispatch)
    }
}

/** 二维码：内容是网址或文字；打印后用手机相机或微信「扫一扫」识别。 */
@Composable
private fun QrPanel(i: Int, b: QrBlock, focusSeq: Int, autoFocus: Boolean, onDispatch: (EditEvent) -> Unit) {
    val fr = remember { FocusRequester() }
    FocusOnRequest(fr, focusSeq, autoFocus)
    OutlinedTextField(
        value = b.text,
        onValueChange = { onDispatch(EditEvent.SetQrText(i, it)) },
        modifier = Modifier.fillMaxWidth().focusRequester(fr),
        placeholder = { Text("网址或文字") },
        textStyle = FieldText,
    )
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("尺寸", fontSize = 12.sp, color = Sub)
        ToggleChip("小", on = b.size == 88) { onDispatch(EditEvent.SetQrSize(i, 88)) }
        ToggleChip("中", on = b.size == 120) { onDispatch(EditEvent.SetQrSize(i, 120)) }
        ToggleChip("大", on = b.size == 152) { onDispatch(EditEvent.SetQrSize(i, 152)) }
    }
    Spacer(Modifier.height(4.dp))
    Text("打印后，用手机相机或微信「扫一扫」对着纸上的二维码识别。", fontSize = 12.sp, color = Hint)
}

/** 图片：更换图片、调整宽度。 */
@Composable
private fun ImagePanel(i: Int, b: ImageBlock, onDispatch: (EditEvent) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val request = ImageRequest.Builder(context).data(uri).size(1600).allowHardware(false).build()
                val drawable = context.imageLoader.execute(request).drawable
                val bmp = (drawable as? BitmapDrawable)?.bitmap ?: drawable?.toBitmap()
                if (bmp != null) onDispatch(EditEvent.SetImage(i, bmp))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(context, "图片读取失败", Toast.LENGTH_SHORT).show()
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(onClick = { picker.launch("image/*") }, colors = ButtonDefaults.buttonColors(containerColor = Brand)) {
            Text(if (b.src == null) "选择图片" else "更换图片")
        }
        SmallBtn("−", enabled = b.widthPct > 40) { onDispatch(EditEvent.SetImageWidth(i, b.widthPct - 10)) }
        Text("宽度 ${b.widthPct}%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.Black)
        SmallBtn("+", enabled = b.widthPct < 100) { onDispatch(EditEvent.SetImageWidth(i, b.widthPct + 10)) }
    }
    if (b.src == null) {
        Spacer(Modifier.height(6.dp))
        Text("还没有选择图片", fontSize = 12.sp, color = Hint)
    }
}

/** 分割线：细线、粗线、虚线。 */
@Composable
private fun DividerPanel(i: Int, b: DividerBlock, onDispatch: (EditEvent) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("线条", fontSize = 12.sp, color = Sub)
        ToggleChip("细线", on = b.style == DividerStyle.SOLID) { onDispatch(EditEvent.SetDividerStyle(i, DividerStyle.SOLID)) }
        ToggleChip("粗线", on = b.style == DividerStyle.THICK) { onDispatch(EditEvent.SetDividerStyle(i, DividerStyle.THICK)) }
        ToggleChip("虚线", on = b.style == DividerStyle.DASHED) { onDispatch(EditEvent.SetDividerStyle(i, DividerStyle.DASHED)) }
    }
}

/** 留白：高度以毫米计。 */
@Composable
private fun SpacerPanel(i: Int, b: SpacerBlock, onDispatch: (EditEvent) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("高度", fontSize = 12.sp, color = Sub)
        SmallBtn("−", enabled = b.rows > MIN_SPACER_ROWS) { onDispatch(EditEvent.StepSpacer(i, -8)) }
        Text("${b.rows / 8} 毫米", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.Black)
        SmallBtn("+", enabled = b.rows < MAX_SPACER_ROWS) { onDispatch(EditEvent.StepSpacer(i, +8)) }
    }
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

private fun alignName(a: Align) = when (a) { Align.CENTER -> "居中"; Align.RIGHT -> "右对齐"; else -> "左对齐" }
private fun qrSizeName(s: Int) = when (s) { 88 -> "小"; 152 -> "大"; else -> "中" }
private fun linkText(l: String) = when (l) { "connecting" -> "连接中…"; "on" -> "已连接"; "fail" -> "连接失败"; else -> "未连接" }

// ======================================================================
// 底部弹窗（菜单、存模板、确认打印、打印进度）
// ======================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SheetHost(
    sheet: String,
    doc: PrintDoc?,
    ctxKind: String?,
    ctxKey: String?,
    memory: PaperangMemory,
    job: Any?,
    copies: Int,
    printing: Boolean,
    printStep: Int,
    printed: Boolean,
    detail: String,
    onClose: () -> Unit,
    onDispatch: (EditEvent) -> Unit,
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
            "menu" -> MenuSheet(doc, ctxKind, ctxKey, memory, onSheet, onDispatch)
            "save" -> SaveSheet(doc, memory, onSheet)
            "print" -> ConfirmSheet(job, copies, onCopies, onBackToEditor, onConfirm)
            "prog" -> ProgressSheet(printing, printStep, printed, detail, onAgain, onDone)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun MenuSheet(
    doc: PrintDoc?,
    ctxKind: String?,
    ctxKey: String?,
    memory: PaperangMemory,
    onSheet: (String?) -> Unit,
    onDispatch: (EditEvent) -> Unit,
) {
    if (doc == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        Text("更多操作", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 14.dp))
        MenuItem("另存为新模板", "把当前的内容和格式存成一个新模板") { onSheet("save") }
        if (ctxKind == "tpl" && ctxKey != null) {
            MenuItem("恢复模板原样", "放弃在这个模板里的全部修改") {
                // 走编辑器的操作，所以可以用顶栏的「撤销」退回来
                memory.restoreTemplate(ctxKey)?.let { onDispatch(EditEvent.ReplaceAll(it.blocks)) }
                onSheet(null)
            }
        }
        if (ctxKind != "hist") {
            MenuItem("清空内容", "之后可以用下方按钮重新添加", warn = true) {
                onDispatch(EditEvent.ReplaceAll(emptyList()))
                onSheet(null)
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
