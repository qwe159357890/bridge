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

    /** 平台 → 默认密码。 */
    private val PASSWORDS = mapOf(
        AggPlatform.WOSEE to "qwe951753",
        AggPlatform.DAHUA to "qwe951753+-",
        AggPlatform.XIAOYI to "Wzs951753+",
        AggPlatform.QIAOAN to "qwe951753",
        AggPlatform.HEJIAQIN to "Qwe951753",
        AggPlatform.QLY to "Wzs8674128",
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
            AggPlatform.HEJIAQIN -> out["deviceSn"] = "1173572000220568"
            else -> {}
        }
        return out
    }
}
