package my.bridge.com.radio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 收音机页面内可打开的底部弹窗类型。
 */
private enum class RadioSheetType {
    /** 睡眠定时弹窗。 */
    TIMER,

    /** 流源管理弹窗。 */
    SOURCE,

    /** 管理面板。 */
    MANAGE,

    /** 自定义电台编辑弹窗。 */
    CUSTOM_EDIT,
}

// 渲染收音机页面入口
/**
 * 收音机工具页入口（工具页宫格或通知点击进入的全屏覆盖层）。
 *
 * 严格复刻定档原型主视觉与交互；页面退出不停止后台播放，
 * 由前台媒体服务 [RadioPlaybackService] 与通知栏继续控制。
 */
@Composable
fun RadioPage() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        RadioController.enter(context.applicationContext)
        onDispose { RadioController.leave() }
    }
    val state by RadioController.state.collectAsStateWithLifecycle()
    val toastEvent by RadioController.toast.collectAsStateWithLifecycle()
    if (!state.catalogReady) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(RadioColors.Bg),
        )
        return
    }

    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    var sheet by remember { mutableStateOf<RadioSheetType?>(null) }
    var lastSheet by remember { mutableStateOf<RadioSheetType?>(null) }
    var editingCustomId by remember { mutableStateOf<String?>(null) }
    if (sheet != null) lastSheet = sheet
    var toastMessage by remember { mutableStateOf("") }
    var toastVisible by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted) {
            runCatching {
                Toast.makeText(context, "通知权限未开启，后台播放将无法在通知栏控制", Toast.LENGTH_LONG).show()
            }
        }
    }
    val importPlaylistLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) RadioController.importPlaylist(uri)
    }
    val exportPlaylistLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-mpegurl"),
    ) { uri ->
        if (uri != null) RadioController.exportPlaylist(uri)
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted && !RadioPrefs.loadNotifyPermissionAsked(context)) {
                RadioPrefs.saveNotifyPermissionAsked(context)
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(toastEvent?.nonce) {
        val event = toastEvent ?: return@LaunchedEffect
        toastMessage = event.message
        toastVisible = true
        delay(1900L)
        toastVisible = false
    }

    BackHandler {
        if (sheet != null) {
            sheet = null
        } else {
            RadioUiState.showPage = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RadioColors.Bg),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            RadioTopBar(
                onBack = { RadioUiState.showPage = false },
                onSearchClick = {
                    focusRequester.requestFocus()
                    coroutineScope.launch { listState.animateScrollToItem(2) }
                },
                onManageClick = { sheet = RadioSheetType.MANAGE },
            )

            val station = RadioCatalog.stationOrDefault(state.selectedId)
            val badge = RadioCatalog.frequencyBadge(station, state.band)
            val source = RadioCatalog.currentSource(station, state.sourceIndex)
            val visibleStations = RadioCatalog.visibleStations(state)
            val tuneIndex = visibleStations.indexOfFirst { it.id == state.selectedId }
            val tunePosition = if (visibleStations.size > 1) {
                (if (tuneIndex >= 0) tuneIndex.toFloat() else 0f) / (visibleStations.size - 1)
            } else {
                0f
            }
            val head = listHeadText(state, visibleStations.size)
            val renderedStations = visibleStations.take(state.listLimit)
            val recentTimeMap = HashMap<String, String>()
            if (state.tab == RadioTab.RECENT) {
                state.recent.forEach { entry ->
                    recentTimeMap[entry.id] = RadioCatalog.formatRelative(entry.at)
                }
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 20.dp),
            ) {
                item(key = "hero") {
                    RadioHeroCard(
                        state = state,
                        station = station,
                        badge = badge,
                        source = source,
                        tunePosition = tunePosition,
                        tuneEnabled = visibleStations.isNotEmpty(),
                        onBandClick = { RadioController.setBand(it) },
                        onSourcePillClick = { sheet = RadioSheetType.SOURCE },
                        onPlayClick = { RadioController.togglePlay() },
                        onPrevClick = { RadioController.stepStation(-1) },
                        onNextClick = { RadioController.stepStation(1) },
                        onStopClick = {
                            RadioController.stop()
                            sheet = null
                        },
                        onFavClick = { RadioController.toggleFav(state.selectedId) },
                        onShuffleClick = { RadioController.shuffle() },
                        onTimerClick = { sheet = RadioSheetType.TIMER },
                        onTuneDragMove = { position -> RadioController.tuneToPosition(position) },
                        onTuneDragEnd = {},
                        onTuneDisabled = { RadioController.stepStation(1) },
                        onTuneWheel = { delta -> RadioController.stepStation(if (delta > 0f) 1 else -1) },
                        onTuneKey = { direction -> RadioController.stepStation(direction) },
                        onVolumeDragMove = { position ->
                            RadioController.setVolume((position * 100f).let { kotlin.math.round(it).toInt() })
                        },
                        onVolumeDragEnd = { RadioController.commitVolume() },
                        onVolumeWheel = { delta -> RadioController.changeVolumeBy(if (delta > 0f) -5 else 5) },
                        onVolumeKey = { direction -> RadioController.changeVolumeBy(direction * 5) },
                    )
                }
                item(key = "tabs") {
                    RadioTabBar(
                        tab = state.tab,
                        favoriteCount = state.favorites.size,
                        onSelect = { RadioController.setTab(it) },
                    )
                }
                item(key = "search") {
                    RadioSearchRow(
                        keyword = state.keyword,
                        scope = state.scope,
                        showScope = state.tab == RadioTab.TUNE,
                        focusRequester = focusRequester,
                        searchHistory = state.searchHistory,
                        onKeywordChange = { RadioController.setKeyword(it) },
                        onClear = { RadioController.clearKeyword() },
                        onScopeChange = { RadioController.setScope(it) },
                        onSelectHistory = { RadioController.applySearchHistory(it) },
                        onSearchCommit = { RadioController.recordSearchHistory() },
                    )
                }
                if (state.tab == RadioTab.TUNE) {
                    item(key = "filters") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            RadioChipsRow(
                                items = listOf("全部" to "全部地区") +
                                    RadioCatalog.regions().map { it to it },
                                selected = state.region,
                                onSelect = { RadioController.setRegion(it) },
                            )
                            RadioChipsRow(
                                items = listOf("全部" to "全部") +
                                    RadioCatalog.categories().map { it to it },
                                selected = state.category,
                                onSelect = { RadioController.setCategory(it) },
                            )
                        }
                    }
                }
                item(key = "listHead") {
                    RadioListHead(title = head.first, sub = head.second)
                }
                if (visibleStations.isEmpty()) {
                    item(key = "empty") {
                        val empty = radioEmptyStateContent(state.tab, state.band, state.keyword)
                        RadioEmptyState(
                            iconRes = empty.first,
                            title = empty.second,
                            sub = empty.third,
                        )
                    }
                } else {
                    itemsIndexed(
                        items = renderedStations,
                        key = { _, stationItem -> stationItem.id },
                    ) { index, stationItem ->
                        Box(modifier = Modifier.padding(top = if (index == 0) 0.dp else 8.dp)) {
                            val badgeBand = if (state.tab == RadioTab.TUNE) state.band else RadioBands.ALL
                            RadioStationRow(
                                station = stationItem,
                                badge = RadioCatalog.frequencyBadge(stationItem, badgeBand),
                                timeText = if (state.tab == RadioTab.RECENT) {
                                    recentTimeMap[stationItem.id] ?: ""
                                } else {
                                    null
                                },
                                trackTitle = if (stationItem.id == state.selectedId &&
                                    state.status == RadioStatus.PLAYING
                                ) {
                                    state.currentTrackTitle
                                } else {
                                    null
                                },
                                active = stationItem.id == state.selectedId,
                                playing = stationItem.id == state.selectedId &&
                                    state.status == RadioStatus.PLAYING,
                                favorite = stationItem.id in state.favorites,
                                onClick = { RadioController.playStation(stationItem) },
                                onToggleFav = { RadioController.toggleFav(stationItem.id) },
                            )
                        }
                    }
                    if (visibleStations.size > renderedStations.size) {
                        item(key = "loadMore") {
                            Box(modifier = Modifier.padding(top = 8.dp)) {
                                RadioLoadMoreButton(
                                    remain = visibleStations.size - renderedStations.size,
                                    onClick = { RadioController.loadMore() },
                                )
                            }
                        }
                    }
                }
            }
        }

        val activeSheet = sheet
        AnimatedVisibility(
            visible = activeSheet != null,
            modifier = Modifier.matchParentSize(),
            enter = fadeIn(animationSpec = tween(220)),
            exit = fadeOut(animationSpec = tween(220)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x610F1E37))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { sheet = null },
                    ),
            )
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = activeSheet != null,
                enter = slideInVertically(animationSpec = tween(280)) { fullHeight -> fullHeight },
                exit = slideOutVertically(animationSpec = tween(220)) { fullHeight -> fullHeight },
            ) {
                val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.78f).dp
                when (lastSheet) {
                    RadioSheetType.TIMER -> RadioTimerSheet(
                        state = state,
                        onSelectMinutes = { minutes ->
                            RadioController.setSleepTimer(minutes)
                            sheet = null
                        },
                        onClose = { sheet = null },
                        modifier = Modifier.heightIn(max = maxSheetHeight),
                    )

                    RadioSheetType.SOURCE -> {
                        val current = RadioCatalog.stationOrDefault(state.selectedId)
                        RadioSourceSheet(
                            station = current,
                            selectedIndex = RadioCatalog.sourceIndexOf(current, state.sourceIndex),
                            sourceProbes = state.sourceProbes,
                            sortByLatency = state.sourceSortByLatency,
                            onMeasure = { RadioController.measureCurrentStationSources() },
                            onToggleSort = { RadioController.setSourceSortByLatency(it) },
                            onRestoreOrder = { RadioController.setSourceSortByLatency(false) },
                            onSelectSource = { index ->
                                RadioController.selectSource(index)
                                sheet = null
                            },
                            onClose = { sheet = null },
                            modifier = Modifier.heightIn(max = maxSheetHeight),
                        )
                    }

                    RadioSheetType.MANAGE -> RadioManageSheet(
                        state = state,
                        customStations = RadioController.customStations(),
                        onCheckUpdate = { RadioController.checkCatalogUpdate(manual = true) },
                        onToggleLoudness = { RadioController.setLoudnessEnabled(it) },
                        onClearSearchHistory = { RadioController.clearSearchHistory() },
                        onClearSourceHealth = { RadioController.clearSourceHealthCache() },
                        onAddCustom = {
                            editingCustomId = null
                            sheet = RadioSheetType.CUSTOM_EDIT
                        },
                        onEditCustom = { stationItem ->
                            editingCustomId = stationItem.id
                            sheet = RadioSheetType.CUSTOM_EDIT
                        },
                        onDeleteCustom = { id -> RadioController.deleteCustomStation(id) },
                        onImportPlaylist = { importPlaylistLauncher.launch(arrayOf("*/*")) },
                        onExportPlaylist = { exportPlaylistLauncher.launch("bridge-radio.m3u") },
                        onClose = { sheet = null },
                        modifier = Modifier.heightIn(max = maxSheetHeight),
                    )

                    RadioSheetType.CUSTOM_EDIT -> RadioCustomEditSheet(
                        existing = editingCustomId?.let { RadioCatalog.station(it) },
                        regions = RadioCatalog.regions(),
                        categories = RadioCatalog.categories(),
                        onSave = { name, region, category, freqs, sources ->
                            RadioController.saveCustomStation(
                                originalId = editingCustomId,
                                name = name,
                                region = region,
                                category = category,
                                freqs = freqs,
                                sources = sources,
                            )
                        },
                        onClose = { sheet = null },
                        modifier = Modifier.heightIn(max = maxSheetHeight),
                    )

                    null -> Unit
                }
            }
        }

        AnimatedVisibility(
            visible = toastVisible,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            enter = fadeIn(animationSpec = tween(200)) +
                slideInVertically(animationSpec = tween(200)) { height -> height / 2 },
            exit = fadeOut(animationSpec = tween(200)) +
                slideOutVertically(animationSpec = tween(200)) { height -> height / 2 },
        ) {
            RadioToastBubble(message = toastMessage)
        }
    }
}

