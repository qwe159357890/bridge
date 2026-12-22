package my.bridge.com.bus

/**
 * 实时公交领域模型（数据层与 UI 层共用，字段语义与车来了/高德协议解耦）。
 */

// 坐标点（lat/lng，默认 WGS84；高德地图相关模型使用 GCJ02）
data class BusLatLng(
    val lat: Double,
    val lng: Double,
)

// 城市条目
data class BusCity(
    val cityId: String,
    val cityName: String,
    val pinyin: String = "",
    val province: String = "",
    val supportSubway: Boolean = false,
    val isHot: Boolean = false,
)

// 线路方向（车来了 lineId 唯一标识一条方向线路）
data class BusLineDirection(
    val lineId: String,
    val name: String,
    val lineNo: String = "",
    val direction: Int = 0,
    val startStop: String = "",
    val endStop: String = "",
    val firstTime: String = "",
    val lastTime: String = "",
    val price: String = "",
)

// 线路摘要（同一线路号折叠正反方向）
data class BusLineSummary(
    val groupKey: String,
    val name: String,
    val lineNo: String = "",
    val directions: List<BusLineDirection> = emptyList(),
)

// 站点
data class BusStop(
    val stopId: String,
    val name: String,
    val order: Int = 0,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val physicalStId: String? = null,
    val namesakeStId: String? = null,
    val metroTransfers: List<String> = emptyList(),
)

// 在途车辆
data class LiveBus(
    val busId: String,
    val plateOrFleetNo: String = "",
    val order: Int = 0,
    val etaSeconds: Int = -1,
    val distanceToTargetMeters: Int? = null,
    val speedKmh: Double = 0.0,
    val capacityLevel: Int = 0,
    val isArrived: Boolean = false,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val segmentProgress: Float = -1f,
    val expectedArrivalTimeText: String? = null,
    val nextStopName: String? = null,
)

// 站点下某条线路的实时状态
data class StopLineStatus(
    val line: BusLineDirection,
    val targetOrder: Int = 0,
    val targetStopId: String = "",
    val targetStopName: String = "",
    val statusText: String = "",
    val preArrivalTime: String? = null,
    val approachingBuses: List<LiveBus> = emptyList(),
)

// 站点信息（附近站/搜索结果/站点详情通用）
data class BusStopInfo(
    val stopId: String,
    val name: String,
    val distanceMeters: Int? = null,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val physicalStId: String? = null,
    val namesakeStId: String? = null,
    val lines: List<StopLineStatus> = emptyList(),
    val subwayLineNames: List<String> = emptyList(),
)

// 线路详情
data class BusLineDetail(
    val line: BusLineDirection,
    val reverseDirection: BusLineDirection? = null,
    val stops: List<BusStop> = emptyList(),
    val buses: List<LiveBus> = emptyList(),
    val operatingState: String = "运行中",
    val statusDescription: String = "",
    val nextDepartureFromStart: String? = null,
    val targetOrder: Int = 0,
    val updatedAtMillis: Long = 0L,
)

// 线路搜索或站点搜索的结果
data class BusSearchResult(
    val keyword: String = "",
    val lines: List<BusLineSummary> = emptyList(),
    val stops: List<BusStopInfo> = emptyList(),
)

// 时刻表分段
data class BusTimetableSegment(
    val fromTime: String = "",
    val toTime: String = "",
    val intervalMinutes: Int = -1,
    val intervalTips: String = "",
    val departures: List<String> = emptyList(),
)

// 线路时刻表
data class BusTimetable(
    val lineId: String = "",
    val lineName: String = "",
    val nextDeparture: String? = null,
    val nextDepartureSource: String = "",
    val todayDepartures: List<String> = emptyList(),
    val yesterdayDepartures: List<String> = emptyList(),
    val segments: List<BusTimetableSegment> = emptyList(),
    val depDesc: String = "",
)

// 收藏线路
data class BusFavoriteLine(
    val cityId: String,
    val cityName: String,
    val lineId: String,
    val lineName: String,
    val lineNo: String = "",
    val direction: Int = 0,
    val startStop: String = "",
    val endStop: String = "",
    val targetStopId: String = "",
    val targetStopName: String = "",
    val targetOrder: Int = 0,
    val group: String = "",
    val order: Int = 0,
)

// 收藏站点
data class BusFavoriteStop(
    val cityId: String,
    val cityName: String,
    val stopId: String,
    val stopName: String,
    val physicalStId: String? = null,
    val namesakeStId: String? = null,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val group: String = "",
    val order: Int = 0,
)

// 收藏换乘路线
data class BusFavoriteRoute(
    val cityName: String = "",
    val originName: String,
    val originLat: Double,
    val originLng: Double,
    val destName: String,
    val destLat: Double,
    val destLng: Double,
    val title: String = "",
    val order: Int = 0,
)

// 追踪会话
data class BusTrackingSession(
    val cityId: String,
    val cityName: String,
    val lineId: String,
    val lineName: String,
    val lineNo: String = "",
    val direction: Int = 0,
    val startStop: String = "",
    val endStop: String = "",
    val targetStopId: String = "",
    val targetStopName: String = "",
    val targetOrder: Int = 0,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val remindAheadMinutes: Int = 2,
    val remindAheadStops: Int = 1,
    val targetBusId: String = "",
    val lastNotifiedBusId: String = "",
    val lastNotifiedRemaining: Int = Int.MIN_VALUE,
    val lastNotifyAtMillis: Long = 0L,
    val lastEtaText: String = "",
    val lastRemainingStops: Int = -1,
    val lastStatusText: String = "",
    val active: Boolean = true,
)

// 一起等（站点多线路合等）
data class BusWatchTogether(
    val cityId: String,
    val cityName: String,
    val stopId: String,
    val stopName: String,
    val physicalStId: String? = null,
    val namesakeStId: String? = null,
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val lineIds: List<String> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
)

// 高德输入提示条目
data class BusTip(
    val id: String = "",
    val name: String,
    val address: String = "",
    val district: String = "",
    val cityName: String = "",
    val lng: Double = 0.0,
    val lat: Double = 0.0,
)

// 高德逆地理地址（地图选点回显用）
data class BusAddress(
    val name: String,
    val city: String = "",
    val district: String = "",
)

// 换乘方案分段
data class BusRouteSegment(
    val type: String, // walk / bus / subway
    val title: String,
    val lineName: String = "",
    val startName: String = "",
    val endName: String = "",
    val durationSeconds: Int = 0,
    val distanceMeters: Int = 0,
    val viaStops: Int = 0,
    val points: List<BusLatLng> = emptyList(),
)

// 换乘方案
data class BusRouteScheme(
    val title: String,
    val durationMinutes: Int,
    val walkingMeters: Int,
    val costYuan: String,
    val transferCount: Int,
    val tags: List<String> = emptyList(),
    val segments: List<BusRouteSegment> = emptyList(),
    val allPoints: List<BusLatLng> = emptyList(),
    val originName: String = "",
    val destName: String = "",
)

// 周边公交站（高德）
data class BusAmapStop(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val linesSummary: String = "",
    val distanceMeters: Int? = null,
)

// 页面内轻量提示（非异常）
data class BusRuntimeMessage(
    val text: String,
    val isError: Boolean = false,
)
