package my.bridge.com.query

import android.content.Context
import android.content.SharedPreferences

/**
 * 查询工具配置持久化（v0.3.030）。
 *
 * 记忆油价/天气的默认查询城市，下次进入自动带出。
 */
object QueryPrefs {

    private const val SP_NAME = "query_tools"
    private const val KEY_OIL_CITY = "oil_city"
    private const val KEY_WEATHER_CITY = "weather_city"

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    fun oilCity(context: Context): String =
        sp(context).getString(KEY_OIL_CITY, OilApi.DEFAULT_CITY) ?: OilApi.DEFAULT_CITY

    fun setOilCity(context: Context, city: String) {
        if (city.isNotBlank()) sp(context).edit().putString(KEY_OIL_CITY, city.trim()).apply()
    }

    fun weatherCity(context: Context): String =
        sp(context).getString(KEY_WEATHER_CITY, "") ?: ""

    fun setWeatherCity(context: Context, city: String) {
        if (city.isNotBlank()) sp(context).edit().putString(KEY_WEATHER_CITY, city.trim()).apply()
    }
}
