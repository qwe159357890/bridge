package my.bridge.com.radio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import my.bridge.com.R

/**
 * 收音机管理底部面板。
 *
 * 集中承载优化项新增的高级能力：目录更新、自定义电台管理、M3U/PLS 导入导出、
 * 响度统一开关、清除搜索历史与源健康/测速缓存。
 *
 * @param state 页面状态
 * @param customStations 自定义电台列表
 * @param onCheckUpdate 检查目录更新回调
 * @param onToggleLoudness 切换响度统一回调
 * @param onClearSearchHistory 清除搜索历史回调
 * @param onClearSourceHealth 清除源健康缓存回调
 * @param onAddCustom 添加自定义电台回调
 * @param onEditCustom 编辑自定义电台回调
 * @param onDeleteCustom 删除自定义电台回调
 * @param onImportPlaylist 导入播放列表回调
 * @param onExportPlaylist 导出播放列表回调
 * @param onClose 关闭面板回调
 * @param modifier 修饰符
 */
@Composable
internal fun RadioManageSheet(
    state: RadioState,
    customStations: List<RadioStation>,
    onCheckUpdate: () -> Unit,
    onToggleLoudness: (Boolean) -> Unit,
    onClearSearchHistory: () -> Unit,
    onClearSourceHealth: () -> Unit,
    onAddCustom: () -> Unit,
    onEditCustom: (RadioStation) -> Unit,
    onDeleteCustom: (String) -> Unit,
    onImportPlaylist: () -> Unit,
    onExportPlaylist: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    RadioSheetContainer(modifier = modifier) {
        RadioSheetHeader(
            title = "收音机管理",
            sub = "目录来源：${state.catalogSource} · ${state.catalogCount} 台 · " +
                "更新于 ${state.catalogUpdatedAt.ifBlank { "未知" }}",
            onClose = onClose,
        )

        RadioManageSectionTitle("电台目录")
        RadioManageActionRow(
            title = "检查目录更新",
            sub = state.catalogMessage.ifBlank { "从服务器获取最新电台目录，失败自动保留当前目录" },
            actionLabel = if (state.catalogChecking) "检查中…" else "立即检查",
            enabled = !state.catalogChecking,
            onClick = onCheckUpdate,
        )

        RadioManageSectionTitle("自定义电台")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (customStations.isEmpty()) "还没有自定义电台" else "共 ${customStations.size} 台",
                modifier = Modifier.weight(1f),
                fontSize = 11.5.sp,
                color = Color(0xFF7B8BA1),
            )
            RadioSmallActionChip(label = "＋ 添加自定义电台", onClick = onAddCustom)
        }
        customStations.forEach { station ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFFBFDFF))
                    .border(1.dp, Color(0xFFE6EDF6), RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = station.name,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF1F3048),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${station.region} · ${station.category} · ${station.sources.size} 个流源",
                        fontSize = 10.5.sp,
                        color = Color(0xFF8191A6),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "编辑",
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onEditCustom(station) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    fontSize = 11.sp,
                    color = RadioColors.Brand,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "删除",
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onDeleteCustom(station.id) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    fontSize = 11.sp,
                    color = RadioColors.Red,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        RadioManageSectionTitle("导入导出")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioSmallActionChip(label = "导入 M3U/PLS", onClick = onImportPlaylist)
            RadioSmallActionChip(label = "导出 M3U", onClick = onExportPlaylist)
        }

        RadioManageSectionTitle("播放与搜索")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFFFBFDFF))
                .border(1.dp, Color(0xFFE6EDF6), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "响度统一",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF1F3048),
                )
                Text(
                    text = "自动平衡不同电台音量，默认开启",
                    fontSize = 10.5.sp,
                    color = Color(0xFF8191A6),
                )
            }
            Switch(
                checked = state.loudnessEnabled,
                onCheckedChange = onToggleLoudness,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioSmallActionChip(label = "清除搜索历史", onClick = onClearSearchHistory)
            RadioSmallActionChip(label = "清除测速与源健康缓存", onClick = onClearSourceHealth)
        }
        RadioSheetHint(
            "支持后台播放与通知栏/锁屏/耳机控制；如通知栏无控制按钮，请在系统设置中允许 Bridge 发送通知。",
        )
    }
}

