package my.bridge.com.bus.provider

import android.content.Context

import my.bridge.com.bus.BusPrefs

/**
 * 车来了协议集中配置（唯一事实源）：
 * 域名候选、端点路径、默认查询参数、请求头、签名盐、AES 密钥、超时。
 * 协议变化时优先只改本文件；域名与部分参数支持在「我的 → 诊断」运行期覆盖。
 */
object ChelaileConfig {

    const val DEFAULT_DOMAIN = "https://web.chelaile.net.cn"

    val DEFAULT_DOMAINS = listOf(DEFAULT_DOMAIN)

    // 端点路径（相对域名）
    const val PATH_CITIES = "/wwd/ncitylist"
    const val PATH_REVERSE_GEOCODE = "/api/transfer/transit!getLocationByGps.action"
    const val PATH_SEARCH = "/api/bus/query!nSearch.action"
    const val PATH_NEARBY = "/api/bus/stop!encryptedHomePage.action"
    const val PATH_STOP_DETAIL = "/api/bus/stop!encryptedPhyStnDetail.action"
    const val PATH_LINE_DETAIL = "/api/bus/line!encryptedLineDetail.action"
    const val PATH_BUS_DETAIL = "/api/bus/line!encryptedBusDetail.action"
    const val PATH_TIMETABLE = "/api/bus/line!preStartTimetableNew.action"

    // 默认查询参数（插入顺序参与 MD5 签名）
    val DEFAULT_PARAMS: LinkedHashMap<String, String> = linkedMapOf(
        "s" to "h5",
        "wxs" to "wx_app",
        "sign" to "1",
        "h5RealData" to "1",
        "v" to "3.11.28",
        "src" to "weixinapp_cx",
        "ctm_mp" to "mp_wx",
        "vc" to "2",
        "favoriteGray" to "1",
        "gpstype" to "wgs",
        "geo_type" to "wgs",
        "scene" to "1256",
    )

    // 车来了小程序公开 AppID（用于构造 Referer 请求头）
    private const val MINI_PROGRAM_APP_ID = "wx71d589ea01ce3321"

    // 模拟微信小程序请求头（Host 由 OkHttp 按实际域名自动设置，不写死）
    val REQUEST_HEADERS: Map<String, String> = linkedMapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/132.0.0.0 Safari/537.36 MicroMessenger/7.0.20.1781(0x6700143B) " +
            "NetType/WIFI MiniProgramEnv/Windows WindowsWechat/WMPF WindowsWechat(0x63090a13) " +
            "UnifiedPCWindowsWechat(0xf254160a) XWEB/18055",
        "xweb_xhr" to "1",
        "Accept" to "*/*",
        "Sec-Fetch-Site" to "cross-site",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Dest" to "empty",
        "Referer" to "https://servicewechat.com/$MINI_PROGRAM_APP_ID/814/page-frame.html",
        "Accept-Language" to "zh-CN,zh;q=0.9",
    )

    // 签名盐与 AES 密钥（旧版 v0.1.13 协议常量；协议升级时集中在此修改）
    const val SIGN_SALT = "qwihrnbtmj"
    const val AES_KEY_WX = "FF32AE65FBFD19414EAAFF6291A54B42"
    const val AES_KEY_H5 = "422556651C7F7B2B5C266EED06068230"

    const val CONNECT_TIMEOUT_SEC = 5L
    const val READ_TIMEOUT_SEC = 10L

    // 获取生效的域名候选列表
    /**
     * 获取生效的车来了域名候选列表：用户覆盖优先（按输入顺序），否则用内置默认域名
     *
     * @param context 应用上下文
     * @return 按尝试顺序排列的域名列表（不含尾部斜杠）
     */
    fun domains(context: Context): List<String> {
        val override = BusPrefs.chelaileDomainsOverride(context)
        val merged = (override + DEFAULT_DOMAINS).map { it.trim().trimEnd('/') }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
            .distinct()
        return if (merged.isEmpty()) DEFAULT_DOMAINS else merged
    }

    // 获取生效的默认查询参数
    /**
     * 获取生效的车来了默认查询参数（内置参数 + 运行期覆盖的 v/src/scene）
     *
     * @param context 应用上下文
     * @return 保持插入顺序的参数表
     */
    fun params(context: Context): LinkedHashMap<String, String> {
        val map = LinkedHashMap(DEFAULT_PARAMS)
        BusPrefs.chelaileParamOverride(context, "v").takeIf { it.isNotBlank() }?.let { map["v"] = it }
        BusPrefs.chelaileParamOverride(context, "src").takeIf { it.isNotBlank() }?.let { map["src"] = it }
        BusPrefs.chelaileParamOverride(context, "scene").takeIf { it.isNotBlank() }?.let { map["scene"] = it }
        return map
    }
}
