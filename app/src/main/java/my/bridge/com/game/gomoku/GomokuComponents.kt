package my.bridge.com.game.gomoku

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import my.bridge.com.game.GameOrientation

/** 五子棋页面背景色。 */
internal val GomokuBg = Color(0xFFF5F6F8)

/** 卡片白底。 */
internal val GomokuCard = Color.White

/** 卡片/分隔边框色。 */
internal val GomokuBorder = Color(0xFFE6E8EC)

/** 主强调蓝色。 */
internal val GomokuPrimary = Color(0xFF1A6EE8)

/** 主要文字色。 */
internal val GomokuTextPrimary = Color(0xFF1F2329)

/** 次要文字色。 */
internal val GomokuTextSecondary = Color(0xFF8A919F)

/** 危险/认输文字色。 */
internal val GomokuDanger = Color(0xFFD23A2A)

/** 成功/胜利绿色。 */
internal val GomokuSuccess = Color(0xFF1F9D55)

// 渲染执子圆点
/**
 * 绘制裁子颜色圆点（黑棋/白棋）
 *
 * @param player 执子方
 * @param sizeDp 直径（dp）
 */
@Composable
internal fun GomokuStoneDot(player: GomokuPlayer, sizeDp: Int = 22) {
    val isBlack = player == GomokuPlayer.BLACK
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .background(if (isBlack) Color(0xFF1C1C1E) else Color.White, CircleShape)
            .border(
                width = 1.dp,
                color = if (isBlack) Color(0xFF111111) else Color(0xFFBDBDBD),
                shape = CircleShape,
            ),
    )
}

// 渲染玩家/电脑对局信息卡
/**
 * 对局信息卡（电脑/玩家）
 *
 * @param name 展示名称（如「电脑 · 执黑」）
 * @param player 执子方
 * @param status 当前状态文案
 * @param timeText 用时文本（mm:ss）
 * @param active 是否当前行棋方（高亮描边）
 * @param isAi 是否为电脑侧（用于状态配色）
 * @param modifier 布局修饰符
 */
@Composable
internal fun GomokuPlayerCard(
    name: String,
    player: GomokuPlayer,
    status: String,
    timeText: String,
    active: Boolean,
    isAi: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = GomokuCard,
        border = BorderStroke(
            width = if (active) 1.6.dp else 1.dp,
            color = if (active) GomokuPrimary else GomokuBorder,
        ),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GomokuStoneDot(player = player, sizeDp = 20)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GomokuTextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = timeText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = GomokuTextSecondary,
                )
            }
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = status,
                    fontSize = 11.sp,
                    color = when {
                        active -> GomokuPrimary
                        isAi -> GomokuTextSecondary
                        else -> GomokuTextSecondary
                    },
                )
            }
        }
    }
}

// 渲染底部操作按钮
/**
 * 五子棋底部操作按钮
 *
 * @param label 按钮文字
 * @param enabled 是否可用
 * @param primary 是否主操作（蓝色填充）
 * @param danger 是否危险操作（红字）
 * @param icon 可选图标
 * @param onClick 点击回调
 * @param modifier 布局修饰符
 */
@Composable
internal fun GomokuActionButton(
    label: String,
    enabled: Boolean,
    primary: Boolean = false,
    danger: Boolean = false,
    icon: ImageVector? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (primary) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(42.dp),
            shape = RoundedCornerShape(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = GomokuPrimary,
                contentColor = Color.White,
                disabledContainerColor = Color(0xFFC9D8F0),
                disabledContentColor = Color.White.copy(alpha = 0.8f),
            ),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(3.dp))
            }
            Text(label, fontSize = 13.sp, maxLines = 1)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.height(42.dp),
            shape = RoundedCornerShape(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
            border = BorderStroke(1.dp, GomokuBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = Color.White,
                contentColor = if (danger) GomokuDanger else GomokuTextPrimary,
                disabledContentColor = Color(0xFFB8BCC4),
            ),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(3.dp))
            }
            Text(label, fontSize = 13.sp, maxLines = 1)
        }
    }
}

