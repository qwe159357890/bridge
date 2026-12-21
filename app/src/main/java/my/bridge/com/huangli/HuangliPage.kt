package my.bridge.com.huangli

import android.Manifest
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import my.bridge.com.query.QueryPrefs
import my.bridge.com.query.WeatherApi
import java.util.UUID

/** 黄历页顶层状态（项目惯例：状态驱动覆盖层）。 */
object HuangliUiState {
    var showPage by mutableStateOf(false)
    var initialTab by mutableStateOf("home")
    var pendingDate by mutableStateOf<String?>(null)
}

/** 黄历天气状态（今日穿衣 + 择日天气参考共用）。 */
data class HuangliWeatherState(
    val loading: Boolean = true,
    val cityName: String = "",
    val now: WeatherApi.NowWeather? = null,
    val daily: List<WeatherApi.DailyWeather> = emptyList(),
    val error: String? = null,
)

/** 海报预览数据。 */
data class PosterPreviewData(val title: String, val bitmap: Bitmap, val fileName: String)

/** 五行对应展示色（八字/五行标识用）。 */
fun elementColor(element: String): Color = when (element) {
    "木" -> Color(0xFF2F7D55)
    "火" -> Color(0xFFC0443E)
    "土" -> Color(0xFFA67C2E)
    "金" -> Color(0xFF7F8794)
    "水" -> Color(0xFF2E6DA4)
    else -> Color(0xFF6B7280)
}

/** 根据实时天气与当日温差给出穿衣/带伞建议。 */
fun clothingAdvice(weather: HuangliWeatherState): String {
    val nowTemp = weather.now?.temp?.toIntOrNull()
    val day = weather.daily.firstOrNull()
    val max = day?.tempMax?.toIntOrNull()
    val min = day?.tempMin?.toIntOrNull()
    val base = nowTemp ?: max ?: min
    val cloth = when {
        base == null -> "天气数据暂缺，按早晚体感增减衣物。"
        base <= 0 -> "气温很低，建议羽绒服、厚棉服，注意帽子围巾保暖。"
        base <= 10 -> "偏冷，建议厚外套、毛衣或薄羽绒，早晚注意保暖。"
        base <= 17 -> "微凉，建议外套搭配长袖或薄毛衣。"
        base <= 24 -> "舒适，建议长袖衬衫或薄外套，早晚可加一件。"
        base <= 30 -> "偏暖，建议短袖、薄长裤或裙装，注意透气。"
        else -> "炎热，建议清凉透气衣物，注意防晒与补水。"
    }
    val tips = StringBuilder(cloth)
    if (max != null && min != null && max - min >= 10) {
        tips.append(" 昼夜温差约${max - min}℃，早晚记得添衣。")
    }
    val text = (day?.textDay ?: weather.now?.text ?: "")
    val precip = day?.precip?.toDoubleOrNull() ?: 0.0
    val rainy = text.contains("雨") || text.contains("雪") || text.contains("雷") || precip > 0.1
    tips.append(if (rainy) " 今日有降水可能，出门记得带伞。" else " 降水概率低，出行较方便。")
    return tips.toString()
}

/**
 * 「黄历」页（v0.3.088，参考 huangli-0.7.0 黄历查查并原生重绘）。
 *
 * 底部五个分区：首页（今日黄历）/ 日历（万年历）/ 择日 / 生活（穿衣、节气、祈愿抽签、
 * 日期工具、术语百科、时辰养生、梦境手记）/ 我的（安排、祈愿、收藏、偏好设置）。
 * 历法计算基于开源库 lunar-java（6tail / MIT），数据全部本地离线可用，仅天气需联网。
 */
