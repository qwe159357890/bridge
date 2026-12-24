package my.bridge.com.player

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 播放器页面顶部标题栏。
 *
 * 完全对齐参考项目的 PageTopBar：透明无底色、不额外画分隔线，标题 22sp、
 * 副标题 11sp 次级色，返回按钮占 48dp 触控区，右侧可挂图标动作。
 *
 * @param title 主标题
 * @param subtitle 副标题
 * @param onBack 返回回调，为 null 时不显示返回按钮
 * @param actions 右侧动作区
 */
@Composable
fun PlayerTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = PlayerPalette.TextPrimary,
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (onBack == null) 16.dp else 0.dp, end = 8.dp),
            ) {
                Text(
                    text = title,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = PlayerPalette.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        fontSize = 11.sp,
                        color = PlayerPalette.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

/**
 * 视频缩略图组件。
 *
 * 先展示柔和蓝白渐变占位与胶片图标，异步加载完成后淡出替换；串流条目没有本地缩略图时
 * 始终保留渐变与播放图标，与参考项目的占位风格一致。
 *
 * @param item 视频条目
 * @param modifier 外部尺寸修饰符
 * @param cornerRadius 圆角半径
 * @param showIcon 占位时是否显示图标
 */
@Composable
fun PlayerVideoThumb(
    item: PlayerVideoItem,
    modifier: Modifier = Modifier,
    cornerRadius: Int = 14,
    showIcon: Boolean = true,
) {
    val context = LocalContext.current
    var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(item.id, item.uri) {
        bitmap = PlayerThumbnails.load(context, item)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFFDCE8FF), Color(0xFFEEF4FF)),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else if (showIcon) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(PlayerPalette.PrimarySoftStrong, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (item.source == PlayerSource.STREAM) Icons.Rounded.PlayArrow else Icons.Rounded.Movie,
                    contentDescription = null,
                    tint = PlayerPalette.Primary,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/**
 * 文件夹宫格卡片。
 *
 * 参考项目首页的文件夹卡片：浅蓝圆角方块内放大号蓝色文件夹图标，下方居中显示
 * 文件夹名与视频数量，整卡可点击。
 *
 * @param group 文件夹分组
 * @param lastPlayed 是否是最近播放视频所在文件夹
 * @param onClick 点击回调
 */
@Composable
fun PlayerFolderCard(
    group: PlayerFolderGroup,
    lastPlayed: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.22f)
                .playerGlassCard(RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            // 参考项目首页：浅蓝玻璃卡片中间直接放一枚大号蓝色文件夹图标
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = PlayerPalette.IconTile,
                modifier = Modifier.size(54.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = group.name,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = if (lastPlayed) PlayerPalette.Primary else PlayerPalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "${group.videos.size} 个视频",
            fontSize = 11.sp,
            color = PlayerPalette.TextSecondary,
            maxLines = 1,
        )
    }
}

/**
 * 视频宫格卡片。
 *
 * 上方 16:9 缩略图，下方单行标题、时长与大小信息；有观看进度时底部显示细进度条。
 *
 * @param item 视频条目
 * @param progress 观看进度 0f~1f
 * @param onClick 点击回调
 */
@Composable
fun PlayerVideoGridCard(
    item: PlayerVideoItem,
    progress: Float,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .shadow(6.dp, RoundedCornerShape(16.dp), clip = false)
                .clip(RoundedCornerShape(16.dp)),
        ) {
            PlayerVideoThumb(item = item, modifier = Modifier.fillMaxSize(), cornerRadius = 16)
        }
        Spacer(Modifier.height(6.dp))
        // 与参考项目一致：宫格卡片标题固定单行居中，副标题只放时长，进度条居中收窄
        Text(
            text = item.title,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = PlayerPalette.TextPrimary,
            maxLines = 1,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (item.durationMs > 0L) PlayerFormats.formatDuration(item.durationMs) else "--:--",
            fontSize = 11.sp,
            color = PlayerPalette.TextSecondary,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .height(3.dp)
                .background(PlayerPalette.Primary.copy(alpha = 0.14f), RoundedCornerShape(2.dp)),
        ) {
            if (progress > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(PlayerPalette.Primary, RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

/**
 * 视频列表行卡片。
 *
 * 左侧 120×72 圆角缩略图，右侧标题最多两行、说明一行与观看进度。
 *
 * @param item 视频条目
 * @param progress 观看进度 0f~1f
 * @param onClick 点击回调
 */
@Composable
fun PlayerVideoListRow(
    item: PlayerVideoItem,
    progress: Float,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .playerGlassCard(RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 120.dp, height = 72.dp)) {
            PlayerVideoThumb(item = item, modifier = Modifier.fillMaxSize(), cornerRadius = 14)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Text(
                text = item.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = PlayerPalette.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    append(PlayerFormats.formatDuration(item.durationMs))
                    if (item.sizeBytes > 0L) append(" · ${PlayerFormats.formatSize(item.sizeBytes)}")
                    if (item.folderName.isNotBlank()) append(" · ${item.folderName}")
                },
                fontSize = 11.sp,
                color = PlayerPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (progress > 0f) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(PlayerPalette.Primary.copy(alpha = 0.14f), RoundedCornerShape(2.dp)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .height(3.dp)
                            .background(PlayerPalette.Primary, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
}

/**
 * 蓝色圆角悬浮添加按钮。
 *
 * 对齐参考项目右下角的玻璃悬浮按钮：浅蓝毛玻璃底、蓝色描边圆角方块、中间蓝色加号。
 *
 * @param onClick 点击回调
 * @param contentDescription 无障碍描述
 * @param modifier 位置修饰符
 */
@Composable
fun PlayerFab(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(56.dp)
            .shadow(10.dp, RoundedCornerShape(18.dp), clip = false, ambientColor = Color(0x332F6BFF), spotColor = Color(0x442F6BFF))
            .background(
                brush = Brush.verticalGradient(
                    listOf(Color(0xFFDCE9FF), Color(0xFFC7DBFF)),
                ),
                shape = RoundedCornerShape(18.dp),
            )
            .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = contentDescription,
            tint = PlayerPalette.Primary,
            modifier = Modifier.size(28.dp),
        )
    }
}

/**
 * 玻璃质感空状态。
 *
 * @param icon 图标
 * @param title 标题
 * @param message 补充说明
 * @param actionLabel 操作按钮文字
 * @param onAction 操作回调
 * @param modifier 外部修饰符
 */
@Composable
fun PlayerEmptyState(
    icon: ImageVector,
    title: String,
    message: String = "",
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .playerGlassCard(RoundedCornerShape(26.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = PlayerPalette.Primary,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = PlayerPalette.TextPrimary,
            textAlign = TextAlign.Center,
        )
        if (message.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                fontSize = 12.sp,
                color = PlayerPalette.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = PlayerPalette.Primary,
                    contentColor = Color.White,
                ),
            ) {
                Text(actionLabel, fontSize = 13.sp)
            }
        }
    }
}

/**
 * 玻璃底部/侧边面板。
 *
 * 竖屏为底部上滑卡片，横屏为右侧滑入侧栏；背景与参考项目一致为浅蓝毛玻璃，
 * 顶部有标题与关闭按钮，内容区可滚动（由调用方决定）。
 *
 * @param title 面板标题
 * @param subtitle 面板副标题
 * @param landscape 是否横屏布局
 * @param onClose 关闭回调
 * @param content 面板内容
 */
@Composable
fun PlayerGlassPanel(
    title: String,
    subtitle: String? = null,
    landscape: Boolean = false,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.38f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            ),
    ) {
        val shape = if (landscape) {
            RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)
        } else {
            RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        }
        Column(
            modifier = Modifier
                .then(
                    if (landscape) {
                        Modifier
                            .align(Alignment.CenterEnd)
                            .widthIn(max = 380.dp)
                            .fillMaxSize()
                    } else {
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    },
                )
                .background(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xF7FFFFFF), Color(0xEEF1F6FF)),
                    ),
                    shape = shape,
                )
                .border(1.dp, Color.White.copy(alpha = 0.9f), shape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .then(if (landscape) Modifier else Modifier.navigationBarsPadding())
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = PlayerPalette.TextPrimary,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            fontSize = 11.sp,
                            color = PlayerPalette.TextSecondary,
                        )
                    }
                }
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭面板",
                        tint = PlayerPalette.TextPrimary,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

