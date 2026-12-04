package my.bridge.com.news

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import timber.log.Timber
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * 新闻聚合 · 纯逻辑抓取层（OkHttp 直连公开接口 + 各源解析）
 *
 * 借鉴 wxhelper 中心服务 PC 端「新闻聚合」的 core.py，1:1 对齐各源解析口径：
 * - httpGet：带 PC 浏览器 UA 的 GET，非 2xx 抛中文异常（部分接口对非浏览器 UA 返回 403）；
 * - fetchSource：按 kind 分发到 JSON/RSS 解析器，过滤空标题/空链接，补全来源信息；
 * - 所有解析异常抛带源名的中文 RuntimeException，由调用方隔离，单个源失败不影响其他源。
 *
 * 抓取一律在 Dispatchers.IO 执行（阻塞的 OkHttp execute 不进主线程）。
 */
object NewsFetcher {

    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    /** 独立 OkHttpClient：只抓第三方公开接口，不经 center-server，无需设备鉴权头。 */
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** 单源抓取结果（成功/失败二选一），供并发聚合与失败标注。 */
    data class SourceResult(val sourceId: String, val items: List<NewsItem>?, val error: String?)

    // -------------------------------------------------------------------------
    // 并发抓取入口
    // -------------------------------------------------------------------------

    /** 并发抓取多个源，每个源独立 try/catch，返回按源 id 聚合的结果。 */
    suspend fun fetchAll(sources: List<NewsSource>): List<SourceResult> = coroutineScope {
        sources.map { source ->
            async(Dispatchers.IO) {
                try {
                    SourceResult(source.id, fetchSource(source), null)
                } catch (e: Exception) {
                    Timber.w(e, "新闻聚合：抓取源「${source.name}」失败")
                    SourceResult(source.id, null, "${source.name}：${e.message}")
                }
            }
        }.awaitAll()
    }

    /** 抓取并解析单个新闻源（IO 线程）。 */
    suspend fun fetchSource(source: NewsSource): List<NewsItem> = withContext(Dispatchers.IO) {
        val raw = httpGet(source.url)
        val parsed = when (source.kind) {
            "rss" -> parseRss(decodeXmlBytes(raw), source)
            else -> {
                val data = loadJson(raw)
                when (source.kind) {
                    "json_baidu" -> parseBaidu(data, source)
                    "json_toutiao" -> parseToutiao(data, source)
                    "json_bili" -> parseBili(data, source)
                    "json_juejin" -> parseJuejin(data, source)
                    "json_hn" -> parseHn(data, source)
                    "json_zhihu_daily" -> parseZhihuDaily(data, source)
                    "api60s_hot" -> parse60sHot(data, source)
                    else -> throw RuntimeException("未知数据源类型：${source.kind}")
                }
            }
        }
        val result = parsed
            .filter { it.title.isNotBlank() && it.url.isNotBlank() }
            .map { it.copy(sourceId = source.id, sourceName = source.name) }
        if (result.isEmpty()) throw RuntimeException("返回数据为空或结构已变化")
        result
    }

    // -------------------------------------------------------------------------
    // HTTP 抓取
    // -------------------------------------------------------------------------