@Composable
fun HuangliPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 静态数据懒加载
    var assets by remember { mutableStateOf<HuangliAssets?>(null) }
    LaunchedEffect(Unit) {
        assets = HuangliData.loadAll(context)
    }

    // 偏好状态
    var themeKey by remember { mutableStateOf(HuangliPrefs.themeKey(context)) }
    var themeMode by remember { mutableStateOf(HuangliPrefs.themeMode(context)) }
    var region by remember { mutableStateOf(HuangliPrefs.region(context)) }
    var seasonMotion by remember { mutableStateOf(HuangliPrefs.seasonMotion(context)) }
    var largeFont by remember { mutableStateOf(HuangliPrefs.largeFont(context)) }
    var showThemeDialog by remember { mutableStateOf(false) }

    // 我的记录状态
    var plans by remember { mutableStateOf(HuangliPrefs.loadPlans(context)) }
    var lamps by remember { mutableStateOf(HuangliPrefs.loadLamps(context)) }
    var signFavs by remember { mutableStateOf(HuangliPrefs.loadSignFavorites(context)) }
    var dateFavs by remember { mutableStateOf(HuangliPrefs.loadDateFavorites(context)) }
    var dreams by remember { mutableStateOf(HuangliPrefs.loadDreams(context)) }

    // 页面导航状态
    val today = remember { HuangliEngine.todayYmd() }
    var tab by rememberSaveable { mutableStateOf(HuangliUiState.initialTab.ifBlank { "home" }) }
    var selectedDate by rememberSaveable { mutableStateOf(HuangliUiState.pendingDate ?: today) }
    var subPage by rememberSaveable { mutableStateOf<String?>(null) }
    var planDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var posterPreview by remember { mutableStateOf<PosterPreviewData?>(null) }
    var showCityPicker by remember { mutableStateOf(false) }

    // 主题配色（手动固定或随节气）
    val todaySeason = remember(today) { HuangliEngine.seasonOfYmd(today) }
    val palette = if (themeMode == "seasonal") HuangliThemes.bySeason(todaySeason) else HuangliThemes.byKey(themeKey)

    // 天气（今日穿衣 + 择日参考共用）
    var weatherCity by remember { mutableStateOf(QueryPrefs.weatherCity(context).ifBlank { WeatherApi.DEFAULT_CITY }) }
    var weather by remember { mutableStateOf(HuangliWeatherState(cityName = weatherCity)) }
    var weatherToken by remember { mutableIntStateOf(0) }
    LaunchedEffect(weatherCity, weatherToken) {
        weather = HuangliWeatherState(loading = true, cityName = weatherCity)
        weather = withContext(Dispatchers.IO) {
            runCatching {
                val ci = WeatherApi.lookupCity(weatherCity)
                    ?: return@runCatching HuangliWeatherState(loading = false, error = "未找到城市「$weatherCity」")
                val now = WeatherApi.fetchNow(ci.id)
                val daily = WeatherApi.fetchDaily(ci.id, 15).list
                HuangliWeatherState(
                    loading = false,
                    cityName = ci.name.ifBlank { weatherCity },
                    now = now,
                    daily = daily,
                    error = if (now == null && daily.isEmpty()) "天气数据获取失败，请稍后重试" else null,
                )
            }.getOrElse {
                HuangliWeatherState(loading = false, cityName = weatherCity, error = "天气暂不可用：${it.message ?: "网络异常"}")
            }
        }
    }

    // 通知权限申请（保存带提醒的安排时触发）
    var pendingPlanAction by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        pendingPlanAction?.invoke(granted)
        pendingPlanAction = null
    }

    /** 保存安排（内部方法：写偏好 + 可选调度提醒）。 */
    fun savePlanInternal(date: String, activityLabel: String, note: String, reminderAt: Long, reminderAllowed: Boolean) {
        val id = UUID.randomUUID().toString()
        val notifyId = 4000 + ((System.currentTimeMillis() / 1000) % 50000).toInt()
        val effectiveReminder = if (reminderAllowed) reminderAt else 0L
        val plan = HuangliPlan(
            id = id,
            date = date,
            activityLabel = activityLabel,
            note = note,
            reminderAt = effectiveReminder,
            notificationId = notifyId,
            createdAt = System.currentTimeMillis(),
        )
        val updated = (plans + plan).sortedWith(compareBy<HuangliPlan> { it.date }.thenBy { it.reminderAt })
        plans = updated
        HuangliPrefs.savePlans(context, updated)
        if (effectiveReminder > 0) {
            val body = "$date ${HuangliEngine.weekDayName(date)} · $activityLabel" + if (note.isNotBlank()) "：$note" else ""
            HuangliReminderScheduler.schedule(context, notifyId, effectiveReminder, "黄历安排提醒", body)
            Toast.makeText(context, "安排已保存，将在提醒时间通知你", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(
                context,
                if (reminderAt > 0) "安排已保存（未授予通知权限，未设置提醒）" else "安排已保存",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    /** 请求通知权限并保存安排。 */
    fun requestSavePlan(date: String, activityLabel: String, note: String, reminderAt: Long) {
        if (reminderAt > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !HuangliReminderScheduler.hasNotificationPermission(context)
        ) {
            pendingPlanAction = { granted ->
                savePlanInternal(date, activityLabel, note, reminderAt, granted)
            }
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            savePlanInternal(date, activityLabel, note, reminderAt, true)
        }
    }

    /** 删除安排（同时取消提醒）。 */
    fun deletePlan(plan: HuangliPlan) {
        if (plan.reminderAt > 0) HuangliReminderScheduler.cancel(context, plan.notificationId)
        val updated = plans.filterNot { it.id == plan.id }
        plans = updated
        HuangliPrefs.savePlans(context, updated)
    }

    /** 切换收藏日期。 */
    fun toggleDateFavorite(ymd: String) {
        val exists = dateFavs.any { it.date == ymd }
        val updated = if (exists) {
            dateFavs.filterNot { it.date == ymd }
        } else {
            listOf(HuangliDateFavorite(ymd, System.currentTimeMillis())) + dateFavs
        }
        dateFavs = updated
        HuangliPrefs.saveDateFavorites(context, updated)
        Toast.makeText(context, if (exists) "已取消收藏" else "已收藏 $ymd", Toast.LENGTH_SHORT).show()
    }

    /** 切换收藏签文。 */
    fun toggleSignFavorite(signId: String) {
        val exists = signFavs.any { it.signId == signId }
        val updated = if (exists) {
            signFavs.filterNot { it.signId == signId }
        } else {
            listOf(HuangliSignFavorite(signId, System.currentTimeMillis())) + signFavs
        }
        signFavs = updated
        HuangliPrefs.saveSignFavorites(context, updated)
        Toast.makeText(context, if (exists) "已取消收藏" else "已收藏这支签", Toast.LENGTH_SHORT).show()
    }

    /** 生成并预览每日日签海报。 */
    fun showDayPoster(ymd: String) {
        val loaded = assets ?: return
        scope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                val (y, m, dd) = HuangliEngine.parseYmd(ymd)
                val d = HuangliEngine.buildDay(loaded, region, y, m, dd, HuangliEngine.currentHour())
                HuangliPoster.renderDayPoster(d, palette)
            }
            posterPreview = PosterPreviewData("分享日签", bitmap, HuangliPoster.posterFileName("huangli_day_${ymd}"))
        }
    }

    // 返回键：子页 → 返回当前分区；非首页分区 → 回首页；首页 → 关闭黄历页
    BackHandler {
        when {
            subPage != null -> subPage = null
            tab != "home" -> tab = "home"
            else -> HuangliUiState.showPage = false
        }
    }

    // 大字模式通过调整字体缩放系数实现，不改变布局尺寸
    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density,
        fontScale = if (largeFont) baseDensity.fontScale * 1.12f else baseDensity.fontScale,
    )

    CompositionLocalProvider(
        LocalHuangliPalette provides palette,
        LocalDensity provides scaledDensity,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.paper),
        ) {
            val loaded = assets
            if (loaded == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = palette.ink, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("正在加载黄历…", fontSize = 13.sp, color = palette.muted)
                    }
                }
            } else {
                val (sy, sm, sd) = HuangliEngine.parseYmd(selectedDate)
                val day = remember(selectedDate, region, loaded, palette.key) {
                    HuangliEngine.buildDay(loaded, region, sy, sm, sd, HuangliEngine.currentHour())
                }
                if (subPage != null) {
                    HuangliSubPage(
                        key = subPage ?: "riqian",
                        assets = loaded,
                        day = day,
                        selectedDate = selectedDate,
                        region = region,
                        today = today,
                        weather = weather,
                        weatherCity = weatherCity,
                        plans = plans,
                        lamps = lamps,
                        signFavs = signFavs,
                        dateFavs = dateFavs,
                        dreams = dreams,
                        palette = palette,
                        onBack = { subPage = null },
                        onSelectDate = { selectedDate = it },
                        onOpenDay = { ymd ->
                            selectedDate = ymd
                            subPage = null
                            tab = "home"
                        },
                        onOpenSub = { subPage = it },
                        onRetryWeather = { weatherToken++ },
                        onChangeCity = { showCityPicker = true },
                        onPreviewPoster = { posterPreview = it },
                        onToggleSignFav = { toggleSignFavorite(it) },
                        onAddLamp = { type, wish ->
                            val lamp = HuangliLamp(
                                id = UUID.randomUUID().toString(),
                                type = type,
                                wish = wish,
                                createdAt = System.currentTimeMillis(),
                                fulfilled = false,
                            )
                            val updated = listOf(lamp) + lamps
                            lamps = updated
                            HuangliPrefs.saveLamps(context, updated)
                        },
                        onToggleLampFulfilled = { lamp ->
                            val updated = lamps.map {
                                if (it.id == lamp.id) it.copy(fulfilled = !it.fulfilled) else it
                            }
                            lamps = updated
                            HuangliPrefs.saveLamps(context, updated)
                        },
                        onDeleteLamp = { lamp ->
                            val updated = lamps.filterNot { it.id == lamp.id }
                            lamps = updated
                            HuangliPrefs.saveLamps(context, updated)
                        },
                        onAddDream = { entry ->
                            val updated = (listOf(entry) + dreams).take(50)
                            dreams = updated
                            HuangliPrefs.saveDreams(context, updated)
                        },
                        onDeleteDream = { entry ->
                            val updated = dreams.filterNot { it.id == entry.id }
                            dreams = updated
                            HuangliPrefs.saveDreams(context, updated)
                        },
                        onAddPlan = { date, label -> planDialog = date to label },
                    )
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // 顶部栏
                        val title = when (tab) {
                            "calendar" -> "万年历"
                            "jiri" -> "择日"
                            "life" -> "生活"
                            "mine" -> "我的"
                            else -> "黄历"
                        }
                        HuangliTopBar(
                            title = title,
                            subtitle = when (tab) {
                                "home" -> "老黄历 · 万年历 · 择日 · 祈愿"
                                "calendar" -> "1901-2100 年公农历对照"
                                "jiri" -> "挑选适合的黄道吉日"
                                "life" -> "查日子，也照顾生活"
                                else -> "安排 · 祈愿 · 收藏 · 偏好"
                            },
                            onBack = { HuangliUiState.showPage = false },
                            actions = {
                                IconButton(onClick = { showThemeDialog = true }) {
                                    Icon(Icons.Filled.Palette, contentDescription = "主题配色", tint = palette.ink)
                                }
                            },
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            when (tab) {
                                "calendar" -> CalendarTab(
                                    assets = loaded,
                                    region = region,
                                    day = day,
                                    selectedDate = selectedDate,
                                    today = today,
                                    dateFavs = dateFavs,
                                    onSelectDate = { selectedDate = it },
                                    onOpenDay = { ymd ->
                                        selectedDate = ymd
                                        tab = "home"
                                    },
                                    onAddPlan = { date, label -> planDialog = date to label },
                                    onToggleDateFav = { toggleDateFavorite(it) },
                                    onShareDay = { showDayPoster(it) },
                                )
                                "jiri" -> JiriTab(
                                    assets = loaded,
                                    today = today,
                                    weather = weather,
                                    weatherCity = weatherCity,
                                    onChangeCity = { showCityPicker = true },
                                    onRetryWeather = { weatherToken++ },
                                    onOpenDay = { ymd ->
                                        selectedDate = ymd
                                        tab = "home"
                                    },
                                    onAddPlan = { date, label -> planDialog = date to label },
                                )
                                "life" -> LifeTab(
                                    day = day,
                                    seasonMotion = seasonMotion,
                                    palette = palette,
                                    onOpenSub = { subPage = it },
                                )
                                "mine" -> MineTab(
                                    assets = loaded,
                                    selectedDate = selectedDate,
                                    today = today,
                                    plans = plans,
                                    lamps = lamps,
                                    signFavs = signFavs,
                                    dateFavs = dateFavs,
                                    themeKey = themeKey,
                                    themeMode = themeMode,
                                    region = region,
                                    seasonMotion = seasonMotion,
                                    largeFont = largeFont,
                                    onBackToPlan = { planDialog = it },
                                    onDeletePlan = { deletePlan(it) },
                                    onToggleLampFulfilled = { lamp ->
                                        val updated = lamps.map {
                                            if (it.id == lamp.id) it.copy(fulfilled = !it.fulfilled) else it
                                        }
                                        lamps = updated
                                        HuangliPrefs.saveLamps(context, updated)
                                    },
                                    onDeleteLamp = { lamp ->
                                        val updated = lamps.filterNot { it.id == lamp.id }
                                        lamps = updated
                                        HuangliPrefs.saveLamps(context, updated)
                                    },
                                    onRemoveSignFav = { fav ->
                                        val updated = signFavs.filterNot { it.signId == fav.signId }
                                        signFavs = updated
                                        HuangliPrefs.saveSignFavorites(context, updated)
                                    },
                                    onRemoveDateFav = { fav ->
                                        val updated = dateFavs.filterNot { it.date == fav.date }
                                        dateFavs = updated
                                        HuangliPrefs.saveDateFavorites(context, updated)
                                    },
                                    onOpenDate = { ymd ->
                                        selectedDate = ymd
                                        tab = "home"
                                    },
                                    onThemeChange = { key ->
                                        themeKey = key
                                        themeMode = "manual"
                                        HuangliPrefs.setThemeKey(context, key)
                                        HuangliPrefs.setThemeMode(context, "manual")
                                    },
                                    onThemeSeasonal = {
                                        themeMode = "seasonal"
                                        HuangliPrefs.setThemeMode(context, "seasonal")
                                    },
                                    onRegionChange = { r ->
                                        region = r
                                        HuangliPrefs.setRegion(context, r)
                                    },
                                    onSeasonMotionChange = { enabled ->
                                        seasonMotion = enabled
                                        HuangliPrefs.setSeasonMotion(context, enabled)
                                    },
                                    onLargeFontChange = { enabled ->
                                        largeFont = enabled
                                        HuangliPrefs.setLargeFont(context, enabled)
                                    },
                                    onClearRecords = {
                                        plans.filter { it.reminderAt > 0 }.forEach {
                                            HuangliReminderScheduler.cancel(context, it.notificationId)
                                        }
                                        plans = emptyList()
                                        lamps = emptyList()
                                        signFavs = emptyList()
                                        dateFavs = emptyList()
                                        dreams = emptyList()
                                        HuangliPrefs.clearRecords(context)
                                    },
                                    onOpenThemeDialog = { showThemeDialog = true },
                                )
                                else -> HomeTab(
                                    assets = loaded,
                                    day = day,
                                    palette = palette,
                                    seasonMotion = seasonMotion,
                                    weather = weather,
                                    weatherCity = weatherCity,
                                    onChangeDate = { ymd -> selectedDate = ymd },
                                    onChangeDay = { delta -> selectedDate = HuangliEngine.addDays(selectedDate, delta) },
                                    onOpenSub = { subPage = it },
                                    onRetryWeather = { weatherToken++ },
                                    onChangeCity = { showCityPicker = true },
                                    onShareDay = { showDayPoster(selectedDate) },
                                )
                            }
                        }
                        HuangliBottomBar(
                            current = tab,
                            onSelect = { tab = it },
                        )
                    }
                }
            }

            // 主题选择弹窗
            if (showThemeDialog) {
                ThemeChooserDialog(
                    currentKey = themeKey,
                    currentMode = themeMode,
                    onSelectManual = { key ->
                        themeKey = key
                        themeMode = "manual"
                        HuangliPrefs.setThemeKey(context, key)
                        HuangliPrefs.setThemeMode(context, "manual")
                        showThemeDialog = false
                    },
                    onSelectSeasonal = {
                        themeMode = "seasonal"
                        HuangliPrefs.setThemeMode(context, "seasonal")
                        showThemeDialog = false
                    },
                    onDismiss = { showThemeDialog = false },
                )
            }

            // 新建安排弹窗
            val pd = planDialog
            if (pd != null && assets != null) {
                AddPlanDialog(
                    initialDate = pd.first,
                    initialActivity = pd.second,
                    activityLabels = assets!!.activities.map { it.label },
                    onSave = { date, label, note, reminderAt ->
                        planDialog = null
                        requestSavePlan(date, label, note, reminderAt)
                    },
                    onDismiss = { planDialog = null },
                )
            }

            // 海报预览弹窗
            val preview = posterPreview
            if (preview != null) {
                PosterPreviewDialog(
                    title = preview.title,
                    bitmap = preview.bitmap,
                    fileName = preview.fileName,
                    onDismiss = { posterPreview = null },
                )
            }

            // 天气城市选择弹窗
            if (showCityPicker) {
                CityPickerDialog(
                    currentCity = weatherCity,
                    onConfirm = { city ->
                        QueryPrefs.setWeatherCity(context, city)
                        weatherCity = city
                        showCityPicker = false
                    },
                    onDismiss = { showCityPicker = false },
                )
            }
        }
    }
}

