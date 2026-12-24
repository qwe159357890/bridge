package my.bridge.com.player

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.launch
import my.bridge.com.BuildConfig
import my.bridge.com.core.common.DiagLog

/**
 * 播放器工具页面全局开关状态。
 *
 * 与 Bridge 其他工具页（实时公交、喵喵机等）保持同一套状态驱动导航约定：
 * 工具页宫格置 true，MainScreen 叠一层全屏覆盖页；页面内部返回键自行处理。
 */
object PlayerUiState {
    var showPage by mutableStateOf(false)
}

/**
 * 播放页可见状态。
 *
 * 播放页是工具页内的最上层全屏覆盖层；为 true 时工具页壳层让位，
 * 退出播放页后回到之前的标签页与浏览位置。
 */
object PlayerScreenState {
    var visible by mutableStateOf(false)
}

/**
 * 播放器工具全屏页入口。
 *
 * 初始化播放器与数据仓库，按状态在「播放页」与「媒体库壳层」之间切换；
 * 视觉包装统一使用浅色冰蓝玻璃主题，忠实复刻参考项目的观感。
 */
@Composable
fun PlayerPage() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        PlayerPlayback.init(context)
    }
    PlayerTheme {
        PlayerBackdrop {
            // 壳层保持组合在播放页下方，保证退出播放页后仍停留在原来的标签页、文件夹与滚动位置；
            // 播放页根节点是不透明黑色全屏，天然盖住壳层，其返回键处理器后注册、优先级更高。
            Box(Modifier.fillMaxSize()) {
                PlayerShell(onExit = {
                    PlayerScreenState.visible = false
                    PlayerPlayback.release()
                    PlayerUiState.showPage = false
                })
                if (PlayerScreenState.visible) {
                    PlayerScreen(onExit = {
                        PlayerScreenState.visible = false
                    })
                }
            }
        }
    }
}

/**
 * 媒体库外壳：四标签页 + 玻璃底栏。
 *
 * 标签与参考项目一致：本地 / 网络 / 播放 / 更多；进入文件夹、历史、设置、关于等
 * 内层页时隐藏底栏并由内层页自带返回按钮。
 *
 * @param onExit 退出整个播放器工具的回调
 */
@Composable
private fun PlayerShell(onExit: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var innerPage by remember { mutableStateOf<String?>(null) }
    var folderKey by remember { mutableStateOf<String?>(null) }

    BackHandler {
        when {
            innerPage != null -> innerPage = null
            folderKey != null -> folderKey = null
            tab != 0 -> tab = 0
            else -> onExit()
        }
    }

    // 内层页（设置/历史/队列/关于）整屏覆盖壳层，返回键由内层页顶部返回按钮与 BackHandler 统一处理
    when (innerPage) {
        "settings" -> {
            PlayerSettingsPage(onBack = { innerPage = null })
            return
        }

        "history" -> {
            PlayerHistoryPage(onBack = { innerPage = null })
            return
        }

        "queue" -> {
            PlayerQueuePage(onBack = { innerPage = null })
            return
        }

        "about" -> {
            PlayerAboutPage(onBack = { innerPage = null })
            return
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (tab) {
                    0 -> PlayerLocalTab(
                        folderKey = folderKey,
                        onOpenFolder = { folderKey = it },
                        onCloseFolder = { folderKey = null },
                        onPlay = { items, index ->
                            PlayerPlayback.play(items, index)
                            PlayerScreenState.visible = true
                        },
                    )

                    1 -> PlayerNetworkTab(
                        onPlay = { item ->
                            PlayerPlayback.playSingle(item)
                            PlayerScreenState.visible = true
                        },
                    )

                    2 -> PlayerPlayTab(
                        onOpenQueue = { innerPage = "queue" },
                        onOpenHistory = { innerPage = "history" },
                        onOpenLocal = { tab = 0 },
                    )

                    else -> PlayerMoreTab(
                        onOpenSettings = { innerPage = "settings" },
                        onOpenHistory = { innerPage = "history" },
                        onOpenStreams = { tab = 1 },
                        onOpenAbout = { innerPage = "about" },
                    )
                }
            }
            PlayerBottomNav(selected = tab, onSelect = { tab = it; innerPage = null; folderKey = null })
        }
    }
}

/**
 * 底部四标签玻璃导航栏。
 *
 * @param selected 当前选中标签下标
 * @param onSelect 标签切换回调
 */
