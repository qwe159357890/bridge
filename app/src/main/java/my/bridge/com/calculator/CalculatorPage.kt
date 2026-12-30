package my.bridge.com.calculator

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** 页面背景（浅暖纸色）。 */
private val CalcBackground = Color(0xFFF7F3EA)

/** 纸带与按键卡片底色。 */
private val CalcPaper = Color(0xFFFFFDF8)

/** 卡片与按键描边色。 */
private val CalcBorder = Color(0xFFE8E0D2)

/** 主要文字墨色。 */
private val CalcInk = Color(0xFF23211D)

/** 次要文字灰色。 */
private val CalcSecondary = Color(0xFF8B8478)

/** 品牌蓝强调色（运算符、等号、结果预览）。 */
private val CalcAccent = Color(0xFF1A6EE8)

/** 运算符浅蓝底。 */
private val CalcAccentSoft = Color(0xFFE7EFFF)

/** 功能键浅灰暖底。 */
private val CalcFuncBg = Color(0xFFEDE7DB)

/** 错误与删除危险色。 */
private val CalcDanger = Color(0xFFD9534F)

/** 计算器键盘四列五行布局（按行排列）。 */
private val CalculatorKeyRows = listOf(
    listOf("AC", "(", ")", "÷"),
    listOf("7", "8", "9", "×"),
    listOf("4", "5", "6", "−"),
    listOf("1", "2", "3", "+"),
    listOf("0", ".", "⌫", "="),
)

/** 运算符按键集合。 */
private val CalcOperatorKeys = setOf("+", "−", "×", "÷")

/** 功能按键集合。 */
private val CalcFunctionKeys = setOf("AC", "(", ")", "⌫")

// 渲染计算器全屏页面
/**
 * 简易计算器页面（工具页「计算器」进入的全屏覆盖层）。
 *
 * 浅色纸感风格：顶部为返回/标题/历史入口；中间计算区最顶部按可用高度显示最近若干轮
 * 计算过程（字体样式与实时计算一致，点击可复用结果），下方为当前算式与结果（输入实时预览），
 * 两者之间以虚线分割；底部为四列五行键盘。右上角「历史」进入全屏按日期分组的完整历史页
 * （单条删除、清空、点击复用）；页面返回或顶栏返回自动保存草稿算式与历史，不占用后台资源。
 */
