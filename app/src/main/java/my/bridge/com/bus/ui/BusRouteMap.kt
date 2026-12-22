package my.bridge.com.bus.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

import com.amap.api.maps.AMap
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.PolylineOptions

import my.bridge.com.bus.BusLatLng
import my.bridge.com.bus.BusRouteScheme
import my.bridge.com.bus.amap.BusAmapManager

/**
 * 高德 SDK 平面地图（TextureMapView）方案展示：绘制步行/公交/地铁折线与起终点标记。
 * 仅在 BusAmapManager 判定地图可用时调用；任何异常只记录不崩溃。
 */
@Composable
fun BusRouteMapView(scheme: BusRouteScheme, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember {
        runCatching { TextureMapView(context).apply { onCreate(null) } }.getOrNull()
    }
    if (mapView == null) {
        BusSchematicRoute(scheme, modifier)
        return
    }
    DisposableEffect(lifecycleOwner, mapView) {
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
    AndroidView(
        modifier = modifier.clip(RoundedCornerShape(12.dp)),
        factory = { mapView },
        update = { view ->
            drawSchemeOnMap(view, scheme)
        },
    )
}

// 在地图上绘制方案折线与标记
private fun drawSchemeOnMap(view: TextureMapView, scheme: BusRouteScheme) {
    runCatching {
        val aMap: AMap = view.map ?: return@runCatching
        aMap.clear()
        val ui = aMap.uiSettings
        if (ui != null) {
            ui.setZoomControlsEnabled(false)
            ui.setCompassEnabled(false)
            ui.setMyLocationButtonEnabled(false)
        }
        scheme.segments.forEach { seg ->
            if (seg.points.size < 2) return@forEach
            val color = when (seg.type) {
                "walk" -> android.graphics.Color.argb(180, 138, 145, 159)
                "subway" -> android.graphics.Color.argb(255, 122, 76, 224)
                else -> android.graphics.Color.argb(255, 26, 110, 232)
            }
            val opts = PolylineOptions()
                .color(color)
                .width(if (seg.type == "walk") 12f else 18f)
            if (seg.type == "walk") opts.setDottedLine(true)
            seg.points.forEach { pt -> opts.add(LatLng(pt.lat, pt.lng)) }
            aMap.addPolyline(opts)
        }
        val all = scheme.allPoints
        if (all.isNotEmpty()) {
            val first = all.first()
            val last = all.last()
            aMap.addMarker(
                MarkerOptions()
                    .position(LatLng(first.lat, first.lng))
                    .title("起点")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_GREEN))
            )
            aMap.addMarker(
                MarkerOptions()
                    .position(LatLng(last.lat, last.lng))
                    .title("终点")
                    .icon(BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_RED))
            )
            val lats = all.map { it.lat }
            val lngs = all.map { it.lng }
            val south = lats.min()
            val north = lats.max()
            val west = lngs.min()
            val east = lngs.max()
            if (north - south > 1e-6 || east - west > 1e-6) {
                val bounds = LatLngBounds(
                    LatLng(south, west),
                    LatLng(north, east),
                )
                aMap.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 100))
            } else {
                aMap.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(first.lat, first.lng), 15f))
            }
        }
    }.onFailure { t ->
        BusAmapManager.reportAuthFailure("地图绘制失败：${t.javaClass.simpleName}")
    }
}

/**
 * 地图不可用时的 Canvas 矢量示意路线（降级方案）。
 */
@Composable
fun BusSchematicRoute(scheme: BusRouteScheme, modifier: Modifier = Modifier) {
    val all = scheme.allPoints
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFF4F6F9)),
        contentAlignment = Alignment.Center,
    ) {
        if (all.size < 2) {
            Text("暂无地图轨迹数据", fontSize = 12.sp, color = BusColors.Gray)
        } else {
            Canvas(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                val lats = all.map { it.lat }
                val lngs = all.map { it.lng }
                val minLat = lats.min()
                val maxLat = lats.max()
                val minLng = lngs.min()
                val maxLng = lngs.max()
                val latSpan = (maxLat - minLat).takeIf { it > 1e-6 } ?: 0.001
                val lngSpan = (maxLng - minLng).takeIf { it > 1e-6 } ?: 0.001
                val canvasWidth = size.width
                val canvasHeight = size.height
                fun project(pt: BusLatLng): Offset {
                    val x = ((pt.lng - minLng) / lngSpan).toFloat() * canvasWidth
                    // 纬度越大越靠上
                    val y = (1f - ((pt.lat - minLat) / latSpan).toFloat()) * canvasHeight
                    return Offset(x, y)
                }
                // 按分段绘制
                val segs = scheme.segments.filter { it.points.size >= 2 }
                if (segs.isEmpty()) {
                    drawPathLine(all.map { project(it) }, BusColors.BrandBlue, this)
                } else {
                    segs.forEach { seg ->
                        val color = when (seg.type) {
                            "walk" -> BusColors.WalkColor
                            "subway" -> BusColors.SubwayColor
                            else -> BusColors.BrandBlue
                        }
                        drawPathLine(seg.points.map { project(it) }, color, this)
                    }
                }
                val first = project(all.first())
                val last = project(all.last())
                drawCircle(BusColors.Green, radius = 7f, center = first)
                drawCircle(BusColors.Red, radius = 7f, center = last)
            }
            Text(
                "地图未启用，显示为矢量示意路线",
                fontSize = 10.sp,
                color = BusColors.Gray,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 6.dp),
            )
        }
    }
}

// 绘制一条折线
private fun drawPathLine(
    points: List<Offset>,
    color: Color,
    drawScope: androidx.compose.ui.graphics.drawscope.DrawScope,
) {
    if (points.size < 2) return
    for (i in 0 until points.size - 1) {
        drawScope.drawLine(
            color = color,
            start = points[i],
            end = points[i + 1],
            strokeWidth = 6f,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
    }
}