@Composable
private fun PlayerBottomNav(selected: Int, onSelect: (Int) -> Unit) {
    val items = listOf(
        Triple("本地", Icons.Rounded.VideoLibrary, 0),
        Triple("网络", Icons.Rounded.Cloud, 1),
        Triple("播放", Icons.AutoMirrored.Rounded.List, 2),
        Triple("更多", Icons.Rounded.Apps, 3),
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xE6FFFFFF), Color(0xF2E8F0FF)),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp))
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            items.forEach { (label, icon, index) ->
                val active = selected == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) Color(0xCCDCE8FF) else Color.Transparent)
                            .clickable { onSelect(index) }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = if (active) PlayerPalette.Primary else PlayerPalette.TextSecondary,
                            modifier = Modifier.size(23.dp),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (active) PlayerPalette.Primary else PlayerPalette.TextSecondary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 本地视频标签页。
 *
 * 复刻参考项目的本地页：文件夹宫格首页、进入文件夹后的视频宫格/列表、搜索、
 * 排序与布局切换；权限不足时给出申请按钮，页面回到前台自动静默刷新。
 *
 * @param folderKey 当前打开的文件夹键，null 表示首页
 * @param onOpenFolder 打开文件夹回调
 * @param onCloseFolder 退出当前文件夹回调
 * @param onPlay 播放回调：传入当前队列与起始下标
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerLocalTab(
    folderKey: String?,
    onOpenFolder: (String) -> Unit,
    onCloseFolder: () -> Unit,
    onPlay: (List<PlayerVideoItem>, Int) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val videos by PlayerLocalRepo.videos.collectAsState()
    val scanning by PlayerLocalRepo.scanning.collectAsState()
    val settings by PlayerStore.settings.collectAsState()
    val history by PlayerStore.history.collectAsState()
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var sortOpen by remember { mutableStateOf(false) }
    val permission = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { ok ->
        granted = ok
        if (ok) scope.launch { PlayerLocalRepo.scan(context, silent = true) }
    }

    BackHandler(enabled = searchOpen) {
        searchOpen = false
        query = ""
    }

    LaunchedEffect(granted) {
        if (granted) PlayerLocalRepo.scan(context, silent = true)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val ok = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
                if (ok && !granted) granted = true
                if (ok) scope.launch { PlayerLocalRepo.scan(context, silent = true) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val groups = remember(videos) { PlayerLocalRepo.folders(videos) }
    val currentFolder = remember(folderKey, groups) { groups.firstOrNull { it.key == folderKey } }
    val baseVideos = remember(folderKey, groups, videos) {
        if (folderKey == null) videos else currentFolder?.videos ?: emptyList()
    }
    val sorted = remember(baseVideos, settings.sortKey, settings.sortAscending) {
        val comparator: Comparator<PlayerVideoItem> = when (settings.sortKey) {
            PlayerSortKeys.NAME -> compareBy { it.title.lowercase() }
            PlayerSortKeys.DURATION -> compareBy { it.durationMs }
            PlayerSortKeys.SIZE -> compareBy { it.sizeBytes }
            else -> compareBy { it.dateTaken.takeIf { t -> t > 0L } ?: it.dateModified }
        }
        baseVideos.sortedWith(if (settings.sortAscending) comparator else comparator.reversed())
    }
    val filtered = remember(sorted, query) {
        if (query.isBlank()) sorted else sorted.filter { item ->
            item.title.contains(query, ignoreCase = true) ||
                item.fileName.contains(query, ignoreCase = true) ||
                item.folderName.contains(query, ignoreCase = true)
        }
    }
    val searching = query.isNotBlank()
    val folderGroups = remember(groups, query) {
        if (query.isBlank()) groups else groups.filter { it.name.contains(query, ignoreCase = true) }
    }
    val showFolders = folderKey == null && !searching && settings.browseFolders
    val visibleVideos = when {
        folderKey != null -> filtered
        searching -> filtered
        settings.browseFolders -> emptyList()
        else -> filtered
    }
    val queueForPlay = visibleVideos
    // 根据即将展示的历史快照计算单条视频观看进度，让 Compose 能感知历史变化并刷新卡片进度条
    fun progressOf(item: PlayerVideoItem): Float {
        val entry = history.firstOrNull { it.videoId == item.id && it.source == item.source } ?: return 0f
        val total = entry.durationMs.takeIf { it > 0L } ?: item.durationMs
        if (total <= 0L) return 0f
        return (entry.positionMs.toFloat() / total).coerceIn(0f, 1f)
    }

    Column(Modifier.fillMaxSize()) {
        if (folderKey != null) {
            PlayerTopBar(
                title = currentFolder?.name ?: "文件夹",
                subtitle = "${queueForPlay.size} 个视频",
                onBack = onCloseFolder,
                actions = {
                    TopBarIcon(Icons.Rounded.Search, "搜索") {
                        searchOpen = !searchOpen
                        if (!searchOpen) query = ""
                    }
                    TopBarIcon(Icons.AutoMirrored.Rounded.Sort, "排序") { sortOpen = true }
                },
            )
        } else {
            PlayerTopBar(
                title = "本地视频",
                subtitle = if (granted) {
                    "共 ${videos.size} 个视频 · ${groups.size} 个文件夹"
                } else {
                    "需要读取本地视频"
                },
                actions = {
                    if (scanning) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = PlayerPalette.Primary,
                            )
                        }
                    } else {
                        TopBarIcon(Icons.Rounded.Refresh, "刷新") {
                            scope.launch { PlayerLocalRepo.scan(context, silent = false) }
                        }
                    }
                    TopBarIcon(Icons.Rounded.Search, "搜索") {
                        searchOpen = !searchOpen
                        if (!searchOpen) query = ""
                    }
                    TopBarIcon(Icons.AutoMirrored.Rounded.Sort, "排序") { sortOpen = true }
                },
            )
        }
        if (searchOpen) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = PlayerPalette.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                PlayerGlassInput(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索视频名称、文件夹",
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = {
                    if (query.isNotEmpty()) query = "" else {
                        searchOpen = false
                        query = ""
                    }
                }) {
                    Icon(Icons.Rounded.Close, contentDescription = if (query.isEmpty()) "关闭搜索" else "清空", tint = PlayerPalette.TextSecondary)
                }
            }
        }
        when {
            !granted -> PlayerEmptyState(
                icon = Icons.Rounded.Lock,
                title = "需要视频读取权限",
                message = "授予后即可浏览本机视频，文件不会上传",
                actionLabel = "授予权限",
                onAction = { permissionLauncher.launch(permission) },
            )

            videos.isEmpty() -> PlayerEmptyState(
                icon = Icons.Rounded.Movie,
                title = "还没有本地视频",
                message = "把视频放进手机后，点右上角刷新即可看到",
                actionLabel = "重新扫描",
                onAction = { scope.launch { PlayerLocalRepo.scan(context, silent = false) } },
            )

            showFolders && folderGroups.isEmpty() -> PlayerEmptyState(
                icon = if (searching) Icons.Rounded.Search else Icons.Rounded.Movie,
                title = if (searching) "没有匹配的内容" else "还没有本地视频",
            )

            !showFolders && visibleVideos.isEmpty() && folderKey == null && !searching ->
                PlayerEmptyState(
                    icon = Icons.Rounded.Movie,
                    title = "还没有本地视频",
                )

            visibleVideos.isEmpty() && folderKey != null && !searching -> PlayerEmptyState(
                icon = Icons.Rounded.Movie,
                title = "这个文件夹是空的",
            )

            visibleVideos.isEmpty() && !showFolders -> PlayerEmptyState(
                icon = Icons.Rounded.Search,
                title = "没有匹配的内容",
            )

            showFolders -> LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                gridItems(folderGroups, key = { "folder:${it.key}" }) { group ->
                    val lastPlayed = history.firstOrNull()?.videoId
                        ?.let { id -> group.videos.any { it.id == id } } == true
                    PlayerFolderCard(
                        group = group,
                        lastPlayed = lastPlayed,
                        onClick = { onOpenFolder(group.key) },
                    )
                }
            }

            settings.gridMode -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 140.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                gridItems(visibleVideos, key = { it.id }) { item ->
                    PlayerVideoGridCard(
                        item = item,
                        progress = progressOf(item),
                        onClick = {
                            val index = queueForPlay.indexOfFirst { it.id == item.id }
                            onPlay(queueForPlay, index.coerceAtLeast(0))
                        },
                    )
                }
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listItems(visibleVideos, key = { it.id }) { item ->
                    PlayerVideoListRow(
                        item = item,
                        progress = progressOf(item),
                        onClick = {
                            val index = queueForPlay.indexOfFirst { it.id == item.id }
                            onPlay(queueForPlay, index.coerceAtLeast(0))
                        },
                    )
                }
            }
        }
    }

    if (sortOpen) {
        PlayerSortDialog(
            settings = settings,
            inFolder = folderKey != null,
            onUpdate = { PlayerStore.updateSettings(it) },
            onDismiss = { sortOpen = false },
        )
    }
}