@Composable
fun CalculatorPage() {
    val context = LocalContext.current
    val initialDraft = remember { CalculatorPrefs.loadDraft(context) }
    val initialHistory = remember { CalculatorPrefs.loadHistory(context) }

    var expression by rememberSaveable { mutableStateOf(initialDraft.first) }
    var resultText by rememberSaveable { mutableStateOf(initialDraft.second) }
    var justEvaluated by rememberSaveable { mutableStateOf(false) }
    var errorText by rememberSaveable { mutableStateOf("") }
    var history by remember { mutableStateOf(initialHistory) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    // 读取当前输入状态快照
    /**
     * 从当前状态变量构造最新的输入状态快照（避免闭包持有旧快照）。
     *
     * @return 当前输入状态
     */
    fun currentInputState(): CalcInputState {
        return CalcInputState(
            expression = expression,
            resultText = resultText,
            justEvaluated = justEvaluated,
            error = errorText,
        )
    }

    val inputState = currentInputState()

    LaunchedEffect(expression, resultText) {
        CalculatorPrefs.saveDraft(context, expression, resultText)
    }

    // 更新输入状态的统一入口
    /**
     * 把新的输入状态同步到各界面状态变量。
     *
     * @param next 新的输入状态
     */
    fun applyInput(next: CalcInputState) {
        expression = next.expression
        resultText = next.resultText
        justEvaluated = next.justEvaluated
        errorText = next.error
    }

    // 关闭计算器页面
    /**
     * 落盘草稿并关闭计算器全屏页回到工具页。
     */
    fun closePage() {
        val current = currentInputState()
        CalculatorPrefs.saveDraft(context, current.expression, current.resultText)
        CalculatorUiState.close()
    }

    // 处理键盘按键
    /**
     * 处理一次按键输入；按等号计算成功时写入历史记录并持久化。
     *
     * @param key 按键文本
     */
    fun pressKey(key: String) {
        val before = currentInputState()
        val after = CalculatorInput.press(before, key)
        if (key == "=" && !before.justEvaluated && after.justEvaluated && after.resultText.isNotEmpty()) {
            val entry = CalcEntry(
                id = System.nanoTime(),
                expression = before.expression,
                result = after.resultText,
                timestamp = System.currentTimeMillis(),
            )
            val updated = (listOf(entry) + history).take(CalculatorPrefs.MAX_HISTORY)
            history = updated
            CalculatorPrefs.saveHistory(context, updated)
        }
        applyInput(after)
    }

    // 取用历史结果
    /**
     * 点击历史条目时把其结果填回输入区并关闭历史页。
     *
     * @param entry 历史条目
     */
    fun reuseHistory(entry: CalcEntry) {
        applyInput(CalculatorInput.reuseResult(entry.result))
        showHistory = false
    }

    // 删除单条历史
    /**
     * 删除指定历史条目并持久化。
     *
     * @param entry 待删除的历史条目
     */
    fun deleteHistory(entry: CalcEntry) {
        val updated = history.filterNot { it.id == entry.id }
        history = updated
        CalculatorPrefs.saveHistory(context, updated)
    }

    // 清空全部历史
    /**
     * 清空全部历史记录并关闭确认弹窗。
     */
    fun clearHistory() {
        history = emptyList()
        CalculatorPrefs.saveHistory(context, emptyList())
        showClearConfirm = false
    }

    // 复制结果到剪贴板
    /**
     * 长按结果区时复制当前结果并弹出轻提示。
     */
    fun copyResult() {
        val current = currentInputState()
        val text = current.resultText
        if (text.isBlank() || current.error.isNotEmpty()) return
        runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            manager?.setPrimaryClip(ClipData.newPlainText("计算结果", text))
            Toast.makeText(context, "已复制结果", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "复制失败", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler {
        when {
            showClearConfirm -> showClearConfirm = false
            showHistory -> showHistory = false
            else -> closePage()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CalcBackground),
    ) {
        if (showHistory) {
            CalculatorHistoryContent(
                history = history,
                onBack = { showHistory = false },
                onReuse = { reuseHistory(it) },
                onDelete = { deleteHistory(it) },
                onClearRequest = { showClearConfirm = true },
            )
        } else {
            CalculatorMainContent(
                input = inputState,
                history = history,
                onBack = { closePage() },
                onOpenHistory = { showHistory = true },
                onKey = { pressKey(it) },
                onReuseHistory = { reuseHistory(it) },
                onCopyResult = { copyResult() },
            )
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("清空历史记录", color = CalcInk) },
            text = { Text("将删除全部历史记录，且不可恢复。", color = CalcSecondary) },
            confirmButton = {
                TextButton(onClick = { clearHistory() }) {
                    Text("清空", color = CalcDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("取消", color = CalcSecondary)
                }
            },
        )
    }

}

// 渲染计算器主界面
/**
 * 计算器主界面：顶栏、全高计算区（顶部计算过程 + 底部当前算式结果）与四则键盘。
 *
 * 顶部计算区占满顶栏与键盘之间的全部空间：最顶部按可用高度尽可能多显示最近若干轮
 * 计算过程（字体样式与下方实时计算一致，等分填满），当前算式与结果位于计算区底部，
 * 两者之间以虚线分割；纸带历史卡片已移除（与计算过程重复），完整历史由右上角
 * 「历史」按钮进入历史页查看。
 *
 * @param input 当前输入状态
 * @param history 历史记录列表（最新在前）
 * @param onBack 点击返回按钮
 * @param onOpenHistory 点击右上角历史按钮
 * @param onKey 点击键盘按键
 * @param onReuseHistory 点击计算过程条目复用结果
 * @param onCopyResult 长按结果复制
 */
@Composable
private fun CalculatorMainContent(
    input: CalcInputState,
    history: List<CalcEntry>,
    onBack: () -> Unit,
    onOpenHistory: () -> Unit,
    onKey: (String) -> Unit,
    onReuseHistory: (CalcEntry) -> Unit,
    onCopyResult: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        CalculatorTopBar(
            title = "计算器",
            onBack = onBack,
            actionText = "历史",
            actionColor = CalcAccent,
            actionEnabled = true,
            onAction = onOpenHistory,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
        ) {
            CalculatorProcessArea(
                history = history,
                onReuseHistory = onReuseHistory,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
            CalculatorDisplay(
                input = input,
                onCopyResult = onCopyResult,
            )
        }
        CalculatorKeypad(onKey = onKey)
    }
}

// 渲染顶部标题栏
/**
 * 计算器页面顶部标题栏（返回按钮、标题与右侧文字操作）。
 *
 * @param title 页面标题
 * @param onBack 点击返回
 * @param actionText 右侧操作文字
 * @param actionColor 右侧操作文字颜色
 * @param actionEnabled 右侧操作是否可点击
 * @param onAction 右侧操作回调
 */
@Composable
private fun CalculatorTopBar(
    title: String,
    onBack: () -> Unit,
    actionText: String,
    actionColor: Color,
    actionEnabled: Boolean,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(start = 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = CalcInk,
            )
        }
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = CalcInk,
        )
        Spacer(modifier = Modifier.weight(1f))
        Text(
            text = actionText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (actionEnabled) actionColor else CalcSecondary,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = actionEnabled, onClick = onAction)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

/** 计算过程单条最小高度（在保持与实时计算相同 22sp 算式 + 34sp 结果字体样式下尽量多显示）。 */
private val CalcProcessMinRowHeight = 66.dp

// 渲染计算区顶部的计算过程
/**
 * 在计算区最顶部渲染最近若干轮计算过程。
 *
 * 按可用高度尽可能多显示（每轮最少 [CalcProcessMinRowHeight]），能显示几轮显示几轮；
 * 条目自旧到新自上而下排列，最新一轮紧邻下方当前算式；多条时等分填满整个区域，
 * 有内容时底部绘制虚线分割当前计算；点击任意条可复用其结果。
 *
 * @param history 历史记录列表（最新在前）
 * @param onReuseHistory 点击条目复用结果
 * @param modifier 布局修饰符
 */
@Composable
private fun CalculatorProcessArea(
    history: List<CalcEntry>,
    onReuseHistory: (CalcEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier) {
        val dividerHeight = 1.dp
        val availableHeight = (maxHeight - dividerHeight).coerceAtLeast(0.dp)
        val maxRows = (availableHeight / CalcProcessMinRowHeight).toInt().coerceAtLeast(0)
        val shownEntries = if (maxRows > 0) {
            history.take(maxRows).reversed()
        } else {
            emptyList()
        }
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.End,
        ) {
            shownEntries.forEach { entry ->
                CalcProcessRow(
                    entry = entry,
                    onClick = { onReuseHistory(entry) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
            if (shownEntries.isNotEmpty()) {
                CalcDashedDivider()
            }
        }
    }
}

// 渲染单条计算过程
/**
 * 一条计算过程记录：样式与下方实时计算一致，算式墨色右对齐、结果蓝色半粗体右对齐。
 *
 * @param entry 历史条目
 * @param onClick 点击复用结果
 * @param modifier 布局修饰符
 */
@Composable
private fun CalcProcessRow(
    entry: CalcEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = entry.expression,
            modifier = Modifier.fillMaxWidth(),
            fontSize = 22.sp,
            lineHeight = 26.sp,
            color = CalcInk,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = entry.result,
            modifier = Modifier.fillMaxWidth(),
            fontSize = 34.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.SemiBold,
            color = CalcAccent,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// 渲染计算过程与当前计算之间的虚线分割
/**
 * 计算过程与当前算式之间的浅色虚线分割（仅存在计算过程时显示）。
 */
@Composable
private fun CalcDashedDivider() {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp),
    ) {
        drawLine(
            color = Color(0xFFD8CFBF),
            start = Offset(0f, size.height / 2f),
            end = Offset(size.width, size.height / 2f),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f),
        )
    }
}

// 渲染算式与结果展示区
/**
 * 当前算式与结果上下分开显示；输入中显示实时预览，出错显示中文提示；
 * 长按结果区域可复制结果文本。
 *
 * @param input 当前输入状态
 * @param onCopyResult 长按结果回调
 */
@Composable
private fun CalculatorDisplay(
    input: CalcInputState,
    onCopyResult: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 1.dp),
        horizontalAlignment = Alignment.End,
    ) {
        val displayExpression = if (input.expression.length > 36) {
            "…" + input.expression.takeLast(35)
        } else {
            input.expression
        }
        Text(
            text = displayExpression.ifEmpty { "0" },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 30.dp),
            fontSize = 22.sp,
            lineHeight = 30.sp,
            color = if (input.expression.isEmpty()) CalcSecondary.copy(alpha = 0.5f) else CalcInk,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .pointerInput(input.resultText, input.error) {
                    detectTapGestures(onLongPress = { onCopyResult() })
                },
            contentAlignment = Alignment.CenterEnd,
        ) {
            if (input.error.isNotEmpty()) {
                Text(
                    text = input.error,
                    fontSize = 18.sp,
                    color = CalcDanger,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = input.resultText.ifEmpty { "0" },
                    fontSize = 34.sp,
                    lineHeight = 44.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = CalcAccent,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// 渲染四则运算键盘
/**
 * 计算器键盘（四列五行：AC、括号、退格、数字、小数点与四则运算符）。
 *
 * @param onKey 按键回调
 */
@Composable
private fun CalculatorKeypad(onKey: (String) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        CalculatorKeyRows.forEach { row ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                row.forEach { key ->
                    CalculatorKey(
                        key = key,
                        modifier = Modifier.weight(1f),
                        onClick = { onKey(key) },
                    )
                }
            }
        }
    }
}

// 渲染单个计算器按键
/**
 * 单个圆角计算器按键（按类型区分数字、功能键、运算符与等号配色）。
 *
 * @param key 按键文本
 * @param modifier 布局修饰符
 * @param onClick 点击回调
 */
@Composable
private fun CalculatorKey(
    key: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val background = when {
        key == "=" -> CalcAccent
        key in CalcOperatorKeys -> CalcAccentSoft
        key in CalcFunctionKeys -> CalcFuncBg
        else -> CalcPaper
    }
    val foreground = when {
        key == "=" -> Color.White
        key in CalcOperatorKeys -> CalcAccent
        else -> CalcInk
    }
    val fontSize = when {
        key == "AC" || key == "⌫" || key == "(" || key == ")" -> 20.sp
        key == "=" -> 26.sp
        else -> 24.sp
    }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(14.dp))
            .background(background)
            .border(1.dp, if (key == "=") CalcAccent else CalcBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = key,
            fontSize = fontSize,
            fontWeight = if (key == "=") FontWeight.SemiBold else FontWeight.Medium,
            color = foreground,
        )
    }
}

