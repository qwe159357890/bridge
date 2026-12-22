package my.bridge.com.bus.ui

import android.Manifest
import android.widget.Toast

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

import my.bridge.com.bus.BusCity
import my.bridge.com.bus.BusFavoriteRoute
import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusLatLng
import my.bridge.com.bus.BusNavEntry
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusRouteScheme
import my.bridge.com.bus.BusTip
import my.bridge.com.bus.BusUiState
import my.bridge.com.location.LocationHelper

/**
 * 路线规划页：高德输入提示 + 公交算路（SDK 优先 / Web 兜底）+ 方案列表 + 地图/矢量示意。
 */
@Composable
fun BusRoutePage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var originName by remember { mutableStateOf("") }
    var originPoint by remember { mutableStateOf<BusLatLng?>(null) }
    var destName by remember { mutableStateOf("") }
    var destPoint by remember { mutableStateOf<BusLatLng?>(null) }
    var editingField by remember { mutableStateOf<Int?>(null) }
    var tipsKeyword by remember { mutableStateOf("") }
    var tips by remember { mutableStateOf<List<BusTip>>(emptyList()) }
    var tipsLoading by remember { mutableStateOf(false) }
    var planning by remember { mutableStateOf(false) }
    var locating by remember { mutableStateOf(false) }
    var schemes by remember { mutableStateOf<List<BusRouteScheme>>(emptyList()) }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    // 地图选点目标：0=起点 1=终点，null=未打开
    var pickerTarget by remember { mutableStateOf<Int?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        Timber.i("[实时公交] 路线页定位权限结果：${result.values.any { it }}")
    }

    // 获取当前位置（WGS84 -> GCJ02，并用逆地理编码显示具体位置名称）
    suspend fun acquireLocation() {
        locating = true
        try {
            val fix = BusRepository.locateOnce(context)
            if (fix != null) {
                val wgs = BusLatLng(fix.latitude, fix.longitude)
                val gcj = BusGeo.wgs84ToGcj02(fix.latitude, fix.longitude)
                BusUiState.lastLocationWgs = wgs
                BusUiState.lastLocationGcj = gcj
                originPoint = gcj
                val address = runCatching {
                    BusRepository.reverseGeocodeAddress(context, gcj)
                }.getOrNull()
                originName = address?.name?.takeIf { it.isNotBlank() }
                    ?: "当前位置 %.5f,%.5f".format(gcj.lat, gcj.lng)
                if (BusRepository.currentCity.value == null) {
                    BusRepository.setCityByLocation(context, wgs.lat, wgs.lng)
                }
            }
        } finally {
            locating = false
        }
    }

    // 初始化
    LaunchedEffect(Unit) {
        BusRepository.init(context)
        val allCities = runCatching { BusRepository.ensureCities(context) }.getOrDefault(emptyList())
        if (!LocationHelper.hasPermission(context)) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
        }
        val pending = BusUiState.pendingRoute
        if (pending != null) {
            BusUiState.pendingRoute = null
            originName = pending.originName
            originPoint = BusLatLng(pending.originLat, pending.originLng)
            destName = pending.destName
            destPoint = BusLatLng(pending.destLat, pending.destLng)
        } else {
            acquireLocation()
        }
        if (BusRepository.currentCity.value == null && allCities.isNotEmpty()) {
            val fallback = allCities.firstOrNull { it.cityName.contains("北京") } ?: allCities.first()
            BusRepository.selectCity(context, fallback)
        }
    }

    // 输入提示防抖搜索
    LaunchedEffect(editingField, tipsKeyword) {
        val field = editingField
        val kw = tipsKeyword.trim()
        if (field == null || kw.isEmpty()) {
            tips = emptyList()
            tipsLoading = false
            return@LaunchedEffect
        }
        delay(350)
        tipsLoading = true
        try {
            tips = BusRepository.searchTips(context, kw, BusUiState.lastLocationGcj ?: originPoint)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("[实时公交] 输入提示失败：${e.message}")
            tips = emptyList()
        } finally {
            tipsLoading = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BusTopBar(title = "路线规划", onBack = null)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 起终点输入卡片
            BusCard {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = originName,
                            onValueChange = {
                                originName = it
                                originPoint = null
                                editingField = 0
                                tipsKeyword = it
                            },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("起点（自动定位当前位置）", fontSize = 13.sp) },
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        editingField = null
                                        tips = emptyList()
                                        pickerTarget = 0
                                    },
                                    enabled = !locating,
                                ) {
                                    Icon(
                                        Icons.Filled.Map,
                                        contentDescription = "打开地图选择起点",
                                        tint = BusColors.BrandBlue,
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    OutlinedTextField(
                        value = destName,
                        onValueChange = {
                            destName = it
                            destPoint = null
                            editingField = 1
                            tipsKeyword = it
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("终点（输入地点关键词）", fontSize = 13.sp) },
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    editingField = null
                                    tips = emptyList()
                                    pickerTarget = 1
                                },
                                enabled = !locating,
                            ) {
                                Icon(
                                    Icons.Filled.Map,
                                    contentDescription = "打开地图选择终点",
                                    tint = BusColors.BrandBlue,
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = {
                            val tmpName = originName
                            originName = destName
                            destName = tmpName
                            val tmpPoint = originPoint
                            originPoint = destPoint
                            destPoint = tmpPoint
                            editingField = null
                            tips = emptyList()
                        }) { Text("⇅ 交换起终点", fontSize = 12.sp) }
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (locating) "定位中…" else (BusUiState.lastLocationGcj?.let { "已获取定位" } ?: "未定位"),
                            fontSize = 11.sp,
                            color = BusColors.Gray,
                        )
                    }
                }
            }

            // 输入提示列表
            if (editingField != null) {
                if (tipsLoading) {
                    BusLoading("正在联想地点…")
                } else if (tips.isNotEmpty()) {
                    BusCard(padding = androidx.compose.foundation.layout.PaddingValues(6.dp)) {
                        Column {
                            tips.take(8).forEach { tip ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            val point = BusLatLng(tip.lat, tip.lng)
                                            if (editingField == 0) {
                                                originName = tip.name
                                                originPoint = point
                                            } else {
                                                destName = tip.name
                                                destPoint = point
                                            }
                                            editingField = null
                                            tips = emptyList()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(tip.name, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                        val sub = listOf(tip.district, tip.address).filter { it.isNotBlank() }
                                            .joinToString(" · ")
                                        if (sub.isNotBlank()) {
                                            Text(
                                                sub,
                                                fontSize = 11.sp,
                                                color = BusColors.Gray,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 规划按钮
            Button(
                onClick = {
                    val o = originPoint
                    val d = destPoint
                    if (o == null || d == null) {
                        Toast.makeText(context, "请先选择起点和终点", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    editingField = null
                    tips = emptyList()
                    scope.launch {
                        planning = true
                        error = null
                        try {
                            schemes = BusRepository.planTransit(
                                context = context,
                                origin = o,
                                dest = d,
                                originName = originName,
                                destName = destName,
                            )
                            selectedIndex = 0
                            if (schemes.isEmpty()) error = "未规划出公交换乘方案"
                        } catch (e: Exception) {
                            Timber.w("[实时公交] 路线规划失败：${e.message}")
                            error = e.message ?: "路线规划失败"
                            schemes = emptyList()
                        } finally {
                            planning = false
                        }
                    }
                },
                enabled = !planning && originPoint != null && destPoint != null,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text(if (planning) "正在规划…" else "规划公交路线")
            }

            error?.let { msg -> BusNotice(msg, BusColors.Red, BusColors.RedLight) }
            if (planning) {
                BusLoading("正在调用高德规划换乘方案…")
            }

            if (schemes.isNotEmpty()) {
                val scheme = schemes.getOrNull(selectedIndex) ?: schemes.first()
                // 方案列表
                BusSectionTitle("换乘方案（${schemes.size} 个）")
                schemes.forEachIndexed { index, item ->
                    val selected = index == selectedIndex
                    BusCard(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedIndex = index },
                        padding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    item.title,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (selected) BusColors.BrandBlue else MaterialTheme.colorScheme.onSurface,
                                )
                                item.tags.forEach { tag ->
                                    Spacer(Modifier.width(4.dp))
                                    BusTag(tag)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            val costText = if (item.costYuan.isNotBlank()) " · 约${item.costYuan}元" else ""
                            Text(
                                "${item.durationMinutes}分钟 · 步行${item.walkingMeters}米 · 换乘${item.transferCount}次$costText",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 地图 / 矢量示意
                val mapReason = remember { BusRepository.mapUnavailableReason(context) }
                if (mapReason == null) {
                    BusRouteMapView(
                        scheme = scheme,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(270.dp),
                    )
                } else {
                    BusNotice("地图未启用：$mapReason", BusColors.Orange, BusColors.OrangeLight)
                    BusSchematicRoute(
                        scheme = scheme,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp),
                    )
                }

                // 收藏路线
                val favRoutes = BusRepository.favoriteRoutes.value
                val isFavRoute = favRoutes.any {
                    it.originName == originName && it.destName == destName &&
                        it.originLat == (originPoint?.lat ?: 0.0) && it.originLng == (originPoint?.lng ?: 0.0)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BusSectionTitle("方案详情", Modifier.weight(1f))
                    TextButton(onClick = {
                        val o = originPoint ?: return@TextButton
                        val d = destPoint ?: return@TextButton
                        if (isFavRoute) {
                            busFavoriteRoutesRemove(context, o, d, originName, destName)
                            Toast.makeText(context, "已取消收藏路线", Toast.LENGTH_SHORT).show()
                        } else {
                            BusRepository.addFavoriteRoute(
                                context,
                                BusFavoriteRoute(
                                    cityName = BusRepository.currentCity.value?.cityName.orEmpty(),
                                    originName = originName,
                                    originLat = o.lat,
                                    originLng = o.lng,
                                    destName = destName,
                                    destLat = d.lat,
                                    destLng = d.lng,
                                    title = scheme.title,
                                ),
                            )
                            Toast.makeText(context, "已收藏路线", Toast.LENGTH_SHORT).show()
                        }
                    }) { Text(if (isFavRoute) "取消收藏" else "收藏路线", fontSize = 12.sp) }
                }

                // 分段详情
                BusCard {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        scheme.segments.forEach { seg ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BusTag(
                                    when (seg.type) {
                                        "walk" -> "步行"
                                        "subway" -> "地铁"
                                        else -> "公交"
                                    },
                                    when (seg.type) {
                                        "walk" -> BusColors.Gray
                                        "subway" -> BusColors.SubwayColor
                                        else -> BusColors.BrandBlue
                                    },
                                    when (seg.type) {
                                        "walk" -> BusColors.GrayLight
                                        "subway" -> BusColors.SubwayColor.copy(alpha = 0.12f)
                                        else -> BusColors.BrandBlueLight
                                    },
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        if (seg.type == "walk") seg.title else seg.lineName.ifBlank { seg.title },
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    if (seg.type != "walk") {
                                        Text(
                                            "${seg.startName} → ${seg.endName}（${seg.viaStops}站）",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    val info = buildString {
                                        if (seg.durationSeconds > 0) append("约${(seg.durationSeconds + 59) / 60}分钟")
                                        if (seg.distanceMeters > 0) {
                                            if (isNotEmpty()) append(" · ")
                                            append("${seg.distanceMeters}米")
                                        }
                                    }
                                    if (info.isNotBlank()) {
                                        Text(info, fontSize = 11.sp, color = BusColors.Gray)
                                    }
                                }
                                if (seg.type != "walk" && seg.lineName.isNotBlank()) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            try {
                                                val result = BusRepository.search(context, seg.lineName)
                                                val matched = result.lines.firstOrNull {
                                                    it.name.contains(seg.lineName) || seg.lineName.contains(it.name)
                                                } ?: result.lines.firstOrNull()
                                                val dir = matched?.directions?.firstOrNull()
                                                if (dir != null) {
                                                    BusUiState.push(
                                                        BusNavEntry.Line(dir, lineName = matched.name)
                                                    )
                                                } else {
                                                    Toast.makeText(
                                                        context,
                                                        "车来了未匹配到线路「${seg.lineName}」",
                                                        Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            } catch (e: Exception) {
                                                Toast.makeText(
                                                    context,
                                                    "查询线路失败：${e.message}",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        }
                                    }) { Text("查看线路", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                }
            } else if (!planning && error == null) {
                BusCard {
                    Column {
                        Text("使用说明", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "1. 起点可点击右侧定位按钮自动填充，也可输入地点关键词选择；\n" +
                                "2. 终点输入关键词后从联想列表选择；\n" +
                                "3. 点击「规划公交路线」调用高德公交算路（SDK 优先，失败自动回落 Web 服务）；\n" +
                                "4. 点击方案可切换查看地图折线与分段详情。",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    // 地图选点弹窗（起点/终点共用）
    pickerTarget?.let { target ->
        val isOrigin = target == 0
        BusMapPickerDialog(
            title = if (isOrigin) "选择起点" else "选择终点",
            initialPoint = if (isOrigin) originPoint else destPoint,
            initialName = if (isOrigin) originName else destName,
            initialKeyword = if (isOrigin) {
                originName.takeIf { originPoint == null && it.isNotBlank() && it != "当前位置" } ?: ""
            } else {
                destName.takeIf { destPoint == null } ?: ""
            },
            initialCenter = BusUiState.lastLocationGcj ?: originPoint,
            onDismiss = { pickerTarget = null },
            onConfirm = { point, name ->
                if (isOrigin) {
                    originPoint = point
                    originName = name
                } else {
                    destPoint = point
                    destName = name
                }
                pickerTarget = null
                editingField = null
                tips = emptyList()
                schemes = emptyList()
                error = null
            },
        )
    }
}

// 移除匹配的收藏路线
private fun busFavoriteRoutesRemove(
    context: android.content.Context,
    origin: BusLatLng,
    dest: BusLatLng,
    originName: String,
    destName: String,
) {
    val list = BusRepository.favoriteRoutes.value
    val target = list.firstOrNull {
        it.originName == originName && it.destName == destName &&
            kotlin.math.abs(it.originLat - origin.lat) < 1e-5 &&
            kotlin.math.abs(it.originLng - origin.lng) < 1e-5
    }
    if (target != null) {
        BusRepository.removeFavoriteRoute(context, target)
    } else {
        // 名称/坐标微差时按名称兜底删除
        val fallback = list.firstOrNull { it.originName == originName && it.destName == destName }
        if (fallback != null) BusRepository.removeFavoriteRoute(context, fallback)
    }
}
