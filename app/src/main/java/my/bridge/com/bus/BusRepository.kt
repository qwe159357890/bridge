package my.bridge.com.bus

import java.util.concurrent.ConcurrentHashMap

import android.content.Context

import androidx.compose.runtime.mutableStateOf

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

import my.bridge.com.bus.amap.AmapRouteGateway
import my.bridge.com.bus.amap.BusAmapManager
import my.bridge.com.bus.provider.BusProvider
import my.bridge.com.bus.provider.ChelaileProvider
import my.bridge.com.location.LocationHelper

/**
 * 实时公交诊断步骤（供「我的 → 诊断」展示）。
 */
data class BusDiagStep(
    val name: String,
    val ok: Boolean,
    val costMs: Long,
    val detail: String,
)

/**
 * 实时公交仓库：数据源调度、缓存、收藏、搜索历史、追踪会话轮询、提醒与诊断。
 */
object BusRepository {

    private val provider: BusProvider = ChelaileProvider()
    private val amapGateway = AmapRouteGateway()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var initialized = false

    @Volatile
    var foregroundVisible: Boolean = false

    val cities = mutableStateOf<List<BusCity>>(emptyList())
    val currentCity = mutableStateOf<BusCity?>(null)
    val favoriteLines = mutableStateOf<List<BusFavoriteLine>>(emptyList())
    val favoriteStops = mutableStateOf<List<BusFavoriteStop>>(emptyList())
    val favoriteRoutes = mutableStateOf<List<BusFavoriteRoute>>(emptyList())
    val searchHistory = mutableStateOf<List<String>>(emptyList())
    val nearbyStops = mutableStateOf<List<BusStopInfo>>(emptyList())
    val trackingSession = mutableStateOf<BusTrackingSession?>(null)
    val watchTogether = mutableStateOf<BusWatchTogether?>(null)

    private val lineDetailCache = ConcurrentHashMap<String, Pair<Long, BusLineDetail>>()
    private val trackingMutex = Mutex()
    private var trackingPollerJob: Job? = null

