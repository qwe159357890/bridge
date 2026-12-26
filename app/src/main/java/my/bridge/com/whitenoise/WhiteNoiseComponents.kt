package my.bridge.com.whitenoise

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/** 页面主背景色（深蓝黑）。 */
val WhiteNoiseBg = Color(0xFF04050D)

/** 页面强调色（浅蓝）。 */
val WhiteNoiseAccent = Color(0xFF7AA2FF)

// 通用胶囊按钮
/**
 * 通用胶囊按钮（默认半透明白底，激活态使用强调色描边与底色）
 *
 * @param text 按钮文案
 * @param active 是否激活态
 * @param accent 激活态强调色
 * @param onClick 点击回调
 * @param modifier 外部修饰符
 */
@Composable
fun WhiteNoisePillButton(
    text: String,
    active: Boolean = false,
    accent: Color = WhiteNoiseAccent,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f))
            .border(
                1.dp,
                if (active) accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.10f),
                RoundedCornerShape(50),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
            color = if (active) Color.White else Color.White.copy(alpha = 0.78f),
            maxLines = 1,
        )
    }
}

// 顶栏
/**
 * 白噪音页顶栏：返回、标题「声境」与副标题、停止、清空、分享
 *
 * @param subtitle 副标题（场景/播放状态）
 * @param hasSounds 当前是否有已选声音（决定是否显示清空）
 * @param showStop 是否显示停止按钮（正在播放或设有定时时显示）
 * @param onStop 停止播放并取消定时回调
 * @param onClear 清空全部回调
 * @param onShare 分享当前混音回调
 * @param onBack 返回回调
 */
@Composable
fun WhiteNoiseTopBar(
    subtitle: String,
    hasSounds: Boolean,
    showStop: Boolean,
    onStop: () -> Unit,
    onClear: () -> Unit,
    onShare: () -> Unit,
    onBack: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Text("←", fontSize = 16.sp, color = Color.White, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "声境",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showStop) {
            WhiteNoisePillButton(
                text = "■ 停止",
                active = true,
                accent = Color(0xFFFF8A8A),
                onClick = onStop,
            )
            Spacer(Modifier.width(6.dp))
        }
        if (hasSounds) {
            WhiteNoisePillButton(text = "清空", onClick = onClear)
            Spacer(Modifier.width(6.dp))
        }
        WhiteNoisePillButton(text = "分享", onClick = onShare)
    }
}

// 底部控制栏
/**
 * 底部控制栏：静音、总音量滑块、漂移开关、定时按钮与倒计时
 *
 * @param volume 总音量（0~1）
 * @param muted 是否静音
 * @param drift 是否开启漂移
 * @param timerRemainingMs 定时剩余毫秒
 * @param hasTimer 是否设置了定时
 * @param onVolumeChange 音量变化回调
 * @param onToggleMute 静音切换回调
 * @param onToggleDrift 漂移切换回调
 * @param onTimerClick 点击定时按钮回调（打开定时选择）
 * @param onCancelTimer 取消定时回调
 */
@Composable
fun WhiteNoiseControlBar(
    volume: Float,
    muted: Boolean,
    drift: Boolean,
    timerRemainingMs: Long,
    hasTimer: Boolean,
    onVolumeChange: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleDrift: () -> Unit,
    onTimerClick: () -> Unit,
    onCancelTimer: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .clickable(onClick = onToggleMute),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (muted) "🔇" else "🔊", fontSize = 15.sp)
            }
            Slider(
                value = volume,
                onValueChange = onVolumeChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = WhiteNoiseAccent,
                    inactiveTrackColor = Color.White.copy(alpha = 0.18f),
                ),
            )
            Text(
                text = "${(volume * 100).toInt()}%",
                fontSize = 11.sp,
                color = Color.White.copy(alpha = if (muted) 0.4f else 0.75f),
                textAlign = TextAlign.End,
                modifier = Modifier.width(38.dp),
            )
            Spacer(Modifier.width(6.dp))
            WhiteNoisePillButton(text = "漂移", active = drift, onClick = onToggleDrift)
            Spacer(Modifier.width(6.dp))
            WhiteNoisePillButton(
                text = if (hasTimer) "⏱ ${WhiteNoiseController.formatRemaining(timerRemainingMs)}" else "定时",
                active = hasTimer,
                onClick = onTimerClick,
            )
        }
        if (hasTimer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 44.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${WhiteNoiseController.formatRemaining(timerRemainingMs)} 后渐隐停止",
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.5f),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "取消定时",
                    fontSize = 10.sp,
                    color = WhiteNoiseAccent,
                    modifier = Modifier.clickable(onClick = onCancelTimer),
                )
            }
        }
    }
}

// 声音库/场景面板
/**
 * 底部声音库与场景面板：标签切换、展开收起、场景卡片、16 声音分组网格、随机与存为场景
 *
 * @param state 当前界面状态
 * @param tab 当前标签（0 场景 / 1 声音）
 * @param expanded 是否展开内容区
 * @param accent 主题强调色
 * @param onTabChange 标签切换回调
 * @param onToggleExpanded 展开/收起切换回调
 * @param onSceneClick 点击场景回调
 * @param onDeleteScene 删除自定义场景回调
 * @param onSoundClick 点击声音加入/移除回调
 * @param onRandom 随机组合回调
 * @param onSaveScene 存为场景回调
 */
