package my.bridge.com.bus.ui

import android.Manifest

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

import my.bridge.com.bus.BusCity
import my.bridge.com.bus.BusFavoriteLine
import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusLatLng
import my.bridge.com.bus.BusLineDirection
import my.bridge.com.bus.BusNavEntry
import my.bridge.com.bus.BusPendingRoute
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusStopInfo
import my.bridge.com.bus.BusUiState
import my.bridge.com.location.LocationHelper

/**
 * 公交首页：城市与搜索入口、追踪卡片、收藏列表、附近站点实时到站。
 */
@Composable
fun BusHomePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val city = BusRepository.currentCity.value
    val cities = BusRepository.cities.value
    val nearby = BusRepository.nearbyStops.value
    val tracking = BusRepository.trackingSession.value
    val favLines = BusRepository.favoriteLines.value
    val favStops = BusRepository.favoriteStops.value

    var loading by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var locateHint by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var locationWgs by remember { mutableStateOf(BusUiState.lastLocationWgs) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val granted = result.values.any { it }
        Timber.i("[实时公交] 定位权限申请结果：$granted")
        if (!granted) {
            locateHint = "未授予定位权限，无法展示附近站点；可手动切换城市并搜索线路"
        }
    }

    // 初始化城市与定位
    LaunchedEffect(Unit) {
        BusRepository.init(context)
        val allCities = runCatching { BusRepository.ensureCities(context) }.getOrDefault(emptyList())
        BusRepository.setForegroundVisible(context, true)
        if (allCities.isEmpty()) {
            errorText = "城市列表加载失败，请检查网络或到「我的 → 诊断」排查"
        }
        if (!LocationHelper.hasPermission(context)) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
        }
        loading = true
        try {
            val fix = BusRepository.locateOnce(context)
            if (fix != null) {
                val wgs = BusLatLng(fix.latitude, fix.longitude)
                locationWgs = wgs
                BusUiState.lastLocationWgs = wgs
                BusUiState.lastLocationGcj = BusGeo.wgs84ToGcj02(wgs.lat, wgs.lng)
                if (BusRepository.currentCity.value == null) {
                    val detected = BusRepository.setCityByLocation(context, wgs.lat, wgs.lng)
                    if (detected == null) {
                        fallbackDefaultCity(context, allCities)
                    }
                }
                locateHint = null
            } else {
                if (BusRepository.currentCity.value == null) {
                    fallbackDefaultCity(context, allCities)
                    locateHint = "未获取到定位，已默认选择城市；点击左上角城市名可切换"
                } else {
                    locateHint = "未获取到定位，附近站点暂不可用；点击右下角刷新重试"
                }
            }
        } finally {
            loading = false
        }
    }

    // 附近站点轮询（3 秒）
    LaunchedEffect(city?.cityId, locationWgs, refreshTick) {
        val c = city ?: return@LaunchedEffect
        val loc = locationWgs ?: return@LaunchedEffect
        while (isActive) {
            try {
                refreshing = true
                BusRepository.fetchNearby(context, loc.lat, loc.lng, limit = 4)
                errorText = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("[实时公交] 附近站点刷新失败：${e.message}")
                errorText = e.message ?: "附近站点刷新失败"
            } finally {
                refreshing = false
            }
            delay(3000L)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        BusTopBar(
            title = (city?.cityName ?: "选择城市") + " · 实时公交",
            onBack = null,
            actions = {
                IconButton(onClick = { BusUiState.push(BusNavEntry.CityPicker) }) {
                    Icon(Icons.Filled.LocationOn, contentDescription = "切换城市", tint = BusColors.BrandBlue)
                }
                BusRefreshButton(onClick = { refreshTick++ }, enabled = !refreshing)
            },
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 搜索入口
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable { BusUiState.push(BusNavEntry.Search) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = BusColors.Gray)
                Spacer(Modifier.width(8.dp))
                Text(
                    "搜索线路、站点（支持拼音/汉字）",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 14.sp,
                )
            }

            locateHint?.let { hint ->
                BusNotice(hint, BusColors.Orange, BusColors.OrangeLight)
            }
            errorText?.let { msg ->
                BusNotice(msg, BusColors.Red, BusColors.RedLight)
            }

            // 追踪卡片
            tracking?.let { session ->
                BusSectionTitle("正在追踪")
                BusCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BusLineBadge(session.lineName.ifBlank { session.lineNo })
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                "往 ${session.targetStopName.ifBlank { session.endStop }}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            val statusText = session.lastStatusText.ifBlank { "等待实时数据刷新…" }
                            val statusColor = when {
                                statusText.contains("已过站") -> BusColors.Red
                                statusText.contains("未发车") -> BusColors.Orange
                                else -> BusColors.BrandBlue
                            }
                            Text(
                                statusText,
                                fontSize = 13.sp,
                                color = statusColor,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            onClick = {
                                BusUiState.push(
                                    BusNavEntry.Line(
                                        line = BusLineDirection(
                                            lineId = session.lineId,
                                            name = session.lineName,
                                            lineNo = session.lineNo,
                                            direction = session.direction,
                                            startStop = session.startStop,
                                            endStop = session.endStop,
                                        ),
                                        lineName = session.lineName,
                                        targetStopId = session.targetStopId,
                                        targetStopName = session.targetStopName,
                                        targetOrder = session.targetOrder,
                                    )
                                )
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) { Text("查看线路", fontSize = 12.sp) }
                        TextButton(
                            onClick = { BusRepository.stopTracking(context) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text("结束追踪", color = BusColors.Red, fontSize = 12.sp)
                        }
                    }
                }
            }

            // 收藏
            val cityId = city?.cityId
            val cityFavLines = favLines.filter { cityId == null || it.cityId == cityId }
            val cityFavStops = favStops.filter { cityId == null || it.cityId == cityId }
            if (cityFavLines.isNotEmpty() || cityFavStops.isNotEmpty() || BusRepository.favoriteRoutes.value.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BusSectionTitle("我的收藏", Modifier.weight(1f))
                    TextButton(onClick = { BusUiState.push(BusNavEntry.FavoritesEdit) }) {
                        Text("编辑", fontSize = 12.sp)
                    }
                }
                BusCard(padding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        cityFavLines.forEach { fav ->
                            FavoriteLineRow(fav)
                        }
                        cityFavStops.forEach { fav ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        BusUiState.push(
                                            BusNavEntry.Stop(
                                                BusStopInfo(
                                                    stopId = fav.stopId,
                                                    name = fav.stopName,
                                                    lat = fav.lat,
                                                    lng = fav.lng,
                                                    physicalStId = fav.physicalStId,
                                                    namesakeStId = fav.namesakeStId,
                                                )
                                            )
                                        )
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BusTag("站点", BusColors.Green, BusColors.GreenLight)
                                Spacer(Modifier.width(8.dp))
                                Text(fav.stopName, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                Text(fav.cityName, fontSize = 11.sp, color = BusColors.Gray)
                            }
                        }
                        BusRepository.favoriteRoutes.value.forEach { route ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        BusUiState.pendingRoute = BusPendingRoute(
                                            originName = route.originName,
                                            originLat = route.originLat,
                                            originLng = route.originLng,
                                            destName = route.destName,
                                            destLat = route.destLat,
                                            destLng = route.destLng,
                                        )
                                        BusUiState.tab = 1
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BusTag("路线", BusColors.BrandBlue, BusColors.BrandBlueLight)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${route.originName} → ${route.destName}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (route.title.isNotBlank()) {
                                        Text(route.title, fontSize = 11.sp, color = BusColors.Gray)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 附近站点
            BusSectionTitle("附近公交站")
            when {
                loading -> BusLoading("正在获取附近站点…")
                locationWgs == null -> BusCard {
                    Column {
                        Text("需要定位权限才能查看附近站点", fontSize = 14.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                if (LocationHelper.hasPermission(context)) {
                                    refreshTick++
                                    scope.launch {
                                        val fix = BusRepository.locateOnce(context)
                                        if (fix != null) {
                                            locationWgs = BusLatLng(fix.latitude, fix.longitude)
                                            BusUiState.lastLocationWgs = locationWgs
                                            BusUiState.lastLocationGcj =
                                                BusGeo.wgs84ToGcj02(fix.latitude, fix.longitude)
                                            locateHint = null
                                        }
                                    }
                                } else {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                        )
                                    )
                                }
                            }) { Text("开启定位") }
                            TextButton(onClick = { BusUiState.push(BusNavEntry.Search) }) { Text("直接搜索线路") }
                        }
                    }
                }
                nearby.isEmpty() -> BusCard {
                    Column {
                        Text(
                            if (errorText != null) "附近站点获取失败：$errorText" else "附近暂无公交站点数据",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = { refreshTick++ }) { Text("重试") }
                    }
                }
                else -> {
                    nearby.forEach { stop ->
                        NearbyStopCard(stop)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

// 兜底默认城市（定位失败且未选城市时选择北京，保证可搜索）
private suspend fun fallbackDefaultCity(context: android.content.Context, allCities: List<BusCity>) {
    if (allCities.isEmpty()) return
    val fallback = allCities.firstOrNull { it.cityName.contains("北京") } ?: allCities.first()
    BusRepository.selectCity(context, fallback)
}

// 收藏线路行
@Composable
private fun FavoriteLineRow(fav: BusFavoriteLine) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable {
                BusUiState.push(
                    BusNavEntry.Line(
                        line = BusLineDirection(
                            lineId = fav.lineId,
                            name = fav.lineName,
                            lineNo = fav.lineNo,
                            direction = fav.direction,
                            startStop = fav.startStop,
                            endStop = fav.endStop,
                        ),
                        lineName = fav.lineName,
                        targetStopId = fav.targetStopId,
                        targetStopName = fav.targetStopName,
                        targetOrder = fav.targetOrder,
                    )
                )
            }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BusLineBadge(fav.lineNo.ifBlank { fav.lineName })
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${fav.startStop} → ${fav.endStop}".trim(),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (fav.group.isNotBlank()) {
                Text("分组：${fav.group}", fontSize = 11.sp, color = BusColors.Gray)
            }
        }
        if (fav.targetStopName.isNotBlank()) {
            Text(fav.targetStopName, fontSize = 11.sp, color = BusColors.Gray)
        }
    }
}

