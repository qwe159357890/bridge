package my.bridge.com.huangli

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import java.util.Locale

/** 黄历通用卡片：圆角、描边、轻投影、可选点击。 */
@Composable
fun HuangliCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(14.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val shape = RoundedCornerShape(20.dp)
    val base = modifier
        .fillMaxWidth()
        .shadow(3.dp, shape, clip = false)
        .clip(shape)
        .background(palette.card)
        .border(1.dp, palette.line, shape)
    val clickable = if (onClick != null) base.clickable(onClick = onClick) else base
    Column(modifier = clickable.padding(padding), content = content)
}

/** 区块标题：左侧小印章 + 主标题 + 可选副标题与右侧内容。 */
@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = LocalHuangliPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(18.dp)
                .background(palette.ink, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Serif,
                color = palette.inkDeep,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    fontSize = 11.sp,
                    color = palette.muted,
                )
            }
        }
        if (trailing != null) trailing()
    }
}

/** 方形印章（宜/忌/签等）。 */
@Composable
fun SealBox(
    text: String,
    color: Color,
    size: Dp = 28.dp,
    filled: Boolean = true,
) {
    val shape = RoundedCornerShape(size * 0.28f)
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (filled) {
                    Modifier.background(color, shape)
                } else {
                    Modifier.border(1.5.dp, color, shape)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = (size.value * 0.48f).sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Serif,
            color = if (filled) Color.White else color,
        )
    }
}

/** 圆角胶囊标签（可点击选中）。 */
@Composable
fun HuangliChip(
    text: String,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    accent: Color? = null,
) {
    val palette = LocalHuangliPalette.current
    val color = accent ?: palette.ink
    val shape = RoundedCornerShape(999.dp)
    val bg = if (selected) color else palette.tint
    val fg = if (selected) Color.White else color
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(text, fontSize = 12.sp, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 自动换行流式布局（FlowRow）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowWrap(
    spacing: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        content()
    }
}

/** 主操作渐变按钮。 */
@Composable
fun GradientActionButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(palette.ink, palette.inkDeep)))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 次要描边按钮。 */
@Composable
fun SoftActionButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(palette.tint)
            .border(1.dp, palette.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = palette.ink, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, color = palette.ink, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** 顶部导航栏（返回箭头 + 标题 + 右侧动作）。 */
@Composable
fun HuangliTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val palette = LocalHuangliPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = palette.inkDeep,
                )
            }
        } else {
            Spacer(Modifier.width(10.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Serif,
                color = palette.inkDeep,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 11.sp, color = palette.muted)
            }
        }
        actions()
    }
}

