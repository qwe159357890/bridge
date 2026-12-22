package my.bridge.com.bus.provider

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

import android.content.Context

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber

import my.bridge.com.bus.BusCity
import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusLineDetail
import my.bridge.com.bus.BusLineDirection
import my.bridge.com.bus.BusLineSummary
import my.bridge.com.bus.BusSearchResult
import my.bridge.com.bus.BusStop
import my.bridge.com.bus.BusStopInfo
import my.bridge.com.bus.BusTimetable
import my.bridge.com.bus.BusTimetableSegment
import my.bridge.com.bus.LiveBus
import my.bridge.com.bus.StopLineStatus

/**
 * 车来了数据源 Provider：协议解析、纯地铁过滤、多物理站台并发补全、同源经纬度就近兜底与缓存。
 */
class ChelaileProvider(
    private val client: ChelaileClient = ChelaileClient(),
) : BusProvider {

    companion object {
        private const val NEARBY_COMPLETION_TTL_MS = 20_000L
        private const val PLATFORM_COMPLETION_TTL_MS = 120_000L
        private const val EMPTY_QUERY_TTL_MS = 180_000L
        private const val MAX_CONCURRENT_COMPLETIONS = 4
    }

    @Volatile
    private var cachedCities: List<BusCity> = emptyList()

    private val platformCache = ConcurrentHashMap<String, CacheEntry<List<BusStopInfo>>>()
    private val emptyStopCache = ConcurrentHashMap<String, CacheEntry<Boolean>>()

    private data class CacheEntry<T>(val atMillis: Long, val value: T)

    // 判断缓存是否过期
    private fun <T> CacheEntry<T>?.fresh(now: Long, ttl: Long): Boolean =
        this != null && now - atMillis in 0 until ttl

    // 从 assets 读取内置城市快照
    /**
     * 读取内置城市列表快照（assets/bus/chelaile_cities.json）
     *
     * @param context 应用上下文
     * @return 城市列表
     */
    private fun loadAssetCities(context: Context): List<BusCity> = runCatching {
        val raw = context.assets.open("bus/chelaile_cities.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(raw)
        val list = ArrayList<BusCity>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val cityId = obj.optString("cityId")
            val cityName = obj.optString("cityName")
            if (cityId.isBlank() || cityName.isBlank()) continue
            list.add(
                BusCity(
                    cityId = cityId,
                    cityName = cityName,
                    pinyin = obj.optString("pinyin"),
                    province = obj.optString("province"),
                    supportSubway = obj.optBoolean("supportSubway", false),
                    isHot = obj.optBoolean("isHot", false),
                )
            )
        }
        list
    }.onFailure { Timber.w("[实时公交] 读取内置城市快照失败：${it.message}") }.getOrDefault(emptyList())

    // 加载城市列表
    /**
     * 加载城市列表：优先网络，失败回退缓存与内置快照
     *
     * @param context 应用上下文
     * @return 城市列表
     */
    override suspend fun loadCities(context: Context): List<BusCity> {
        if (cachedCities.isNotEmpty()) return cachedCities
        return try {
            val remote = client.fetchCities(context)
            cachedCities = remote
            remote
        } catch (e: Exception) {
            Timber.w("[实时公交] 城市列表网络加载失败，使用内置快照：${e.message}")
            val asset = loadAssetCities(context)
            if (asset.isNotEmpty()) cachedCities = asset
            asset
        }
    }

    // 根据经纬度反查城市名称
    /**
     * 根据 WGS84 经纬度反查城市名称
     *
     * @param context 应用上下文
     * @param lat WGS84 纬度
     * @param lng WGS84 经度
     * @return 清洗后的城市名；失败返回 null
     */
    override suspend fun resolveCityNameByLocation(context: Context, lat: Double, lng: Double): String? {
        return runCatching {
            client.reverseGeocode(context, lat, lng)?.first
        }.onFailure { Timber.w("[实时公交] 逆地理失败：${it.message}") }.getOrNull()
    }

    // 搜索线路与站点
    /**
     * 搜索线路与站点
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param keyword 关键词
     * @param userLat 用户纬度（WGS84）
     * @param userLng 用户经度（WGS84）
     * @return 搜索结果
     */
    override suspend fun search(
        context: Context,
        city: BusCity,
        keyword: String,
        userLat: Double?,
        userLng: Double?,
    ): BusSearchResult {
        val resultObj = client.search(context, city.cityId, keyword, userLat, userLng)
        val linesArr = resultObj.optJSONArray("lines") ?: JSONArray()

        val grouped = LinkedHashMap<String, MutableList<BusLineDirection>>()
        val lineSubway = HashMap<String, Boolean>()
        val lineNames = HashMap<String, String>()
        for (i in 0 until linesArr.length()) {
            val l = linesArr.optJSONObject(i) ?: continue
            val name = l.optString("name").ifBlank { l.optString("lineNo") }
            val lineNo = l.optString("lineNo")
            val lineId = l.optString("lineId")
            if (lineId.isBlank()) continue
            val key = lineNo.ifBlank { "$name::$lineId" }
            lineSubway[key] = l.optInt("subwayV2", 0) == 1
            lineNames[key] = name
            val dir = BusLineDirection(
                lineId = lineId,
                name = name,
                lineNo = lineNo,
                direction = l.optInt("direction", 0),
                startStop = l.optString("startSn"),
                endStop = l.optString("endSn"),
            )
            grouped.getOrPut(key) { mutableListOf() }.add(dir)
        }
        val lineSummaries = grouped.mapNotNull { (key, dirs) ->
            if (lineSubway[key] == true) {
                null
            } else {
                val first = dirs.firstOrNull { it.direction == 0 } ?: dirs.first()
                BusLineSummary(
                    groupKey = key,
                    name = lineNames[key] ?: first.name,
                    lineNo = first.lineNo,
                    directions = dirs,
                )
            }
        }

        val stationsArr = resultObj.optJSONArray("stations") ?: JSONArray()
        val stops = ArrayList<BusStopInfo>()
        for (i in 0 until stationsArr.length()) {
            val s = stationsArr.optJSONObject(i) ?: continue
            val sn = s.optString("sn").trim()
            val isSubway = s.optInt("subwayV2", 0) == 1 || s.optInt("isSubway", 0) == 1
            if (isSubway || BusGeo.isPureSubwayStationName(sn)) continue
            val lat = s.optDouble("lat", 0.0)
            val lng = s.optDouble("lng", 0.0)
            val serverDist = if (s.has("distance")) s.optInt("distance") else null
            val dist = resolveDistance(serverDist, userLat, userLng, lat, lng)
            stops.add(
                BusStopInfo(
                    stopId = s.optString("sId"),
                    name = sn,
                    distanceMeters = dist,
                    lat = lat,
                    lng = lng,
                    physicalStId = s.optString("physicalStId").takeIf { it.isNotBlank() },
                    namesakeStId = s.optString("namesakeStId").takeIf { it.isNotBlank() },
                )
            )
        }
        return BusSearchResult(keyword = keyword, lines = lineSummaries, stops = stops)
    }

    // 解析服务端/本地距离
    private fun resolveDistance(
        serverDist: Int?,
        userLat: Double?,
        userLng: Double?,
        lat: Double,
        lng: Double,
    ): Int? {
        if (serverDist != null && serverDist > 0) return serverDist
        if (userLat != null && userLng != null && userLat > 0.0 && userLng > 0.0 && lat > 0.0 && lng > 0.0) {
            val d = BusGeo.distanceMeters(userLat, userLng, lat, lng)
            return d.takeIf { it > 0 }
        }
        return null
    }

    // 解析站点途经线路实时状态列表
    private fun parseNearbyLineStatus(linesArr: JSONArray?, fallbackStopName: String): List<StopLineStatus> {
        if (linesArr == null) return emptyList()
        val result = ArrayList<StopLineStatus>(linesArr.length())
        for (i in 0 until linesArr.length()) {
            val li = linesArr.optJSONObject(i) ?: continue
            val lineObj = li.optJSONObject("line") ?: JSONObject()
            val targetStn = li.optJSONObject("targetStation") ?: JSONObject()
            val targetOrder = targetStn.optInt("order", 0)
            val liveBuses = parseStnStates(li.optJSONArray("stnStates"), targetOrder)
            val lineId = lineObj.optString("lineId")
            val lineName = lineObj.optString("name").ifBlank { lineObj.optString("lineNo") }
            val dir = BusLineDirection(
                lineId = lineId,
                name = lineName,
                lineNo = lineObj.optString("lineNo"),
                direction = lineObj.optInt("direction", 0),
                startStop = lineObj.optString("startSn"),
                endStop = lineObj.optString("endSn"),
                firstTime = lineObj.optString("firstTime"),
                lastTime = lineObj.optString("lastTime"),
                price = lineObj.optString("price"),
            )
            val shortDesc = lineObj.optString("shortDesc").trim()
            val nextOp = lineObj.optString("nextOperationTimeDesc").trim()
            val statusText = shortDesc.ifBlank { nextOp }
            result.add(
                StopLineStatus(
                    line = dir,
                    targetOrder = targetOrder,
                    targetStopId = targetStn.optString("sId"),
                    targetStopName = targetStn.optString("sn").ifBlank { fallbackStopName },
                    statusText = statusText,
                    preArrivalTime = li.optString("preArrivalTime").takeIf { it.isNotBlank() },
                    approachingBuses = liveBuses,
                )
            )
        }
        return result
    }

    // 解析站点接口的 stnStates 车辆列表
    private fun parseStnStates(stnStatesArr: JSONArray?, targetStationOrder: Int): List<LiveBus> {
        if (stnStatesArr == null) return emptyList()
        val liveBuses = ArrayList<LiveBus>()
        for (k in 0 until stnStatesArr.length()) {
            val b = stnStatesArr.optJSONObject(k) ?: continue
            val travelTime = b.optInt("travelTime", -1)
            val busId = b.optString("busId")
            val plate = BusGeo.sanitizePlate(b.optString("licence")).ifBlank {
                BusGeo.sanitizePlate(busId)
            }
            val stopsAway = b.optInt("value", -1)
            val state = b.optInt("state", 0)
            val distanceToDest = if (b.has("distanceToDest")) b.optInt("distanceToDest") else null
            val hasValidInfo = stopsAway >= 0 || travelTime >= 0 || (distanceToDest != null && distanceToDest > 0)
            if (!hasValidInfo && stnStatesArr.length() > 1) continue
            val busOrder = when {
                stopsAway >= 0 && targetStationOrder > 0 -> (targetStationOrder - stopsAway).coerceAtLeast(1)
                b.optInt("order", 0) > 0 -> b.optInt("order", 0)
                targetStationOrder > 0 -> targetStationOrder
                else -> 0
            }
            val isArrived = state == 1 ||
                (stopsAway == 0 && (travelTime in 0..20 || (distanceToDest != null && distanceToDest <= 50)))
            liveBuses.add(
                LiveBus(
                    busId = busId,
                    plateOrFleetNo = plate,
                    order = busOrder,
                    etaSeconds = travelTime,
                    capacityLevel = b.optInt("capacity", 0),
                    distanceToTargetMeters = distanceToDest?.takeIf { it > 0 },
                    isArrived = isArrived,
                    expectedArrivalTimeText = if (travelTime >= 0) BusGeo.formatEta(travelTime, isArrived) else null,
                    nextStopName = b.optString("nextStationName").takeIf { it.isNotBlank() },
                )
            )
        }
        liveBuses.sortWith(
            compareBy<LiveBus> { !it.isArrived }
                .thenBy {
                    if (targetStationOrder > 0 && it.order > 0) {
                        (targetStationOrder - it.order).coerceAtLeast(0)
                    } else {
                        999
                    }
                }
                .thenBy { if (it.etaSeconds >= 0) it.etaSeconds else Int.MAX_VALUE }
        )
        return liveBuses
    }

    // 解析站点详情接口 stationList 中的单个站点
    private fun parseStopDetailStation(
        st: JSONObject,
        fallbackPhysicalStId: String,
        fallbackNamesakeStId: String?,
        userLat: Double?,
        userLng: Double?,
    ): BusStopInfo {
        val lat = st.optDouble("lat", 0.0)
        val lng = st.optDouble("lng", 0.0)
        val serverDist = if (st.has("distance")) st.optInt("distance") else null
        val dist = resolveDistance(serverDist, userLat, userLng, lat, lng)
        val lineStatuses = parseNearbyLineStatus(st.optJSONArray("lines"), st.optString("sn"))
        val metrosArr = st.optJSONArray("metros") ?: JSONArray()
        val metroNames = ArrayList<String>()
        for (m in 0 until metrosArr.length()) {
            val name = metrosArr.optJSONObject(m)?.optString("fullName") ?: ""
            if (name.isNotBlank()) metroNames.add(name)
        }
        return BusStopInfo(
            stopId = st.optString("sId"),
            name = st.optString("sn"),
            distanceMeters = dist,
            lat = lat,
            lng = lng,
            physicalStId = st.optString("physicalStId").ifBlank { fallbackPhysicalStId.takeIf { it.isNotBlank() } },
            namesakeStId = st.optString("namesakeStId").ifBlank { fallbackNamesakeStId?.takeIf { it.isNotBlank() } },
            lines = lineStatuses,
            subwayLineNames = metroNames,
        )
    }

    // 解析附近站点单个元素
    private fun parseNearbyStop(
        s: JSONObject,
        userLat: Double?,
        userLng: Double?,
    ): BusStopInfo {
        val lat = s.optDouble("lat", 0.0)
        val lng = s.optDouble("lng", 0.0)
        val serverDist = if (s.has("distance")) s.optInt("distance") else null
        val dist = resolveDistance(serverDist, userLat, userLng, lat, lng)
        return BusStopInfo(
            stopId = s.optString("sId"),
            name = s.optString("sn"),
            distanceMeters = dist,
            lat = lat,
            lng = lng,
            physicalStId = s.optString("physicalStId").takeIf { it.isNotBlank() },
            namesakeStId = s.optString("namesakeStId").takeIf { it.isNotBlank() },
            lines = parseNearbyLineStatus(s.optJSONArray("lines"), s.optString("sn")),
        )
    }

    // 获取附近站点
    /**
     * 获取附近站点及实时到站（对缺少实时数据的站点并发补全）
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param lat 用户纬度（WGS84）
     * @param lng 用户经度（WGS84）
     * @param limit 最多站点数
     * @return 附近站点列表
     */
    override suspend fun nearbyStops(
        context: Context,
        city: BusCity,
        lat: Double,
        lng: Double,
        limit: Int,
    ): List<BusStopInfo> {
        val data = client.nearby(context, city.cityId, lat, lng)
        val arr = data.optJSONArray("nearSts") ?: JSONArray()
        val base = ArrayList<BusStopInfo>()
        for (i in 0 until arr.length()) {
            if (base.size >= limit) break
            val s = arr.optJSONObject(i) ?: continue
            val sn = s.optString("sn").trim()
            val isSubway = s.optInt("isSubway", 0) == 1 || s.optInt("subwayV2", 0) == 1
            if (isSubway || BusGeo.isPureSubwayStationName(sn)) continue
            base.add(parseNearbyStop(s, lat, lng))
        }
        val now = System.currentTimeMillis()
        val semaphore = Semaphore(MAX_CONCURRENT_COMPLETIONS)
        return coroutineScope {
            base.map { stop ->
                async {
                    val lacksRealtime = stop.lines.isEmpty() ||
                        stop.lines.all { it.approachingBuses.isEmpty() && it.statusText.isBlank() }
                    if (!lacksRealtime) return@async stop
                    val key = "${city.cityId}|${stop.physicalStId.orEmpty()}|${stop.stopId}"
                    val cached = platformCache[key]
                    if (cached.fresh(now, NEARBY_COMPLETION_TTL_MS)) {
                        val hi = cached!!.value.firstOrNull { it.stopId == stop.stopId }
                            ?: cached.value.firstOrNull()
                        if (hi != null && hi.lines.isNotEmpty()) {
                            return@async stop.copy(lines = hi.lines, subwayLineNames = hi.subwayLineNames)
                        }
                    }
                    semaphore.withPermit {
                        runCatching {
                            val detail = fetchStopDetailMain(
                                context = context,
                                cityId = city.cityId,
                                physicalStId = stop.physicalStId.orEmpty(),
                                namesakeStId = stop.namesakeStId,
                                stationId = stop.stopId,
                                userLat = lat,
                                userLng = lng,
                            )
                            platformCache[key] = CacheEntry(now, detail)
                            val hi = detail.firstOrNull { it.stopId == stop.stopId } ?: detail.firstOrNull()
                            if (hi != null) {
                                stop.copy(
                                    lines = if (hi.lines.isNotEmpty()) hi.lines else stop.lines,
                                    subwayLineNames = hi.subwayLineNames,
                                )
                            } else {
                                stop
                            }
                        }.getOrDefault(stop)
                    }
                }
            }.awaitAll()
        }
    }

    // 仅执行站点详情主查询（不递归补全/兜底）
    private suspend fun fetchStopDetailMain(
        context: Context,
        cityId: String,
        physicalStId: String,
        namesakeStId: String?,
        stationId: String?,
        userLat: Double?,
        userLng: Double?,
    ): List<BusStopInfo> {
        val json = client.stopDetail(
            context = context,
            cityId = cityId,
            physicalStId = physicalStId,
            namesakeStId = namesakeStId,
            stationId = stationId,
            lat = userLat,
            lng = userLng,
        )
        val stationArr = json.optJSONArray("stationList") ?: JSONArray()
        val result = ArrayList<BusStopInfo>(stationArr.length())
        for (i in 0 until stationArr.length()) {
            val st = stationArr.optJSONObject(i) ?: continue
            val name = st.optString("sn").trim()
            if (BusGeo.isPureSubwayStationName(name)) continue
            result.add(parseStopDetailStation(st, physicalStId, namesakeStId, userLat, userLng))
        }
        return result
    }

    // 获取站点详情
    /**
     * 获取站点详情（含多物理站台并发补全与经纬度就近兜底）
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param stop 目标站点
     * @param userLat 用户纬度（WGS84）
     * @param userLng 用户经度（WGS84）
     * @return 站点详情列表（多站台时多个）
     */
    override suspend fun stopDetail(
        context: Context,
        city: BusCity,
        stop: BusStopInfo,
        userLat: Double?,
        userLng: Double?,
    ): List<BusStopInfo> {
        val now = System.currentTimeMillis()
        val mainKey = "${city.cityId}|${stop.physicalStId.orEmpty()}|${stop.namesakeStId.orEmpty()}|${stop.stopId}"
        var stations: List<BusStopInfo> = emptyList()
        val skipMain = emptyStopCache[mainKey].fresh(now, EMPTY_QUERY_TTL_MS) &&
            (stop.lat > 0.0 && stop.lng > 0.0)
        if (!skipMain) {
            stations = fetchStopDetailMain(
                context = context,
                cityId = city.cityId,
                physicalStId = stop.physicalStId.orEmpty(),
                namesakeStId = stop.namesakeStId,
                stationId = stop.stopId,
                userLat = userLat,
                userLng = userLng,
            )
            if (stations.isEmpty()) {
                emptyStopCache[mainKey] = CacheEntry(now, true)
            }
        }

        // 主查询为空：同城经纬度就近兜底
        if (stations.isEmpty() && stop.lat > 0.0 && stop.lng > 0.0) {
            val nearby = runCatching {
                nearbyStops(context, city, stop.lat, stop.lng, limit = 8)
            }.getOrDefault(emptyList())
            stations = nearby.sortedBy { BusGeo.distanceMeters(stop.lat, stop.lng, it.lat, it.lng) }
                .take(1)
        }

        if (stations.isEmpty()) {
            stations = listOf(stop)
        }

        // 多物理站台：为缺少完整线路信息的其他站台并发补全（按站台缓存 120 秒）
        val semaphore = Semaphore(MAX_CONCURRENT_COMPLETIONS)
        return coroutineScope {
            stations.map { st ->
                async {
                    if (st.lines.isNotEmpty()) return@async st
                    val key = "${city.cityId}|${st.physicalStId.orEmpty()}|${st.namesakeStId.orEmpty()}"
                    val cached = platformCache[key]
                    if (cached.fresh(now, PLATFORM_COMPLETION_TTL_MS)) {
                        val hit = cached!!.value.firstOrNull { it.stopId == st.stopId } ?: cached.value.firstOrNull()
                        if (hit != null && hit.lines.isNotEmpty()) {
                            return@async st.copy(lines = hit.lines, subwayLineNames = hit.subwayLineNames)
                        }
                    }
                    semaphore.withPermit {
                        runCatching {
                            val detail = fetchStopDetailMain(
                                context = context,
                                cityId = city.cityId,
                                physicalStId = st.physicalStId.orEmpty(),
                                namesakeStId = st.namesakeStId,
                                stationId = st.stopId,
                                userLat = userLat,
                                userLng = userLng,
                            )
                            platformCache[key] = CacheEntry(now, detail)
                            val hit = detail.firstOrNull { it.stopId == st.stopId } ?: detail.firstOrNull()
                            if (hit != null && hit.lines.isNotEmpty()) {
                                st.copy(
                                    lines = hit.lines,
                                    subwayLineNames = hit.subwayLineNames,
                                    distanceMeters = st.distanceMeters ?: hit.distanceMeters,
                                )
                            } else {
                                st
                            }
                        }.getOrDefault(st)
                    }
                }
            }.awaitAll()
        }
    }

    // 获取线路详情
    /**
     * 获取线路详情（站表、在途车辆、到站预测、换向、运营状态）
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param lineId 线路方向 ID
     * @param targetOrder 目标候车站序
     * @param stationId 目标候车站 ID
     * @param lat 用户纬度（WGS84）
     * @param lng 用户经度（WGS84）
     * @return 线路详情
     */
    override suspend fun lineDetail(
        context: Context,
        city: BusCity,
        lineId: String,
        targetOrder: Int?,
        stationId: String?,
        lat: Double?,
        lng: Double?,
    ): BusLineDetail {
        val data = client.lineDetail(context, city.cityId, lineId, lat, lng)
        val lineObj = data.optJSONObject("line") ?: JSONObject()
        val lineNo = lineObj.optString("lineNo")
        val name = lineObj.optString("name").ifBlank { lineNo }
        val direction = lineObj.optInt("direction", 0)
        val startSn = lineObj.optString("startSn")
        val endSn = lineObj.optString("endSn")
        val firstTime = lineObj.optString("firstTime")
        val lastTime = lineObj.optString("lastTime")
        val price = lineObj.optString("price")
        val currentDirection = BusLineDirection(
            lineId = lineId,
            name = name,
            lineNo = lineNo,
            direction = direction,
            startStop = startSn,
            endStop = endSn,
            firstTime = firstTime,
            lastTime = lastTime,
            price = price,
        )

        val revObj = data.optJSONArray("otherlines")?.optJSONObject(0)
        val reverseLineId = revObj?.optString("lineId").orEmpty()
        val reverseDirection = if (revObj != null && reverseLineId.isNotBlank()) {
            BusLineDirection(
                lineId = reverseLineId,
                name = name,
                lineNo = lineNo,
                direction = if (direction == 0) 1 else 0,
                startStop = revObj.optString("startSn"),
                endStop = revObj.optString("endSn"),
                firstTime = revObj.optString("firstTime"),
                lastTime = revObj.optString("lastTime"),
                price = revObj.optString("price").ifBlank { price },
            )
        } else {
            null
        }

        val stationsArr = data.optJSONArray("stations") ?: JSONArray()
        val stops = ArrayList<BusStop>(stationsArr.length())
        for (i in 0 until stationsArr.length()) {
            val st = stationsArr.optJSONObject(i) ?: continue
            val metrosArr = st.optJSONArray("metros")
            val metroNames = ArrayList<String>()
            if (metrosArr != null) {
                for (m in 0 until metrosArr.length()) {
                    val mName = metrosArr.optJSONObject(m)?.optString("fullName") ?: ""
                    if (mName.isNotBlank()) metroNames.add(mName)
                }
            }
            val stopLat = st.optDouble("wgsLat", 0.0).let { if (it != 0.0) it else st.optDouble("lat", 0.0) }
            val stopLng = st.optDouble("wgsLng", 0.0).let { if (it != 0.0) it else st.optDouble("lng", 0.0) }
            stops.add(
                BusStop(
                    stopId = st.optString("sId"),
                    name = st.optString("sn"),
                    order = st.optInt("order", i + 1),
                    lat = stopLat,
                    lng = stopLng,
                    physicalStId = st.optString("physicalStId").takeIf { it.isNotBlank() },
                    namesakeStId = st.optString("namesakeStId").takeIf { it.isNotBlank() },
                    metroTransfers = metroNames,
                )
            )
        }

        // 指定候车站时拉取到站预测（失败忽略，不影响主干）
        val etaMap = HashMap<String, Pair<Int, String?>>()
        val distanceMap = HashMap<String, Int>()
        var busDetailFetched = false
        if (targetOrder != null && targetOrder > 0) {
            runCatching {
                val targetStop = stops.find { it.order == targetOrder }
                val tStId = stationId ?: targetStop?.stopId ?: ""
                val tLat = lat ?: targetStop?.lat
                val tLng = lng ?: targetStop?.lng
                val busData = client.busDetail(
                    context = context,
                    cityId = city.cityId,
                    lineId = lineId,
                    targetOrder = targetOrder,
                    stationId = tStId,
                    lat = tLat,
                    lng = tLng,
                )
                busDetailFetched = true
                val busArr = busData.optJSONArray("buses") ?: JSONArray()
                for (i in 0 until busArr.length()) {
                    val b = busArr.optJSONObject(i) ?: continue
                    val bId = b.optString("busId")
                    val travels = b.optJSONArray("travels")
                    if (travels != null && travels.length() > 0) {
                        val tr = travels.optJSONObject(0)
                        if (tr != null) {
                            val travelTime = tr.optInt("travelTime", -1)
                            val recommTip = tr.optString("recommTip").takeIf { it.isNotBlank() }
                            etaMap[bId] = travelTime to recommTip
                        }
                    }
                    if (b.has("distanceToWaitStn")) {
                        b.optInt("distanceToWaitStn", -1).takeIf { it > 0 }?.let {
                            distanceMap[bId] = it
                        }
                    }
                }
            }.onFailure { Timber.w("[实时公交] 到站预测拉取失败：${it.message}") }
        }

        val lineDetailTargetOrder = data.optInt("targetOrder", -1)
        val busesArr = data.optJSONArray("buses") ?: JSONArray()
        val liveBuses = ArrayList<LiveBus>(busesArr.length())
        for (i in 0 until busesArr.length()) {
            val b = busesArr.optJSONObject(i) ?: continue
            val bId = b.optString("busId")
            val bOrder = b.optInt("order", 0)
            val bLat = b.optDouble("lat", 0.0)
            val bLng = b.optDouble("lng", 0.0)
            val bSpeed = b.optDouble("speed", 0.0)
            val plate = BusGeo.sanitizePlate(b.optString("licence")).ifBlank {
                BusGeo.sanitizePlate(bId)
            }
            val nextStopName = b.optString("nextStationName").takeIf { it.isNotBlank() }
            val etaPair = etaMap[bId]
            val etaSecs = etaPair?.first ?: -1
            val recommTip = etaPair?.second
            val isArrivedAtTarget = targetOrder != null && bOrder == targetOrder &&
                (etaSecs in 0..20 || recommTip?.contains("已到站") == true)
            val prevStop = stops.find { it.order == bOrder - 1 }
            val targetStop = stops.find { it.order == bOrder }
            val segmentProgress = BusGeo.segmentProgress(
                busLat = bLat,
                busLng = bLng,
                prevStop = prevStop,
                targetStop = targetStop,
                isArrived = isArrivedAtTarget,
            )
            val distanceToWait = when {
                targetOrder == null || targetOrder <= 0 -> null
                busDetailFetched -> distanceMap[bId]
                lineDetailTargetOrder == targetOrder && b.has("distanceToWaitStn") ->
                    b.optInt("distanceToWaitStn", -1).takeIf { it > 0 }
                else -> null
            }
            liveBuses.add(
                LiveBus(
                    busId = bId,
                    plateOrFleetNo = plate,
                    order = bOrder,
                    segmentProgress = segmentProgress,
                    isArrived = isArrivedAtTarget,
                    lat = bLat,
                    lng = bLng,
                    speedKmh = bSpeed,
                    capacityLevel = b.optInt("capacity", 0),
                    distanceToTargetMeters = distanceToWait,
                    etaSeconds = etaSecs,
                    expectedArrivalTimeText = recommTip
                        ?: (if (etaSecs >= 0) BusGeo.formatEta(etaSecs, isArrivedAtTarget) else null),
                    nextStopName = nextStopName,
                )
            )
        }

        val depDesc = data.optString("depDesc")
        val preArrivalRaw = data.optString("preArrivalTime").takeIf { it.isNotBlank() }
        val lineDesc = lineObj.optString("shortDesc").ifBlank { lineObj.optString("desc") }
        val firstTip = data.optJSONObject("textTip")?.optString("firstTip").orEmpty()
        val predictionText = data.optString("predictionText").orEmpty()
        val timeFromTip = Regex("\\d{1,2}:\\d{2}").find(firstTip)?.value
            ?: Regex("\\d{1,2}:\\d{2}").find(predictionText)?.value
        val nextDeparture = preArrivalRaw ?: timeFromTip
        val beijingNow = Calendar.getInstance(
            TimeZone.getTimeZone("Asia/Shanghai"),
            Locale.CHINA,
        )
        val nowHm = "%02d:%02d".format(
            beijingNow.get(Calendar.HOUR_OF_DAY),
            beijingNow.get(Calendar.MINUTE),
        )
        val beforeFirst = firstTime.isNotBlank() && nowHm < firstTime
        val afterLast = lastTime.isNotBlank() && nowHm > lastTime
        // 上游“等待发车”可能出现在 depDesc，也可能出现在 line.shortDesc/desc 或 textTip（预计 HH:mm 发车）
        val waitingDeparture = depDesc.contains("等待发车") || depDesc.contains("未发车") || depDesc.contains("尚未发车") ||
            lineDesc.contains("等待发车") || lineDesc.contains("未发车") || lineDesc.contains("尚未发车") ||
            firstTip.contains("发车") || predictionText.contains("发车时间")
        val operatingState = when {
            depDesc.contains("停运") || lineDesc.contains("停运") -> "停运"
            depDesc.contains("末班已过") || depDesc.contains("不在运营时间") -> "已结束"
            waitingDeparture || beforeFirst -> "未发车"
            afterLast && liveBuses.isEmpty() -> "已结束"
            else -> "运行中"
        }
        return BusLineDetail(
            line = currentDirection,
            reverseDirection = reverseDirection,
            stops = stops,
            buses = liveBuses,
            operatingState = operatingState,
            statusDescription = if (operatingState == "未发车") {
                lineDesc.ifBlank { "等待发车" }
            } else {
                depDesc
            },
            nextDepartureFromStart = nextDeparture,
            targetOrder = targetOrder ?: 0,
            updatedAtMillis = System.currentTimeMillis(),
        )
    }

    // 获取线路时刻表
    /**
     * 获取线路首站发车时刻表（今日与昨日班次）
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param lineId 线路方向 ID
     * @param lineNo 线路号
     * @param direction 方向
     * @return 时刻表
     */
    override suspend fun timetable(
        context: Context,
        city: BusCity,
        lineId: String,
        lineNo: String,
        direction: Int,
    ): BusTimetable {
        val data = client.timetable(context, city.cityId, lineId, lineNo, direction)
        val todayBlock = data.optJSONObject("timetable")
        val yesterdayBlock = data.optJSONObject("yesterdayTimetable")
        val todayDepartures = extractDepartures(todayBlock)
        val yesterdayDepartures = extractDepartures(yesterdayBlock)
        val segments = extractSegments(todayBlock)
        val now = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"), Locale.CHINA)
        val nowHm = "%02d:%02d".format(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE))
        val next = todayDepartures.firstOrNull { it >= nowHm }
        val lineObj = data.optJSONObject("line")
        val lineName = lineObj?.optString("name")?.ifBlank { lineNo } ?: lineNo
        val depDesc = todayBlock?.optString("depDesc") ?: data.optString("depDesc")
        return BusTimetable(
            lineId = lineId,
            lineName = lineName,
            nextDeparture = next,
            nextDepartureSource = if (next != null) "今日" else "今日已无班次",
            todayDepartures = todayDepartures,
            yesterdayDepartures = yesterdayDepartures,
            segments = segments,
            depDesc = depDesc,
        )
    }

    // 解析时刻表全部发车时间
    private fun extractDepartures(block: JSONObject?): List<String> {
        if (block == null) return emptyList()
        val segs = block.optJSONArray("timetable") ?: return emptyList()
        val list = ArrayList<String>()
        for (i in 0 until segs.length()) {
            val seg = segs.optJSONObject(i) ?: continue
            val schedules = seg.optJSONArray("schedules")
            if (schedules != null && schedules.length() > 0) {
                for (j in 0 until schedules.length()) {
                    val obj = schedules.optJSONObject(j)
                    val t = if (obj != null) obj.optString("time") else schedules.optString(j)
                    if (t.isNotBlank()) list.add(t)
                }
            } else {
                val times = seg.optJSONArray("times")
                if (times != null) {
                    for (j in 0 until times.length()) {
                        val t = times.optString(j)
                        if (t.isNotBlank()) list.add(t)
                    }
                }
            }
        }
        return list.sorted()
    }

    // 解析时刻表分段
    private fun extractSegments(block: JSONObject?): List<BusTimetableSegment> {
        if (block == null) return emptyList()
        val segs = block.optJSONArray("timetable") ?: return emptyList()
        val list = ArrayList<BusTimetableSegment>()
        for (i in 0 until segs.length()) {
            val seg = segs.optJSONObject(i) ?: continue
            val departures = ArrayList<String>()
            val schedules = seg.optJSONArray("schedules")
            if (schedules != null) {
                for (j in 0 until schedules.length()) {
                    val obj = schedules.optJSONObject(j)
                    val t = if (obj != null) obj.optString("time") else schedules.optString(j)
                    if (t.isNotBlank()) departures.add(t)
                }
            } else {
                val times = seg.optJSONArray("times")
                if (times != null) {
                    for (j in 0 until times.length()) {
                        val t = times.optString(j)
                        if (t.isNotBlank()) departures.add(t)
                    }
                }
            }
            list.add(
                BusTimetableSegment(
                    fromTime = seg.optString("fTime"),
                    toTime = seg.optString("eTime"),
                    intervalMinutes = seg.optInt("depInterval", -1),
                    intervalTips = seg.optString("depIntervalTips"),
                    departures = departures,
                )
            )
        }
        return list
    }
}