/**
 * 顶部栏图标按钮封装。
 *
 * @param icon 图标
 * @param description 无障碍描述
 * @param onClick 点击回调
 */
@Composable
private fun TopBarIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = PlayerPalette.TextPrimary,
            modifier = Modifier.size(23.dp),
        )
    }
}

/**
 * 排序与布局设置弹窗。
 *
 * 改动立即写入仓库并持久化，取消/关闭不丢失；与参考项目的排序面板保持同一交互语义：
 * 点击选项立即预览、关闭面板即生效。
 *
 * @param settings 当前设置
 * @param inFolder 是否在文件夹内（此时隐藏文件夹/视频浏览方式）
 * @param onUpdate 设置更新回调
 * @param onDismiss 关闭回调
 */
@Composable
private fun PlayerSortDialog(
    settings: PlayerSettings,
    inFolder: Boolean,
    onUpdate: ((PlayerSettings) -> PlayerSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    PlayerGlassDialog(onDismiss = onDismiss) {
        Text(
            text = "排序与布局",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = PlayerPalette.TextPrimary,
        )
        Spacer(Modifier.height(14.dp))
        SettingsLabel("页面布局")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayerChoiceChip("宫格视图", settings.gridMode) { onUpdate { it.copy(gridMode = true) } }
            PlayerChoiceChip("列表视图", !settings.gridMode) { onUpdate { it.copy(gridMode = false) } }
        }
        if (!inFolder) {
            Spacer(Modifier.height(12.dp))
            SettingsLabel("浏览方式")
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerChoiceChip("按文件夹", settings.browseFolders) { onUpdate { it.copy(browseFolders = true) } }
                PlayerChoiceChip("全部视频", !settings.browseFolders) { onUpdate { it.copy(browseFolders = false) } }
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsLabel("排序方式")
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlayerChoiceChip("时间", settings.sortKey == PlayerSortKeys.DATE) {
                onUpdate { it.copy(sortKey = PlayerSortKeys.DATE) }
            }
            PlayerChoiceChip("名称", settings.sortKey == PlayerSortKeys.NAME) {
                onUpdate { it.copy(sortKey = PlayerSortKeys.NAME) }
            }
            PlayerChoiceChip("时长", settings.sortKey == PlayerSortKeys.DURATION) {
                onUpdate { it.copy(sortKey = PlayerSortKeys.DURATION) }
            }
            PlayerChoiceChip("大小", settings.sortKey == PlayerSortKeys.SIZE) {
                onUpdate { it.copy(sortKey = PlayerSortKeys.SIZE) }
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsLabel("排序方向")
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PlayerChoiceChip("降序", !settings.sortAscending) { onUpdate { it.copy(sortAscending = false) } }
            PlayerChoiceChip("升序", settings.sortAscending) { onUpdate { it.copy(sortAscending = true) } }
        }
        Spacer(Modifier.height(16.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                text = "完成",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = PlayerPalette.Primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * 单选胶囊按钮。
 *
 * @param label 文案
 * @param selected 是否选中
 * @param onClick 点击回调
 */
@Composable
private fun PlayerChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) PlayerPalette.Primary else PlayerPalette.PrimarySoft.copy(alpha = 0.65f))
            .border(
                width = 1.dp,
                color = if (selected) PlayerPalette.Primary else Color.White.copy(alpha = 0.85f),
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = if (selected) Color.White else PlayerPalette.TextPrimary,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

/**
 * 设置分组小标题。
 *
 * @param text 标题文字
 */
@Composable
private fun SettingsLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(14.dp)
                .background(PlayerPalette.Primary, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = PlayerPalette.TextSecondary,
        )
    }
}

/**
 * 网络视频标签页。
 *
 * 展示与新增串流地址（http / https / rtsp / rtsps），点击卡片直接播放；
 * 长按或点右侧更多图标可编辑/删除。页面视觉对齐参考项目的网络/串流页。
 *
 * @param onPlay 播放回调
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerNetworkTab(onPlay: (PlayerVideoItem) -> Unit) {
    val streams by PlayerStore.streams.collectAsState()
    var editorTarget by remember { mutableStateOf<PlayerStreamItem?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<PlayerStreamItem?>(null) }
    var menuTarget by remember { mutableStateOf<PlayerStreamItem?>(null) }

    Column(Modifier.fillMaxSize()) {
        PlayerTopBar(
            title = "网络视频",
            subtitle = "${streams.size} 个串流地址",
        )
        Box(Modifier.fillMaxSize()) {
            if (streams.isEmpty()) {
                PlayerEmptyState(
                    icon = Icons.Rounded.Podcasts,
                    title = "还没有串流地址",
                    message = "支持 http / https / rtsp / rtsps 视频地址",
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    listItems(streams, key = { it.id }) { stream ->
                        StreamCard(
                            stream = stream,
                            onClick = {
                                onPlay(
                                    PlayerVideoItem(
                                        id = "stream:${stream.id}",
                                        title = stream.name,
                                        fileName = stream.name,
                                        uri = stream.url,
                                        source = PlayerSource.STREAM,
                                    ),
                                )
                            },
                            onMore = { menuTarget = stream },
                        )
                    }
                }
            }
            PlayerFab(
                onClick = { editorTarget = null; editorOpen = true },
                contentDescription = "新建串流",
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 20.dp),
            )
        }
    }

    if (editorOpen) {
        StreamEditorDialog(
            initial = editorTarget,
            onDismiss = { editorOpen = false; editorTarget = null },
            onSave = { name, url ->
                PlayerStore.saveStream(editorTarget, name, url)
                editorOpen = false
                editorTarget = null
            },
        )
    }
    menuTarget?.let { stream ->
        PlayerGlassDialog(onDismiss = { menuTarget = null }) {
            Text(
                text = stream.name,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = PlayerPalette.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stream.url,
                fontSize = 12.sp,
                color = PlayerPalette.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            DialogActionRow(
                firstLabel = "编辑",
                onFirst = { menuTarget = null; editorTarget = stream; editorOpen = true },
                secondLabel = "删除",
                onSecond = { menuTarget = null; deleteTarget = stream },
                dangerSecond = true,
            )
        }
    }
    deleteTarget?.let { target ->
        PlayerGlassDialog(onDismiss = { deleteTarget = null }) {
            Text(
                text = "删除串流",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = PlayerPalette.TextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "确定删除「${target.name}」吗？",
                fontSize = 13.sp,
                color = PlayerPalette.TextSecondary,
            )
            Spacer(Modifier.height(16.dp))
            PlayerDialogButtons(
                confirmText = "删除",
                onConfirm = {
                    PlayerStore.deleteStreams(setOf(target.id))
                    deleteTarget = null
                },
                onDismiss = { deleteTarget = null },
                danger = true,
            )
        }
    }
}

/**
 * 串流卡片。
 *
 * @param stream 串流条目
 * @param onClick 点击播放回调
 * @param onMore 打开更多操作回调
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StreamCard(stream: PlayerStreamItem, onClick: () -> Unit, onMore: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .playerGlassCard(RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onMore,
            )
            .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .background(PlayerPalette.IconTileSoft, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Cloud,
                contentDescription = null,
                tint = PlayerPalette.IconTile,
                modifier = Modifier.size(25.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stream.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = PlayerPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = stream.url,
                fontSize = 11.sp,
                color = PlayerPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onMore) {
            Icon(
                imageVector = Icons.Rounded.MoreVert,
                contentDescription = "更多操作",
                tint = PlayerPalette.TextSecondary,
            )
        }
    }
}

/**
 * 弹窗内一行并排操作按钮。
 *
 * @param firstLabel 左侧按钮文案
 * @param onFirst 左侧按钮回调
 * @param secondLabel 右侧按钮文案
 * @param onSecond 右侧按钮回调
 * @param dangerSecond 右侧按钮是否危险红色
 */
@Composable
private fun DialogActionRow(
    firstLabel: String,
    onFirst: () -> Unit,
    secondLabel: String,
    onSecond: () -> Unit,
    dangerSecond: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(PlayerPalette.PrimarySoft.copy(alpha = 0.75f))
                .clickable(onClick = onFirst)
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(firstLabel, fontSize = 14.sp, color = PlayerPalette.Primary, fontWeight = FontWeight.Medium)
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(if (dangerSecond) Color(0x1AE5484D) else PlayerPalette.PrimarySoft.copy(alpha = 0.75f))
                .clickable(onClick = onSecond)
                .padding(vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = secondLabel,
                fontSize = 14.sp,
                color = if (dangerSecond) PlayerPalette.Danger else PlayerPalette.Primary,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

/**
 * 新建/编辑串流地址弹窗。
 *
 * @param initial 编辑目标，null 表示新建
 * @param onDismiss 关闭回调
 * @param onSave 保存回调：名称与 URL
 */
@Composable
private fun StreamEditorDialog(
    initial: PlayerStreamItem?,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var url by remember { mutableStateOf(initial?.url ?: "") }
    var error by remember { mutableStateOf<String?>(null) }
    PlayerGlassDialog(onDismiss = onDismiss) {
        Text(
            text = if (initial == null) "新建串流" else "编辑串流",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = PlayerPalette.TextPrimary,
        )
        Spacer(Modifier.height(14.dp))
        SettingsLabel("名称")
        Spacer(Modifier.height(6.dp))
        PlayerGlassInput(
            value = name,
            onValueChange = { name = it; error = null },
            placeholder = "给这条串流起个名字",
        )
        Spacer(Modifier.height(12.dp))
        SettingsLabel("播放地址")
        Spacer(Modifier.height(6.dp))
        PlayerGlassInput(
            value = url,
            onValueChange = { url = it; error = null },
            placeholder = "http:// 或 rtsp:// 开头",
            keyboardType = KeyboardType.Uri,
        )
        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, fontSize = 12.sp, color = PlayerPalette.Danger)
        }
        Spacer(Modifier.height(16.dp))
        PlayerDialogButtons(
            confirmText = "保存",
            onConfirm = {
                val cleanUrl = url.trim()
                val valid = listOf("http://", "https://", "rtsp://", "rtsps://").any {
                    cleanUrl.startsWith(it, ignoreCase = true)
                }
                if (cleanUrl.isEmpty() || !valid) {
                    error = "请输入 http / https / rtsp / rtsps 开头的有效地址"
                } else {
                    onSave(name, cleanUrl)
                }
            },
            onDismiss = onDismiss,
        )
    }
}

/**
 * 播放标签页。
 *
 * 展示「正在播放」队列与「历史记录」两张入口卡片，结构与参考项目的播放列表页一致。
 *
 * @param onOpenQueue 打开播放队列回调
 * @param onOpenHistory 打开历史记录回调
 * @param onOpenLocal 跳转本地视频回调
 */
@Composable
private fun PlayerPlayTab(
    onOpenQueue: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenLocal: () -> Unit,
) {
    val queue by PlayerPlayback.queueFlow.collectAsState()
    val history by PlayerStore.history.collectAsState()
    Column(Modifier.fillMaxSize()) {
        PlayerTopBar(
            title = "播放列表",
            subtitle = "正在播放 ${queue.size} 个视频 · 历史 ${history.size} 条",
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            listItems(listOf("queue", "history"), key = { it }) { key ->
                if (key == "queue") {
                    PlayListEntryCard(
                        icon = Icons.AutoMirrored.Rounded.List,
                        title = "正在播放",
                        subtitle = if (queue.isEmpty()) "还没有播放队列，去本地挑一个视频吧" else "${queue.size} 个视频",
                        trailing = if (queue.isNotEmpty()) queue.firstOrNull()?.title else null,
                        onClick = { if (queue.isEmpty()) onOpenLocal() else onOpenQueue() },
                    )
                } else {
                    PlayListEntryCard(
                        icon = Icons.Rounded.History,
                        title = "历史记录",
                        subtitle = if (history.isEmpty()) "看过的视频会出现在这里" else "继续上次观看的位置",
                        trailing = if (history.isNotEmpty()) history.firstOrNull()?.title else null,
                        onClick = onOpenHistory,
                    )
                }
            }
        }
    }
}

/**
 * 播放列表入口卡片。
 *
 * @param icon 左侧图标
 * @param title 标题
 * @param subtitle 副标题
 * @param trailing 右侧尾部摘要
 * @param onClick 点击回调
 */
@Composable
private fun PlayListEntryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    trailing: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .playerGlassCard(RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerIconTile(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = PlayerPalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = PlayerPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!trailing.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = trailing,
                    fontSize = 11.sp,
                    color = PlayerPalette.Primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = PlayerPalette.TextHint,
        )
    }
}

/**
 * 播放队列内层页。
 *
 * @param onBack 返回回调
 */
@Composable
private fun PlayerQueuePage(onBack: () -> Unit) {
    val queue by PlayerPlayback.queueFlow.collectAsState()
    val state by PlayerPlayback.state.collectAsState()
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PlayerTopBar(
            title = "正在播放",
            subtitle = "${queue.size} 个视频",
            onBack = onBack,
        )
        if (queue.isEmpty()) {
            PlayerEmptyState(icon = Icons.AutoMirrored.Rounded.List, title = "播放队列是空的")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listItems(queue, key = { it.id }) { item ->
                    val index = queue.indexOfFirst { it.id == item.id }
                    val current = state.item?.id == item.id
                    QueueItemRow(
                        index = index + 1,
                        item = item,
                        current = current,
                        onClick = {
                            PlayerPlayback.playAt(index)
                            PlayerScreenState.visible = true
                        },
                    )
                }
            }
        }
    }
}