// 计算列表标题与副标题
/**
 * 按原型规则计算列表标题与副标题文案
 *
 * @param state 当前页面状态
 * @param listSize 当前可见电台数量
 * @return 标题与副标题
 */
private fun listHeadText(state: RadioState, listSize: Int): Pair<String, String> {
    val keyword = state.keyword.trim()
    return when (state.tab) {
        RadioTab.FAV -> "我的唱片架" to "已收藏 ${state.favorites.size} 台"
        RadioTab.RECENT -> "最近收听" to "最近 ${state.recent.size} 条记录"
        RadioTab.TUNE -> {
            if (state.band != RadioBands.ALL) {
                val bandName = when (state.band) {
                    RadioBands.FM -> "FM 调频"
                    RadioBands.AM -> "AM 中波"
                    else -> "频道电台"
                }
                val title = (if (keyword.isNotEmpty()) "搜索结果 · " else "") + bandName
                val parts = ArrayList<String>()
                parts.add(if (state.scope == RadioScope.FEATURED) "精选" else "全部")
                if (state.region != "全部") parts.add(state.region)
                if (state.category != "全部") parts.add(state.category)
                parts.add(if (state.band == RadioBands.CHANNEL) "按序号排列" else "按频率升序")
                parts.add("$listSize 台")
                title to parts.joinToString(" · ")
            } else if (state.scope == RadioScope.FEATURED &&
                state.region == "全部" &&
                state.category == "全部" &&
                keyword.isEmpty()
            ) {
                "大家常听 · 精选电台" to "编辑精选 · $listSize 台"
            } else if (keyword.isNotEmpty()) {
                val scopeLabel = if (state.scope == RadioScope.FEATURED) "精选" else "全部"
                "搜索结果" to "$scopeLabel · 共 $listSize 台"
            } else {
                val title = if (state.scope == RadioScope.FEATURED) "精选电台" else "全部电台"
                val parts = ArrayList<String>()
                parts.add(if (state.region == "全部") "全部地区" else state.region)
                if (state.category != "全部") parts.add(state.category)
                title to (parts.joinToString(" · ") + " · $listSize 台")
            }
        }
    }
}
