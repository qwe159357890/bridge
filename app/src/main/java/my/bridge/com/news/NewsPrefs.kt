package my.bridge.com.news

import android.content.Context
import android.content.SharedPreferences

/**
 * 「新闻聚合」页配置持久化（v0.3.029）。
 *
 * 记忆左侧边栏折叠/展开状态，下次进入自动恢复用户上次的选择。
 */
object NewsPrefs {

    private const val SP_NAME = "news_aggregate"

    /** 左侧边栏是否展开（默认展开）。 */
    private const val KEY_SIDEBAR_EXPANDED = "news_sidebar_expanded"

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    /** 读取边栏展开状态；未记录时默认展开。 */
    fun sidebarExpanded(context: Context): Boolean =
        sp(context).getBoolean(KEY_SIDEBAR_EXPANDED, true)

    /** 持久化边栏展开状态。 */
    fun setSidebarExpanded(context: Context, expanded: Boolean) {
        sp(context).edit().putBoolean(KEY_SIDEBAR_EXPANDED, expanded).apply()
    }
}