/** 黄历页底部导航项。 */
private data class HuangliTabItem(val id: String, val label: String, val icon: ImageVector)

private val HUANGLI_TABS = listOf(
    HuangliTabItem("home", "首页", Icons.Filled.Home),
    HuangliTabItem("calendar", "日历", Icons.Filled.CalendarMonth),
    HuangliTabItem("jiri", "择日", Icons.Filled.EventAvailable),
    HuangliTabItem("life", "生活", Icons.Filled.Spa),
    HuangliTabItem("mine", "我的", Icons.Filled.Person),
)

/** 黄历页底部导航栏（5 项，选中色跟随主题）。 */
@Composable
private fun HuangliBottomBar(current: String, onSelect: (String) -> Unit) {
    val palette = LocalHuangliPalette.current
    Column(modifier = Modifier.fillMaxWidth().background(palette.card)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HUANGLI_TABS.forEach { item ->
                val selected = current == item.id
                val color = if (selected) palette.ink else palette.muted
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) palette.tint else Color.Transparent)
                        .clickable { onSelect(item.id) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(item.icon, contentDescription = item.label, tint = color, modifier = Modifier.size(21.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(
                        item.label,
                        fontSize = 10.sp,
                        color = color,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

// ============================== 首页 ==============================

/** 首页（今日黄历）。 */
@Composable
private fun HomeTab(
    assets: HuangliAssets,
    day: HuangliDay,
    palette: HuangliPalette,
    seasonMotion: Boolean,
    weather: HuangliWeatherState,
    weatherCity: String,
    onChangeDate: (String) -> Unit,
    onChangeDay: (Int) -> Unit,
    onOpenSub: (String) -> Unit,
    onRetryWeather: () -> Unit,
    onChangeCity: () -> Unit,
    onShareDay: () -> Unit,
) {
    val context = LocalContext.current
    var termDetail by remember { mutableStateOf<GlossaryTerm?>(null) }
    var selectedShichen by remember(day.ymd) {
        mutableIntStateOf(if (day.isToday) day.currentShichenIndex else 0)
    }
    val scrollState = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 12.dp),
    ) {
        // 顶部主视觉卡（随日期淡入切换）
        Crossfade(targetState = day, label = "heroDate") { d ->
            HeroCard(
                day = d,
                palette = palette,
                seasonMotion = seasonMotion,
                onShare = onShareDay,
            )
        }
        Spacer(Modifier.height(10.dp))

        // 日期切换行（紧凑箭头 + 中间可点日期 + 今日单独一行，窄屏不溢出）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onChangeDay(-1) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.ChevronLeft, contentDescription = "前一天", tint = palette.ink)
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(palette.tint)
                    .clickable {
                        pickDate(context, day.ymd) { picked -> onChangeDate(picked) }
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    "${day.year}年${day.month}月${day.day}日 ${day.weekDay}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.inkDeep,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onChangeDay(1) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.ChevronRight, contentDescription = "后一天", tint = palette.ink)
            }
        }
        if (!day.isToday) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Spacer(Modifier.height(4.dp))
                HuangliChip(
                    text = "回到今天",
                    selected = true,
                    onClick = { onChangeDate(HuangliEngine.todayYmd()) },
                )
            }
        }
        Spacer(Modifier.height(4.dp))

        // 宜忌卡
        YiJiCard(day = day, palette = palette, onTermClick = { item ->
            val term = assets.findTerm(item)
            if (term != null) {
                termDetail = term
            } else {
                Toast.makeText(context, "词库中暂无「$item」词条", Toast.LENGTH_SHORT).show()
            }
        })
        Spacer(Modifier.height(12.dp))

        // 每日小历卡
        HuangliCard(onClick = { onOpenSub("riqian") }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.ink),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("${day.month}月", fontSize = 10.sp, color = palette.onInk.copy(alpha = 0.8f))
                    Text(day.day.toString().padStart(2, '0'), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.onInk)
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "每日小历 · ${day.riqianTitle}",
                        fontSize = 11.sp,
                        color = palette.gold,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        day.riqianCaption,
                        fontSize = 17.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        color = palette.inkDeep,
                    )
                    Text(
                        "翻开这一天 →",
                        fontSize = 12.sp,
                        color = palette.ink,
                    )
                }
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = palette.gold, modifier = Modifier.size(22.dp))
            }
        }
        Spacer(Modifier.height(12.dp))

        // 天气与穿衣卡
        WeatherCard(
            weather = weather,
            weatherCity = weatherCity,
            onRetry = onRetryWeather,
            onChangeCity = onChangeCity,
        )
        Spacer(Modifier.height(12.dp))

        // 五行穿衣预览卡
        ColorGuidePreviewCard(day = day, onOpen = { onOpenSub("clothing") })
        Spacer(Modifier.height(12.dp))

        // 十二时辰卡
        ShichenCard(
            day = day,
            selectedIndex = selectedShichen,
            onSelect = { selectedShichen = it },
        )
        Spacer(Modifier.height(12.dp))

        // 黄历详情卡
        DetailCard(day = day, onTermClick = { text ->
            val term = assets.findTerm(text)
            if (term != null) termDetail = term
        })
        Spacer(Modifier.height(12.dp))

        // 生肖参考卡
        ZodiacCard(day = day)
        Spacer(Modifier.height(12.dp))

        // 快捷操作行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            GradientActionButton(
                text = "分享日签",
                icon = Icons.Filled.AutoAwesome,
                modifier = Modifier.weight(1f),
                onClick = onShareDay,
            )
            SoftActionButton(
                text = "查看节气与节日",
                modifier = Modifier.weight(1f),
                onClick = { onOpenSub("festivals") },
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "传统民俗文化参考，仅供娱乐与生活参考；现实安排请结合实际情况。",
            fontSize = 11.sp,
            color = palette.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 22.dp),
        )
    }

    val detail = termDetail
    if (detail != null) {
        GlossaryTermDialog(term = detail, onDismiss = { termDetail = null })
    }
}

