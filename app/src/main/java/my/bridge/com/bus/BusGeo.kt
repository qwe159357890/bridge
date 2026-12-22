package my.bridge.com.bus

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 实时公交地理与展示工具：WGS84/GCJ02 坐标转换、距离计算、ETA 文案与站名清洗。
 */
object BusGeo {

    private const val EARTH_RADIUS = 6371000.0
    private const val PI = 3.14159265358979323846
    private const val X_PI = PI * 3000.0 / 180.0
    private const val A = 6378245.0
    private const val EE = 0.00669342162296594323

    // 计算两点间球面距离（米）
    /**
     * 计算两点间球面距离（米）
     *
     * @param lat1 点1纬度
     * @param lng1 点1经度
     * @param lat2 点2纬度
     * @param lng2 点2经度
     * @return 距离（米）
     */
    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Int {
        if (lat1 == 0.0 && lng1 == 0.0) return 0
        if (lat2 == 0.0 && lng2 == 0.0) return 0
        val radLat1 = lat1 * PI / 180.0
        val radLat2 = lat2 * PI / 180.0
        val deltaLat = radLat1 - radLat2
        val deltaLng = (lng1 - lng2) * PI / 180.0
        val s = 2 * asin(
            sqrt(
                sin(deltaLat / 2) * sin(deltaLat / 2) +
                    cos(radLat1) * cos(radLat2) * sin(deltaLng / 2) * sin(deltaLng / 2)
            )
        )
        return (s * EARTH_RADIUS).toInt()
    }

    // 格式化距离文案
    /**
     * 格式化距离文案
     *
     * @param meters 距离（米）
     * @return 如「120米」「1.2公里」；无效返回空串
     */
    fun formatDistance(meters: Int?): String {
        if (meters == null || meters <= 0) return ""
        return if (meters < 1000) {
            "${meters}米"
        } else {
            "%.1f公里".format(meters / 1000.0)
        }
    }

    // 格式化到站倒计时文案
    /**
     * 格式化到站倒计时文案
     *
     * @param etaSeconds 预计到站秒数，负数表示未知
     * @param isArrived 是否已到站
     * @return 中文倒计时/进站文案
     */
    fun formatEta(etaSeconds: Int, isArrived: Boolean = false): String {
        if (isArrived) return "已到站"
        if (etaSeconds < 0) return "—"
        if (etaSeconds <= 30) return "即将到站"
        val minutes = (etaSeconds + 59) / 60
        return if (minutes <= 1) "1分钟内" else "约${minutes}分钟"
    }

    // 清洗公交车牌/车次展示文本
    /**
     * 清洗公交车牌/车次展示文本，去除不可见字符与多余空白
     *
     * @param raw 原始车牌或车次文本
     * @return 清洗后的文本
     */
    fun sanitizePlate(raw: String): String {
        val cleaned = raw.replace("\u00A0", " ").replace("\u3000", " ").trim()
            .replace(Regex("\\s+"), "")
        return cleaned.trim('-', '_', '|')
    }

    // 判断是否为纯地铁站名
    /**
     * 判断站点名称是否属于纯地铁站（用于过滤地铁站）
     *
     * @param name 站点名称
     * @return true 表示纯地铁站
     */
    fun isPureSubwayStationName(name: String): Boolean {
        val n = name.trim()
        if (n.isEmpty()) return false
        return n.contains("地铁站") || n.contains("地铁口") ||
            Regex("^\\d+号线.*站$").matches(n) || n.endsWith("地铁站")
    }

    // 判断坐标是否在中国境外（GCJ02 转换不处理境外）
    /**
     * 判断坐标是否在中国境外
     *
     * @param lat 纬度
     * @param lng 经度
     * @return true 表示境外
     */
    fun outOfChina(lat: Double, lng: Double): Boolean {
        return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271
    }