    // 初始化仓库状态
    /**
     * 初始化仓库：读取本地城市、收藏、搜索历史、追踪会话并恢复追踪轮询
     *
     * @param context 应用上下文（内部只保留 applicationContext）
     */
    @Synchronized
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (initialized) return
        initialized = true
        currentCity.value = BusPrefs.loadCurrentCity(app)
        favoriteLines.value = BusPrefs.loadFavoriteLines(app)
        favoriteStops.value = BusPrefs.loadFavoriteStops(app)
        favoriteRoutes.value = BusPrefs.loadFavoriteRoutes(app)
        searchHistory.value = BusPrefs.loadSearchHistory(app)
        watchTogether.value = BusPrefs.loadWatchTogether(app)
        val session = BusPrefs.loadTrackingSession(app)
        trackingSession.value = session
        if (session?.active == true) {
            BusReminder.ensureChannels(app)
            BusReminder.showTrackingNotification(app, session)
            ensurePoller()
        }
    }

    // 获取已初始化上下文
    private fun appContextOrNull(): Context? = appContext

    // 确保城市列表已加载
    /**
     * 确保城市列表已加载到内存状态
     *
     * @param context 应用上下文
     * @return 城市列表
     */
    suspend fun ensureCities(context: Context): List<BusCity> {
        init(context)
        if (cities.value.isNotEmpty()) return cities.value
        val list = provider.loadCities(context.applicationContext)
        cities.value = list
        return list
    }

    // 选择当前城市
    /**
     * 设置当前城市并持久化
     *
     * @param context 应用上下文
     * @param city 城市
     */
    fun selectCity(context: Context, city: BusCity) {
        init(context)
        currentCity.value = city
        BusPrefs.saveCurrentCity(context, city)
        Timber.i("[实时公交] 切换城市：${city.cityName}(${city.cityId})")
    }

    // 按城市名匹配城市列表
    private fun matchCity(cities: List<BusCity>, name: String): BusCity? {
        val target = name.trim().removeSuffix("市").removeSuffix("省")
        if (target.isBlank()) return null
        return cities.firstOrNull {
            val n = it.cityName.trim().removeSuffix("市").removeSuffix("省")
            n == target || n.contains(target) || target.contains(n)
        }
    }

    // 根据 WGS84 坐标定位并切换城市
    /**
     * 根据 WGS84 坐标反查并切换当前城市（车来了逆地理优先，高德 Web 兜底）
     *
     * @param context 应用上下文
     * @param latWgs WGS84 纬度
     * @param lngWgs WGS84 经度
     * @return 匹配到的城市；失败返回 null
     */
    suspend fun setCityByLocation(context: Context, latWgs: Double, lngWgs: Double): BusCity? {
        val all = ensureCities(context)
        var cityName = runCatching { provider.resolveCityNameByLocation(context, latWgs, lngWgs) }
            .onFailure { Timber.w("[实时公交] 车来了逆地理失败：${it.message}") }
            .getOrNull()
        if (cityName.isNullOrBlank()) {
            val gcj = BusGeo.wgs84ToGcj02(latWgs, lngWgs)
            cityName = amapGateway.reverseGeocodeCity(context, gcj.lat, gcj.lng)
        }
        val nameForMatch = cityName
        if (nameForMatch.isNullOrBlank()) return null
        val matched = matchCity(all, nameForMatch) ?: return null
        selectCity(context, matched)
        return matched
    }

    // 获取一次定位（WGS84）
    /**
     * 获取一次设备定位（内部使用 LocationHelper，无权限时返回 null）
     *
     * @param context 应用上下文
     * @param precision coarse/fine
     * @param timeoutMs 超时毫秒
     * @return 定位结果；失败或未授权返回 null
     */
    suspend fun locateOnce(
        context: Context,
        precision: String = "coarse",
        timeoutMs: Long = 6000L,
    ): LocationHelper.LocationFix? {
        if (!LocationHelper.hasPermission(context)) return null
        return runCatching { LocationHelper.getLocation(context, precision, timeoutMs) }
            .onFailure { Timber.w("[实时公交] 定位失败：${it.message}") }
            .getOrNull()
    }

    // 搜索线路与站点
    /**
     * 在当前城市搜索线路与站点
     *
     * @param context 应用上下文
     * @param keyword 关键词
     * @param lat 用户纬度（WGS84，可空）
     * @param lng 用户经度（WGS84，可空）
     * @return 搜索结果
     */
    suspend fun search(
        context: Context,
        keyword: String,
        lat: Double? = null,
        lng: Double? = null,
    ): BusSearchResult {
        val city = currentCity.value ?: throw IllegalStateException("请先选择城市")
        return provider.search(context, city, keyword, lat, lng)
    }

    // 获取附近站点
    /**
     * 获取附近站点及实时到站，并更新内存状态
     *
     * @param context 应用上下文
     * @param lat 纬度（WGS84）
     * @param lng 经度（WGS84）
     * @param limit 最大站点数
     * @return 附近站点列表
     */
    suspend fun fetchNearby(
        context: Context,
        lat: Double,
        lng: Double,
        limit: Int = 4,
    ): List<BusStopInfo> {
        val city = currentCity.value ?: throw IllegalStateException("请先选择城市")
        val list = provider.nearbyStops(context, city, lat, lng, limit)
        nearbyStops.value = list
        return list
    }

    // 获取站点详情
    /**
     * 获取站点详情（多站台/实时到站）
     *
     * @param context 应用上下文
     * @param stop 目标站点
     * @param userLat 用户纬度（WGS84）
     * @param userLng 用户经度（WGS84）
     * @return 站点详情列表
     */
    suspend fun fetchStopDetail(
        context: Context,
        stop: BusStopInfo,
        userLat: Double? = null,
        userLng: Double? = null,
    ): List<BusStopInfo> {
        val city = currentCity.value ?: throw IllegalStateException("请先选择城市")
        return provider.stopDetail(context, city, stop, userLat, userLng)
    }

    // 获取线路详情（带 2 秒短缓存）
    /**
     * 获取线路详情（相同 key 2 秒内复用缓存，force=true 强制刷新）
     *
     * @param context 应用上下文
     * @param city 城市
     * @param lineId 线路方向 ID
     * @param targetOrder 目标候车站序
     * @param stationId 目标候车站 ID
     * @param lat 用户纬度（WGS84）
     * @param lng 用户经度（WGS84）
     * @param force 是否强制绕过缓存
     * @return 线路详情
     */
    suspend fun fetchLineDetail(
        context: Context,
        city: BusCity,
        lineId: String,
        targetOrder: Int? = null,
        stationId: String? = null,
        lat: Double? = null,
        lng: Double? = null,
        force: Boolean = false,
    ): BusLineDetail {
        val key = "${city.cityId}|$lineId|${targetOrder ?: 0}"
        val now = System.currentTimeMillis()
        if (!force) {
            val cached = lineDetailCache[key]
            if (cached != null && now - cached.first in 0 until 2000L) {
                return cached.second
            }
        }
        val detail = provider.lineDetail(context, city, lineId, targetOrder, stationId, lat, lng)
        lineDetailCache[key] = now to detail
        return detail
    }

    // 带缓存 get 或加载
    /**
     * 获取线路详情（使用当前城市）
     *
     * @param context 应用上下文
     * @param lineId 线路方向 ID
     * @param targetOrder 目标候车站序
     * @param stationId 目标候车站 ID
     * @param lat 用户纬度（WGS84）
     * @param lng 用户经度（WGS84）
     * @param force 是否强制刷新
     * @return 线路详情
     */
    suspend fun fetchLineDetailCurrentCity(
        context: Context,
        lineId: String,
        targetOrder: Int? = null,
        stationId: String? = null,
        lat: Double? = null,
        lng: Double? = null,
        force: Boolean = false,
    ): BusLineDetail {
        val city = currentCity.value ?: throw IllegalStateException("请先选择城市")
        return fetchLineDetail(context, city, lineId, targetOrder, stationId, lat, lng, force)
    }

    // 获取时刻表
    /**
     * 获取线路时刻表（使用当前城市）
     *
     * @param context 应用上下文
     * @param line 线路方向
     * @return 时刻表
     */
    suspend fun fetchTimetable(context: Context, line: BusLineDirection): BusTimetable {
        val city = currentCity.value ?: throw IllegalStateException("请先选择城市")
        return provider.timetable(context, city, line.lineId, line.lineNo, line.direction)
    }

    // 搜索历史
    /**
     * 添加搜索历史（去重并最新置顶，最多 20 条）
     *
     * @param context 应用上下文
     * @param keyword 关键词
     */
    fun addSearchHistory(context: Context, keyword: String) {
        val kw = keyword.trim()
        if (kw.isEmpty()) return
        val next = (listOf(kw) + searchHistory.value.filter { it != kw }).take(20)
        searchHistory.value = next
        BusPrefs.saveSearchHistory(context, next)
    }

    // 清空搜索历史
    /**
     * 清空搜索历史
     *
     * @param context 应用上下文
     */
    fun clearSearchHistory(context: Context) {
        searchHistory.value = emptyList()
        BusPrefs.saveSearchHistory(context, emptyList())
    }

    // 收藏线路：切换收藏状态
    /**
     * 切换线路收藏状态
     *
     * @param context 应用上下文
     * @param line 线路方向
     * @param targetStop 候车站（可空）
     * @return true 表示操作后已收藏，false 表示已取消收藏
     */
    fun toggleFavoriteLine(context: Context, line: BusLineDirection, targetStop: BusStop? = null): Boolean {
        init(context)
        val city = currentCity.value ?: return false
        val list = favoriteLines.value.toMutableList()
        val index = list.indexOfFirst { it.cityId == city.cityId && it.lineId == line.lineId }
        if (index >= 0) {
            list.removeAt(index)
            reorderLineFavorites(list)
            favoriteLines.value = list
            BusPrefs.saveFavoriteLines(context, list)
            return false
        }
        list.add(
            BusFavoriteLine(
                cityId = city.cityId,
                cityName = city.cityName,
                lineId = line.lineId,
                lineName = line.name,
                lineNo = line.lineNo,
                direction = line.direction,
                startStop = line.startStop,
                endStop = line.endStop,
                targetStopId = targetStop?.stopId.orEmpty(),
                targetStopName = targetStop?.name.orEmpty(),
                targetOrder = targetStop?.order ?: 0,
                order = list.size,
            )
        )
        favoriteLines.value = list
        BusPrefs.saveFavoriteLines(context, list)
        return true
    }

    // 判断线路是否已收藏
    /**
     * 判断线路在当前城市是否已收藏
     *
     * @param context 应用上下文
     * @param lineId 线路方向 ID
     * @return true 表示已收藏
     */
    fun isFavoriteLine(context: Context, lineId: String): Boolean {
        val city = currentCity.value ?: return false
        return favoriteLines.value.any { it.cityId == city.cityId && it.lineId == lineId }
    }

    // 切换站点收藏状态
    /**
     * 切换站点收藏状态
     *
     * @param context 应用上下文
     * @param stop 站点
     * @return true 表示操作后已收藏，false 表示已取消
     */
    fun toggleFavoriteStop(context: Context, stop: BusStopInfo): Boolean {
        init(context)
        val city = currentCity.value ?: return false
        val list = favoriteStops.value.toMutableList()
        val index = list.indexOfFirst { it.cityId == city.cityId && it.stopId == stop.stopId }
        if (index >= 0) {
            list.removeAt(index)
            reorderStopFavorites(list)
            favoriteStops.value = list
            BusPrefs.saveFavoriteStops(context, list)
            return false
        }
        list.add(
            BusFavoriteStop(
                cityId = city.cityId,
                cityName = city.cityName,
                stopId = stop.stopId,
                stopName = stop.name,
                physicalStId = stop.physicalStId,
                namesakeStId = stop.namesakeStId,
                lat = stop.lat,
                lng = stop.lng,
                order = list.size,
            )
        )
        favoriteStops.value = list
        BusPrefs.saveFavoriteStops(context, list)
        return true
    }

    // 判断站点是否已收藏
    /**
     * 判断站点在当前城市是否已收藏
     *
     * @param context 应用上下文
     * @param stopId 站点 ID
     * @return true 表示已收藏
     */
    fun isFavoriteStop(context: Context, stopId: String): Boolean {
        val city = currentCity.value ?: return false
        return favoriteStops.value.any { it.cityId == city.cityId && it.stopId == stopId }
    }

    // 添加收藏路线
    /**
     * 收藏换乘路线（去重）
     *
     * @param context 应用上下文
     * @param route 收藏路线
     */
    fun addFavoriteRoute(context: Context, route: BusFavoriteRoute) {
        init(context)
        val list = favoriteRoutes.value.toMutableList()
        if (list.none {
                it.originName == route.originName && it.destName == route.destName &&
                    it.originLat == route.originLat && it.originLng == route.originLng
            }
        ) {
            list.add(route.copy(order = list.size))
            favoriteRoutes.value = list
            BusPrefs.saveFavoriteRoutes(context, list)
        }
    }

    // 移除收藏路线
    /**
     * 移除收藏路线
     *
     * @param context 应用上下文
     * @param route 目标收藏路线
     */
    fun removeFavoriteRoute(context: Context, route: BusFavoriteRoute) {
        init(context)
        val list = favoriteRoutes.value.filterNot {
            it.originName == route.originName && it.destName == route.destName
        }.toMutableList()
        list.forEachIndexed { index, item -> list[index] = item.copy(order = index) }
        favoriteRoutes.value = list
        BusPrefs.saveFavoriteRoutes(context, list)
    }

    // 更新收藏线路列表（编辑分组/排序）
    /**
     * 更新收藏线路列表并持久化（用于编辑分组/排序）
     *
     * @param context 应用上下文
     * @param list 新列表
     */
    fun updateFavoriteLines(context: Context, list: List<BusFavoriteLine>) {
        val fixed = list.toMutableList()
        reorderLineFavorites(fixed)
        favoriteLines.value = fixed
        BusPrefs.saveFavoriteLines(context, fixed)
    }

    // 更新收藏站点列表
    /**
     * 更新收藏站点列表并持久化（用于编辑分组/排序）
     *
     * @param context 应用上下文
     * @param list 新列表
     */
    fun updateFavoriteStops(context: Context, list: List<BusFavoriteStop>) {
        val fixed = list.toMutableList()
        reorderStopFavorites(fixed)
        favoriteStops.value = fixed
        BusPrefs.saveFavoriteStops(context, fixed)
    }

    // 重排收藏线路 order 字段
    private fun reorderLineFavorites(list: MutableList<BusFavoriteLine>) {
        for (i in list.indices) list[i] = list[i].copy(order = i)
    }

    // 重排收藏站点 order 字段
    private fun reorderStopFavorites(list: MutableList<BusFavoriteStop>) {
        for (i in list.indices) list[i] = list[i].copy(order = i)
    }

    // 设置一起等状态
    /**
     * 保存或清除「一起等」状态
     *
     * @param context 应用上下文
     * @param watch 一起等状态；null 表示清除
     */
    fun setWatchTogether(context: Context, watch: BusWatchTogether?) {
        init(context)
        watchTogether.value = watch
        BusPrefs.saveWatchTogether(context, watch)
    }

    // 开始追踪
    /**
     * 开始/更新追踪会话：持久化、启动轮询器、显示常驻通知并立即刷新一次
     *
     * @param context 应用上下文
     * @param session 追踪会话
     */
    fun startTracking(context: Context, session: BusTrackingSession) {
        init(context)
        val app = context.applicationContext
        val next = session.copy(active = true)
        trackingSession.value = next
        BusPrefs.saveTrackingSession(app, next)
        BusReminder.ensureChannels(app)
        BusReminder.showTrackingNotification(app, next)
        ensurePoller()
        scope.launch {
            runCatching { refreshTracking(app) }
                .onFailure { Timber.w("[实时公交] 立即刷新追踪失败：${it.message}") }
        }
    }

    // 结束追踪
    /**
     * 结束追踪会话：取消轮询、清除持久化与常驻通知
     *
     * @param context 应用上下文
     */
    fun stopTracking(context: Context) {
        init(context)
        val app = context.applicationContext
        trackingSession.value = null
        BusPrefs.saveTrackingSession(app, null)
        trackingPollerJob?.cancel()
        trackingPollerJob = null
        BusReminder.cancelTrackingNotification(app)
        Timber.i("[实时公交] 已结束追踪")
    }

    // 设置页面可见状态
    /**
     * 设置公交页面是否处于前台可见（用于调整追踪轮询频率与立即补拉）
     *
     * @param context 应用上下文
     * @param visible 是否可见
     */
    fun setForegroundVisible(context: Context, visible: Boolean) {
        init(context)
        foregroundVisible = visible
        if (visible && trackingSession.value?.active == true) {
            scope.launch {
                runCatching { refreshTracking(context.applicationContext) }
            }
        }
    }

    // 确保追踪轮询器在运行
    private fun ensurePoller() {
        if (trackingPollerJob?.isActive == true) return
        trackingPollerJob = scope.launch {
            while (isActive) {
                val ctx = appContextOrNull() ?: break
                val session = trackingSession.value ?: break
                if (!session.active) break
                runCatching { refreshTracking(ctx) }
                    .onFailure { Timber.w("[实时公交] 追踪轮询失败：${it.message}") }
                delay(if (foregroundVisible) 3000L else 10000L)
            }
        }
    }

    // 刷新追踪会话当前到站信息并触发提醒
    /**
     * 刷新追踪会话的下一班到站信息，更新常驻通知并在满足条件时发送到站提醒
     *
     * @param context 应用上下文
     */
    suspend fun refreshTracking(context: Context) = trackingMutex.withLock {
        val app = context.applicationContext
        val session = trackingSession.value ?: return@withLock
        if (!session.active) return@withLock
        val city = BusCity(cityId = session.cityId, cityName = session.cityName)
        try {
            val detail = fetchLineDetail(
                context = app,
                city = city,
                lineId = session.lineId,
                targetOrder = session.targetOrder.takeIf { it > 0 },
                stationId = session.targetStopId.takeIf { it.isNotBlank() },
                force = true,
            )
            val targetOrder = session.targetOrder
            val allBuses = detail.buses
            val specificBus = if (session.targetBusId.isNotBlank()) {
                allBuses.firstOrNull { it.busId == session.targetBusId }
            } else {
                null
            }
            val targetStopName = session.targetStopName.ifBlank {
                detail.stops.firstOrNull { it.order == targetOrder }?.name.orEmpty().ifBlank { "目标站" }
            }
            // 等待发车（上游可能在 depDesc、line.shortDesc 或 textTip 中标识）优先展示未发车，不做过站/到站判定
            val notDeparted = detail.operatingState == "未发车"
            // 已过站判定：指定车辆已超过目标站，或线路所有车辆都已超过目标站（未发车场景跳过）
            val passed = !notDeparted && targetOrder > 0 && (
                (specificBus != null && specificBus.order > targetOrder) ||
                    (allBuses.isNotEmpty() && allBuses.all { it.order > targetOrder })
                )
            if (passed) {
                val updated = session.copy(
                    lastStatusText = "已过站点（${targetStopName}），请重新追踪",
                    lastEtaText = "",
                    lastRemainingStops = 0,
                    active = false,
                )
                trackingSession.value = updated
                BusPrefs.saveTrackingSession(app, updated)
                BusReminder.cancelTrackingNotification(app)
                BusReminder.showArrivalNotification(
                    app,
                    updated,
                    "追踪车辆已驶过 ${targetStopName}，请重新选择车辆追踪",
                )
                return@withLock
            }
            val candidates = allBuses
                .filter { targetOrder <= 0 || it.order in 1..targetOrder }
                .sortedWith(
                    compareBy<LiveBus> { if (it.etaSeconds >= 0) it.etaSeconds else Int.MAX_VALUE }
                        .thenBy { it.order }
                )
            val bus = specificBus?.takeIf { targetOrder <= 0 || it.order <= targetOrder }
                ?: candidates.firstOrNull()
            val remaining = if (bus != null && bus.order > 0 && targetOrder > 0) {
                (targetOrder - bus.order).coerceAtLeast(0)
            } else {
                -1
            }
            val nextDeparture = detail.nextDepartureFromStart?.takeIf { it.isNotBlank() }
                ?: detail.line.firstTime.takeIf { it.isNotBlank() }
            val statusText = when {
                notDeparted -> buildString {
                    append("未发车")
                    if (!nextDeparture.isNullOrBlank()) append(" · 预计 ${nextDeparture} 发车")
                    val plate = (specificBus ?: bus)?.plateOrFleetNo
                    if (!plate.isNullOrBlank()) append(" · ${plate}")
                }
                bus != null -> {
                    val etaText = BusGeo.formatEta(bus.etaSeconds, bus.isArrived)
                    val remainText = if (remaining >= 0) " · 还有${remaining}站" else ""
                    val plateText = if (bus.plateOrFleetNo.isNotBlank()) " · ${bus.plateOrFleetNo}" else ""
                    "$etaText$remainText$plateText"
                }
                else -> detail.statusDescription.ifBlank { detail.operatingState }
            }
            var updated = session.copy(
                lastEtaText = if (bus != null && !notDeparted) {
                    BusGeo.formatEta(bus.etaSeconds, bus.isArrived)
                } else {
                    ""
                },
                lastRemainingStops = remaining,
                lastStatusText = statusText,
                active = true,
            )
            // 提醒策略：
            // 1) 未发车不提醒；
            // 2) 新车/换车首次提醒；
            // 3) 剩余 >=2 站时每减少一站提醒一次；
            // 4) 剩余 0~1 站（下一站即目标站）每 60 秒提醒一次；已到站仅提醒一次。
            val now = System.currentTimeMillis()
            if (!notDeparted && bus != null && remaining >= 0) {
                val sameBus = bus.busId == session.lastNotifiedBusId
                val shouldNotify = when {
                    !sameBus -> true
                    bus.isArrived -> session.lastNotifiedRemaining != 0
                    remaining <= 1 -> remaining != session.lastNotifiedRemaining ||
                        now - session.lastNotifyAtMillis >= 60_000L
                    else -> remaining < session.lastNotifiedRemaining
                }
                if (shouldNotify) {
                    val notifyText = buildString {
                        if (bus.isArrived) {
                            append("已到站")
                        } else {
                            append(BusGeo.formatEta(bus.etaSeconds, bus.isArrived))
                            if (remaining > 0) append(" · 还有${remaining}站")
                        }
                        if (bus.plateOrFleetNo.isNotBlank()) append(" · ${bus.plateOrFleetNo}")
                    }
                    BusReminder.showArrivalNotification(app, updated, notifyText)
                    updated = updated.copy(
                        lastNotifiedBusId = bus.busId,
                        lastNotifiedRemaining = remaining,
                        lastNotifyAtMillis = now,
                    )
                }
            }
            trackingSession.value = updated
            BusPrefs.saveTrackingSession(app, updated)
            BusReminder.showTrackingNotification(app, updated)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val failed = session.copy(lastStatusText = "刷新失败：${e.message ?: "网络异常"}")
            trackingSession.value = failed
            BusPrefs.saveTrackingSession(app, failed)
            BusReminder.showTrackingNotification(app, failed)
            throw e
        }
    }

    // 高德输入提示
    /**
     * 高德地点输入提示（SDK 优先，Web 兜底）
     *
     * @param context 应用上下文
     * @param keyword 关键词
     * @param locationGcj 当前位置（GCJ02，可空）
     * @return 提示列表
     */
    suspend fun searchTips(
        context: Context,
        keyword: String,
        locationGcj: BusLatLng? = null,
    ): List<BusTip> {
        val cityName = currentCity.value?.cityName ?: ""
        return amapGateway.searchTips(context, keyword, cityName, locationGcj)
    }

    // 高德公交算路
    /**
     * 高德公交路径规划（起点终点均为 GCJ02，SDK 优先，Web 兜底）
     *
     * @param context 应用上下文
     * @param origin 起点（GCJ02）
     * @param dest 终点（GCJ02）
     * @param originName 起点展示名
     * @param destName 终点展示名
     * @param destCityName 终点城市名（可空）
     * @return 换乘方案列表
     */
    suspend fun planTransit(
        context: Context,
        origin: BusLatLng,
        dest: BusLatLng,
        originName: String,
        destName: String,
        destCityName: String? = null,
    ): List<BusRouteScheme> {
        val cityName = currentCity.value?.cityName ?: ""
        return amapGateway.planTransit(
            context = context,
            origin = origin,
            dest = dest,
            cityName = cityName,
            destCityName = destCityName,
            originName = originName,
            destName = destName,
        )
    }

    // 高德逆地理地址（地图选点回显）
    /**
     * 根据 GCJ02 坐标逆地理编码获取地址名称（用于地图选点回显）
     *
     * @param context 应用上下文
     * @param point 坐标（GCJ02）
     * @return 地址信息；失败返回 null
     */
    suspend fun reverseGeocodeAddress(context: Context, point: BusLatLng): BusAddress? {
        return amapGateway.reverseGeocodeDetail(context, point.lat, point.lng)
    }

    // 高德周边公交站
    /**
     * 高德周边公交站检索（Web 服务）
     *
     * @param context 应用上下文
     * @param latGcj 纬度（GCJ02）
     * @param lngGcj 经度（GCJ02）
     * @param radiusMeters 半径（米）
     * @return 周边公交站列表
     */
    suspend fun nearbyAmapStops(
        context: Context,
        latGcj: Double,
        lngGcj: Double,
        radiusMeters: Int = 1000,
    ): List<BusAmapStop> {
        return amapGateway.nearbyBusStops(context, latGcj, lngGcj, radiusMeters)
    }

    // 高德地图可用状态
    /**
     * 获取高德 SDK 地图不可用原因（null 表示可用）
     *
     * @param context 应用上下文
     * @return 原因或 null
     */
    fun mapUnavailableReason(context: Context): String? = BusAmapManager.mapUnavailableReason(context)

    // 运行数据源自检
    /**
     * 运行车来了数据源自检（城市/搜索/附近站/线路/站点/时刻表），供诊断页展示
     *
     * @param context 应用上下文
     * @param lat 测试纬度（WGS84，可空；空则用北京默认坐标）
     * @param lng 测试经度（WGS84，可空）
     * @return 自检步骤结果列表
     */
    suspend fun runDiagnostics(
        context: Context,
        lat: Double? = null,
        lng: Double? = null,
    ): List<BusDiagStep> {
        init(context)
        val steps = ArrayList<BusDiagStep>()
        val citiesStarted = System.currentTimeMillis()
        val allCities = try {
            val list = provider.loadCities(context)
            if (list.isEmpty()) throw IllegalStateException("返回空城市列表")
            cities.value = list
            steps.add(
                BusDiagStep(
                    "城市列表",
                    true,
                    System.currentTimeMillis() - citiesStarted,
                    "共 ${list.size} 个城市",
                )
            )
            list
        } catch (e: Exception) {
            steps.add(
                BusDiagStep(
                    "城市列表",
                    false,
                    System.currentTimeMillis() - citiesStarted,
                    e.message ?: e.javaClass.simpleName,
                )
            )
            cities.value
        }
        val testCity = currentCity.value
            ?: allCities.firstOrNull { it.cityName.contains("北京") }
            ?: allCities.firstOrNull()
            ?: return steps
        val testLat = lat?.takeIf { it > 0.0 } ?: 39.909187
        val testLng = lng?.takeIf { it > 0.0 } ?: 116.397463
        val searchResult = runStep<BusSearchResult>(
            steps,
            "线路搜索",
            { r -> "线路 ${r.lines.size} 条 / 站点 ${r.stops.size} 个" },
        ) {
            val r = provider.search(context, testCity, "1路", testLat, testLng)
            if (r.lines.isEmpty() && r.stops.isEmpty()) throw IllegalStateException("无搜索结果")
            r
        }
        runStep(steps, "附近站点", { it }) {
            val list = provider.nearbyStops(context, testCity, testLat, testLng, 2)
            "返回 ${list.size} 个站点"
        }
        val firstLine = searchResult?.lines?.firstOrNull()?.directions?.firstOrNull()
        if (firstLine != null) {
            runStep(steps, "线路详情", { it }) {
                val d = provider.lineDetail(
                    context, testCity, firstLine.lineId, 1, null, testLat, testLng,
                )
                "站点 ${d.stops.size} 个 / 在途车 ${d.buses.size} 辆"
            }
        } else {
            steps.add(BusDiagStep("线路详情", false, 0L, "无可用搜索结果，跳过"))
        }
        val firstStop = searchResult?.stops?.firstOrNull() ?: nearbyStops.value.firstOrNull()
        if (firstStop != null) {
            runStep(steps, "站点详情", { it }) {
                val list = provider.stopDetail(context, testCity, firstStop, testLat, testLng)
                val lines = list.sumOf { it.lines.size }
                "站台 ${list.size} 个 / 线路 ${lines} 条"
            }
        } else {
            steps.add(BusDiagStep("站点详情", false, 0L, "无可用站点，跳过"))
        }
        if (firstLine != null) {
            runStep(steps, "时刻表", { it }) {
                val t = provider.timetable(
                    context, testCity, firstLine.lineId, firstLine.lineNo, firstLine.direction,
                )
                "今日 ${t.todayDepartures.size} 班 / 分段 ${t.segments.size} 个"
            }
        } else {
            steps.add(BusDiagStep("时刻表", false, 0L, "无可用线路，跳过"))
        }
        return steps
    }

    // 执行单个诊断步骤
    private suspend fun <T> runStep(
        steps: MutableList<BusDiagStep>,
        name: String,
        detailFormatter: (T) -> String = { "成功" },
        action: suspend () -> T,
    ): T? {
        val started = System.currentTimeMillis()
        return try {
            val result = action()
            steps.add(
                BusDiagStep(
                    name,
                    true,
                    System.currentTimeMillis() - started,
                    detailFormatter(result),
                )
            )
            result
        } catch (e: Exception) {
            steps.add(
                BusDiagStep(
                    name,
                    false,
                    System.currentTimeMillis() - started,
                    e.message ?: e.javaClass.simpleName,
                )
            )
            null
        }
    }

    // 清空全部收藏
    /**
     * 清空全部收藏（线路/站点/路线）
     *
     * @param context 应用上下文
     */
    fun clearAllFavorites(context: Context) {
        init(context)
        favoriteLines.value = emptyList()
        favoriteStops.value = emptyList()
        favoriteRoutes.value = emptyList()
        BusPrefs.saveFavoriteLines(context, emptyList())
        BusPrefs.saveFavoriteStops(context, emptyList())
        BusPrefs.saveFavoriteRoutes(context, emptyList())
    }

    // 清理运行期缓存
    /**
     * 清理运行期缓存（线路详情/站点补全/附近站内存缓存）
     */
    fun clearMemoryCaches() {
        lineDetailCache.clear()
        nearbyStops.value = emptyList()
    }
}