@Composable
fun WhiteNoiseLibraryPanel(
    state: WhiteNoiseState,
    tab: Int,
    expanded: Boolean,
    accent: Color,
    onTabChange: (Int) -> Unit,
    onToggleExpanded: () -> Unit,
    onSceneClick: (String) -> Unit,
    onDeleteScene: (String) -> Unit,
    onSoundClick: (String) -> Unit,
    onRandom: () -> Unit,
    onSaveScene: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(Color(0xFF0C1222))
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.07f),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WhiteNoisePillButton(
                text = "场景",
                active = tab == 0,
                accent = accent,
                onClick = { onTabChange(0) },
            )
            Spacer(Modifier.width(6.dp))
            WhiteNoisePillButton(
                text = "声音",
                active = tab == 1,
                accent = accent,
                onClick = { onTabChange(1) },
            )
            Spacer(Modifier.weight(1f))
            WhiteNoisePillButton(text = "随机", accent = accent, onClick = onRandom)
            Spacer(Modifier.width(6.dp))
            WhiteNoisePillButton(text = "存为场景", accent = accent, onClick = onSaveScene)
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggleExpanded),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (expanded) "▾" else "▴",
                    fontSize = 15.sp,
                    color = Color.White.copy(alpha = 0.7f),
                )
            }
        }
        if (!expanded) return@Column
        Spacer(Modifier.height(4.dp))
        if (tab == 0) {
            SceneRow(
                scenes = WhiteNoiseModels.presets + state.myScenes,
                selectedId = state.sceneId,
                accent = accent,
                onSceneClick = onSceneClick,
                onDeleteScene = onDeleteScene,
            )
        } else {
            SoundLibraryGrid(
                items = state.items,
                accent = accent,
                onSoundClick = onSoundClick,
            )
        }
    }
}

// 场景横向列表
/**
 * 场景卡片横向滚动列表（4 个预设 + 自定义场景）
 *
 * @param scenes 全部可切换场景
 * @param selectedId 当前选中场景标识
 * @param accent 主题强调色
 * @param onSceneClick 点击场景回调
 * @param onDeleteScene 删除自定义场景回调
 */
@Composable
private fun SceneRow(
    scenes: List<WhiteNoiseScene>,
    selectedId: String,
    accent: Color,
    onSceneClick: (String) -> Unit,
    onDeleteScene: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        scenes.forEach { scene ->
            SceneCard(
                scene = scene,
                selected = scene.id == selectedId || (scene.id == "random" && selectedId == "random"),
                accent = accent,
                onClick = { onSceneClick(scene.id) },
                onDelete = if (scene.builtIn) null else ({ onDeleteScene(scene.id) }),
            )
        }
        // 保底：无自定义场景时展示一张引导卡
        if (scenes.none { !it.builtIn }) {
            Box(
                modifier = Modifier
                    .width(124.dp)
                    .height(108.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.04f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "调好声场后\n点「存为场景」",
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.42f),
                    textAlign = TextAlign.Center,
                    lineHeight = 15.sp,
                )
            }
        }
    }
}

// 单个场景卡片
/**
 * 单个场景卡片（图标 + 名称 + 声音摘要，自定义场景右上角带删除）
 *
 * @param scene 场景
 * @param selected 是否当前选中
 * @param accent 主题强调色
 * @param onClick 点击回调
 * @param onDelete 删除回调（内置场景传 null 不显示删除）
 */
@Composable
private fun SceneCard(
    scene: WhiteNoiseScene,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val tint = scene.items.firstOrNull()?.let { WhiteNoiseModels.sound(it.id)?.color }
        ?.let { Color(it.toInt()) } ?: accent
    Box(
        modifier = Modifier
            .width(124.dp)
            .height(108.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        tint.copy(alpha = if (selected) 0.34f else 0.18f),
                        Color.White.copy(alpha = 0.045f),
                    ),
                ),
            )
            .border(
                1.dp,
                if (selected) accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.08f),
                RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(scene.emoji, fontSize = 15.sp)
                Spacer(Modifier.width(5.dp))
                Text(
                    text = scene.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = scene.subtitle,
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 14.sp,
            )
        }
        if (onDelete != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Text("×", fontSize = 13.sp, color = Color.White.copy(alpha = 0.78f))
            }
        }
    }
}

// 声音库分组网格
/**
 * 16 种声音分组网格（自然 / 居家 / 冥想 / 噪声），点击加入或移除
 *
 * @param items 当前声场声音列表
 * @param accent 主题强调色
 * @param onSoundClick 点击声音回调
 */