/** 信息键值行（左侧标签、右侧值）。 */
@Composable
fun InfoRow(label: String, value: String, valueColor: Color? = null) {
    val palette = LocalHuangliPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = palette.muted,
            modifier = Modifier.width(72.dp),
        )
        Text(
            value.ifBlank { "—" },
            fontSize = 13.sp,
            color = valueColor ?: palette.inkDeep,
            lineHeight = 19.sp,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 小方格信息卡（标签 + 值）。 */
@Composable
fun InfoTile(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = LocalHuangliPalette.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(palette.tint)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label, fontSize = 10.sp, color = palette.muted)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.inkDeep,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 主题配色选择弹窗（10 套手动主题 + 随节气）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeChooserDialog(
    currentKey: String,
    currentMode: String,
    onSelectManual: (String) -> Unit,
    onSelectSeasonal: () -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = {
            Text("主题配色", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, color = palette.inkDeep)
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("手动固定", fontSize = 12.sp, color = palette.muted)
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HuangliThemes.all.forEach { item ->
                        val selected = currentMode == "manual" && currentKey == item.key
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) item.ink else palette.line,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .clickable { onSelectManual(item.key) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(item.ink, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(item.label, fontSize = 11.sp, color = palette.inkDeep)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .border(
                            width = if (currentMode == "seasonal") 2.dp else 1.dp,
                            color = if (currentMode == "seasonal") palette.ink else palette.line,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable { onSelectSeasonal() }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .background(
                                Brush.sweepGradient(
                                    listOf(
                                        HuangliThemes.spring.ink, HuangliThemes.summer.ink,
                                        HuangliThemes.autumn.ink, HuangliThemes.winter.ink,
                                        HuangliThemes.spring.ink,
                                    ),
                                ),
                                CircleShape,
                            ),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("随节气自动配色", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = palette.inkDeep)
                        Text("按当天立春/立夏/立秋/立冬切换春芽/夏荷/秋枫/冬雪", fontSize = 11.sp, color = palette.muted)
                    }
                    if (currentMode == "seasonal") {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = palette.ink, modifier = Modifier.size(18.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成", color = palette.ink) }
        },
    )
}

/** 术语解释弹窗（黄历小百科详情）。 */
@Composable
fun GlossaryTermDialog(term: GlossaryTerm, onDismiss: () -> Unit) {
    val palette = LocalHuangliPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = {
            Column {
                Text(term.categoryLabel, fontSize = 11.sp, color = palette.gold, fontWeight = FontWeight.SemiBold)
                Text(term.term, fontSize = 20.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, color = palette.inkDeep)
                if (term.aliases.isNotEmpty()) {
                    Text("别名：${term.aliases.joinToString("、")}", fontSize = 11.sp, color = palette.muted)
                }
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(term.summary, fontSize = 14.sp, color = palette.inkDeep, lineHeight = 21.sp)
                Spacer(Modifier.height(10.dp))
                Text(term.explanation, fontSize = 13.sp, color = palette.ink, lineHeight = 20.sp)
                if (term.usageBoundary.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(term.usageBoundary, fontSize = 11.sp, color = palette.muted, lineHeight = 17.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了", color = palette.ink) }
        },
    )
}

/** 天气城市切换弹窗。 */
@Composable
fun CityPickerDialog(
    currentCity: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    var input by remember { mutableStateOf(currentCity) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = { Text("选择天气城市", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, color = palette.inkDeep) },
        text = {
            Column {
                Text("用于今日穿衣与择日天气参考（保存后自动刷新）", fontSize = 12.sp, color = palette.muted)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    label = { Text("城市名，例如：临沂") },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val city = input.trim()
                if (city.isNotEmpty()) onConfirm(city)
            }) { Text("确定", color = palette.ink) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = palette.muted) }
        },
    )
}

/** 海报预览弹窗（分享 / 保存到相册）。 */
@Composable
fun PosterPreviewDialog(
    title: String,
    bitmap: android.graphics.Bitmap,
    fileName: String,
    onDismiss: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = { Text(title, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, color = palette.inkDeep) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "分享图片预览",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, palette.line, RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GradientActionButton(
                        text = "分享图片",
                        icon = Icons.Filled.Share,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            runCatching { HuangliPoster.shareBitmap(context, bitmap, fileName) }
                                .onFailure { Toast.makeText(context, "分享失败：${it.message}", Toast.LENGTH_SHORT).show() }
                        },
                    )
                    SoftActionButton(
                        text = "保存相册",
                        icon = Icons.Filled.Download,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val ok = HuangliPoster.saveBitmapToGallery(context, bitmap, fileName)
                            Toast.makeText(
                                context,
                                if (ok) "已保存到相册（Pictures/黄历）" else "保存失败，请检查存储权限",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = palette.ink) }
        },
    )
}

/** 新建/编辑安排弹窗（日期 + 事项 + 备注 + 可选提醒）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddPlanDialog(
    initialDate: String,
    initialActivity: String,
    activityLabels: List<String>,
    onSave: (date: String, activityLabel: String, note: String, reminderAt: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    val context = LocalContext.current
    var date by remember { mutableStateOf(initialDate) }
    var activity by remember { mutableStateOf(initialActivity.ifBlank { activityLabels.firstOrNull() ?: "事项" }) }
    var customActivity by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var reminderEnabled by remember { mutableStateOf(false) }
    val cal = remember {
        Calendar.getInstance().apply {
            val (y, m, d) = HuangliEngine.parseYmd(initialDate)
            set(y, m - 1, d, 9, 0, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_MONTH, 1)
        }
    }
    var reminderHour by remember { mutableStateOf(cal.get(Calendar.HOUR_OF_DAY)) }
    var reminderMinute by remember { mutableStateOf(cal.get(Calendar.MINUTE)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = { Text("新建安排", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, color = palette.inkDeep) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                // 日期选择
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.tint)
                        .clickable {
                            pickDate(context, date) { picked -> date = picked }
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.DateRange, contentDescription = null, tint = palette.ink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("日期：$date ${HuangliEngine.weekDayName(date)}", fontSize = 13.sp, color = palette.inkDeep)
                }
                Spacer(Modifier.height(10.dp))
                Text("事项类型", fontSize = 12.sp, color = palette.muted)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    activityLabels.forEach { label ->
                        HuangliChip(
                            text = label,
                            selected = activity == label && customActivity.isBlank(),
                            onClick = {
                                activity = label
                                customActivity = ""
                            },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = customActivity,
                    onValueChange = { customActivity = it },
                    singleLine = true,
                    label = { Text("自定义事项（选填）") },
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    maxLines = 3,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("设置本地提醒", fontSize = 13.sp, color = palette.inkDeep, fontWeight = FontWeight.Medium)
                        Text("到点通过系统通知提醒（需通知权限）", fontSize = 11.sp, color = palette.muted)
                    }
                    Switch(checked = reminderEnabled, onCheckedChange = { reminderEnabled = it })
                }
                if (reminderEnabled) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.tint)
                            .clickable {
                                TimePickerDialog(context, { _, h, m ->
                                    reminderHour = h
                                    reminderMinute = m
                                }, reminderHour, reminderMinute, true).show()
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "提醒时间：${String.format(Locale.US, "%02d:%02d", reminderHour, reminderMinute)}",
                            fontSize = 13.sp,
                            color = palette.inkDeep,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val finalActivity = customActivity.trim().ifBlank { activity }
                if (finalActivity.isBlank()) return@TextButton
                var reminderAt = 0L
                if (reminderEnabled) {
                    val (y, m, d) = HuangliEngine.parseYmd(date)
                    val c = Calendar.getInstance().apply {
                        clear()
                        set(y, m - 1, d, reminderHour, reminderMinute, 0)
                    }
                    reminderAt = c.timeInMillis
                    if (reminderAt <= System.currentTimeMillis()) {
                        Toast.makeText(context, "提醒时间已过，请调整日期或时间", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                }
                onSave(date, finalActivity, note.trim(), reminderAt)
            }) { Text("保存", color = palette.ink, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = palette.muted) }
        },
    )
}

/** 系统日期选择器（范围 1901-01-01 ~ 2100-12-31）。 */
fun pickDate(context: Context, initialYmd: String, onPick: (String) -> Unit) {
    val (y, m, d) = HuangliEngine.parseYmd(initialYmd)
    val dialog = DatePickerDialog(context, { _, yy, mm, dd ->
        onPick(HuangliEngine.formatYmd(yy, mm + 1, dd))
    }, y, m - 1, d)
    val minCal = Calendar.getInstance().apply { clear(); set(1901, 0, 1, 0, 0, 0) }
    val maxCal = Calendar.getInstance().apply { clear(); set(2100, 11, 31, 23, 59, 59) }
    dialog.datePicker.minDate = minCal.timeInMillis
    dialog.datePicker.maxDate = maxCal.timeInMillis
    dialog.show()
}

/** 空状态提示块。 */
@Composable
fun EmptyHint(text: String) {
    val palette = LocalHuangliPalette.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 13.sp, color = palette.muted, textAlign = TextAlign.Center)
    }
}