/**
 * 玻璃弹窗容器。
 *
 * 统一用于新增串流、确认删除、关于等对话框，宽度在手机上留 24dp 边距、平板上限宽 420dp。
 *
 * @param onDismiss 关闭回调
 * @param content 弹窗内容
 */
@Composable
fun PlayerGlassDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PlayerPalette.Scrim)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                )
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .playerGlassCard(RoundedCornerShape(26.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    )
                    .padding(20.dp),
            ) {
                content()
            }
        }
    }
}

/**
 * 玻璃输入框。
 *
 * 用于串流地址名称与 URL 输入，浅蓝底、圆角 14dp、失去焦点时保留柔和边框。
 *
 * @param value 当前文本
 * @param onValueChange 文本变化回调
 * @param placeholder 占位文案
 * @param modifier 外部修饰符
 * @param keyboardType 键盘类型
 * @param singleLine 是否单行
 */
@Composable
fun PlayerGlassInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .background(PlayerPalette.PrimarySoft.copy(alpha = 0.72f), RoundedCornerShape(14.dp))
            .border(1.dp, Color.White.copy(alpha = 0.9f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        textStyle = TextStyle(
            color = PlayerPalette.TextPrimary,
            fontSize = 14.sp,
        ),
        singleLine = singleLine,
        cursorBrush = SolidColor(PlayerPalette.Primary),
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
        ),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        fontSize = 14.sp,
                        color = PlayerPalette.TextHint,
                    )
                }
                inner()
            }
        },
    )
}