// 渲染分组标题
/**
 * 管理面板分组标题
 *
 * @param text 标题文案
 */
@Composable
private fun RadioManageSectionTitle(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = RadioColors.Text,
    )
}

// 渲染操作行
/**
 * 管理面板操作行（标题/说明/右侧操作按钮）
 *
 * @param title 标题
 * @param sub 说明
 * @param actionLabel 操作按钮文案
 * @param enabled 是否可点击
 * @param onClick 点击回调
 */
@Composable
private fun RadioManageActionRow(
    title: String,
    sub: String,
    actionLabel: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFFBFDFF))
            .border(1.dp, Color(0xFFE6EDF6), RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF1F3048),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = sub,
                fontSize = 10.5.sp,
                lineHeight = 15.sp,
                color = Color(0xFF8191A6),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = actionLabel,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) RadioColors.Brand else Color(0xFF9AA9BC),
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * 自定义电台编辑表单草稿流源。
 *
 * @param label 流源名称
 * @param format 格式（HLS / MP3）
 * @param url 流地址
 */
private data class SourceDraft(
    val label: String,
    val format: String,
    val url: String,
)

// 渲染自定义电台编辑弹窗
/**
 * 自定义电台新增/编辑弹窗。
 *
 * @param existing 原电台（新增传 null）
 * @param regions 可选地区
 * @param categories 可选类别
 * @param onSave 保存回调（返回 true 表示成功，由调用方关闭弹窗）
 * @param onClose 关闭回调
 * @param modifier 修饰符
 */
@Composable
internal fun RadioCustomEditSheet(
    existing: RadioStation?,
    regions: List<String>,
    categories: List<String>,
    onSave: (String, String, String, List<RadioFreq>, List<RadioSource>) -> Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name ?: "") }
    var region by remember(existing?.id) { mutableStateOf(existing?.region ?: "其他") }
    var category by remember(existing?.id) { mutableStateOf(existing?.category ?: "其他") }
    var freqText by remember(existing?.id) {
        mutableStateOf(
            existing?.freqs?.joinToString(" ") { "${it.band} ${RadioCatalog.formatFreqValue(it)}" } ?: "",
        )
    }
    var sources by remember(existing?.id) {
        mutableStateOf(
            existing?.sources?.map { SourceDraft(it.label, it.format, it.url) }
                ?: listOf(SourceDraft("自定义源", "HLS", "")),
        )
    }
    RadioSheetContainer(modifier = modifier) {
        RadioSheetHeader(
            title = if (existing == null) "添加自定义电台" else "编辑自定义电台",
            sub = "填写台名与至少一个流源地址；支持 HLS / MP3 直播流",
            onClose = onClose,
        )
        RadioManageSectionTitle("电台名称")
        RadioInputField(
            value = name,
            placeholder = "例如：我的音乐台",
            onValueChange = { name = it },
        )
        RadioManageSectionTitle("频率（可选，如 FM 103.7 或 AM 990）")
        RadioInputField(
            value = freqText,
            placeholder = "留空表示无频率频道台",
            onValueChange = { freqText = it },
        )
        RadioManageSectionTitle("地区")
        RadioChipsRow(
            items = (regions + "其他").distinct().map { it to it },
            selected = region,
            onSelect = { region = it },
        )
        RadioManageSectionTitle("类别")
        RadioChipsRow(
            items = (categories + "其他").distinct().map { it to it },
            selected = category,
            onSelect = { category = it },
        )
        RadioManageSectionTitle("流源")
        sources.forEachIndexed { index, draft ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFFFBFDFF))
                    .border(1.dp, Color(0xFFE6EDF6), RoundedCornerShape(12.dp))
                    .padding(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RadioInputField(
                        value = draft.label,
                        placeholder = "流源名称",
                        modifier = Modifier.weight(1f),
                        onValueChange = { value ->
                            sources = sources.toMutableList().also { it[index] = draft.copy(label = value) }
                        },
                    )
                    RadioFormatToggle(
                        format = draft.format,
                        onSelect = { value ->
                            sources = sources.toMutableList().also { it[index] = draft.copy(format = value) }
                        },
                    )
                    if (sources.size > 1) {
                        Icon(
                            painter = painterResource(R.drawable.ic_radio_close),
                            contentDescription = "删除流源",
                            tint = RadioColors.Red,
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .clickable {
                                    sources = sources.filterIndexed { i, _ -> i != index }
                                },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                RadioInputField(
                    value = draft.url,
                    placeholder = "https://example.com/live.m3u8",
                    onValueChange = { value ->
                        sources = sources.toMutableList().also { it[index] = draft.copy(url = value) }
                    },
                )
            }
        }
        RadioSmallActionChip(
            label = "＋ 添加流源",
            onClick = { sources = sources + SourceDraft("备用源", "HLS", "") },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFF7FAFD))
                    .border(1.dp, Color(0xFFE0E9F3), RoundedCornerShape(14.dp))
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "取消",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF5A6B82),
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(RadioColors.Brand)
                    .clickable {
                        val freqs = parseCustomFreqs(freqText)
                        val validSources = sources.mapIndexed { i, draft ->
                            val url = draft.url.trim()
                            RadioSource(
                                label = draft.label.trim().ifBlank { "自定义源" },
                                format = draft.format,
                                bitrate = 0,
                                url = url,
                                tag = if (i == 0) "主源" else "备用",
                            )
                        }
                        if (onSave(name, region, category, freqs, validSources)) {
                            onClose()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "保存",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }
    }
}

