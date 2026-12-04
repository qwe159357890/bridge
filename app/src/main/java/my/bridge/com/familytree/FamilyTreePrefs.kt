package my.bridge.com.familytree

import android.content.Context
import android.content.SharedPreferences

/**
 * 「家谱」内嵌页配置持久化（v0.3.020，集成 familytree 项目的第四端）。
 *
 * 语义：客户端内嵌 WebView 打开家谱系统（familytree 的 Vue 前端），URL 可配置，
 * 默认值见 [DEFAULT_URL]（生产 nginx 地址）。家谱前端 baseURL 走相对路径 `/api`，
 * 由托管它的地址自动指向后端，故只需存「家谱访问地址」，无需另存 API 地址。
 *
 * 登录态：家谱自建账号（admin/admin123），token 存家谱 origin 的 localStorage。
 * WebView 开 domStorageEnabled 后由浏览器自动持久化，客户端无需额外存取 token。
 *
 * 环境取值：
 *   生产（nginx 托管 dist + 反代 /api）：https://familytree.039039.xyz:15443  ← 默认值
 */
object FamilyTreePrefs {

    private const val SP_NAME = "familytree_embed"

    /**
     * 家谱访问地址默认值（★ 必须带协议，[isValid] 校验 ^https?://）。
     *
     * 生产：https://familytree.039039.xyz:15443（nginx 同域托管前端 + /api）
     * 清空已保存值（[setUrl] 传空串）即回落到本默认值。
     */
    const val DEFAULT_URL = "https://familytree.039039.xyz:15443"

    /** 家谱访问地址。 */
    private const val KEY_URL = "familytree_url"

    private fun sp(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(SP_NAME, Context.MODE_PRIVATE)

    private fun normalize(raw: String): String = raw.trim().trimEnd('/')

    /** 是否为合法家谱 URL（http/https 开头）。 */
    fun isValid(raw: String): Boolean =
        normalize(raw).matches(Regex("^https?://.+"))

    /** 读取家谱 URL；未配置或已清空时回落到 [DEFAULT_URL]。 */
    fun url(context: Context): String =
        normalize(sp(context).getString(KEY_URL, DEFAULT_URL) ?: DEFAULT_URL)

    fun setUrl(context: Context, url: String) {
        val normalized = normalize(url)
        if (normalized.isBlank()) {
            sp(context).edit().remove(KEY_URL).apply()
        } else {
            sp(context).edit().putString(KEY_URL, normalized).apply()
        }
    }
}