/** 首页主视觉卡（渐变 + 季节远山/云雾/粒子动效 + 日期信息）。 */
@Composable
private fun HeroCard(
    day: HuangliDay,
    palette: HuangliPalette,
    seasonMotion: Boolean,
    onShare: () -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    val transition = rememberInfiniteTransition(label = "heroMotion")
    val rawTime by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart),
        label = "heroTime",
    )
    val time = if (seasonMotion) rawTime else 0f
    val season = day.season

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(236.dp)
            .shadow(6.dp, shape)
            .clip(shape),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 主渐变背景
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(
                        palette.ink,
                        palette.inkDeep,
                        Color(0xFF1B1F2A),
                    ),
                ),
            )
            // 右上角暖光
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.gold.copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(w * 0.80f, h * 0.22f),
                    radius = h * 0.72f,
                ),
                radius = h * 0.72f,
                center = Offset(w * 0.80f, h * 0.22f),
            )
            // 日/月圆盘
            drawCircle(
                color = Color(0xFFFFE9B8).copy(alpha = 0.86f),
                radius = h * 0.10f,
                center = Offset(w * 0.80f, h * 0.22f),
            )
            // 装饰圆环
            drawCircle(
                color = palette.gold.copy(alpha = 0.28f),
                radius = h * 0.46f,
                center = Offset(w * 0.88f, h * 0.06f),
                style = Stroke(width = 1.6f),
            )
            drawCircle(
                color = palette.gold.copy(alpha = 0.16f),
                radius = h * 0.58f,
                center = Offset(w * 0.88f, h * 0.06f),
                style = Stroke(width = 1.2f),
            )
            // 云层
            val cloudShift = time * w
            for (i in 0 until 3) {
                val cx = ((i * 0.37f + 0.1f + time * (0.05f + i * 0.02f)) % 1.15f - 0.1f) * w
                val cy = h * (0.30f + i * 0.10f)
                drawOval(
                    color = Color.White.copy(alpha = 0.07f),
                    topLeft = Offset(cx, cy),
                    size = Size(w * (0.26f + i * 0.06f), h * 0.075f),
                )
                drawOval(
                    color = Color.White.copy(alpha = 0.05f),
                    topLeft = Offset(cx + w * 0.07f, cy - h * 0.03f),
                    size = Size(w * 0.16f, h * 0.06f),
                )
            }
            // 远山三层
            fun mountainPath(baseY: Float, peak: Float): Path = Path().apply {
                moveTo(0f, h)
                lineTo(0f, baseY)
                quadraticBezierTo(w * 0.16f, baseY - peak, w * 0.32f, baseY - peak * 0.45f)
                quadraticBezierTo(w * 0.50f, baseY - peak * 1.25f, w * 0.68f, baseY - peak * 0.55f)
                quadraticBezierTo(w * 0.84f, baseY - peak * 0.95f, w, baseY - peak * 0.3f)
                lineTo(w, h)
                close()
            }
            drawPath(mountainPath(h * 0.78f, h * 0.24f), color = Color.White.copy(alpha = 0.06f))
            drawPath(mountainPath(h * 0.86f, h * 0.18f), color = Color.White.copy(alpha = 0.08f))
            drawPath(mountainPath(h * 0.94f, h * 0.12f), color = Color(0xFF0F1520).copy(alpha = 0.35f))
            // 节气粒子（春花瓣/夏萤光/秋落叶/冬雪）
            for (i in 0 until 26) {
                val seed = (i * 0.6180339f) % 1f
                val speed = 0.10f + (i % 4) * 0.04f
                val px = ((seed + time * (0.08f + (i % 3) * 0.05f)) % 1f) * w
                val py = ((seed * 0.7f + time * speed) % 1f) * h
                val alpha = 0.20f + (i % 5) * 0.06f
                when (season) {
                    "spring" -> {
                        rotate(degrees = (i * 47 + time * 360).toFloat(), pivot = Offset(px, py)) {
                            drawOval(
                                color = Color(0xFFFFD6E0).copy(alpha = alpha),
                                topLeft = Offset(px, py),
                                size = Size(7f, 4f),
                            )
                        }
                    }
                    "summer" -> {
                        drawCircle(
                            color = Color(0xFFFFF1B8).copy(alpha = alpha * 0.9f),
                            radius = 2.6f + (i % 3),
                            center = Offset(px, py),
                        )
                    }
                    "autumn" -> {
                        rotate(degrees = (i * 61 + time * 300).toFloat(), pivot = Offset(px, py)) {
                            drawRoundRect(
                                color = Color(0xFFE8A65A).copy(alpha = alpha),
                                topLeft = Offset(px, py),
                                size = Size(8f, 4.5f),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f),
                            )
                        }
                    }
                    else -> {
                        drawCircle(
                            color = Color.White.copy(alpha = alpha),
                            radius = 1.8f + (i % 3) * 0.8f,
                            center = Offset(px, py),
                        )
                    }
                }
            }
        }

        // 前景文字层
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 农历标签
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        day.lunarText,
                        fontSize = 12.sp,
                        color = palette.onInk,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (day.jieQiToday.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.gold.copy(alpha = 0.85f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(day.jieQiToday, fontSize = 11.sp, color = Color(0xFF2A1D0A), fontWeight = FontWeight.Bold)
                    }
                }
                val holiday = day.holiday
                if (holiday != null && holiday.label.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.16f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(holiday.label, fontSize = 11.sp, color = palette.onInk)
                    }
                }
                Spacer(Modifier.weight(1f))
                if (holiday != null && holiday.badge.isNotBlank()) {
                    SealBox(text = holiday.badge, color = palette.bad, size = 26.dp)
                    Spacer(Modifier.width(6.dp))
                }
                if (day.isToday) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.18f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text("今天", fontSize = 11.sp, color = palette.onInk, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.Bottom) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            day.day.toString().padStart(2, '0'),
                            fontSize = 58.sp,
                            lineHeight = 58.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.onInk,
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.padding(bottom = 6.dp)) {
                            Text(
                                "${day.year}年${day.month}月",
                                fontSize = 14.sp,
                                color = palette.onInk.copy(alpha = 0.92f),
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                "${day.weekDay} · 属${day.shengXiao} · ${day.xingZuo}座",
                                fontSize = 11.sp,
                                color = palette.onInk.copy(alpha = 0.78f),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${day.lunarYearGanZhi}年 · ${day.lunarMonthGanZhi}月 · ${day.dayGanZhi}日",
                        fontSize = 12.sp,
                        color = palette.onInk.copy(alpha = 0.86f),
                    )
                    Spacer(Modifier.height(2.dp))
                    val nextTerm = if (day.nextJieQi.isNotBlank() && day.nextJieQiDays != null) {
                        "距${day.nextJieQi} ${day.nextJieQiDays} 天"
                    } else ""
                    val termLine = buildString {
                        if (day.currentJieQi.isNotBlank()) append("当前节气：${day.currentJieQi}")
                        if (nextTerm.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(nextTerm)
                        }
                    }
                    if (termLine.isNotBlank()) {
                        Text(termLine, fontSize = 11.sp, color = palette.onInk.copy(alpha = 0.72f))
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.bad.copy(alpha = 0.92f))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    ) {
                        Text(
                            "黄历",
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "${day.riqianCaption}",
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Serif,
                        color = palette.onInk.copy(alpha = 0.9f),
                    )
                }
            }
        }
    }
}