// 渲染输入框
/**
 * 统一样式输入框（浅色圆角）
 *
 * @param value 当前值
 * @param placeholder 占位文案
 * @param modifier 修饰符
 * @param onValueChange 输入变化回调
 */
@Composable
private fun RadioInputField(
    value: String,
    placeholder: String,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(shape)
            .background(Color(0xFFFBFDFF))
            .border(1.dp, Color(0xFFE3EBF5), shape)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = TextStyle(fontSize = 12.5.sp, color = RadioColors.Text),
            cursorBrush = SolidColor(RadioColors.Brand),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            fontSize = 12.5.sp,
                            color = Color(0xFF9AA9BC),
                            maxLines = 1,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

// 渲染格式选择
/**
 * 流源格式二选一切换（HLS / MP3）
 *
 * @param format 当前格式
 * @param onSelect 选择回调
 */
@Composable
private fun RadioFormatToggle(format: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(Color(0xFFE8EEF7))
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf("HLS", "MP3").forEach { option ->
            val active = format.equals(option, ignoreCase = true)
            Box(
                modifier = Modifier
                    .height(26.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (active) Color.White else Color.Transparent)
                    .clickable { onSelect(option) }
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option,
                    fontSize = 10.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) RadioColors.Brand else Color(0xFF61728A),
                )
            }
        }
    }
}

// 解析自定义频率输入
/**
 * 解析形如「FM 103.7 AM 990」的频率输入
 *
 * @param text 输入文本
 * @return 频率列表
 */
private fun parseCustomFreqs(text: String): List<RadioFreq> {
    val result = ArrayList<RadioFreq>()
    Regex("(?i)FM\\s*(\\d{2,3}(?:\\.\\d+)?)").findAll(text).forEach { match ->
        match.groupValues.getOrNull(1)?.toDoubleOrNull()?.let { value ->
            if (value in 76.0..120.0) result.add(RadioFreq(RadioBands.FM, value))
        }
    }
    Regex("(?i)AM\\s*(\\d{2,4})").findAll(text).forEach { match ->
        match.groupValues.getOrNull(1)?.toIntOrNull()?.let { value ->
            if (value in 500..1800) result.add(RadioFreq(RadioBands.AM, value.toDouble()))
        }
    }
    return result.distinctBy { it.band to it.value }
}