    private fun httpGet(url: String): ByteArray {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/xml, application/rss+xml, */*")
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw RuntimeException("接口返回异常状态码：HTTP ${resp.code}")
            }
            return resp.body?.bytes() ?: throw RuntimeException("响应无实体")
        }
    }

    private fun loadJson(raw: ByteArray): JSONObject = try {
        JSONObject(String(raw, Charsets.UTF_8))
    } catch (e: Exception) {
        throw RuntimeException("响应不是合法 JSON：${e.message}")
    }

    /** 按 XML 声明编码解码字节（兼容 gb2312/gbk 老源），默认 UTF-8。 */
    private fun decodeXmlBytes(bytes: ByteArray): String {
        val head = String(bytes.copyOfRange(0, minOf(bytes.size, 200)), Charsets.ISO_8859_1)
        val enc = Regex("encoding=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
            .find(head)?.groupValues?.get(1)?.lowercase()
        val charset = when (enc) {
            "gb2312", "gbk", "gb18030" -> java.nio.charset.Charset.forName("GB18030")
            else -> Charsets.UTF_8
        }
        return String(bytes, charset)
    }

    // -------------------------------------------------------------------------
    // JSON 源解析器（各函数返回未补全来源信息的 NewsItem 列表）
    // -------------------------------------------------------------------------

    private fun parseBaidu(data: JSONObject, source: NewsSource): List<NewsItem> {
        // 结构：data.cards[].content[].content[] = {word,url,hotScore,desc}
        val items = mutableListOf<NewsItem>()
        val cards = data.optJSONObject("data")?.optJSONArray("cards") ?: return items
        for (i in 0 until cards.length()) {
            val card = cards.optJSONObject(i) ?: continue
            val groups = card.optJSONArray("content") ?: continue
            for (j in 0 until groups.length()) {
                val group = groups.optJSONObject(j) ?: continue
                val entries: List<JSONObject> = if (group.has("word")) {
                    listOf(group)
                } else {
                    val arr = group.optJSONArray("content") ?: continue
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                }
                for (entry in entries) {
                    val title = (entry.optString("word").ifBlank { entry.optString("query") }).trim()
                    val url = (entry.optString("url").ifBlank { entry.optString("rawUrl") }).trim()
                    if (title.isBlank() || url.isBlank()) continue
                    val hot = formatHot(entry.opt("hotScore"))
                    items.add(NewsItem(
                        title = title, url = url,
                        hot = if (hot.isNotEmpty()) hot + source.hotLabel else "",
                        desc = truncate(stripHtml(entry.optString("desc").ifBlank { entry.optString("content") })),
                    ))
                }
            }
        }
        return items
    }

    private fun parseToutiao(data: JSONObject, source: NewsSource): List<NewsItem> {
        // 结构：data.data[] = {Title,Url,HotValue,LabelDesc,Image}
        val items = mutableListOf<NewsItem>()
        val arr = data.optJSONArray("data") ?: return items
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val title = e.optString("Title").trim()
            val url = (e.optString("Url").ifBlank { e.optString("url") }).trim()
            if (title.isBlank() || url.isBlank()) continue
            val hotRaw = if (e.has("HotValue") && !e.isNull("HotValue")) e.opt("HotValue") else e.opt("hotValue")
            val hot = formatHot(hotRaw)
            items.add(NewsItem(
                title = title, url = url,
                hot = if (hot.isNotEmpty()) hot + source.hotLabel else "",
                desc = truncate(stripHtml(e.optString("LabelDesc").ifBlank { e.optString("labelDesc") })),
            ))
        }
        return items
    }

    private fun parseBili(data: JSONObject, source: NewsSource): List<NewsItem> {
        // 结构：data.data.list[] = {title,bvid,short_link_v2,desc,stat.view,owner.name,pic}
        val items = mutableListOf<NewsItem>()
        val list = data.optJSONObject("data")?.optJSONArray("list") ?: return items
        for (i in 0 until list.length()) {
            val e = list.optJSONObject(i) ?: continue
            val title = e.optString("title").trim()
            if (title.isBlank()) continue
            var url = e.optString("short_link_v2").trim()
            if (url.isBlank()) {
                val bvid = e.optString("bvid").trim()
                if (bvid.isNotBlank()) url = "https://www.bilibili.com/video/$bvid"
            }
            if (url.isBlank()) continue
            val view = formatHot(e.optJSONObject("stat")?.opt("view"))
            val author = e.optJSONObject("owner")?.optString("name").orEmpty()
            items.add(NewsItem(
                title = title, url = url,
                hot = if (view.isNotEmpty()) view + source.hotLabel else "",
                desc = truncate(stripHtml(e.optString("desc"))),
                published = if (author.isNotBlank()) "UP：$author" else "",
            ))
        }
        return items
    }

    private fun parseJuejin(data: JSONObject, source: NewsSource): List<NewsItem> {
        // 结构：data.data[] = {content:{content_id,title},content_counter:{hot_rank,view}}
        val items = mutableListOf<NewsItem>()
        val arr = data.optJSONArray("data") ?: return items
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val content = e.optJSONObject("content") ?: continue
            val title = content.optString("title").trim()
            val contentId = content.optString("content_id").trim()
            if (title.isBlank() || contentId.isBlank()) continue
            val counter = e.optJSONObject("content_counter")
            val hotVal = if (counter != null) {
                formatHot(firstNonBlank(counter, "hot_rank", "view", "digg"))
            } else ""
            items.add(NewsItem(
                title = title, url = "https://juejin.cn/post/$contentId",
                hot = if (hotVal.isNotEmpty()) hotVal + source.hotLabel else "",
            ))
        }
        return items
    }

