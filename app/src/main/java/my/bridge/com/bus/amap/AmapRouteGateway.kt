package my.bridge.com.bus.amap

import android.content.Context

import timber.log.Timber

import my.bridge.com.bus.BusAddress
import my.bridge.com.bus.BusAmapStop
import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusLatLng
import my.bridge.com.bus.BusRouteScheme
import my.bridge.com.bus.BusTip
import my.bridge.com.bus.provider.BusDataException

/**
 * 高德路线网关：SDK 优先，失败自动回落 Web 服务；统一补全方案标签与坐标格式。
 */
class AmapRouteGateway {

    private val webClient = AmapWebClient()

    // 输入提示（SDK 优先，Web 兜底）
    /**
     * 搜索地点输入提示：SDK 优先，失败或不可用时回落 Web 服务
     *
     * @param context 应用上下文
     * @param keyword 关键词
     * @param cityName 城市名
     * @param location 当前定位（GCJ02，可空）
     * @return 输入提示列表
     */
    suspend fun searchTips(
        context: Context,
        keyword: String,
        cityName: String,
        location: BusLatLng? = null,
    ): List<BusTip> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return emptyList()
        var sdkError: Exception? = null
        if (BusAmapManager.applyKey(context)) {
            try {
                val sdkResult = AmapSdkService(context).searchTips(kw, cityName, location)
                if (sdkResult.isNotEmpty()) return sdkResult
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                sdkError = e
                Timber.w("[实时公交] 高德 SDK 输入提示失败，回落 Web：${e.message}")
            }
        }
        val webKey = BusAmapConfig.webKey(context)
        if (webKey.isNotBlank()) {
            val locationText = location?.let { BusGeo.lngLatString(it.lat, it.lng) }
            return webClient.inputTips(kw, cityName, webKey, locationText)
        }
        throw sdkError ?: BusDataException("高德输入提示不可用", "AMAP_TIPS_UNAVAILABLE")
    }

    // 公交算路（SDK 优先，Web 兜底）
    /**
     * 公交路径规划：SDK 优先，失败或不可用时回落 Web 服务，并补全「最快/少换乘/少走路」标签
     *
     * @param context 应用上下文
     * @param origin 起点（GCJ02）
     * @param dest 终点（GCJ02）
     * @param cityName 起点城市名
     * @param destCityName 终点城市名（跨城可空）
     * @param originName 起点展示名
     * @param destName 终点展示名
     * @return 带标签的换乘方案列表
     */
    suspend fun planTransit(
        context: Context,
        origin: BusLatLng,
        dest: BusLatLng,
        cityName: String,
        destCityName: String? = null,
        originName: String = "起点",
        destName: String = "终点",
    ): List<BusRouteScheme> {
        var sdkError: Exception? = null
        if (BusAmapManager.applyKey(context)) {
            try {
                val sdkResult = AmapSdkService(context).planTransit(
                    origin = origin,
                    dest = dest,
                    cityName = cityName,
                    destCityName = destCityName,
                    originName = originName,
                    destName = destName,
                )
                if (sdkResult.isNotEmpty()) {
                    Timber.i("[实时公交] 高德算路来源=Android平台SDK，方案数=${sdkResult.size}")
                    return assignTags(sdkResult)
                }
                Timber.w("[实时公交] 高德 SDK 算路返回空方案，准备尝试 Web 服务兜底")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                sdkError = e
                Timber.w("[实时公交] 高德算路来源=Web服务兜底（Android平台SDK调用失败：${e.message}）")
            }
        } else {
            Timber.w(
                "[实时公交] 高德算路来源=Web服务兜底（Android平台SDK不可用：${BusAmapManager.lastError() ?: "未通过Key/ABI检查"}）"
            )
        }
        val webKey = BusAmapConfig.webKey(context)
        if (webKey.isBlank()) {
            throw sdkError ?: BusDataException("高德算路不可用：未配置 Web 服务 Key", "AMAP_NO_WEB_KEY")
        }
        val webResult = webClient.planTransit(
            originLngLat = BusGeo.lngLatString(origin.lat, origin.lng),
            destLngLat = BusGeo.lngLatString(dest.lat, dest.lng),
            cityName = cityName,
            destCityName = destCityName,
            key = webKey,
            originName = originName,
            destName = destName,
        )
        Timber.i("[实时公交] 高德算路完成：来源=Web服务Key，方案数=${webResult.size}")
        return assignTags(webResult)
    }

    // 逆地理（Web 服务，返回城市名）
    /**
     * 调用高德 Web 逆地理编码获取城市名
     *
     * @param context 应用上下文
     * @param latGcj 纬度（GCJ02）
     * @param lngGcj 经度（GCJ02）
     * @return 城市名；失败或无 Key 返回 null
     */
    suspend fun reverseGeocodeCity(context: Context, latGcj: Double, lngGcj: Double): String? {
        val key = BusAmapConfig.webKey(context)
        if (key.isBlank()) return null
        return runCatching { webClient.reverseGeocodeCity(latGcj, lngGcj, key) }
            .onFailure { Timber.w("[实时公交] 高德逆地理失败：${it.message}") }
            .getOrNull()
    }

    // 逆地理详情（Web 服务）
    /**
     * 调用高德 Web 逆地理编码获取地址详情（地图选点回显）
     *
     * @param context 应用上下文
     * @param latGcj 纬度（GCJ02）
     * @param lngGcj 经度（GCJ02）
     * @return 地址详情；失败或无 Key 返回 null
     */
    suspend fun reverseGeocodeDetail(context: Context, latGcj: Double, lngGcj: Double): BusAddress? {
        val key = BusAmapConfig.webKey(context)
        if (key.isBlank()) return null
        return runCatching { webClient.reverseGeocodeDetail(latGcj, lngGcj, key) }
            .onFailure { Timber.w("[实时公交] 高德逆地理详情失败：${it.message}") }
            .getOrNull()
    }

    // 周边公交站（Web 服务）
    /**
     * 高德周边公交站检索（Web 服务）
     *
     * @param context 应用上下文
     * @param latGcj 中心点纬度（GCJ02）
     * @param lngGcj 中心点经度（GCJ02）
     * @param radiusMeters 半径（米）
     * @return 周边公交站列表
     */
    suspend fun nearbyBusStops(
        context: Context,
        latGcj: Double,
        lngGcj: Double,
        radiusMeters: Int = 1000,
    ): List<BusAmapStop> {
        val key = BusAmapConfig.webKey(context)
        if (key.isBlank()) return emptyList()
        return runCatching { webClient.nearbyBusStops(latGcj, lngGcj, key, radiusMeters) }
            .onFailure { Timber.w("[实时公交] 高德周边公交站失败：${it.message}") }
            .getOrDefault(emptyList())
    }

    // 为方案计算「最快/少换乘/少走路」标签
    /**
     * 按方案集合计算并附加「最快 / 少换乘 / 少走路」标签
     *
     * @param schemes 换乘方案列表
     * @return 附带标签后的方案列表
     */
    fun assignTags(schemes: List<BusRouteScheme>): List<BusRouteScheme> {
        if (schemes.isEmpty()) return schemes
        val minDuration = schemes.minOf { it.durationMinutes }
        val minTransfer = schemes.minOf { it.transferCount }
        val minWalk = schemes.minOf { it.walkingMeters }
        return schemes.map { scheme ->
            val tags = ArrayList<String>()
            if (scheme.durationMinutes == minDuration) tags.add("最快")
            if (scheme.transferCount == minTransfer) tags.add("少换乘")
            if (scheme.walkingMeters == minWalk) tags.add("少走路")
            scheme.copy(tags = tags)
        }
    }
}