/** 宜忌卡（绿宜红忌双栏，条目可点查术语）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun YiJiCard(
    day: HuangliDay,
    palette: HuangliPalette,
    onTermClick: (String) -> Unit,
) {
    HuangliCard(padding = PaddingValues(14.dp)) {
        SectionHeader(
            title = "宜忌",
            subtitle = "点击条目可查看术语解释 · 宜忌为传统民俗参考",
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 宜
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.goodTint)
                    .padding(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SealBox("宜", palette.good, size = 26.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("宜", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.good, fontFamily = FontFamily.Serif)
                }
                Spacer(Modifier.height(8.dp))
                if (day.yi.isEmpty()) {
                    Text("诸事不宜", fontSize = 12.sp, color = palette.muted)
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        day.yi.forEach { item ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.75f))
                                    .clickable { onTermClick(item) }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                            ) {
                                Text(item, fontSize = 12.sp, color = palette.good, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
            // 忌
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(palette.badTint)
                    .padding(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SealBox("忌", palette.bad, size = 26.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("忌", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = palette.bad, fontFamily = FontFamily.Serif)
                }
                Spacer(Modifier.height(8.dp))
                if (day.ji.isEmpty()) {
                    Text("无", fontSize = 12.sp, color = palette.muted)
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        day.ji.forEach { item ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.75f))
                                    .clickable { onTermClick(item) }
                                    .padding(horizontal = 7.dp, vertical = 4.dp),
                            ) {
                                Text(item, fontSize = 12.sp, color = palette.bad, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 天气与穿衣卡。 */
