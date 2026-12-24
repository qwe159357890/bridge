package my.bridge.com.carcontrol

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import my.bridge.com.R

/** 设置页主题色板项（名称 + 色球颜色） */
private data class CcThemeSwatch(val name: String, val color: Color)

/** 设置页主题色板数据（顺序、名称、颜色与原型一致） */
private val themeSwatches = listOf(
    CcThemeSwatch("极简夜", Color(0xFF4F7AF6)),
    CcThemeSwatch("噜噜", Color(0xFFED759B)),
    CcThemeSwatch("云朵机器人", Color(0xFF4999E9)),
    CcThemeSwatch("樱粉小猫", Color(0xFFE37E9D)),
    CcThemeSwatch("草地小牛", Color(0xFF60AB67)),
)

/**
 * 车控助手「设置」页（纯原生 Compose 复刻 HTML 原型）。
 *
 * 结构：磨砂头部胶囊 + 外观三行 + 连接方式 + 账号/车辆/更新 + 快捷切换色板 +
 * 自动化 + 智能提醒；所有行高 52dp、细分隔线与图标形状均按原型还原。
 */
@Composable
internal fun CarControlSettingsPage(
    selectedTheme: Int,
    onSelectTheme: (Int) -> Unit,
    onBack: () -> Unit,
    scrollState: ScrollState,
    showToast: (String) -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        CarControlBackground(page = CarControlTab.Settings)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 14.dp, end = 14.dp),
        ) {
            SettingsHeader(onBack = onBack)

            // 第一组：外观（无标题）
            SettingsGroup(modifier = Modifier.padding(top = 17.dp)) {
                SettingsRow(
                    iconRes = R.drawable.cc_ic_theme,
                    name = "主题",
                    value = "噜噜",
                    showDivider = true,
                    onClick = { showToast("主题：噜噜（原型演示）") },
                )
                SettingsRow(
                    iconRes = R.drawable.cc_ic_photo,
                    name = "自选背景",
                    value = "未设置",
                    showDivider = true,
                    onClick = { showToast("自选背景：未设置（原型演示）") },
                )
                SettingsRow(
                    iconRes = R.drawable.cc_ic_reset,
                    name = "恢复默认背景",
                    value = "长按也可",
                    showDivider = false,
                    onClick = { showToast("长按页面也可恢复默认背景") },
                )
            }

            // 第二组：连接方式
            SettingsGroup(
                title = "连接方式",
                modifier = Modifier.padding(top = 2.dp),
            ) {
                SettingsRow(
                    iconRes = R.drawable.cc_ic_pin_small,
                    name = "数据源",
                    value = "手机直连",
                    showDivider = true,
                    onClick = { showToast("数据源：手机直连") },
                )
                SettingsRow(
                    iconRes = R.drawable.cc_ic_check_badge,
                    name = "车控密码",
                    value = "••••56",
                    showDivider = false,
                    onClick = { showToast("车控密码（原型演示）") },
                )
            }

            // 第三组：账号管理 / 车辆信息 / 检查更新（无标题）
            SettingsGroup(modifier = Modifier.padding(top = 2.dp)) {
                SettingsRow(
                    iconRes = R.drawable.cc_ic_check_badge,
                    name = "账号管理",
                    value = "尾号 5206",
                    showDivider = true,
                    onClick = { showToast("账号管理（原型演示）") },
                )
                SettingsRow(
                    iconRes = R.drawable.cc_ic_pin_small,
                    name = "车辆信息",
                    value = "瑞虎 5x · 尾号 6500",
                    showDivider = true,
                    onClick = { showToast("车辆信息（原型演示）") },
                )
                SettingsRow(
                    iconRes = R.drawable.cc_ic_play_circle,
                    name = "检查更新",
                    value = "v1.1.0",
                    showDivider = false,
                    onClick = { showToast("当前已是最新版本 v1.1.0") },
                )
            }

            // 第四组：快捷切换（主题色板）
            SettingsGroup(
                title = "快捷切换",
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.Top,
                ) {
                    themeSwatches.forEachIndexed { index, swatch ->
                        SettingsThemeSwatchItem(
                            swatch = swatch,
                            selected = index == selectedTheme,
                            onClick = {
                                onSelectTheme(index)
                                showToast("已切换主题：${swatch.name}")
                            },
                        )
                    }
                }
            }

            // 第五组：自动化
            SettingsGroup(
                title = "自动化",
                modifier = Modifier.padding(top = 2.dp),
            ) {
                SettingsRow(
                    iconRes = R.drawable.cc_ic_reset,
                    name = "定时任务",
                    value = "未设置",
                    showDivider = false,
                    onClick = { showToast("定时任务：未设置（原型演示）") },
                )
            }

            // 第六组：智能提醒（该行无图标，文字与分组标题左对齐）
            SettingsGroup(
                title = "智能提醒",
                modifier = Modifier.padding(top = 2.dp),
            ) {
                SettingsRow(
                    iconRes = null,
                    name = "长时间没锁车",
                    value = "超 10 分钟提醒",
                    showDivider = false,
                    onClick = { showToast("长时间没锁车：超 10 分钟提醒") },
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

// 设置页顶部磨砂胶囊（返回 + 标题 + 版本副标题）
@Composable
private fun SettingsHeader(onBack: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .padding(top = 16.dp)
            .fillMaxWidth()
            .height(48.dp)
            .shadow(4.dp, shape)
            .background(Color.White.copy(alpha = 0.58f), shape)
            .border(1.dp, Color.White.copy(alpha = 0.65f), shape)
            .padding(start = 12.dp, end = 10.dp, top = 5.dp, bottom = 4.dp),
    ) {
        Row(
            modifier = Modifier.height(26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .pressClickable(scale = 0.9f, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.cc_ic_back),
                    contentDescription = "返回",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "设置",
                color = CcColors.TextDark,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(start = 13.dp),
            )
        }
        Text(
            text = "本机自用版 · v1.1.0",
            color = Color(0xFF9C8D92),
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            modifier = Modifier.offset(y = (-1).dp),
        )
    }
}

// 设置分组卡片（可选分组标题 + 半透明磨砂底 + 白色细描边）
@Composable
private fun SettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shadow(4.dp, shape)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.46f), shape)
            .border(1.dp, Color.White.copy(alpha = 0.62f), shape),
    ) {
        if (title != null) {
            Text(
                text = title,
                color = Color(0xFF35272E),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 15.sp,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 3.dp),
            )
        }
        content()
    }
}

