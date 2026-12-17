package my.bridge.com.aggmonitor

/**
 * 聚合监控内置默认账号密码（用户提供并授权，作为 App 首次启动的默认凭据）。
 *
 * 六平台共用同一登录手机号，密码各不相同（见参考项目 docs/小翼管家/00-总索引.md 等文档）：
 * - 爱国者：qwe951753
 * - 大华云联：qwe951753+-
 * - 小翼管家：Wzs951753+
 * - 乔安智联：qwe951753
 * - 和家亲：Qwe951753
 * - 千里眼：Wzs8674128
 *
 * 说明：仅在本地无用户凭据时自动预置，用户改用自己的账号后不会被覆盖。
 */
object AggDefaults {

    /** 六平台共用默认手机号。 */
    const val USERNAME = "13355009078"

    /** 小翼管家直播 ehome accessToken（参考客户端当前凭据，到期 2026-12-28，可在凭据中覆盖）。 */
    const val XIAOYI_EHOME_TOKEN = "9015201c75844c2388569737fbc83ccf"

    /** 平台 → 默认密码。 */
    private val PASSWORDS = mapOf(
        AggPlatform.WOSEE to "qwe951753",
        AggPlatform.DAHUA to "qwe951753+-",
        AggPlatform.XIAOYI to "Wzs951753+",
        AggPlatform.QIAOAN to "qwe951753",
        AggPlatform.HEJIAQIN to "Qwe951753",
        AggPlatform.QLY to "Wzs8674128",
    )

    /** 参考 PC 客户端当前昵称映射（%APPDATA%\AggClient\nicknames.json，2026-12-17 拷贝）。 */
    val NICKNAMES: Map<AggPlatform, Map<String, String>> = mapOf(
        AggPlatform.DAHUA to linkedMapOf(
            "5F06CC5PBZ59979" to "家里-阳台",
            "7K086D8PAG00796" to "桃园-北门",
            "7K086D8PAG00702" to "桃园-南门",
        ),
        AggPlatform.QIAOAN to linkedMapOf(
            "0VTDTO0STH0NGN4RY11B" to "乔安室内39",
            "6LDBWA2GNXBGYRRL111A#0" to "前楼-球机",
            "6LDBWA2GNXBGYRRL111A#1" to "前楼-枪机",
        ),
        AggPlatform.XIAOYI to linkedMapOf(
            "3QHBG77483XUJWF" to "客厅",
        ),
        AggPlatform.QLY to linkedMapOf(
            "14801f029e9d" to "C4651-V10s",
        ),
        AggPlatform.HEJIAQIN to linkedMapOf(
            "1173572000220568" to "CM2P-S400",
            "4999050000030783" to "GST-G360-CM",
        ),
    )

    /** 取某平台默认密码（未配置返回空串）。 */
    fun password(platform: AggPlatform): String = PASSWORDS[platform].orEmpty()

    /** 构造某平台默认凭据字典（含平台额外固定字段）。 */
    fun cred(platform: AggPlatform): Map<String, String> {
        val out = linkedMapOf(
            "username" to USERNAME,
            "password" to password(platform),
        )
        when (platform) {
            AggPlatform.WOSEE -> out["app_id"] = "6527214"
            AggPlatform.DAHUA -> out["company_id"] = "701359971"
            AggPlatform.XIAOYI -> out["ehomeToken"] = XIAOYI_EHOME_TOKEN
            AggPlatform.HEJIAQIN -> out["deviceSn"] = "1173572000220568"
            else -> {}
        }
        return out
    }
}
