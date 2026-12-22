package my.bridge.com.bus.provider

import android.content.Context

import my.bridge.com.bus.BusCity
import my.bridge.com.bus.BusLineDetail
import my.bridge.com.bus.BusSearchResult
import my.bridge.com.bus.BusStopInfo
import my.bridge.com.bus.BusTimetable

/**
 * 实时公交统一数据源接口：默认实现为车来了直连，后续可替换为自建服务/本地规则。
 */
interface BusProvider {

    // 加载支持的城市列表
    /**
     * 加载支持的城市列表（网络优先，失败回退缓存/内置资产）
     *
     * @param context 应用上下文
     * @return 城市列表
     */
    suspend fun loadCities(context: Context): List<BusCity>

    // 根据经纬度反查城市名称（WGS84）
    /**
     * 根据 WGS84 经纬度反查所在城市名称
     *
     * @param context 应用上下文
     * @param lat 纬度（WGS84）
     * @param lng 经度（WGS84）
     * @return 清洗后的城市名（不含「市」）；失败返回 null
     */
    suspend fun resolveCityNameByLocation(context: Context, lat: Double, lng: Double): String?

    // 关键词搜索线路与站点
    /**
     * 关键词搜索线路与站点
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param keyword 关键词（汉字/拼音/首字母）
     * @param userLat 用户纬度（WGS84，可为空）
     * @param userLng 用户经度（WGS84，可为空）
     * @return 搜索结果
     */
    suspend fun search(
        context: Context,
        city: BusCity,
        keyword: String,
        userLat: Double? = null,
        userLng: Double? = null,
    ): BusSearchResult

    // 获取附近站点与实时到站
    /**
     * 获取附近公交站点及途经线路实时到站
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param lat 用户纬度（WGS84）
     * @param lng 用户经度（WGS84）
     * @param limit 最多返回站点数
     * @return 附近站点列表
     */
    suspend fun nearbyStops(
        context: Context,
        city: BusCity,
        lat: Double,
        lng: Double,
        limit: Int = 4,
    ): List<BusStopInfo>

    // 获取站点详情（含多物理站台）
    /**
     * 获取站点详情（物理站台/同名站台 + 途经线路实时到站 + 地铁换乘）
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param stop 目标站点（需带 stopId/physicalStId/namesakeStId/lat/lng）
     * @param userLat 用户纬度（WGS84，可为空）
     * @param userLng 用户经度（WGS84，可为空）
     * @return 站点列表（多物理站台时含多个）
     */
    suspend fun stopDetail(
        context: Context,
        city: BusCity,
        stop: BusStopInfo,
        userLat: Double? = null,
        userLng: Double? = null,
    ): List<BusStopInfo>

    // 获取线路详情（站表+在途车辆）
    /**
     * 获取线路详情（站表、在途车辆、换向方向、运营状态）
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param lineId 线路方向 ID
     * @param targetOrder 目标候车站序（可选，用于精确 ETA）
     * @param stationId 目标候车站 ID（可选）
     * @param lat 用户纬度（WGS84，可为空）
     * @param lng 用户经度（WGS84，可为空）
     * @return 线路详情
     */
    suspend fun lineDetail(
        context: Context,
        city: BusCity,
        lineId: String,
        targetOrder: Int? = null,
        stationId: String? = null,
        lat: Double? = null,
        lng: Double? = null,
    ): BusLineDetail

    // 获取线路时刻表
    /**
     * 获取线路首站发车时刻表
     *
     * @param context 应用上下文
     * @param city 当前城市
     * @param lineId 线路方向 ID
     * @param lineNo 线路号
     * @param direction 方向（0/1）
     * @return 时刻表
     */
    suspend fun timetable(
        context: Context,
        city: BusCity,
        lineId: String,
        lineNo: String,
        direction: Int,
    ): BusTimetable
}