/**
 * 弹窗底部主次按钮行。
 *
 * @param confirmText 主按钮文字
 * @param onConfirm 主按钮回调
 * @param dismissText 次按钮文字
 * @param onDismiss 次按钮回调
 * @param confirmEnabled 主按钮是否可用
 * @param danger 主按钮是否使用危险红色
 */
@Composable
fun PlayerDialogButtons(
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String = "取消",
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    danger: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onDismiss) {
            Text(dismissText, color = PlayerPalette.TextSecondary)
        }
        Spacer(Modifier.width(8.dp))
        Button(
            onClick = onConfirm,
            enabled = confirmEnabled,
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (danger) PlayerPalette.Danger else PlayerPalette.Primary,
                contentColor = Color.White,
                disabledContainerColor = PlayerPalette.Primary.copy(alpha = 0.35f),
                disabledContentColor = Color.White.copy(alpha = 0.8f),
            ),
        ) {
            Text(confirmText, fontSize = 14.sp)
        }
    }
}

/**
 * 小号圆角图标块。
 *
 * 用于「更多」页与设置页左侧的蓝色图标底座，复刻参考项目的卡片头。
 *
 * @param icon 图标
 * @param size 方块边长
 */
@Composable
fun PlayerIconTile(icon: ImageVector, size: Int = 42) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .background(PlayerPalette.IconTileSoft, RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = PlayerPalette.IconTile,
            modifier = Modifier.size((size * 0.54f).dp),
        )
    }
}

/**
 * 设置/更多页的右箭头图标按钮。
 *
 * @param onClick 点击回调
 */
@Composable
fun PlayerRowArrow(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = PlayerPalette.TextHint,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * 视频占位图标（占位符组件未加载时使用）。
 *
 * @param modifier 外部修饰符
 */
@Composable
fun PlayerMovieIcon(modifier: Modifier = Modifier) {
    Icon(
        imageVector = Icons.Rounded.Movie,
        contentDescription = null,
        tint = PlayerPalette.Primary,
        modifier = modifier,
    )
}