    // 转换纬度偏移量
    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    // 转换经度偏移量
    private fun transformLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }

    // WGS84 转 GCJ02
    /**
     * WGS84 坐标转 GCJ02 坐标（用于高德地图/算路展示与请求）
     *
     * @param lat WGS84 纬度
     * @param lng WGS84 经度
     * @return GCJ02 坐标
     */
    fun wgs84ToGcj02(lat: Double, lng: Double): BusLatLng {
        if (lat == 0.0 && lng == 0.0) return BusLatLng(0.0, 0.0)
        if (outOfChina(lat, lng)) return BusLatLng(lat, lng)
        var dLat = transformLat(lng - 105.0, lat - 35.0)
        var dLng = transformLng(lng - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((A * (1 - EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (A / sqrtMagic * cos(radLat) * PI)
        return BusLatLng(lat + dLat, lng + dLng)
    }

    // GCJ02 转 WGS84
    /**
     * GCJ02 坐标转 WGS84 坐标（高德位置回传给车来了接口前使用）
     *
     * @param lat GCJ02 纬度
     * @param lng GCJ02 经度
     * @return WGS84 坐标
     */
    fun gcj02ToWgs84(lat: Double, lng: Double): BusLatLng {
        if (lat == 0.0 && lng == 0.0) return BusLatLng(0.0, 0.0)
        if (outOfChina(lat, lng)) return BusLatLng(lat, lng)
        val gcj = wgs84ToGcj02(lat, lng)
        return BusLatLng(lat * 2 - gcj.lat, lng * 2 - gcj.lng)
    }

    // 计算车辆在相邻两站连线上的投影进度（0..1）
    /**
     * 计算车辆在上一站与当前站连线上的投影进度，用于走向图车辆位置绘制
     *
     * @param busLat 车辆纬度
     * @param busLng 车辆经度
     * @param prevStop 上一站坐标，不存在时传 null
     * @param targetStop 目标站坐标，不存在时传 null
     * @param isArrived 是否已到站
     * @return 0..1 的进度；无法计算返回 -1
     */
    fun segmentProgress(
        busLat: Double,
        busLng: Double,
        prevStop: BusStop?,
        targetStop: BusStop?,
        isArrived: Boolean,
    ): Float {
        if (busLat == 0.0 && busLng == 0.0) return -1f
        if (isArrived) return 1f
        if (prevStop == null && targetStop == null) return -1f
        if (prevStop == null) return 0.5f
        if (targetStop == null) return 0.5f
        val ax = prevStop.lng
        val ay = prevStop.lat
        val bx = targetStop.lng
        val by = targetStop.lat
        val px = busLng
        val py = busLat
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 <= 1e-12) return 0f
        val t = ((px - ax) * dx + (py - ay) * dy) / len2
        return t.coerceIn(0.0, 1.0).toFloat()
    }

    // 格式化高德经纬度字符串（lng,lat）
    /**
     * 把 lat/lng 组装为高德需要的 "lng,lat" 字符串（GCJ02）
     *
     * @param lat 纬度
     * @param lng 经度
     * @return "经度,纬度" 字符串，保留 6 位小数
     */
    fun lngLatString(lat: Double, lng: Double): String {
        return "%.6f,%.6f".format(lng, lat)
    }

    // 解析高德 "lng,lat" 字符串
    /**
     * 解析高德 "lng,lat" 字符串为坐标
     *
     * @param text 高德经纬度字符串
     * @return 坐标；格式不合法返回 null
     */
    fun parseLngLat(text: String?): BusLatLng? {
        val parts = text?.split(",") ?: return null
        if (parts.size != 2) return null
        val lng = parts[0].trim().toDoubleOrNull() ?: return null
        val lat = parts[1].trim().toDoubleOrNull() ?: return null
        if (lng == 0.0 && lat == 0.0) return null
        return BusLatLng(lat, lng)
    }

    // 解析高德多段 polyline 字符串
    /**
     * 解析高德返回的 polyline 坐标串（"lng,lat;lng,lat;..."）
     *
     * @param polyline 高德 polyline 字符串
     * @return 坐标点列表（GCJ02）
     */
    fun parsePolyline(polyline: String?): List<BusLatLng> {
        if (polyline.isNullOrBlank()) return emptyList()
        return polyline.split(";").mapNotNull { parseLngLat(it) }
    }
}