/**
 * 播放队列单行。
 *
 * @param index 序号
 * @param item 视频条目
 * @param current 是否当前播放项
 * @param onClick 点击回调
 */
@Composable
private fun QueueItemRow(
    index: Int,
    item: PlayerVideoItem,
    current: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .playerGlassCard(RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = index.toString(),
            fontSize = 12.sp,
            color = if (current) PlayerPalette.Primary else PlayerPalette.TextHint,
            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.width(24.dp),
            textAlign = TextAlign.Center,
        )
        Box(Modifier.size(width = 88.dp, height = 52.dp)) {
            PlayerVideoThumb(item = item, modifier = Modifier.fillMaxSize(), cornerRadius = 10, showIcon = item.source == PlayerSource.STREAM)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (current) PlayerPalette.Primary else PlayerPalette.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    if (current) append("正在播放 · ")
                    append(PlayerFormats.formatDuration(item.durationMs))
                    if (item.source == PlayerSource.STREAM) append(" · 串流")
                },
                fontSize = 11.sp,
                color = PlayerPalette.TextSecondary,
            )
        }
        if (current) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "当前播放",
                tint = PlayerPalette.Primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 历史记录内层页。
 *
 * @param onBack 返回回调
 */
@Composable
private fun PlayerHistoryPage(onBack: () -> Unit) {
    val history by PlayerStore.history.collectAsState()
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PlayerTopBar(
            title = "历史记录",
            subtitle = "${history.size} 条观看记录",
            onBack = onBack,
            actions = {
                if (history.isNotEmpty()) {
                    TopBarIcon(Icons.Rounded.DeleteOutline, "清空历史") { confirmClear = true }
                }
            },
        )
        if (history.isEmpty()) {
            PlayerEmptyState(icon = Icons.Rounded.History, title = "还没有观看记录")
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listItems(history, key = { "${it.source}:${it.videoId}" }) { entry ->
                    HistoryRow(
                        entry = entry,
                        onClick = {
                            val item = PlayerVideoItem(
                                id = entry.videoId,
                                title = entry.title,
                                fileName = entry.fileName.ifBlank { entry.title },
                                uri = entry.uri,
                                source = entry.source,
                                durationMs = entry.durationMs,
                                sizeBytes = entry.sizeBytes,
                                dateModified = entry.dateModified,
                                folderName = entry.folderName,
                                width = entry.width,
                                height = entry.height,
                                localPath = entry.localPath,
                            )
                            PlayerPlayback.playSingle(item)
                            PlayerScreenState.visible = true
                        },
                        onDelete = { PlayerStore.removeHistory(entry.videoId) },
                    )
                }
            }
        }
    }
    if (confirmClear) {
        PlayerGlassDialog(onDismiss = { confirmClear = false }) {
            Text("清空历史", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = PlayerPalette.TextPrimary)
            Spacer(Modifier.height(8.dp))
            Text("只会清除观看记录，不会删除本地视频文件。", fontSize = 13.sp, color = PlayerPalette.TextSecondary)
            Spacer(Modifier.height(16.dp))
            PlayerDialogButtons(
                confirmText = "清空",
                onConfirm = {
                    PlayerStore.clearHistory()
                    confirmClear = false
                },
                onDismiss = { confirmClear = false },
                danger = true,
            )
        }
    }
}