@Composable
private fun WeatherCard(
    weather: HuangliWeatherState,
    weatherCity: String,
    onRetry: () -> Unit,
    onChangeCity: () -> Unit,
) {
    val palette = LocalHuangliPalette.current
    HuangliCard {
        SectionHeader(
            title = "天气与穿衣",
            subtitle = "和风天气 · ${weather.cityName.ifBlank { weatherCity }}",
            trailing = {
                SoftActionButton(text = "切换城市", onClick = onChangeCity)
            },
        )
        Spacer(Modifier.height(10.dp))
        when {
            weather.loading -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = palette.ink, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("天气加载中…", fontSize = 13.sp, color = palette.muted)
                }
            }
            weather.error != null && weather.now == null && weather.daily.isEmpty() -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(weather.error, fontSize = 13.sp, color = palette.bad, modifier = Modifier.weight(1f))
                    SoftActionButton(text = "重试", onClick = onRetry)
                }
            }
            else -> {
                val now = weather.now
                val todayWeather = weather.daily.firstOrNull()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (now != null) {
                        Text(
                            "${now.temp}°",
                            fontSize = 38.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = palette.inkDeep,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                now.text.ifBlank { "实时天气" },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.inkDeep,
                            )
                            Text(
                                "体感 ${now.feelsLike}° · 湿度 ${now.humidity}% · ${now.windDir}${now.windScale}级",
                                fontSize = 11.sp,
                                color = palette.muted,
                            )
                        }
                    }
                    if (todayWeather != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "${todayWeather.tempMin}° ~ ${todayWeather.tempMax}°",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.ink,
                            )
                            Text(
                                todayWeather.textDay.ifBlank { todayWeather.textNight },
                                fontSize = 11.sp,
                                color = palette.muted,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    clothingAdvice(weather),
                    fontSize = 12.sp,
                    lineHeight = 19.sp,
                    color = palette.ink,
                )
            }
        }
    }
}

