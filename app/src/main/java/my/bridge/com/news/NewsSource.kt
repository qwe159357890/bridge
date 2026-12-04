package my.bridge.com.news

/**
 * 新闻聚合 · 数据模型与源注册表（纯逻辑，无 UI 依赖）
 *
 * 借鉴 wxhelper 中心服务 PC 端「新闻聚合」工具的数据源清单与解析口径：
 * 全部为公开免费接口、无需 API Key，客户端 OkHttp 直连抓取。
 *
 * 源分类（对齐 PC 端）：
 * - hot（热榜）：百度热搜 / 头条热榜 / 微博热搜（60s API）/ B 站热门 / 掘金热门 / Hacker News
 * - news（资讯）：知乎日报（JSON）/ IT 之家 / 少数派 / Solidot / 人民网 / 中新网（RSS）
 *
 * 注：PC 端的「60 秒读懂世界简报」「知乎热榜」「抖音热点」依赖 60s API，
 * 实测知乎/抖音接口 429 限流、简报为独立卡片视图，纯文字列表版暂不纳入。
 */

/** 单个新闻源定义（注册表条目，不可变）。 */
data class NewsSource(
    val id: String,
    val name: String,
    val category: String, // hot / news
    val kind: String,     // json_baidu / json_toutiao / json_bili / json_juejin / json_hn / json_zhihu_daily / api60s_hot / rss
    val url: String,
    val hotLabel: String = "", // 热度后缀，如「热度」「播放」；空串 = 不展示后缀
)

/** 单条新闻（所有源解析后的统一结构）。 */
data class NewsItem(
    val title: String,
    val url: String,
    val sourceId: String = "",
    val sourceName: String = "",
    val hot: String = "",       // 热度展示文本，如「1599万热度」「320 points」，无则空
    val desc: String = "",      // 摘要（RSS 去标签后截断），无则空
    val published: String = "", // 发布时间展示文本（RSS 用），热榜为空
)

/** 源分类顺序：(分类 id, 展示名)。 */
val NEWS_CATEGORYS = listOf(
    "hot" to "热榜",
    "news" to "资讯",
)

/** 内置数据源（全部公开免费、无需 API Key，2026-12 实测可用）。 */
val NEWS_SOURCES = listOf(
    // ===== 热榜（直连官方 JSON）=====
    NewsSource("baidu", "百度热搜", "hot", "json_baidu",
        "https://top.baidu.com/api/board?platform=wise&tab=realtime", "热度"),
    NewsSource("toutiao", "头条热榜", "hot", "json_toutiao",
        "https://www.toutiao.com/hot-event/hot-board/?origin=toutiao_pc", "热度"),
    // ===== 热榜（60s API，官方接口需签名/Cookie 无法直连）=====
    NewsSource("weibo", "微博热搜", "hot", "api60s_hot",
        "https://60s.viki.moe/v2/weibo", "热度"),
    // ===== 热榜（直连官方 JSON）=====
    NewsSource("bili", "B站热门", "hot", "json_bili",
        "https://api.bilibili.com/x/web-interface/popular?ps=30&pn=1", "播放"),
    NewsSource("juejin", "掘金热门", "hot", "json_juejin",
        "https://api.juejin.cn/content_api/v1/content/article_rank?category_id=1&type=hot", "热度"),
    NewsSource("hackernews", "Hacker News", "hot", "json_hn",
        "https://hn.algolia.com/api/v1/search?tags=front_page&hitsPerPage=30", "points"),
    // ===== 资讯：知乎日报（JSON）=====
    NewsSource("zhihu_daily", "知乎日报", "news", "json_zhihu_daily",
        "https://news-at.zhihu.com/api/4/news/latest", ""),
    // ===== 资讯：科技/时政 RSS =====
    NewsSource("ithome", "IT之家", "news", "rss",
        "https://www.ithome.com/rss/", ""),
    NewsSource("sspai", "少数派", "news", "rss",
        "https://sspai.com/feed", ""),
    NewsSource("solidot", "Solidot", "news", "rss",
        "https://www.solidot.org/index.rss", ""),
    NewsSource("people", "人民网·时政", "news", "rss",
        "http://www.people.com.cn/rss/politics.xml", ""),
    NewsSource("chinanews", "中新网·滚动", "news", "rss",
        "https://www.chinanews.com.cn/rss/scroll-news.xml", ""),
)

/** 源 id → 源定义（快速查找）。 */
val NEWS_SOURCE_MAP: Map<String, NewsSource> = NEWS_SOURCES.associateBy { it.id }

// ---------------------------------------------------------------------------
// 通用工具函数（借鉴 wxhelper PC 端 core.py，逐一对齐）
// ---------------------------------------------------------------------------

private val HTML_TAG_RE = Regex("<[^>]+>")
private val WHITESPACE_RE = Regex("\\s+")

/** 去除 HTML 标签并反转义实体，折叠多余空白。 */
fun stripHtml(text: String?): String {
    if (text.isNullOrBlank()) return ""
    val unescaped = try {
        android.text.Html.fromHtml(text, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
    } catch (e: Exception) {
        text.replace(HTML_TAG_RE, "")
    }
    return unescaped.replace(WHITESPACE_RE, " ").trim()
}

/** 截断文本到指定长度，超出加省略号。 */
fun truncate(text: String?, limit: Int = 120): String {
    val t = (text ?: "").trim()
    return if (t.length <= limit) t else t.substring(0, limit).trimEnd() + "…"
}

/** 将热度数值格式化为中文单位文本，如「1.6亿」「820万」「320」。 */
fun formatHot(value: Any?): String {
    if (value == null) return ""
    val num = value.toString().toDoubleOrNull() ?: return ""
    return when {
        num >= 1e8 -> trimOneDecimal(num / 1e8) + "亿"
        num >= 1e4 -> trimOneDecimal(num / 1e4) + "万"
        else -> num.toLong().toString()
    }
}

private fun trimOneDecimal(d: Double): String {
    // 一位小数，去尾 ".0"
    val s = String.format(java.util.Locale.US, "%.1f", d)
    return if (s.endsWith(".0")) s.dropLast(2) else s
}

/** 标题归一化（跨源去重用）：去标点空白、转小写。 */
fun normalizeTitle(title: String?): String {
    return (title ?: "").lowercase().replace(Regex("[^\\w\u4e00-\u9fff]+"), "")
}

/** 从热度文本中提取可比较的数值（去重保热用），无法解析返回 -1。 */
fun hotValue(item: NewsItem): Double {
    val text = item.hot ?: ""
    val m = Regex("([\\d.]+)\\s*(亿|万)?").find(text) ?: return -1.0
    val num = m.groupValues[1].toDoubleOrNull() ?: return -1.0
    return when (m.groupValues[2]) {
        "亿" -> num * 1e8
        "万" -> num * 1e4
        else -> num
    }
}