/**
 * 历史记录单行。
 *
 * @param entry 历史条目
 * @param onClick 续播回调
 * @param onDelete 删除记录回调
 */
@Composable
private fun HistoryRow(entry: PlayerHistoryEntry, onClick: () -> Unit, onDelete: () -> Unit) {
    val item = remember(entry.videoId, entry.uri) {
        PlayerVideoItem(
            id = entry.videoId,
            title = entry.title,
            fileName = entry.fileName.ifBlank { entry.title },
            uri = entry.uri,
            source = entry.source,
            durationMs = entry.durationMs,
            localPath = entry.localPath,
        )
    }
    val ratio = if (entry.durationMs > 0L) entry.positionMs.toFloat() / entry.durationMs else 0f
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .playerGlassCard(RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 108.dp, height = 64.dp)) {
            PlayerVideoThumb(item = item, modifier = Modifier.fillMaxSize(), cornerRadius = 12)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = PlayerPalette.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = buildString {
                    append("看到 ")
                    append(PlayerFormats.formatDuration(entry.positionMs))
                    if (entry.durationMs > 0L) append(" / ${PlayerFormats.formatDuration(entry.durationMs)}")
                    append(" · ${PlayerFormats.formatAgo(entry.updatedAt)}")
                },
                fontSize = 11.sp,
                color = PlayerPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (ratio > 0f) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(PlayerPalette.Primary.copy(alpha = 0.14f), RoundedCornerShape(2.dp)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(ratio.coerceIn(0f, 1f))
                            .height(3.dp)
                            .background(PlayerPalette.Primary, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "删除记录",
                tint = PlayerPalette.TextHint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 更多标签页。
 *
 * 结构与参考项目一致：顶部应用信息卡，下面依次为设置、历史、串流、关于四张玻璃入口卡。
 *
 * @param onOpenSettings 打开设置回调
 * @param onOpenHistory 打开历史回调
 * @param onOpenStreams 打开串流回调
 * @param onOpenAbout 打开关于回调
 */
@Composable
private fun PlayerMoreTab(
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenStreams: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val context = LocalContext.current
    var showDefaultGuide by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        PlayerTopBar(
            title = "更多",
            subtitle = "设置、历史、串流与关于",
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 应用信息卡：左侧蓝色圆形播放徽章 + 名称 + 副标题 + 技术一行，与参考截图一致
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .playerGlassCard(RoundedCornerShape(22.dp))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .background(PlayerPalette.Primary, RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(32.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Bridge 视频播放",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = PlayerPalette.TextPrimary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "本地 · 串流 · 字幕 · 默认播放器",
                        fontSize = 12.sp,
                        color = PlayerPalette.TextSecondary,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Media3 播放内核 · 亮色玻璃界面",
                        fontSize = 10.sp,
                        color = PlayerPalette.TextHint,
                    )
                }
            }
            MoreEntryCard(
                icon = Icons.Rounded.Settings,
                title = "设置",
                subtitle = "播放、字幕与本地列表",
                onClick = onOpenSettings,
            )
            MoreEntryCard(
                icon = Icons.Rounded.CheckCircle,
                title = "设为默认播放器",
                subtitle = "从文件管理器打开视频时选择 Bridge 播放器",
                onClick = { showDefaultGuide = true },
            )
            MoreEntryCard(
                icon = Icons.Rounded.History,
                title = "历史记录",
                subtitle = "继续上次观看到的位置",
                onClick = onOpenHistory,
            )
            MoreEntryCard(
                icon = Icons.Rounded.Podcasts,
                title = "串流",
                subtitle = "新建 http / https / rtsp / rtsps 地址",
                onClick = onOpenStreams,
            )
            MoreEntryCard(
                icon = Icons.Rounded.Info,
                title = "关于",
                subtitle = "版本、说明与开源致谢",
                onClick = onOpenAbout,
            )
        }
    }
    if (showDefaultGuide) {
        PlayerGlassDialog(onDismiss = { showDefaultGuide = false }) {
            Text(
                text = "设为默认播放器",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = PlayerPalette.TextPrimary,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "1. 在文件管理器或相册中点击任意视频\n" +
                    "2. 在系统「打开方式」中选择「Bridge 播放器」\n" +
                    "3. 点击「始终」，之后视频会默认用本工具打开",
                fontSize = 13.sp,
                color = PlayerPalette.TextSecondary,
                lineHeight = 21.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Android 不允许应用自动替用户设置默认项，需要你手动确认一次；不同品牌系统的默认应用入口可能略有差异。",
                fontSize = 11.sp,
                color = PlayerPalette.TextHint,
            )
            Spacer(Modifier.height(16.dp))
            PlayerDialogButtons(
                confirmText = "去系统设置",
                onConfirm = {
                    showDefaultGuide = false
                    openDefaultAppsSettings(context)
                },
                dismissText = "知道了",
                onDismiss = { showDefaultGuide = false },
            )
        }
    }
}

/**
 * 打开系统默认应用设置页；部分系统没有统一入口时回退到本应用详情页。
 *
 * @param context 上下文
 */
private fun openDefaultAppsSettings(context: Context) {
    val primary = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
    val launched = runCatching {
        context.startActivity(primary)
        true
    }.getOrDefault(false)
    if (!launched) {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"),
                ),
            )
        }
    }
}