// 渲染规则说明弹窗
/**
 * 五子棋规则说明弹窗
 *
 * @param onDismiss 关闭回调
 */
@Composable
internal fun GomokuRulesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        titleContentColor = GomokuTextPrimary,
        textContentColor = GomokuTextPrimary,
        title = { Text("游戏规则", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RuleLine("黑方先行，双方轮流在 15 路棋盘交叉点落子，可在设置中选择执黑（先手）或执白（后手）。")
                RuleLine("横、竖、斜任意方向先连成五子的一方获胜；本局不设禁手，长连（超过五子）同样算胜。")
                RuleLine("悔棋会撤回到你上一次落子之前；分出胜负后不能再悔棋。")
                RuleLine("认输判负；中途主动新局不计战绩，悔棋不计负。")
                RuleLine("计分：每局按胜 / 负 / 和计入本地战绩，仅保存在本机。")
                RuleLine("AI：三档难度分别使用不同搜索深度与时间预算，困难档启用置换表与 VCF/VCT 威胁搜索。")
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("知道了", color = GomokuPrimary)
            }
        },
    )
}

// 渲染单条规则文字
/**
 * 规则弹窗单条说明文字
 *
 * @param text 说明文本
 */
@Composable
private fun RuleLine(text: String) {
    Text(
        text = "· $text",
        fontSize = 14.sp,
        lineHeight = 21.sp,
        color = GomokuTextPrimary,
    )
}

// 渲染二次确认弹窗
/**
 * 通用二次确认弹窗
 *
 * @param title 标题
 * @param message 正文
 * @param confirmText 确认按钮文字
 * @param dismissText 取消按钮文字
 * @param danger 确认按钮是否危险样式
 * @param onConfirm 确认回调
 * @param onDismiss 取消/关闭回调
 */
@Composable
internal fun GomokuConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    dismissText: String,
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        titleContentColor = GomokuTextPrimary,
        textContentColor = GomokuTextPrimary,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Text(
                text = message,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = GomokuTextPrimary,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmText,
                    color = if (danger) GomokuDanger else GomokuPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(dismissText, color = GomokuTextSecondary)
            }
        },
    )
}

// 渲染设置弹窗
/**
 * 五子棋设置弹窗
 *
 * 提供难度切换、执子切换、音效开关与重置战绩入口。
 *
 * @param state 当前界面状态
 * @param orientation 当前游戏屏幕方向设置
 * @param onDifficultyChange 难度切换回调
 * @param onColorChange 执子切换回调
 * @param onOrientationChange 屏幕方向切换回调
 * @param onToggleSound 音效开关回调
 * @param onResetStats 重置战绩回调（由页面负责弹二次确认）
 * @param onDismiss 关闭回调
 */
