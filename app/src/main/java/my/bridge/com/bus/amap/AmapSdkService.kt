package my.bridge.com.bus.amap

import android.content.Context

import com.amap.api.services.core.LatLonPoint
import com.amap.api.services.help.Inputtips
import com.amap.api.services.help.InputtipsQuery
import com.amap.api.services.route.BusPath
import com.amap.api.services.route.BusRouteResult
import com.amap.api.services.route.RouteBusWalkItem
import com.amap.api.services.route.RouteSearch

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusLatLng
import my.bridge.com.bus.BusRouteScheme
import my.bridge.com.bus.BusRouteSegment
import my.bridge.com.bus.BusTip

/**
 * 高德 Android SDK 封装（Inputtips 输入提示 + RouteSearch 公交算路）。
 * 调用前需由 BusAmapManager 完成隐私声明与 Key 注入；失败由上层回落 Web 服务。
 */
class AmapSdkService(private val context: Context) {

    // 输入提示（SDK）
    /**
     * 使用高德 SDK Inputtips 进行关键字联想
     *
     * @param keyword 关键词
     * @param city 城市名
     * @param location 当前位置（GCJ02，可空）
     * @return 提示列表（SDK 返回的成功结果）
     */
    suspend fun searchTips(
        keyword: String,
        city: String,
        location: BusLatLng?,
    ): List<BusTip> = withContext(Dispatchers.IO) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return@withContext emptyList()
        if (!BusAmapManager.applyKey(context)) {
            throw IllegalStateException(BusAmapManager.lastError() ?: "高德 SDK 不可用")
        }
        val cityTrimmed = city.trim()
        val query = InputtipsQuery(kw, cityTrimmed)
        query.cityLimit = false
        if (location != null && location.lat > 0.0 && location.lng > 0.0) {
            query.location = LatLonPoint(location.lat, location.lng)
        }
        val tips = Inputtips(context, query).requestInputtips() ?: return@withContext emptyList()
        val result = ArrayList<BusTip>()
        for (tip in tips) {
            val name = tip.name?.trim().orEmpty()
            val point = tip.point
            if (name.isNotEmpty() && point != null) {
                result.add(
                    BusTip(
                        id = "",
                        name = name,
                        address = tip.address?.trim().orEmpty(),
                        district = tip.district?.trim().orEmpty(),
                        lng = point.longitude,
                        lat = point.latitude,
                    )
                )
            }
        }
        result
    }

    // 公交算路（SDK）
    /**
     * 使用高德 SDK RouteSearch 进行公交路径规划
     *
     * @param origin 起点（GCJ02）
     * @param dest 终点（GCJ02）
     * @param cityName 起点城市名
     * @param destCityName 终点城市名（跨城可填）
     * @param originName 起点展示名
     * @param destName 终点展示名
     * @return 换乘方案列表
     */
    suspend fun planTransit(
        origin: BusLatLng,
        dest: BusLatLng,
        cityName: String,
        destCityName: String?,
        originName: String,
        destName: String,
    ): List<BusRouteScheme> = withContext(Dispatchers.IO) {
        if (!BusAmapManager.applyKey(context)) {
            throw IllegalStateException(BusAmapManager.lastError() ?: "高德 SDK 不可用")
        }
        val fromAndTo = RouteSearch.FromAndTo(
            LatLonPoint(origin.lat, origin.lng),
            LatLonPoint(dest.lat, dest.lng),
        )
        val query = RouteSearch.BusRouteQuery(
            fromAndTo,
            RouteSearch.BUS_DEFAULT,
            cityName.trim(),
            0,
        )
        if (!destCityName.isNullOrBlank()) {
            query.cityd = destCityName.trim()
        }
        val result: BusRouteResult = RouteSearch(context).calculateBusRoute(query)
            ?: throw IllegalStateException("未能规划出公交路径")
        val paths = result.paths ?: return@withContext emptyList()
        val schemes = ArrayList<BusRouteScheme>()
        for (path in paths) {
            val scheme = parsePath(path, originName, destName)
            if (scheme != null) schemes.add(scheme)
        }
        Timber.i("[实时公交] 高德 SDK 算路返回方案数=${schemes.size}（Android平台SDK）")
        schemes
    }

    // 解析 SDK 返回的单个 BusPath
    private fun parsePath(path: BusPath, originName: String, destName: String): BusRouteScheme? {
        val durationSeconds = path.duration.toInt()
        val walkingMeters = path.walkDistance.toInt()
        val cost = "%.1f".format(path.cost)
        val steps = path.steps ?: return null
        val segments = ArrayList<BusRouteSegment>()
        val allPoints = ArrayList<BusLatLng>()
        var busCount = 0
        var finalWalkPoints = emptyList<BusLatLng>()
        var finalWalkDist = 0

        for (step in steps) {
            val walkItem = step.walk
            val walkDist = walkItem?.distance?.toInt() ?: 0
            val walkPoints = parseWalkPolyline(walkItem)
            val busLines = step.busLines
            if (busLines.isNullOrEmpty()) {
                if (walkPoints.isNotEmpty() || walkDist > 0) {
                    finalWalkPoints = walkPoints
                    finalWalkDist = walkDist
                }
                continue
            }
            if (walkDist > 0 || walkPoints.isNotEmpty()) {
                segments.add(
                    BusRouteSegment(
                        type = "walk",
                        title = "步行 ${walkDist}米",
                        durationSeconds = walkItem?.duration?.toInt() ?: 0,
                        distanceMeters = walkDist,
                        points = walkPoints,
                    )
                )
                allPoints.addAll(walkPoints)
            }
            val primary = busLines.firstOrNull() ?: continue
            val rawName = primary.busLineName.orEmpty()
            val lineName = rawName.substringBefore("(").trim().ifBlank { rawName }
            val depStop = primary.departureBusStation
            val arrStop = primary.arrivalBusStation
            val depName = depStop?.busStationName?.takeIf { it.isNotBlank() }
                ?: primary.busStations?.firstOrNull()?.busStationName.orEmpty()
            val arrName = arrStop?.busStationName?.takeIf { it.isNotBlank() }
                ?: primary.busStations?.lastOrNull()?.busStationName.orEmpty()
            val depPoint = depStop?.latLonPoint?.let { BusLatLng(it.latitude, it.longitude) }
                ?: primary.busStations?.firstOrNull()?.latLonPoint?.let { BusLatLng(it.latitude, it.longitude) }
            val arrPoint = arrStop?.latLonPoint?.let { BusLatLng(it.latitude, it.longitude) }
                ?: primary.busStations?.lastOrNull()?.latLonPoint?.let { BusLatLng(it.latitude, it.longitude) }
            var points = primary.polyline?.map { BusLatLng(it.latitude, it.longitude) }.orEmpty()
            if (points.isEmpty()) points = listOfNotNull(depPoint, arrPoint)
            val isSubway = lineName.contains("地铁") || lineName.contains("号线")
            segments.add(
                BusRouteSegment(
                    type = if (isSubway) "subway" else "bus",
                    title = lineName,
                    lineName = lineName,
                    startName = depName,
                    endName = arrName,
                    durationSeconds = primary.duration?.toInt() ?: 0,
                    distanceMeters = primary.distance?.toInt() ?: 0,
                    viaStops = primary.passStationNum.coerceAtLeast(0),
                    points = points,
                )
            )
            allPoints.addAll(points)
            busCount++
        }
        if (finalWalkDist > 0 || finalWalkPoints.isNotEmpty()) {
            segments.add(
                BusRouteSegment(
                    type = "walk",
                    title = "步行 ${finalWalkDist}米",
                    distanceMeters = finalWalkDist,
                    points = finalWalkPoints,
                )
            )
            allPoints.addAll(finalWalkPoints)
        }
        if (segments.isEmpty()) return null
        val durationMinutes = ((durationSeconds + 59) / 60).coerceAtLeast(1)
        val busNames = segments.filter { it.type != "walk" }.map { it.lineName }.filter { it.isNotBlank() }
        val title = when {
            busNames.isEmpty() -> "步行方案"
            busNames.size == 1 -> "${busNames.first()} 直达"
            else -> "${busNames.joinToString(" ➔ ")} · ${busNames.size - 1}次换乘"
        }
        return BusRouteScheme(
            title = title,
            durationMinutes = durationMinutes,
            walkingMeters = walkingMeters,
            costYuan = cost,
            transferCount = (busCount - 1).coerceAtLeast(0),
            segments = segments,
            allPoints = allPoints,
            originName = originName,
            destName = destName,
        )
    }

    // 解析步行段折线点
    private fun parseWalkPolyline(walkItem: RouteBusWalkItem?): List<BusLatLng> {
        if (walkItem == null) return emptyList()
        val steps = walkItem.steps ?: return emptyList()
        val points = ArrayList<BusLatLng>()
        for (ws in steps) {
            ws.polyline?.forEach { pt ->
                points.add(BusLatLng(pt.latitude, pt.longitude))
            }
        }
        return points
    }
}