/**
 * 更多页入口卡片。
 *
 * @param icon 左侧图标
 * @param title 标题
 * @param subtitle 副标题
 * @param onClick 点击回调
 */
@Composable
private fun MoreEntryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .playerGlassCard(RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerIconTile(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = PlayerPalette.TextPrimary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = PlayerPalette.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = PlayerPalette.TextHint,
        )
    }
}

/**
 * 设置内层页。
 *
 * @param onBack 返回回调
 */
@Composable
private fun PlayerSettingsPage(onBack: () -> Unit) {
    val settings by PlayerStore.settings.collectAsState()
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PlayerTopBar(
            title = "设置",
            subtitle = "外观、播放、字幕",
            onBack = onBack,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsLabel("播放")
            PlayerGlassCard(Modifier.fillMaxWidth()) {
                SettingSwitchRow(
                    title = "自动加载同名字幕",
                    subtitle = "播放时自动挂载同目录下的同名 SRT / ASS / SSA / VTT",
                    checked = settings.autoSubtitle,
                    onCheckedChange = { value ->
                        PlayerStore.updateSettings { it.copy(autoSubtitle = value) }
                    },
                )
                SettingsDivider()
                SettingSwitchRow(
                    title = "记忆播放进度",
                    subtitle = "从上次看到的位置继续播放，看过的视频显示进度条",
                    checked = settings.rememberProgress,
                    onCheckedChange = { value ->
                        PlayerStore.updateSettings { it.copy(rememberProgress = value) }
                    },
                )
                SettingsDivider()
                SettingSwitchRow(
                    title = "播完自动下一集",
                    subtitle = "当前视频播完后按播放顺序继续",
                    checked = settings.autoNext,
                    onCheckedChange = { value ->
                        PlayerStore.updateSettings { it.copy(autoNext = value) }
                    },
                )
                SettingsDivider()
                SettingCycleRow(
                    title = "播放顺序",
                    subtitle = "顺序播放、列表循环、单曲循环与随机播放",
                    value = PlayerPlayModes.label(settings.playMode),
                    onClick = {
                        val next = (settings.playMode + 1) % 4
                        PlayerStore.updateSettings { it.copy(playMode = next) }
                    },
                )
                SettingsDivider()
                SettingCycleRow(
                    title = "屏幕方向",
                    subtitle = "自动随视频 / 跟随系统 / 竖屏 / 横屏，点击循环切换",
                    value = PlayerOrientModes.label(settings.orientationMode),
                    onClick = {
                        val next = (settings.orientationMode + 1) % 4
                        PlayerStore.updateSettings { it.copy(orientationMode = next) }
                    },
                )
            }
            SettingsLabel("外观与本地列表")
            PlayerGlassCard(Modifier.fillMaxWidth()) {
                SettingSwitchRow(
                    title = "本地视频宫格视图",
                    subtitle = "关闭后使用列表视图显示本地视频",
                    checked = settings.gridMode,
                    onCheckedChange = { value ->
                        PlayerStore.updateSettings { it.copy(gridMode = value) }
                    },
                )
                SettingsDivider()
                SettingSwitchRow(
                    title = "首页按文件夹浏览",
                    subtitle = "关闭后首页直接铺平显示全部本地视频",
                    checked = settings.browseFolders,
                    onCheckedChange = { value ->
                        PlayerStore.updateSettings { it.copy(browseFolders = value) }
                    },
                )
                SettingsDivider()
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(
                        text = "本地视频排序",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = PlayerPalette.TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PlayerChoiceChip("时间", settings.sortKey == PlayerSortKeys.DATE) {
                            PlayerStore.updateSettings { it.copy(sortKey = PlayerSortKeys.DATE) }
                        }
                        PlayerChoiceChip("名称", settings.sortKey == PlayerSortKeys.NAME) {
                            PlayerStore.updateSettings { it.copy(sortKey = PlayerSortKeys.NAME) }
                        }
                        PlayerChoiceChip("时长", settings.sortKey == PlayerSortKeys.DURATION) {
                            PlayerStore.updateSettings { it.copy(sortKey = PlayerSortKeys.DURATION) }
                        }
                        PlayerChoiceChip("大小", settings.sortKey == PlayerSortKeys.SIZE) {
                            PlayerStore.updateSettings { it.copy(sortKey = PlayerSortKeys.SIZE) }
                        }
                        PlayerChoiceChip(if (settings.sortAscending) "升序" else "降序", true) {
                            PlayerStore.updateSettings { it.copy(sortAscending = !it.sortAscending) }
                        }
                    }
                }
            }
            Text(
                text = "设置只保存在本机，不随任何服务端同步。",
                fontSize = 11.sp,
                color = PlayerPalette.TextHint,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

/**
 * 设置开关行。
 *
 * @param title 标题
 * @param subtitle 说明
 * @param checked 当前值
 * @param onCheckedChange 变化回调
 */
@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = PlayerPalette.TextPrimary,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = PlayerPalette.TextSecondary,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = PlayerPalette.Primary,
                uncheckedThumbColor = Color(0xFF97A3B8),
                uncheckedTrackColor = Color(0xFFDDE5F2),
            ),
        )
    }
}

