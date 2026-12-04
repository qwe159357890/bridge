package my.bridge.com.news

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

// 品牌色 / 辅助色（与主界面一致）
private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)
private val MetaGray = Color(0xFF999999)
private val HotOrange = Color(0xFFFA541C)
private val CardBorder = Color(0xFFEDEFF2)
private val SidebarBg = Color(0xFFF7F8FA)
private val SidebarSelected = Color(0xFFEAF1FB)

/** 聚合榜单虚拟视图 id。 */
private const val VIEW_AGGREGATE = "__aggregate__"

/** 聚合榜单目标总条数（每源取前 N 条交错合并，总数约 50）。 */
private const val AGGREGATE_TARGET_TOTAL = 50

/** 左侧边栏宽度上限（保险值，实际宽度按最宽标题自适应，见 SourceSidebar）。 */
private val SIDEBAR_MAX_WIDTH = 176.dp

/**
 * 新闻页顶层 UI 状态（项目惯例：无 NavHost，状态驱动覆盖层）。
 */
object NewsUiState {
    /** 是否显示新闻页。 */
    var showPage by mutableStateOf(false)
}

/**
 * 「新闻聚合」页（纯文字，v0.3.027，借鉴 wxhelper PC 端同名工具）。
 *
 * 客户端 OkHttp 直连公开接口（热榜 + RSS），无需服务端、无音频：
 * - 顶部栏：☰（边栏收缩/展开）/ 返回 / 标题 / 去重开关（聚合视图）/ 刷新；
 * - 左侧边栏：聚合榜单 + 分类分组（热榜/资讯）+ 源列表，可收缩/展开；
 * - 内容区：排名徽章 + 标题 + 来源·时间·热度，点击内嵌 WebView 打开原文（不跳浏览器）；
 * - 首次进入自动抓取，切换未缓存源自动补抓，单个源失败互不影响。
 */
@Composable
fun NewsPage() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 运行时状态（列表页状态始终保留，详情为覆盖层，不丢缓存）
    var reader by remember { mutableStateOf<NewsItem?>(null) }
    var selectedView by remember { mutableStateOf(VIEW_AGGREGATE) }
    var cache by remember { mutableStateOf<Map<String, List<NewsItem>>>(emptyMap()) }
    var failed by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(false) }
    var dedup by remember { mutableStateOf(true) }
    var sidebarExpanded by remember { mutableStateOf(NewsPrefs.sidebarExpanded(context)) }
    var lastSummary by remember { mutableStateOf("") }

    // 抓取指定视图所需源（聚合=全部源；单源=该源），成功后增量合并进缓存
    fun refresh(view: String) {
        val sources = when (view) {
            VIEW_AGGREGATE -> NEWS_SOURCES
            else -> listOf(NEWS_SOURCE_MAP[view] ?: return)
        }
        scope.launch {
            loading = true
            failed = emptySet()
            val results = NewsFetcher.fetchAll(sources)
            val okItems = results.filter { it.items != null }
            val failIds = results.filter { it.error != null }.map { it.sourceId }.toSet()
            cache = cache + okItems.associate { it.sourceId to it.items!! }
            failed = failIds
            loading = false
            val ok = okItems.size
            val fail = failIds.size
            lastSummary = "共 ${currentItems(view, cache, dedup).size} 条 · 成功 $ok 源" +
                (if (fail > 0) " / 失败 $fail 源" else "")
        }
    }

    // 首次进入自动抓取当前视图
    LaunchedEffect(Unit) {
        if (cache.isEmpty()) refresh(selectedView)
    }

    // 返回键：详情打开时由 NewsReader 接管，否则关闭本页回工具页
    BackHandler(enabled = reader == null) { NewsUiState.showPage = false }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            // 顶部栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    sidebarExpanded = !sidebarExpanded
                    NewsPrefs.setSidebarExpanded(context, sidebarExpanded)
                }) {
                    Icon(
                        Icons.Filled.Menu,
                        contentDescription = if (sidebarExpanded) "收起边栏" else "展开边栏",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                IconButton(onClick = { NewsUiState.showPage = false }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    "新闻",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.weight(1f))
                // 去重开关（仅聚合视图展示）
                if (selectedView == VIEW_AGGREGATE) {
                    Text("去重", fontSize = 12.sp, color = InactiveColor)
                    Switch(
                        checked = dedup,
                        onCheckedChange = { dedup = it },
                        modifier = Modifier.height(32.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(onClick = { refresh(selectedView) }, enabled = !loading) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新", tint = BrandBlue)
                }
            }

            // 主体：左侧边栏 + 右侧内容区
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                AnimatedVisibility(
                    visible = sidebarExpanded,
                    enter = expandHorizontally(),
                    exit = shrinkHorizontally(),
                ) {
                    SourceSidebar(
                        selectedView = selectedView,
                        failed = failed,
                        onSelect = { view ->
                            selectedView = view
                            // 切换未缓存源时自动补抓（聚合视图无缓存才抓）
                            if (view != VIEW_AGGREGATE && cache[view] == null) {
                                refresh(view)
                            }
                        },
                    )
                }

                // 内容区
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val items = currentItems(selectedView, cache, dedup)
                    when {
                        loading && items.isEmpty() -> LoadingState()
                        items.isNotEmpty() -> {
                            Column(Modifier.fillMaxSize()) {
                                NewsList(items = items, onOpen = { reader = it })
                                StatusBar(lastSummary)
                            }
                        }
                        else -> EmptyState(failed.isNotEmpty(), onRetry = { refresh(selectedView) })
                    }
                }
            }
        }

        // 新闻原文内嵌详情（覆盖层，后绘制覆盖列表页）
        reader?.let { item ->
            NewsReader(url = item.url, title = item.title, onClose = { reader = null })
        }
    }
}

