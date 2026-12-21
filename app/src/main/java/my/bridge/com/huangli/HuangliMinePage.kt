package my.bridge.com.huangli

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 我的分区：我的安排（含本地提醒）、我的祈愿、我的收藏、偏好设置与关于。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MineTab(
    assets: HuangliAssets,
    selectedDate: String,
    today: String,
    plans: List<HuangliPlan>,
    lamps: List<HuangliLamp>,
    signFavs: List<HuangliSignFavorite>,
    dateFavs: List<HuangliDateFavorite>,
    themeKey: String,
    themeMode: String,
    region: String,
    seasonMotion: Boolean,
    largeFont: Boolean,
    onBackToPlan: (Pair<String, String>) -> Unit,
    onDeletePlan: (HuangliPlan) -> Unit,
    onToggleLampFulfilled: (HuangliLamp) -> Unit,
    onDeleteLamp: (HuangliLamp) -> Unit,
    onRemoveSignFav: (HuangliSignFavorite) -> Unit,
    onRemoveDateFav: (HuangliDateFavorite) -> Unit,
    onOpenDate: (String) -> Unit,
    onThemeChange: (String) -> Unit,
    onThemeSeasonal: () -> Unit,
    onRegionChange: (String) -> Unit,
    onSeasonMotionChange: (Boolean) -> Unit,
    onLargeFontChange: (Boolean) -> Unit,
    onClearRecords: () -> Unit,
    onOpenThemeDialog: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    var confirmClear by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        // 概览卡
        val shape = RoundedCornerShape(22.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.horizontalGradient(listOf(palette.ink, palette.inkDeep)))
                .padding(16.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "我的黄历",
                            fontSize = 20.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.onInk,
                        )
                        Spacer(Modifier.height(2.dp))
                        val themeLabel = if (themeMode == "seasonal") "随节气自动配色" else HuangliThemes.byKey(themeKey).label
                        Text("当前主题：$themeLabel", fontSize = 12.sp, color = palette.onInk.copy(alpha = 0.82f))
                    }
                    SoftActionButton(
                        text = "主题配色",
                        onClick = onOpenThemeDialog,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    MineStat("我的安排", plans.size.toString())
                    MineStat("祈愿灯", lamps.size.toString())
                    MineStat("收藏签文", signFavs.size.toString())
                    MineStat("收藏日期", dateFavs.size.toString())
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 我的安排
        HuangliCard {
            SectionHeader(
                title = "我的安排",
                subtitle = "共 ${plans.size} 条 · 仅保存在本机",
                trailing = {
                    SoftActionButton(
                        text = "新建安排",
                        icon = Icons.Filled.Add,
                        onClick = { onBackToPlan(selectedDate.ifBlank { today } to "") },
                    )
                },
            )
            Spacer(Modifier.height(8.dp))
            if (plans.isEmpty()) {
                EmptyHint("还没有安排。可从择日结果或日历中添加重要事项，并可设置本地提醒。")
            } else {
                plans.forEach { plan ->
                    val (y, m, d) = HuangliEngine.parseYmd(plan.date)
                    val shapeRow = RoundedCornerShape(14.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(shapeRow)
                            .background(palette.paper)
                            .border(1.dp, palette.line, shapeRow)
                            .clickable { onOpenDate(plan.date) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .width(46.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.tint)
                                .padding(vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("${m}月", fontSize = 9.sp, color = palette.muted)
                            Text(
                                d.toString().padStart(2, '0'),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Serif,
                                color = palette.inkDeep,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                plan.activityLabel,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.inkDeep,
                            )
                            Text(
                                "${plan.date} ${HuangliEngine.weekDayName(plan.date)}" +
                                    if (plan.note.isNotBlank()) " · ${plan.note}" else "",
                                fontSize = 11.sp,
                                color = palette.muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (plan.reminderAt > 0) {
                                val fmt = remember(plan.reminderAt) {
                                    SimpleDateFormat("MM月dd日 HH:mm", Locale.US).format(Date(plan.reminderAt))
                                }
                                Text(
                                    "提醒：$fmt",
                                    fontSize = 11.sp,
                                    color = palette.gold,
                                    fontWeight = FontWeight.Medium,
                                )
                            } else {
                                Text("未设置提醒", fontSize = 11.sp, color = palette.muted)
                            }
                        }
                        SoftActionButton(text = "删除", onClick = { onDeletePlan(plan) })
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 我的祈愿
        HuangliCard {
            SectionHeader(title = "我的祈愿", subtitle = "共 ${lamps.size} 盏灯")
            Spacer(Modifier.height(8.dp))
            if (lamps.isEmpty()) {
                EmptyHint("还没有祈愿灯。可在「生活 → 祈愿与签语」点一盏灯。")
            } else {
                lamps.forEach { lamp ->
                    val info = assets.ritual.lamps.firstOrNull { it.id == lamp.type }
                    val dateText = remember(lamp.createdAt) {
                        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(lamp.createdAt))
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.paper)
                            .border(1.dp, palette.line, RoundedCornerShape(14.dp))
                            .padding(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when (lamp.type) {
                                    "peace" -> "🕯️"
                                    "career" -> "🌟"
                                    else -> "🏮"
                                },
                                fontSize = 18.sp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    info?.label ?: "祈愿灯",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.inkDeep,
                                )
                                Text(
                                    "$dateText · ${if (lamp.fulfilled) "已还愿" else "祈愿中"}",
                                    fontSize = 10.sp,
                                    color = if (lamp.fulfilled) palette.gold else palette.good,
                                )
                            }
                            SoftActionButton(
                                text = if (lamp.fulfilled) "恢复" else "还愿",
                                onClick = { onToggleLampFulfilled(lamp) },
                            )
                            Spacer(Modifier.width(6.dp))
                            SoftActionButton(text = "删除", onClick = { onDeleteLamp(lamp) })
                        }
                        if (lamp.wish.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text("「${lamp.wish}」", fontSize = 13.sp, color = palette.inkDeep, lineHeight = 19.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 我的收藏
        HuangliCard {
            SectionHeader(title = "我的收藏", subtitle = "收藏的签文与日期")
            Spacer(Modifier.height(8.dp))
            if (signFavs.isEmpty() && dateFavs.isEmpty()) {
                EmptyHint("还没有收藏。抽签时可收藏签文，日历中可收藏日期。")
            } else {
                if (signFavs.isNotEmpty()) {
                    Text("签文（${signFavs.size}）", fontSize = 12.sp, color = palette.muted, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    signFavs.forEach { fav ->
                        val sign = assets.ritual.signs.firstOrNull { it.id == fav.signId } ?: return@forEach
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.paper)
                                .border(1.dp, palette.line, RoundedCornerShape(14.dp))
                                .padding(10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "第${sign.number}签 · ${sign.name}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.inkDeep,
                                    )
                                    Text(
                                        sign.verse.joinToString("，"),
                                        fontSize = 11.sp,
                                        color = palette.muted,
                                        fontFamily = FontFamily.Serif,
                                    )
                                }
                                SoftActionButton(text = "移除", onClick = { onRemoveSignFav(fav) })
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(sign.meaning, fontSize = 11.sp, color = palette.ink, lineHeight = 17.sp)
                        }
                    }
                }
                if (dateFavs.isNotEmpty()) {
                    Text("日期（${dateFavs.size}）", fontSize = 12.sp, color = palette.muted, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    dateFavs.forEach { fav ->
                        val (y, m, d) = HuangliEngine.parseYmd(fav.date)
                        val lunar = remember(fav.date) { HuangliEngine.solarToLunar(y, m, d) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.paper)
                                .border(1.dp, palette.line, RoundedCornerShape(14.dp))
                                .clickable { onOpenDate(fav.date) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${fav.date} ${HuangliEngine.weekDayName(fav.date)}",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.inkDeep,
                                )
                                Text(
                                    lunar?.lunarText ?: "",
                                    fontSize = 11.sp,
                                    color = palette.muted,
                                )
                            }
                            SoftActionButton(text = "移除", onClick = { onRemoveDateFav(fav) })
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        // 偏好设置
        HuangliCard {
            SectionHeader(title = "偏好设置", subtitle = "主题 · 地区 · 字号与动效")
            Spacer(Modifier.height(8.dp))
            // 主题
            SettingRow(
                title = "主题配色",
                desc = "当前：${if (themeMode == "seasonal") "随节气自动配色" else HuangliThemes.byKey(themeKey).label}",
                onClick = onOpenThemeDialog,
            )
            Spacer(Modifier.height(8.dp))
            // 地区
            Text("假期地区", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.inkDeep)
            Spacer(Modifier.height(2.dp))
            Text("影响节假日名称、休/班角标与「节气与节日」中的假期列表", fontSize = 11.sp, color = palette.muted)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("CN" to "内地", "HK" to "香港", "TW" to "台湾").forEach { (code, label) ->
                    HuangliChip(
                        text = label,
                        selected = region == code,
                        onClick = { onRegionChange(code) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            // 节气动效
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("节气动效", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.inkDeep)
                    Text("首页主视觉的云雾与季节粒子轻动效", fontSize = 11.sp, color = palette.muted)
                }
                Switch(checked = seasonMotion, onCheckedChange = onSeasonMotionChange)
            }
            Spacer(Modifier.height(6.dp))
            // 大字模式
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("大字模式", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.inkDeep)
                    Text("整体字号放大 12%，方便长辈阅读", fontSize = 11.sp, color = palette.muted)
                }
                Switch(checked = largeFont, onCheckedChange = onLargeFontChange)
            }
            Spacer(Modifier.height(12.dp))
            SoftActionButton(
                text = "清空我的记录（安排/祈愿/收藏/梦境）",
                modifier = Modifier.fillMaxWidth(),
                onClick = { confirmClear = true },
            )
        }
        Spacer(Modifier.height(12.dp))

        // 关于
        HuangliCard {
            SectionHeader(title = "关于黄历", subtitle = "数据来源与免责声明")
            Spacer(Modifier.height(8.dp))
            Text(
                "历法计算：开源库 lunar-java（6tail，MIT 许可），支持公农历、干支、节气、宜忌、神煞、时辰、八字等传统历法推算。\n" +
                    "参考应用：黄历查查 0.7.0 的功能布局与本地数据（术语词典、节气说明、时辰养生、签文与节假日表）。\n" +
                    "本功能完全离线可用，仅「天气与穿衣」「择日天气参考」需要联网获取和风天气。",
                fontSize = 12.sp,
                color = palette.ink,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "所有黄历、宜忌、择日、生肖、穿衣与梦境解读内容均为传统民俗文化参考，仅供娱乐与自我觉察，不构成预测、医疗或投资建议。",
                fontSize = 11.sp,
                color = palette.muted,
                lineHeight = 17.sp,
            )
        }
        Spacer(Modifier.height(22.dp))
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = palette.card,
            title = { Text("清空我的记录？", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, color = palette.inkDeep) },
            text = { Text("将清空我的安排、祈愿灯、收藏签文/日期与梦境手记，主题与地区偏好会保留。删除后无法恢复。", fontSize = 13.sp, color = palette.ink) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClearRecords()
                }) { Text("确认清空", color = palette.bad, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("取消", color = palette.muted) }
            },
        )
    }
}

/** 概览统计块。 */
@Composable
private fun MineStat(label: String, value: String) {
    val palette = LocalHuangliPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value,
            fontSize = 20.sp,
            fontFamily = FontFamily.Serif,
            fontWeight = FontWeight.Bold,
            color = palette.onInk,
        )
        Text(label, fontSize = 10.sp, color = palette.onInk.copy(alpha = 0.78f))
    }
}

/** 设置行（可点击）。 */
@Composable
private fun SettingRow(title: String, desc: String, onClick: () -> Unit) {
    val palette = LocalHuangliPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.paper)
            .border(1.dp, palette.line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = palette.inkDeep)
            Text(desc, fontSize = 11.sp, color = palette.muted)
        }
        Text("更改 →", fontSize = 12.sp, color = palette.ink, fontWeight = FontWeight.Medium)
    }
}