    private fun parseHn(data: JSONObject, source: NewsSource): List<NewsItem> {
        // 结构：hits[] = {title,url,points,objectID,num_comments}
        val items = mutableListOf<NewsItem>()
        val hits = data.optJSONArray("hits") ?: return items
        for (i in 0 until hits.length()) {
            val e = hits.optJSONObject(i) ?: continue
            val title = e.optString("title").trim()
            val objectId = e.optString("objectID").trim()
            if (title.isBlank() || objectId.isBlank()) continue
            var url = e.optString("url").trim()
            if (url.isBlank()) url = "https://news.ycombinator.com/item?id=$objectId"
            val points = if (e.has("points") && !e.isNull("points")) e.opt("points") else null
            val comments = e.optInt("num_comments", 0)
            items.add(NewsItem(
                title = title, url = url,
                hot = if (points != null) "$points points" else "",
                desc = if (comments > 0) "$comments 条评论" else "",
            ))
        }
        return items
    }

    private fun parseZhihuDaily(data: JSONObject, source: NewsSource): List<NewsItem> {
        // 结构：stories[] = {title,url,hint,images[]}
        val items = mutableListOf<NewsItem>()
        val stories = data.optJSONArray("stories") ?: return items
        for (i in 0 until stories.length()) {
            val e = stories.optJSONObject(i) ?: continue
            val title = e.optString("title").trim()
            val url = e.optString("url").trim()
            if (title.isBlank() || url.isBlank()) continue
            items.add(NewsItem(
                title = title, url = url,
                desc = truncate(stripHtml(e.optString("hint"))),
            ))
        }
        return items
    }