@Composable
private fun SoundLibraryGrid(
    items: List<MixItem>,
    accent: Color,
    onSoundClick: (String) -> Unit,
) {
    val selectedIds = remember(items) { items.map { it.id }.toSet() }
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = Modifier
            .fillMaxWidth()
            .height(236.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        WhiteNoiseGroup.entries.forEach { group ->
            val groupSounds = WhiteNoiseModels.sounds.filter { it.group == group }
            item(
                key = "header_${group.name}",
                span = { GridItemSpan(maxLineSpan) },
            ) {
                Text(
                    text = group.label,
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.42f),
                    modifier = Modifier.padding(top = 4.dp, bottom = 1.dp),
                )
            }
            items(groupSounds, key = { it.id }) { sound ->
                val selected = sound.id in selectedIds
                val color = Color(sound.color.toInt())
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSoundClick(sound.id) }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (selected) color.copy(alpha = 0.92f) else color.copy(alpha = 0.20f))
                            .border(
                                1.dp,
                                if (selected) Color.White.copy(alpha = 0.85f) else color.copy(alpha = 0.45f),
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(sound.emoji, fontSize = 15.sp)
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = sound.name,
                            fontSize = 10.sp,
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                        )
                        if (selected) {
                            Text(
                                text = " ✓",
                                fontSize = 9.sp,
                                color = accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

// 定时选择弹窗
/**
 * 定时关闭选择弹窗（15/30/45/60/90 分钟，已设置时可取消定时）
 *
 * @param hasTimer 当前是否已有定时
 * @param accent 主题强调色
 * @param onSelect 选择分钟数回调
 * @param onCancelTimer 取消定时回调
 * @param onDismiss 关闭弹窗回调
 */
@Composable
fun WhiteNoiseTimerDialog(
    hasTimer: Boolean,
    accent: Color,
    onSelect: (Int) -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(280.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF111827))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                .padding(18.dp),
        ) {
            Text("定时关闭", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Spacer(Modifier.height(2.dp))
            Text(
                text = "到点前 5 秒渐隐并自动停止播放",
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.5f),
            )
            Spacer(Modifier.height(12.dp))
            WhiteNoiseModels.TIMER_OPTIONS.forEach { minutes ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .clickable { onSelect(minutes) }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("$minutes 分钟", fontSize = 13.sp, color = Color.White)
                }
            }
            if (hasTimer) {
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFFF6B6B).copy(alpha = 0.16f))
                        .clickable(onClick = onCancelTimer)
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("取消定时", fontSize = 13.sp, color = Color(0xFFFF9A9A))
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onDismiss)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("关闭", fontSize = 12.sp, color = accent)
            }
        }
    }
}

// 保存场景弹窗
/**
 * 保存自定义场景输入弹窗（名称最多 16 字）
 *
 * @param accent 主题强调色
 * @param onConfirm 确认保存回调（参数为输入名称）
 * @param onDismiss 关闭弹窗回调
 */
@Composable
fun WhiteNoiseSaveSceneDialog(
    accent: Color,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(280.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF111827))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                .padding(18.dp),
        ) {
            Text("存为场景", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Spacer(Modifier.height(2.dp))
            Text(
                text = "最多 ${WhiteNoiseModels.MAX_MY_SCENES} 个自定义场景，名称最多 ${WhiteNoiseModels.MAX_SCENE_NAME} 字",
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.5f),
            )
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.07f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                if (name.isEmpty()) {
                    Text(
                        text = "给这个声场起个名字",
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.35f),
                    )
                }
                BasicTextField(
                    value = name,
                    onValueChange = { value ->
                        if (value.length <= WhiteNoiseModels.MAX_SCENE_NAME) name = value
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WhiteNoisePillButton(text = "取消", accent = accent, onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                WhiteNoisePillButton(
                    text = "保存",
                    active = name.isNotBlank(),
                    accent = accent,
                    onClick = { onConfirm(name) },
                )
            }
        }
    }
}

// 移除声音确认弹窗
/**
 * 长按光球后的移除确认弹窗（提示声音名称并提供取消/移除）
 *
 * @param soundName 声音中文名称
 * @param emoji 声音图标
 * @param accent 主题强调色
 * @param onConfirm 确认移除回调
 * @param onDismiss 关闭弹窗回调
 */
@Composable
fun WhiteNoiseDeleteConfirmDialog(
    soundName: String,
    emoji: String,
    accent: Color,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .width(272.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF111827))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                .padding(18.dp),
        ) {
            Text("移除声音", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(emoji, fontSize = 22.sp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "确定要把「$soundName」从声场移除吗？",
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.82f),
                    lineHeight = 19.sp,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WhiteNoisePillButton(text = "取消", accent = accent, onClick = onDismiss)
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFF6B6B).copy(alpha = 0.22f))
                        .border(1.dp, Color(0xFFFF6B6B).copy(alpha = 0.55f), RoundedCornerShape(50))
                        .clickable(onClick = onConfirm)
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "移除",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFFB4B4),
                    )
                }
            }
        }
    }
}

// 页面轻提示胶囊
/**
 * 页面底部轻提示胶囊
 *
 * @param message 提示文案
 * @param modifier 外部修饰符
 */
@Composable
fun WhiteNoiseToastPill(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0xE61A2236))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = message, fontSize = 12.sp, color = Color.White)
    }
}