/** 计算当前视图展示的新闻条目（聚合榜单交错合并 + 去重；单源直取缓存）。 */
private fun currentItems(
    view: String,
    cache: Map<String, List<NewsItem>>,
    dedup: Boolean,
): List<NewsItem> {
    if (view != VIEW_AGGREGATE) return cache[view].orEmpty()
    val perSource = NEWS_SOURCES.mapNotNull { s -> cache[s.id]?.takeIf { it.isNotEmpty() } }
    if (perSource.isEmpty()) return emptyList()
    val take = max(1, (AGGREGATE_TARGET_TOTAL.toDouble() / perSource.size).roundToInt())
    val merged = mutableListOf<NewsItem>()
    for (rank in 0 until take) {
        for (items in perSource) {
            if (rank < items.size) merged.add(items[rank])
        }
    }
    return if (dedup) dedupItems(merged) else merged
}

/** 按归一化标题跨源去重（同题保留热度更高者，维持原相对顺序）。 */
private fun dedupItems(items: List<NewsItem>): List<NewsItem> {
    val best = LinkedHashMap<String, NewsItem>()
    for (item in items) {
        var key = normalizeTitle(item.title)
        if (key.isBlank()) key = item.url
        val existing = best[key]
        if (existing == null || hotValue(item) > hotValue(existing)) best[key] = item
    }
    return best.values.toList()
}

/** 左侧源边栏：聚合榜单 + 分类分组 + 源列表（借鉴 PC 端 SourceListWidget）。 */
@Composable
private fun SourceSidebar(
    selectedView: String,
    failed: Set<String>,
    onSelect: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = SIDEBAR_MAX_WIDTH)
            .width(IntrinsicSize.Max)
            .background(SidebarBg)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
    ) {
        // 虚拟视图：聚合榜单
        SidebarEntry(
            label = "🔥 聚合榜单",
            bold = true,
            selected = selectedView == VIEW_AGGREGATE,
            failed = false,
            onClick = { onSelect(VIEW_AGGREGATE) },
        )
        Spacer(Modifier.height(6.dp))
        // 分类分组
        NEWS_CATEGORYS.forEach { (catId, catName) ->
            Text(
                "── $catName ──",
                fontSize = 11.sp,
                color = InactiveColor,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            )
            NEWS_SOURCES.filter { it.category == catId }.forEach { source ->
                SidebarEntry(
                    label = source.name,
                    bold = false,
                    selected = selectedView == source.id,
                    failed = source.id in failed,
                    onClick = { onSelect(source.id) },
                )
            }
        }
    }
}

/** 边栏单项：聚合榜单或源，选中高亮、失败红叉标注。 */
@Composable
private fun SidebarEntry(
    label: String,
    bold: Boolean,
    selected: Boolean,
    failed: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (selected) SidebarSelected else Color.Transparent
    val textColor = when {
        failed -> Color(0xFFFF4D4F)
        selected -> BrandBlue
        else -> Color(0xFF333333)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label + (if (failed) " ✕" else ""),
            fontSize = 14.sp,
            fontWeight = if (selected || bold) FontWeight.SemiBold else FontWeight.Normal,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 新闻列表。 */
@Composable
private fun NewsList(items: List<NewsItem>, onOpen: (NewsItem) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(items) { index, item ->
            NewsRow(rank = index + 1, item = item, onClick = { onOpen(item) })
        }
    }
}

/** 单条新闻卡片行：排名徽章 + 标题 + 来源·时间·热度。 */
@Composable
private fun NewsRow(rank: Int, item: NewsItem, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        color = Color.White,
        shape = RoundedCornerShape(10.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, CardBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // 排名徽章
            val badgeColor = when (rank) {
                1 -> Color(0xFFFF4D4F)
                2 -> Color(0xFFFA8C16)
                3 -> Color(0xFFFAAD14)
                else -> Color(0xFFF0F2F5)
            }
            val badgeText = if (rank <= 3) Color.White else Color(0xFF8C8C8C)
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(badgeColor, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    rank.toString(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = badgeText,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = Color(0xFF262626),
                )
                Spacer(Modifier.height(4.dp))
                // 元信息：来源 · 时间 · 热度
                val metaParts = mutableListOf<String>()
                if (item.sourceName.isNotBlank()) metaParts.add(item.sourceName)
                if (item.published.isNotBlank()) metaParts.add(item.published)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (metaParts.isNotEmpty()) {
                        Text(
                            metaParts.joinToString(" · "),
                            fontSize = 11.sp,
                            color = MetaGray,
                        )
                    }
                    if (item.hot.isNotBlank()) {
                        if (metaParts.isNotEmpty()) Spacer(Modifier.width(8.dp))
                        Text(item.hot, fontSize = 11.sp, color = HotOrange)
                    }
                }
            }
        }
    }
}

/** 加载态。 */
@Composable
private fun LoadingState() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = BrandBlue, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(12.dp))
            Text("正在抓取新闻…", fontSize = 13.sp, color = InactiveColor)
        }
    }
}

/** 空/错误态。 */
@Composable
private fun EmptyState(hasFailed: Boolean, onRetry: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (hasFailed) "😕 全部源抓取失败" else "暂无数据",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF262626),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (hasFailed) "请检查网络后重试" else "点击刷新拉取新闻",
                fontSize = 12.sp,
                color = InactiveColor,
            )
            Spacer(Modifier.height(14.dp))
            Surface(
                onClick = onRetry,
                color = BrandBlue,
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    "重试",
                    fontSize = 13.sp,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** 底部状态栏：抓取统计。 */
@Composable
private fun StatusBar(summary: String) {
    if (summary.isBlank()) return
    Text(
        summary,
        fontSize = 11.sp,
        color = InactiveColor,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
    )
}