    private fun parse60sHot(data: JSONObject, source: NewsSource): List<NewsItem> {
        // 结构：code==200, data[] = {title,link/url,hot_value,detail,cover}
        if (data.optInt("code", -1) != 200) {
            throw RuntimeException("接口返回异常：${data.optString("message", "未知错误")}")
        }
        val items = mutableListOf<NewsItem>()
        val arr = data.optJSONArray("data") ?: return items
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val title = (e.optString("title").ifBlank { e.optString("word") }).trim()
            val url = firstNonBlank(e, "link", "url", "mobile_url", "qrcode").trim()
            if (title.isBlank() || url.isBlank()) continue
            val hotVal = formatHot(firstNonBlank(e, "hot_value", "hot", "num"))
            items.add(NewsItem(
                title = title, url = url,
                hot = if (hotVal.isNotEmpty()) hotVal + source.hotLabel else "",
                desc = truncate(stripHtml(firstNonBlank(e, "detail", "desc", "excerpt"))),
            ))
        }
        return items
    }

    /** 从 JSONObject 中取第一个存在且非空字符串的键值。 */
    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val v = obj.optString(k)
                if (v.isNotBlank()) return v
            }
        }
        return ""
    }

    // -------------------------------------------------------------------------
    // RSS 解析（RSS 2.0 + Atom，XmlPullParser）
    // -------------------------------------------------------------------------

    private val ATOM_NS = "http://www.w3.org/2005/Atom"

    private fun parseRss(xmlText: String, source: NewsSource): List<NewsItem> {
        val items = mutableListOf<NewsItem>()
        val parser = Xml.newPullParser()
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setInput(StringReader(xmlText))

            var inItem = false
            var inEntry = false
            var currentTag = ""       // 当前文本节点所属标签名（含命名空间判定）
            var currentNs = ""        // 当前标签命名空间
            var title = ""
            var link = ""
            var pubDate = ""
            var desc = ""

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val name = parser.name
                        val ns = parser.namespace.orEmpty()
                        currentTag = name
                        currentNs = ns
                        if (name == "item" && ns.isEmpty()) {
                            inItem = true; title = ""; link = ""; pubDate = ""; desc = ""
                        } else if (name == "entry" && ns == ATOM_NS) {
                            inEntry = true; title = ""; link = ""; pubDate = ""; desc = ""
                        } else if (name == "link" && ns == ATOM_NS && inEntry) {
                            // Atom 链接是属性 href，取 rel=alternate，其次任意 href
                            val href = parser.getAttributeValue(null, "href").orEmpty()
                            val rel = parser.getAttributeValue(null, "rel").orEmpty()
                            if (href.isNotBlank() && (rel == "alternate" || link.isBlank())) {
                                link = href
                            }
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val text = parser.text.orEmpty()
                        val isEntry = inEntry
                        when {
                            currentTag == "title" && !isEntry && inItem -> title += text
                            currentTag == "title" && isEntry && currentNs == ATOM_NS -> title += text
                            currentTag == "link" && !isEntry && inItem -> if (link.isBlank()) link += text
                            currentTag == "pubDate" && inItem -> pubDate += text
                            (currentTag == "published" || currentTag == "updated") && isEntry &&
                                currentNs == ATOM_NS -> if (pubDate.isBlank()) pubDate += text
                            (currentTag == "description" || currentTag == "summary") && !isEntry && inItem -> desc += text
                            (currentTag == "summary" || currentTag == "content") && isEntry &&
                                currentNs == ATOM_NS -> if (desc.isBlank()) desc += text
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val name = parser.name
                        val ns = parser.namespace.orEmpty()
                        val finished = (name == "item" && ns.isEmpty() && inItem) ||
                            (name == "entry" && ns == ATOM_NS && inEntry)
                        if (finished) {
                            val t = stripHtml(title)
                            val u = link.trim()
                            if (t.isNotBlank() && u.isNotBlank()) {
                                items.add(NewsItem(
                                    title = t, url = u,
                                    sourceId = source.id, sourceName = source.name,
                                    desc = truncate(stripHtml(desc)),
                                    published = formatPubDate(pubDate),
                                ))
                            }
                            inItem = false
                            inEntry = false
                        }
                        currentTag = ""
                        currentNs = ""
                    }
                }
                eventType = parser.next()
            }
        } catch (e: Exception) {
            throw RuntimeException("RSS 解析失败：${e.message}")
        }
        if (items.isEmpty()) throw RuntimeException("RSS 中未找到任何条目（地址可能不是有效的订阅源）")
        return items
    }

    /** 将 RSS pubDate / Atom updated 格式化为简短可读文本，解析失败返回截断原串。 */
    private fun formatPubDate(raw: String): String {
        val r = raw.trim()
        if (r.isEmpty()) return ""
        // RSS 2.0：RFC822（Thu, 10 Sep 2026 01:17:34 GMT）
        try {
            val df = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
            df.timeZone = java.util.TimeZone.getTimeZone("GMT")
            val d = df.parse(r)
            if (d != null) return SimpleDateFormat("MM-dd HH:mm", Locale.US).format(d)
        } catch (e: Exception) {
            // 忽略，走 ISO 分支
        }
        // Atom：ISO8601（2026-09-10T01:17:34Z / 2026-09-10T09:17:34+08:00）
        val m = Regex("(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2})").find(r)
        if (m != null) {
            return "${m.groupValues[2]}-${m.groupValues[3]} ${m.groupValues[4]}:${m.groupValues[5]}"
        }
        return truncate(r, 30)
    }
}