@Composable
internal fun GomokuSettingsDialog(
    state: GomokuUiState,
    orientation: GameOrientation,
    onDifficultyChange: (GomokuDifficulty) -> Unit,
    onColorChange: (GomokuPlayer) -> Unit,
    onOrientationChange: (GameOrientation) -> Unit,
    onToggleSound: () -> Unit,
    onResetStats: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        titleContentColor = GomokuTextPrimary,
        textContentColor = GomokuTextPrimary,
        title = { Text("对局设置", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // 难度选择
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("难度", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = GomokuTextSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GomokuDifficulty.entries.forEach { diff ->
                            SelectableOption(
                                title = diff.label,
                                subtitle = diff.description,
                                selected = state.difficulty == diff,
                                onClick = { onDifficultyChange(diff) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 执子选择
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("执子（切换后重新开局）", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = GomokuTextSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GomokuPlayer.entries.forEach { player ->
                            SelectableOption(
                                title = "执${player.label}",
                                subtitle = if (player == GomokuPlayer.BLACK) "先手" else "后手",
                                selected = state.humanPlayer == player,
                                onClick = { onColorChange(player) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 屏幕方向选择（游戏中心与五子棋共用）
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("屏幕方向（游戏中心与五子棋）", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = GomokuTextSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GameOrientation.entries.forEach { option ->
                            SelectableOption(
                                title = option.label,
                                subtitle = when (option) {
                                    GameOrientation.SYSTEM -> "自动旋转"
                                    GameOrientation.PORTRAIT -> "固定竖屏"
                                    GameOrientation.LANDSCAPE -> "固定横屏"
                                },
                                selected = orientation == option,
                                onClick = { onOrientationChange(option) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                // 音效开关
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("音效", fontSize = 14.sp, color = GomokuTextPrimary)
                        Text("落子与胜负提示音", fontSize = 11.sp, color = GomokuTextSecondary)
                    }
                    Switch(
                        checked = state.soundEnabled,
                        onCheckedChange = { onToggleSound() },
                    )
                }

                // 战绩与重置
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF7F8FA),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "本地战绩：胜 ${state.stats.wins} · 负 ${state.stats.losses} · 和 ${state.stats.draws}",
                            fontSize = 13.sp,
                            color = GomokuTextPrimary,
                        )
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = onResetStats,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) {
                            Text("重置战绩", fontSize = 13.sp, color = GomokuDanger)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成", color = GomokuPrimary, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

// 渲染可选项按钮
/**
 * 设置弹窗中的可选项卡片
 *
 * @param title 主标题
 * @param subtitle 副标题
 * @param selected 是否选中
 * @param onClick 点击回调
 * @param modifier 布局修饰符
 */
@Composable
private fun SelectableOption(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) Color(0xFFEAF1FB) else Color.White,
        border = BorderStroke(1.2.dp, if (selected) GomokuPrimary else GomokuBorder),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) GomokuPrimary else GomokuTextPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 10.sp,
                color = GomokuTextSecondary,
                maxLines = 1,
            )
        }
    }
}

// 渲染对局结束弹窗
/**
 * 对局结果弹窗
 *
 * @param state 当前界面状态（已终局）
 * @param onDismiss 查看棋盘/关闭回调
 * @param onRestart 再来一局回调
 */
@Composable
internal fun GomokuResultDialog(
    state: GomokuUiState,
    onDismiss: () -> Unit,
    onRestart: () -> Unit,
) {
    val title = when (state.result) {
        GomokuResult.HUMAN_WIN -> "胜 利"
        GomokuResult.AI_WIN -> "惜 败"
        GomokuResult.DRAW -> "和 棋"
        GomokuResult.NONE -> "对局结束"
    }
    val subtitle = when (state.result) {
        GomokuResult.HUMAN_WIN -> "五子连珠！共 ${state.moves.size} 手 · 难度 ${state.difficulty.label}"
        GomokuResult.AI_WIN -> if (state.resigned) {
            "你认输了 · 共 ${state.moves.size} 手"
        } else {
            "电脑五子连珠 · 共 ${state.moves.size} 手"
        }
        GomokuResult.DRAW -> "棋盘已下满 · 共 ${state.moves.size} 手"
        GomokuResult.NONE -> ""
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        titleContentColor = GomokuTextPrimary,
        textContentColor = GomokuTextPrimary,
        title = {
            Text(
                text = title,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = when (state.result) {
                    GomokuResult.HUMAN_WIN -> GomokuSuccess
                    GomokuResult.AI_WIN -> GomokuDanger
                    else -> GomokuTextPrimary
                },
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = subtitle,
                    fontSize = 14.sp,
                    color = GomokuTextPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "用时 ${state.humanTimeText} · 战绩 胜${state.stats.wins} 负${state.stats.losses} 和${state.stats.draws}",
                    fontSize = 12.sp,
                    color = GomokuTextSecondary,
                    textAlign = TextAlign.Center,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onRestart,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = GomokuPrimary),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("再来一局")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("看看棋盘", color = GomokuTextSecondary)
            }
        },
    )
}
