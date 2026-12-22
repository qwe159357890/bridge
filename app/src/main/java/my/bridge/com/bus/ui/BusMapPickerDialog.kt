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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import timber.log.Timber

import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusLatLng
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusTip
import my.bridge.com.bus.BusUiState
import my.bridge.com.location.LocationHelper

/**
 * 地图选点弹窗：搜索地点、地图点选/拖动标记、放大缩小、快速定位当前位置，确认后回填起终点。
 *
 * @param title 弹窗标题（选择起点/选择终点）
 * @param initialPoint 初始选中的点（可空）
 * @param initialName 初始名称
 * @param initialKeyword 搜索框初始关键词
 * @param initialCenter 无初始点时地图默认中心（GCJ02，可空）
 * @param onDismiss 取消回调
 * @param onConfirm 确认回调（坐标 GCJ02 + 地址名）
 */
@Composable
fun BusMapPickerDialog(
    title: String,
    initialPoint: BusLatLng?,
    initialName: String,
    initialKeyword: String = "",
    initialCenter: BusLatLng? = null,
    onDismiss: () -> Unit,
    onConfirm: (BusLatLng, String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var selectedPoint by remember { mutableStateOf(initialPoint) }
    var selectedName by remember { mutableStateOf(initialName.ifBlank { "地图选点" }) }
    var keyword by remember { mutableStateOf(initialKeyword) }
    var tips by remember { mutableStateOf<List<BusTip>>(emptyList()) }
    var showTips by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    var cameraTarget by remember { mutableStateOf(initialPoint ?: initialCenter) }
    var mapError by remember { mutableStateOf<String?>(null) }
    var aMap by remember { mutableStateOf<AMap?>(null) }
    var marker by remember { mutableStateOf<Marker?>(null) }

    val mapReason = remember { BusRepository.mapUnavailableReason(context) }
    val mapView = remember {
        if (mapReason != null) {
            null
        } else {
            runCatching { TextureMapView(context).apply { onCreate(null) } }
                .onFailure {
                    mapError = "地图初始化失败：${it.javaClass.simpleName}"
                    Timber.w("[实时公交] 地图选点 TextureMapView 创建失败", it)
                }
                .getOrNull()
        }
    }

    // 地图选点/拖动后回显地址名
    fun pickOnMap(point: BusLatLng) {
        selectedPoint = point
        selectedName = "地图选点"
        scope.launch {
            val address = runCatching { BusRepository.reverseGeocodeAddress(context, point) }.getOrNull()
            // 若用户在请求期间又改了选点，旧结果丢弃
            if (selectedPoint == point) {
                val resolved = address?.name?.takeIf { it.isNotBlank() }
                selectedName = resolved ?: "地图选点 %.5f,%.5f".format(point.lat, point.lng)
            }
        }
    }

    // 快速定位当前位置
    fun requestLocateCurrent() {
        if (!LocationHelper.hasPermission(context)) {
            Toast.makeText(context, "请先授予定位权限", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            locating = true
            try {
                val fix = BusRepository.locateOnce(context, precision = "fine", timeoutMs = 7000)
                    ?: BusRepository.locateOnce(context, precision = "coarse", timeoutMs = 6000)
                if (fix != null) {
                    val wgs = BusLatLng(fix.latitude, fix.longitude)
                    val gcj = BusGeo.wgs84ToGcj02(wgs.lat, wgs.lng)
                    BusUiState.lastLocationWgs = wgs
                    BusUiState.lastLocationGcj = gcj
                    selectedPoint = gcj
                    selectedName = "正在解析当前位置…"
                    cameraTarget = gcj
                    val address = runCatching {
                        BusRepository.reverseGeocodeAddress(context, gcj)
                    }.getOrNull()
                    if (selectedPoint == gcj) {
                        selectedName = address?.name?.takeIf { it.isNotBlank() }
                            ?: "当前位置 %.5f,%.5f".format(gcj.lat, gcj.lng)
                    }
                } else {
                    Toast.makeText(context, "定位失败，请检查定位服务是否开启", Toast.LENGTH_SHORT).show()
                }
            } finally {
                locating = false
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) {
            requestLocateCurrent()
        } else {
            Toast.makeText(context, "未授予定位权限，无法定位当前位置", Toast.LENGTH_SHORT).show()
        }
    }

    // 搜索地点并定位到第一条结果
    fun runSearch() {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        showTips = true
        searching = true
        searchError = null
        scope.launch {
            try {
                val list = BusRepository.searchTips(
                    context = context,
                    keyword = kw,
                    locationGcj = selectedPoint ?: BusUiState.lastLocationGcj ?: initialCenter,
                )
                tips = list
                if (list.isNotEmpty()) {
                    val first = list.first()
                    if (first.lat != 0.0 || first.lng != 0.0) {
                        val point = BusLatLng(first.lat, first.lng)
                        selectedPoint = point
                        selectedName = first.name
                        cameraTarget = point
                        keyword = first.name
                    }
                } else {
                    searchError = "未找到「$kw」相关地点"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w("[实时公交] 地图选点搜索失败：${e.message}")
                tips = emptyList()
                searchError = e.message ?: "搜索失败"
            } finally {
                searching = false
            }
        }
    }

    // 地图生命周期
    DisposableEffect(lifecycleOwner, mapView) {
        if (mapView == null) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> runCatching { mapView.onResume() }
                Lifecycle.Event.ON_PAUSE -> runCatching { mapView.onPause() }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching {
                mapView.onPause()
                mapView.onDestroy()
            }
        }
    }

    // 地图点击/标记拖动监听
    DisposableEffect(aMap) {
        val map = aMap
        if (map == null) return@DisposableEffect onDispose {}
        runCatching {
            map.setOnMapClickListener { latLng ->
                if (latLng != null) {
                    pickOnMap(BusLatLng(latLng.latitude, latLng.longitude))
                }
            }
            map.setOnMarkerDragListener(object : AMap.OnMarkerDragListener {
                override fun onMarkerDragStart(marker: Marker) {}
                override fun onMarkerDrag(marker: Marker) {}
                override fun onMarkerDragEnd(marker: Marker) {
                    val pos = marker.position
                    pickOnMap(BusLatLng(pos.latitude, pos.longitude))
                }
            })
        }
        onDispose {
            runCatching {
                map.setOnMapClickListener(null)
                map.setOnMarkerDragListener(null)
            }
        }
    }

    // 更新地图标记
    LaunchedEffect(aMap, selectedPoint) {
        val map = aMap ?: return@LaunchedEffect
        val point = selectedPoint
        runCatching {
            marker?.remove()
            marker = null
            if (point != null) {
                marker = map.addMarker(
                    MarkerOptions()
                        .position(LatLng(point.lat, point.lng))
                        .draggable(true)
                        .title("选择位置")
                )
                mapError = null
            }
        }.onFailure {
            mapError = "地图标记绘制失败：${it.javaClass.simpleName}"
            Timber.w("[实时公交] 地图标记绘制失败", it)
        }
    }

    // 地图镜头移动
    LaunchedEffect(aMap, cameraTarget) {
        val map = aMap ?: return@LaunchedEffect
        val point = cameraTarget ?: return@LaunchedEffect
        runCatching {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(point.lat, point.lng), 16f))
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                BusTopBar(title = title, onBack = onDismiss)

                // 搜索地点
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        placeholder = { Text("输入地点关键词，如 人民广场", fontSize = 13.sp) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = { runSearch() },
                        enabled = keyword.isNotBlank() && !searching,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(if (searching) "搜索中" else "搜索", fontSize = 13.sp)
                    }
                }

                // 搜索提示列表
                if (showTips) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .heightIn(max = 200.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (searching) {
                            BusLoading("正在搜索地点…")
                        } else if (searchError != null) {
                            BusNotice(searchError ?: "搜索失败", BusColors.Red, BusColors.RedLight)
                        }
                        tips.take(5).forEach { tip ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (tip.lat != 0.0 || tip.lng != 0.0) {
                                            val point = BusLatLng(tip.lat, tip.lng)
                                            selectedPoint = point
                                            selectedName = tip.name
                                            cameraTarget = point
                                            keyword = tip.name
                                            showTips = false
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("📍", fontSize = 13.sp)
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        tip.name,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = listOf(tip.district, tip.address)
                                        .filter { it.isNotBlank() }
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

                // 已选地点 + 快速定位
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "已选地点：$selectedName",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val p = selectedPoint
                        Text(
                            if (p != null) "%.6f, %.6f".format(p.lat, p.lng) else "请在地图上选点或搜索地点",
                            fontSize = 11.sp,
                            color = BusColors.Gray,
                        )
                    }
                    TextButton(
                        enabled = !locating,
                        onClick = {
                            if (!LocationHelper.hasPermission(context)) {
                                permissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION,
                                    )
                                )
                            } else {
                                requestLocateCurrent()
                            }
                        },
                    ) {
                        Text(if (locating) "定位中…" else "📍 使用当前位置", fontSize = 12.sp)
                    }
                }

                // 地图区域
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp)),
                ) {
                    if (mapView != null) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { mapView },
                            update = { view ->
                                val m = runCatching { view.map }.getOrNull()
                                if (m != null && aMap !== m) {
                                    aMap = m
                                    runCatching {
                                        m.uiSettings?.setZoomControlsEnabled(false)
                                        m.uiSettings?.setCompassEnabled(false)
                                        m.uiSettings?.setMyLocationButtonEnabled(false)
                                    }
                                }
                            },
                        )
                        // 缩放与快速定位悬浮按钮
                        Column(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            MapControlButton("+") {
                                runCatching { aMap?.animateCamera(CameraUpdateFactory.zoomIn()) }
                            }
                            MapControlButton("−") {
                                runCatching { aMap?.animateCamera(CameraUpdateFactory.zoomOut()) }
                            }
                            MapControlButton("📍") {
                                if (!LocationHelper.hasPermission(context)) {
                                    permissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION,
                                        )
                                    )
                                } else {
                                    requestLocateCurrent()
                                }
                            }
                        }
                        BusNotice(
                            text = mapError ?: "可点击地图选点、拖动红色标记、放大缩小，或点右上角定位当前位置",
                            color = BusColors.BrandBlue,
                            background = BusColors.BrandBlueLight,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(8.dp),
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BusNotice(
                                text = "地图不可用：${mapReason ?: mapError ?: "高德 SDK 未就绪"}。可通过上方搜索选择地点或使用当前位置。",
                                color = BusColors.Orange,
                                background = BusColors.OrangeLight,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "提示：搜索后点击联想结果即可选中该地点。",
                                fontSize = 12.sp,
                                color = BusColors.Gray,
                            )
                        }
                    }
                }

                // 底部操作
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = selectedPoint != null,
                        onClick = {
                            val p = selectedPoint ?: return@Button
                            val name = selectedName.takeIf { it.isNotBlank() }
                                ?: "%.5f,%.5f".format(p.lat, p.lng)
                            onConfirm(p, name)
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) { Text("确定") }
                }
            }
        }
    }
}

// 地图悬浮小按钮
@Composable
private fun MapControlButton(label: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .size(38.dp)
            .clickable { onClick() },
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = if (label.length > 1) 14.sp else 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (label == "📍") BusColors.BrandBlue else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