// 附近站点卡片
@Composable
private fun NearbyStopCard(stop: BusStopInfo) {
    val context = LocalContext.current
    BusCard(padding = androidx.compose.foundation.layout.PaddingValues(10.dp)) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { BusUiState.push(BusNavEntry.Stop(stop)) }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stop.name,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (stop.subwayLineNames.isNotEmpty()) {
                            Text(
                                "地铁换乘：" + stop.subwayLineNames.joinToString("/"),
                                fontSize = 11.sp,
                                color = BusColors.Gray,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            BusGeo.formatDistance(stop.distanceMeters),
                            fontSize = 11.sp,
                            color = BusColors.Gray,
                        )
                    }
                }
                IconButton(onClick = { BusRepository.toggleFavoriteStop(context, stop) }) {
                    val fav = BusRepository.isFavoriteStop(context, stop.stopId)
                    Icon(
                        if (fav) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = "收藏站点",
                        tint = if (fav) BusColors.Orange else BusColors.Gray,
                    )
                }
            }
            if (stop.lines.isEmpty()) {
                Text(
                    "暂未获取到线路实时数据",
                    fontSize = 12.sp,
                    color = BusColors.Gray,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            } else {
                stop.lines.take(6).forEach { status ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                BusUiState.push(
                                    BusNavEntry.Line(
                                        line = status.line,
                                        lineName = status.line.name,
                                        targetStopId = status.targetStopId.ifBlank { stop.stopId },
                                        targetStopName = status.targetStopName.ifBlank { stop.name },
                                        targetOrder = status.targetOrder,
                                    )
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BusLineBadge(status.line.lineNo.ifBlank { status.line.name })
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            val directionText = "往 ${status.line.endStop}".trim()
                            Text(
                                directionText,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val text = lineStatusText(status)
                        Text(
                            text,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = lineStatusColor(text),
                        )
                    }
                }
                if (stop.lines.size > 6) {
                    Text(
                        "共 ${stop.lines.size} 条线路，点击站点查看全部",
                        fontSize = 11.sp,
                        color = BusColors.Gray,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