// 设置单行（可选粉色线形图标 + 名称 + 右侧值 + 细箭头 + 行底分隔线）
@Composable
private fun SettingsRow(
    iconRes: Int?,
    name: String,
    value: String,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .pressClickable(scale = 1f, onClick = onClick)
                .padding(start = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (iconRes != null) {
                Box(
                    modifier = Modifier.size(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = name,
                color = Color(0xFF33262C),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value,
                color = Color(0xFF9D8D93),
                fontSize = 12.sp,
                lineHeight = 15.sp,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Icon(
                painter = painterResource(R.drawable.cc_ic_chev),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(width = 7.dp, height = 12.dp),
            )
        }
        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color(0x47E2BCC9)),
            )
        }
    }
}

// 主题色板球（选中态白隙 + 深色细环 + 白色对勾）
@Composable
private fun SettingsThemeSwatchItem(
    swatch: CcThemeSwatch,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(64.dp)
            .pressClickable(scale = 0.96f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(33.dp)
                .drawBehind {
                    if (selected) {
                        val r = size.minDimension / 2f
                        drawCircle(color = Color(0xFF5C3F47), radius = r + 3.6.dp.toPx())
                        drawCircle(color = Color.White, radius = r + 2.dp.toPx())
                    }
                }
                .background(swatch.color, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Text(
                    text = "✓",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 18.sp,
                )
            }
        }
        Text(
            text = swatch.name,
            color = Color(0xFF4B3F45),
            fontSize = 9.5.sp,
            lineHeight = 12.sp,
            modifier = Modifier.padding(top = 5.dp),
        )
    }
}