// 渲染完整历史记录页
/**
 * 全屏历史记录页：按日期分组倒序展示，点击条目复用结果，支持单条删除与清空全部。
 *
 * @param history 历史记录列表（最新在前）
 * @param onBack 点击返回计算器
 * @param onReuse 点击条目复用结果
 * @param onDelete 删除指定条目
 * @param onClearRequest 请求清空全部（弹出确认框）
 */
@Composable
private fun CalculatorHistoryContent(
    history: List<CalcEntry>,
    onBack: () -> Unit,
    onReuse: (CalcEntry) -> Unit,
    onDelete: (CalcEntry) -> Unit,
    onClearRequest: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        CalculatorTopBar(
            title = "历史记录",
            onBack = onBack,
            actionText = "清空",
            actionColor = CalcDanger,
            actionEnabled = history.isNotEmpty(),
            onAction = onClearRequest,
        )
        if (history.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "暂无历史记录",
                    fontSize = 14.sp,
                    color = CalcSecondary,
                )
            }
        } else {
            val groups = remember(history) { groupHistoryByDate(history) }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            ) {
                groups.forEach { (label, entries) ->
                    item(key = "header-$label") {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            color = CalcSecondary,
                            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp, start = 4.dp),
                        )
                    }
                    items(entries, key = { it.id }) { entry ->
                        HistoryEntryCard(
                            entry = entry,
                            onClick = { onReuse(entry) },
                            onDelete = { onDelete(entry) },
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

// 渲染单条历史记录卡片
/**
 * 完整历史页中的一条记录卡片（算式、结果、时间，点击复用，右侧删除）。
 *
 * @param entry 历史条目
 * @param onClick 点击复用
 * @param onDelete 点击删除
 * @param modifier 布局修饰符
 */
@Composable
private fun HistoryEntryCard(
    entry: CalcEntry,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(CalcPaper)
            .border(1.dp, CalcBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.expression,
                fontSize = 14.sp,
                color = CalcInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "= ${entry.result}",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = CalcAccent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = formatTimeLabel(entry.timestamp),
                fontSize = 11.sp,
                color = CalcSecondary,
            )
        }
        Text(
            text = "删除",
            fontSize = 12.sp,
            color = CalcDanger,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onDelete)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

// 按日期分组历史记录
/**
 * 把历史记录按「今天 / 昨天 / 月日 / 年月日」分组，保持最新在前的顺序。
 *
 * @param history 历史记录列表
 * @return 日期标题与对应条目列表的有序分组
 */
private fun groupHistoryByDate(history: List<CalcEntry>): List<Pair<String, List<CalcEntry>>> {
    val grouped = LinkedHashMap<String, MutableList<CalcEntry>>()
    history.forEach { entry ->
        val label = formatDateLabel(entry.timestamp)
        grouped.getOrPut(label) { ArrayList() }.add(entry)
    }
    return grouped.map { it.key to it.value }
}

// 格式化日期分组标题
/**
 * 把时间戳格式化为日期分组标题。
 *
 * @param timestamp 时间戳（毫秒）
 * @return 今天/昨天/月日/年月日
 */
private fun formatDateLabel(timestamp: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }
    val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
    val sameDay = sameYear && now.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    if (sameDay) return "今天"
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
    val isYesterday = sameYear &&
        yesterday.get(Calendar.YEAR) == target.get(Calendar.YEAR) &&
        yesterday.get(Calendar.DAY_OF_YEAR) == target.get(Calendar.DAY_OF_YEAR)
    if (isYesterday) return "昨天"
    val month = target.get(Calendar.MONTH) + 1
    val day = target.get(Calendar.DAY_OF_MONTH)
    return if (sameYear) {
        "${month}月${day}日"
    } else {
        "${target.get(Calendar.YEAR)}年${month}月${day}日"
    }
}

// 格式化时分时间
/**
 * 把时间戳格式化为「时:分」显示。
 *
 * @param timestamp 时间戳（毫秒）
 * @return 例如 10:42
 */
private fun formatTimeLabel(timestamp: Long): String {
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(timestamp)
}