/** 五行穿衣预览卡（完整内容在「生活 → 今日穿衣」）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorGuidePreviewCard(day: HuangliDay, onOpen: () -> Unit) {
    val palette = LocalHuangliPalette.current
    HuangliCard(onClick = onOpen) {
        SectionHeader(
            title = "五行穿衣",
            subtitle = "当日日支五行：${day.dayWuXing}",
            trailing = {
                Text("查看完整 →", fontSize = 12.sp, color = palette.ink, fontWeight = FontWeight.Medium)
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            day.colorGuides.forEach { guide ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(Color(guide.bgColor), CircleShape)
                            .border(1.dp, palette.line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            guide.element,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = elementColor(guide.element),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(guide.title, fontSize = 10.sp, color = palette.muted)
                    Text(
                        guide.level,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = when (guide.level) {
                            "吉" -> palette.good
                            "次吉" -> palette.ink
                            "不宜" -> palette.bad
                            else -> palette.muted
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val top = day.colorGuides.firstOrNull()
        if (top != null) {
            Text(
                "${top.title}（${top.level}）：${top.colors}",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.inkDeep,
            )
            Spacer(Modifier.height(2.dp))
            Text(top.description, fontSize = 12.sp, color = palette.muted, lineHeight = 18.sp)
        }
    }
}

/** 十二时辰卡（4×3 网格 + 选中详情）。 */
@Composable
private fun ShichenCard(
    day: HuangliDay,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val palette = LocalHuangliPalette.current
    HuangliCard {
        SectionHeader(
            title = "十二时辰",
            subtitle = "点击时辰查看时柱、吉凶与宜忌" + if (day.isToday) " · 当前时辰已高亮" else "",
        )
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in 0 until 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (col in 0 until 4) {
                        val idx = row * 4 + col
                        val sc = day.shichen.getOrNull(idx) ?: continue
                        val selected = selectedIndex == idx
                        val isCurrent = day.isToday && day.currentShichenIndex == idx
                        val shape = RoundedCornerShape(12.dp)
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(shape)
                                .background(
                                    when {
                                        selected -> palette.ink
                                        isCurrent -> palette.tint
                                        else -> palette.paper
                                    },
                                )
                                .border(
                                    width = if (isCurrent && !selected) 1.5.dp else 1.dp,
                                    color = when {
                                        selected -> palette.ink
                                        isCurrent -> palette.gold
                                        else -> palette.line
                                    },
                                    shape = shape,
                                )
                                .clickable { onSelect(idx) }
                                .padding(vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                sc.name,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) Color.White else palette.inkDeep,
                            )
                            Text(
                                if (sc.isJi) "吉" else "凶",
                                fontSize = 10.sp,
                                color = when {
                                    selected -> Color.White.copy(alpha = 0.9f)
                                    sc.isJi -> palette.good
                                    else -> palette.bad
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        val current = day.shichen.getOrNull(selectedIndex) ?: day.shichen.firstOrNull()
        if (current != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.tint)
                    .padding(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${current.name} · ${current.time}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.inkDeep,
                    )
                    Spacer(Modifier.weight(1f))
                    HuangliChip(
                        text = "${current.tianShen} · ${current.tianShenType} · ${if (current.isJi) "吉" else "凶"}",
                        selected = true,
                        accent = if (current.isJi) palette.good else palette.bad,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "${current.ganZhi}时 · 冲${current.chong} 煞${current.sha} · 空亡${current.xunKong}",
                    fontSize = 12.sp,
                    color = palette.muted,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "宜：${current.yi.take(10).joinToString("、").ifBlank { "无" }}",
                    fontSize = 12.sp,
                    color = palette.good,
                    lineHeight = 18.sp,
                )
                Text(
                    "忌：${current.ji.take(10).joinToString("、").ifBlank { "无" }}",
                    fontSize = 12.sp,
                    color = palette.bad,
                    lineHeight = 18.sp,
                )
                if (current.meridian.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${current.meridian}（${current.organ}）：${current.advice}",
                        fontSize = 11.sp,
                        color = palette.muted,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}

/** 黄历详情卡（神煞/方位/彭祖/九星/物候/八字）。 */
@Composable
private fun DetailCard(day: HuangliDay, onTermClick: (String) -> Unit) {
    val palette = LocalHuangliPalette.current
    var expanded by remember(day.ymd) { mutableStateOf(false) }
    HuangliCard {
        SectionHeader(
            title = "黄历详情",
            subtitle = "${day.zhiXing}日 · ${day.tianShen}${day.tianShenType} · ${day.tianShenLuck}",
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            InfoTile("值神", "${day.tianShen}（${day.tianShenLuck}）", Modifier.weight(1f))
            InfoTile("建除", "${day.zhiXing}日", Modifier.weight(1f))
            InfoTile("星宿", "${day.xiu}（${day.xiuLuck}）", Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            InfoTile("纳音", day.dayNaYin, Modifier.weight(1f))
            InfoTile("日五行", day.dayWuXing, Modifier.weight(1f))
            InfoTile("月相", day.moonPhase, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))

        // 冲煞与胎神
        val chongGanZhi = day.chongDesc.substringBefore(")").removePrefix("(")
        InfoRow("冲煞", "冲${day.chongShengXiao}（$chongGanZhi） · 煞${day.sha}")
        InfoRow("胎神", day.taiShen)
        InfoRow("日禄", day.dayLu)

        // 吉神方位
        Spacer(Modifier.height(6.dp))
        Text("吉神方位", fontSize = 12.sp, color = palette.muted)
        Spacer(Modifier.height(4.dp))
        FlowWrap(spacing = 6.dp) {
            HuangliChip("喜神 ${day.xiShen}")
            HuangliChip("福神 ${day.fuShen}")
            HuangliChip("财神 ${day.caiShen}")
            HuangliChip("阳贵 ${day.yangGuiShen}")
            HuangliChip("阴贵 ${day.yinGuiShen}")
        }

        Spacer(Modifier.height(10.dp))
        // 吉神宜趋
        Text("吉神宜趋", fontSize = 12.sp, color = palette.muted)
        Spacer(Modifier.height(4.dp))
        FlowWrap(spacing = 5.dp) {
            if (day.jiShen.isEmpty()) {
                HuangliChip("无")
            } else {
                day.jiShen.forEach { item ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.goodTint)
                            .clickable { onTermClick(item) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(item, fontSize = 11.sp, color = palette.good)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 凶煞宜忌
        Text("凶煞宜忌", fontSize = 12.sp, color = palette.muted)
        Spacer(Modifier.height(4.dp))
        FlowWrap(spacing = 5.dp) {
            if (day.xiongSha.isEmpty()) {
                HuangliChip("无")
            } else {
                day.xiongSha.forEach { item ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.badTint)
                            .clickable { onTermClick(item) }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    ) {
                        Text(item, fontSize = 11.sp, color = palette.bad)
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        // 彭祖百忌
        Text("彭祖百忌", fontSize = 12.sp, color = palette.muted)
        Spacer(Modifier.height(4.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.tint)
                .clickable { onTermClick(day.pengZuGan) }
                .padding(10.dp),
        ) {
            Text(day.pengZuGan, fontSize = 12.sp, color = palette.inkDeep, lineHeight = 18.sp)
            Text(day.pengZuZhi, fontSize = 12.sp, color = palette.inkDeep, lineHeight = 18.sp)
        }

        Spacer(Modifier.height(10.dp))
        // 八字四柱
        Text("八字四柱（以当前时辰排盘）", fontSize = 12.sp, color = palette.muted)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            day.eightChar.forEach { pillar ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.tint)
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(pillar.label, fontSize = 10.sp, color = palette.muted)
                    Spacer(Modifier.height(4.dp))
                    Row {
                        Text(
                            pillar.ganZhi.take(1),
                            fontSize = 20.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = elementColor(pillar.ganElement),
                        )
                        Text(
                            pillar.ganZhi.drop(1).take(1),
                            fontSize = 20.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            color = elementColor(pillar.zhiElement),
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(pillar.naYin, fontSize = 9.sp, color = palette.muted, maxLines = 1)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        // 更多信息折叠
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.paper)
                .border(1.dp, palette.line, RoundedCornerShape(12.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Text(
                if (expanded) "收起更多黄历信息 ▲" else "展开更多黄历信息（星宿歌/九星/物候）▼",
                fontSize = 12.sp,
                color = palette.ink,
                fontWeight = FontWeight.Medium,
            )
        }
        if (expanded) {
            Spacer(Modifier.height(8.dp))
            InfoRow("星宿", "${day.xiu}${day.zheng}${day.animal}（${day.xiuLuck}） · ${day.gong}方${day.shou}")
            InfoRow("星宿歌", day.xiuSong)
            InfoRow("九星", "日：${day.nineStarDay}\n月：${day.nineStarMonth}\n年：${day.nineStarYear}")
            InfoRow("物候", "${day.hou} · ${day.wuHou}")
            InfoRow("节气", if (day.jieQiToday.isNotBlank()) "今日${day.jieQiToday}" else "当前${day.currentJieQi} ${day.currentJieQiRange}")
            if (day.festivals.isNotEmpty()) {
                InfoRow("节日", day.festivals.joinToString("、"))
            }
            val holiday = day.holiday
            if (holiday != null) {
                InfoRow(
                    "假期",
                    "${holiday.label.ifBlank { holiday.special }} ${holiday.badge}".trim(),
                )
            }
        }
    }
}

/** 今日生肖参考卡。 */
@Composable
fun ZodiacCard(day: HuangliDay) {
    val palette = LocalHuangliPalette.current
    val fortune = day.zodiacFortune
    val all = listOf("鼠", "牛", "虎", "兔", "龙", "蛇", "马", "羊", "猴", "鸡", "狗", "猪")
    HuangliCard {
        SectionHeader(
            title = "今日生肖参考",
            subtitle = "传统五行生合冲害文化参考",
        )
        Spacer(Modifier.height(8.dp))
        InfoRow("特吉", fortune.lucky.joinToString("、"), palette.good)
        InfoRow("次吉", fortune.secondLucky.joinToString("、"), palette.ink)
        InfoRow("留意", fortune.caution.joinToString("、"), palette.bad)
        Spacer(Modifier.height(8.dp))
        FlowWrap(spacing = 6.dp) {
            all.forEach { zodiac ->
                val selected = zodiac in fortune.lucky || zodiac in fortune.secondLucky || zodiac in fortune.caution
                val accent = when {
                    zodiac in fortune.lucky -> palette.good
                    zodiac in fortune.caution -> palette.bad
                    zodiac in fortune.secondLucky -> palette.gold
                    else -> palette.muted
                }
                HuangliChip(
                    text = zodiac,
                    selected = selected,
                    accent = accent,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "传统五行文化参考，现实安排仍以个人实际情况为先。",
            fontSize = 11.sp,
            color = palette.muted,
        )
    }
}