/**
 * 设置循环项行（点击循环切换取值）。
 *
 * @param title 标题
 * @param subtitle 说明
 * @param value 当前取值文案
 * @param onClick 点击回调
 */
@Composable
private fun SettingCycleRow(
    title: String,
    subtitle: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = PlayerPalette.TextPrimary,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = PlayerPalette.TextSecondary,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = PlayerPalette.Primary,
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = PlayerPalette.TextHint,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 设置卡片内部分隔线。
 */
@Composable
private fun SettingsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(1.dp)
            .background(PlayerPalette.Divider),
    )
}

/**
 * 关于内层页。
 *
 * @param onBack 返回回调
 */
@Composable
private fun PlayerAboutPage(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().navigationBarsPadding()) {
        PlayerTopBar(
            title = "关于",
            subtitle = "版本与开源致谢",
            onBack = onBack,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PlayerGlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        text = "Bridge 视频播放",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = PlayerPalette.TextPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "版本 ${BuildConfig.VERSION_NAME}",
                        fontSize = 12.sp,
                        color = PlayerPalette.TextSecondary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "完全内置于 Bridge 的本地视频与串流播放器：支持文件夹/视频浏览、搜索排序、" +
                            "播放队列、观看历史、手势控制、倍速、画面比例与外挂字幕。打开视频时选择" +
                            "「Bridge 播放器」并设为默认，即可直接用本工具打开系统里的视频。",
                        fontSize = 13.sp,
                        color = PlayerPalette.TextPrimary,
                        lineHeight = 20.sp,
                    )
                }
            }
            PlayerGlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text(
                        text = "开源致谢",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = PlayerPalette.TextPrimary,
                    )
                    Spacer(Modifier.height(8.dp))
                    AboutLine("MyPurePlayer", "界面设计、播放交互与状态机思路参考，MIT 许可")
                    AboutLine("AndroidX Media3 / ExoPlayer", "音视频播放内核，Apache-2.0")
                    AboutLine("Jetpack Compose / Material 3", "声明式界面框架，Apache-2.0")
                }
            }
        }
    }
}

/**
 * 关于页单行开源条目。
 *
 * @param name 组件名
 * @param desc 说明
 */
@Composable
private fun AboutLine(name: String, desc: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            text = name,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = PlayerPalette.Primary,
        )
        Text(
            text = desc,
            fontSize = 11.sp,
            color = PlayerPalette.TextSecondary,
        )
    }
}
