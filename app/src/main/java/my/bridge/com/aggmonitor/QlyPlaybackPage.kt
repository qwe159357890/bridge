package my.bridge.com.aggmonitor

import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import my.bridge.com.R
import my.bridge.com.core.common.DiagLog

private const val QLY_PB_TAG = "聚合监控[千里眼回放]"
private const val QLY_DAY_MS = 86400000L
private const val QLY_CONTINUE_GAP_MS = 60000L

/** 取某毫秒时间戳所在自然日的本地零点毫秒（当天 00:00:00.000）。 */
private fun dayStartOf(ms: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = ms
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

/** 把零点毫秒按天偏移（delta=±1 等，按本地日历处理跨月/跨年）。 */
private fun shiftDay(dayStartMs: Long, delta: Int): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = dayStartMs
    cal.add(Calendar.DAY_OF_YEAR, delta)
    return cal.timeInMillis
}

/** 格式化当天时刻 HH:mm:ss。 */
private fun fmtHms(ms: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))

/** 格式化完整日期时间 yyyy-MM-dd HH:mm:ss（回放时钟用）。 */
private fun fmtDateTime(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ms))

/** 格式化日期 yyyy-MM-dd。 */
private fun fmtDate(ms: Long): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(ms))

/** 格式化片段时长（如 "12分30秒" / "1时02分" / "8秒"）。 */
private fun fmtDur(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return when {
        sec >= 3600L -> "${sec / 3600}时${"%02d".format((sec % 3600) / 60)}分"
        sec >= 60L -> "${sec / 60}分${"%02d".format(sec % 60)}秒"
        else -> "${sec}秒"
    }
}

/**
 * 千里眼 SD 卡回放页（移植自参考项目 client/playback_page.py）。
 *
 * 能力：日期切换（不能超过今天）→ 后台查询当日 SD 卡录像时间轴 → 24 小时时间轴
 * 绘制蓝色录像分段并支持点击/拖动跳转 → 片段列表点击起播 → 播放/暂停（暂停停止会话并记住位置，
 * 继续按当前位置重建会话）→ 播完自动连播间隔 ≤ 60 秒的下一段 → 画面右上角锁定显示回放时刻。
 *
 * @param device 千里眼设备（需含 deviceId / videoPlatform / deviceToken / productKey）
 * @param title 设备显示名（标题栏展示）
 * @param onClose 关闭回放页回调（返回设备列表）
 */
@Composable
fun QlyPlaybackPage(device: AggDevice, title: String, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val adapter = remember(device) { AggMonitorStore.adapter(AggPlatform.QLY) as QlyAdapter }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val todayStart = remember { dayStartOf(System.currentTimeMillis()) }

    var dayStartMs by remember { mutableLongStateOf(todayStart) }
    var segments by remember { mutableStateOf<List<QlyRecordSegment>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("未连接") }
    var tip by remember { mutableStateOf("正在查询 SD 卡录像时间轴…") }
    var error by remember { mutableStateOf<String?>(null) }
    var posMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var gotFrame by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf<QlyPlaybackSession?>(null) }
    var clockText by remember { mutableStateOf("--:--:--") }
    var querySeq by remember { mutableIntStateOf(0) }
    var dragMs by remember { mutableStateOf<Long?>(null) }
    // 用普通数组做可变引用（不进入 Compose 状态，避免每帧赋值触发重组）
    val startSessionRef = remember { arrayOfNulls<(Long, Long) -> Unit>(1) }

    val exoPlayer = remember { ExoPlayer.Builder(context).build() }

    // 停止当前回放会话（异步收尾，避免阻塞界面主线程）
    val stopSession: () -> Unit = {
        val s = session
        session = null
        if (s != null) {
            Thread({ runCatching { s.stop() } }, "qly-pb-stop").apply {
                isDaemon = true
                start()
            }
        }
        playing = false
        runCatching {
            if (exoPlayer.isPlaying) exoPlayer.stop()
            exoPlayer.clearMediaItems()
        }
    }

    // 自动连播下一段：当前片段播完后，若下一段间隔 ≤ 60 秒则从下一段起点继续
    val continueNext: () -> Boolean = {
        val idx = segments.indexOfFirst { posMs >= it.startMs && posMs <= it.endMs + 2000L }
        if (idx >= 0 && idx + 1 < segments.size) {
            val cur = segments[idx]
            val nxt = segments[idx + 1]
            if (nxt.startMs - cur.endMs <= QLY_CONTINUE_GAP_MS) {
                posMs = nxt.startMs
                clockText = fmtDateTime(nxt.startMs)
                startSessionRef[0]?.invoke(nxt.startMs, nxt.endMs)
                true
            } else {
                false
            }
        } else {
            false
        }
    }

    // 按时间窗创建并启动一轮回放会话
    val startSession: (Long, Long) -> Unit = { startAt, endAt ->
        stopSession()
        var s: QlyPlaybackSession? = null
        val created = QlyPlaybackSession(
            context = context,
            device = device,
            adapter = adapter,
            startMs = startAt,
            endMs = endAt,
            onStatus = { text ->
                mainHandler.post { if (session === s) status = text }
            },
            onPosition = { pos ->
                mainHandler.post {
                    if (session === s) {
                        posMs = pos
                        clockText = fmtDateTime(pos)
                    }
                }
            },
            onEnded = { reason ->
                mainHandler.post {
                    if (session === s) {
                        session = null
                        playing = false
                        gotFrame = false
                        if (reason == "播放结束") {
                            if (!continueNext()) {
                                status = "已结束"
                                tip = "回放结束"
                            }
                        } else {
                            status = "已停止"
                            tip = reason.ifBlank { "回放已停止" }
                            DiagLog.w(QLY_PB_TAG, "[千里眼回放] 会话结束：$reason")
                        }
                    }
                }
            },
        )
        s = created
        session = created
        playing = true
        gotFrame = false
        status = "连接中"
        tip = "正在连接回放（设备开始推送约需数秒）…"
        error = null
        clockText = fmtDateTime(startAt)
        try {
            val url = created.start()
            val dsFactory = OkHttpDataSource.Factory(AggHttp.trustAllClient)
                .setUserAgent("Mozilla/5.0")
            val source = ProgressiveMediaSource.Factory(dsFactory, DefaultExtractorsFactory())
                .createMediaSource(MediaItem.fromUri(url))
            exoPlayer.setMediaSource(source)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
            DiagLog.i(
                QLY_PB_TAG,
                "[千里眼回放] 开始回放：${fmtDateTime(startAt)} ~ ${fmtHms(endAt)}（${device.name}）",
            )
        } catch (e: Exception) {
            runCatching { created.stop() }
            session = null
            playing = false
            status = "连接失败"
            tip = "回放启动失败：${e.message ?: "未知错误"}"
            DiagLog.w(QLY_PB_TAG, "[千里眼回放] 启动失败：${e.message}")
        }
    }
    startSessionRef[0] = startSession

    // 跳到指定时间点回放：找到所在录像分段并重建会话
    val seekTo: (Long, Boolean) -> Unit = { ms, autoplay ->
        val seg = segments.firstOrNull { ms >= it.startMs && ms < it.endMs }
        if (seg == null) {
            tip = "该时间点没有录像（请点击蓝色录像段）"
        } else {
            stopSession()
            val start = maxOf(seg.startMs, minOf(ms, seg.endMs - 1000L))
            posMs = start
            clockText = fmtDateTime(start)
            if (autoplay) startSession(start, seg.endMs)
        }
    }

    // 播放/暂停切换：播放中=暂停并记住位置；暂停态=从当前位置继续播放
    val togglePlay: () -> Unit = {
        if (session != null) {
            stopSession()
            status = "已暂停"
            tip = "已暂停，点击「播放」从当前时间继续"
        } else if (segments.isEmpty()) {
            tip = "请选择有录像的日期"
        } else {
            var seg = segments.firstOrNull { posMs >= it.startMs && posMs < it.endMs }
            if (seg == null) seg = segments.firstOrNull { it.startMs >= posMs }
            if (seg == null) seg = segments.lastOrNull()
            if (seg != null) {
                val start = if (posMs >= seg.startMs && posMs < seg.endMs) {
                    maxOf(seg.startMs, minOf(posMs, seg.endMs - 1000L))
                } else {
                    seg.startMs
                }
                posMs = start
                clockText = fmtDateTime(start)
                startSession(start, seg.endMs)
            }
        }
    }

    // 切换日期并后台查询当日 SD 卡录像时间轴
    val loadDay: (Long) -> Unit = { newDayStart ->
        dayStartMs = newDayStart
        querySeq += 1
        val seq = querySeq
        stopSession()
        segments = emptyList()
        posMs = 0L
        dragMs = null
        clockText = "--:--:--"
        error = null
        tip = "正在查询录像时间轴…"
        status = "查询录像中"
        loading = true
        val now = System.currentTimeMillis()
        if (newDayStart > dayStartOf(now)) {
            loading = false
            status = "就绪"
            tip = "未来日期没有录像"
        } else {
            val dayEnd = newDayStart + QLY_DAY_MS - 1
            val queryEnd = if (newDayStart == dayStartOf(now)) minOf(dayEnd, now + 1000L) else dayEnd
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching { adapter.listSdSegments(context, device, newDayStart, queryEnd) }
                }
                if (seq != querySeq) return@launch
                loading = false
                result.onSuccess { list ->
                    segments = list.filter { it.endMs > it.startMs }.sortedBy { it.startMs }
                    if (segments.isEmpty()) {
                        status = "就绪"
                        tip = "该日期没有 SD 卡录像"
                        error = null
                    } else {
                        status = "就绪"
                        tip = "点击时间轴或片段开始回放"
                        val total = segments.sumOf { it.endMs - it.startMs }
                        DiagLog.i(
                            QLY_PB_TAG,
                            "[千里眼回放] ${fmtDate(newDayStart)} 时间轴加载 ${segments.size} 段，累计 ${fmtDur(total)}",
                        )
                    }
                }.onFailure { e ->
                    segments = emptyList()
                    status = "查询失败"
                    error = "查询录像失败：${e.message ?: "未知错误"}"
                    tip = "查询录像失败"
                    DiagLog.w(QLY_PB_TAG, "[千里眼回放] 查询时间轴失败：${e.message}")
                }
            }
        }
    }

    // 进入页面：先停掉同设备直播/对讲/封面会话，再加载今日时间轴
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            runCatching { adapter.stopTalk(device.deviceId) }
            runCatching { adapter.stopLive(device.deviceId) }
        }
        loadDay(todayStart)
    }

    // 播放器事件监听：首帧渲染更新状态，错误落日志
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                gotFrame = true
                status = "回放中"
                tip = "正在回放"
                DiagLog.i(QLY_PB_TAG, "[千里眼回放] 首帧已渲染（${device.name}）")
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    DiagLog.i(QLY_PB_TAG, "[千里眼回放] ExoPlayer 播放结束（${device.name}）")
                }
            }

            override fun onPlayerError(err: PlaybackException) {
                DiagLog.w(QLY_PB_TAG, "[千里眼回放] ExoPlayer 错误（${device.name}）：${err.message}")
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    // 页面销毁：停止回放会话并释放播放器
    DisposableEffect(Unit) {
        onDispose {
            stopSession()
            runCatching { exoPlayer.release() }
            DiagLog.i(QLY_PB_TAG, "[千里眼回放] 页面关闭，释放回放资源（${device.name}）")
        }
    }

    BackHandler {
        stopSession()
        onClose()
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val busy = loading || (playing && !gotFrame)
    val hintText = when {
        error != null -> error.orEmpty()
        busy -> tip
        !playing && tip.isNotBlank() -> tip
        else -> ""
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 顶部栏：返回 + 标题 + 状态
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    stopSession()
                    onClose()
                }) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onBackground,
                    )
                }
                Text(
                    "SD 卡回放 · $title",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    status,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(10.dp))
            }
            if (isLandscape) {
                Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    PlaybackVideoBox(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        exoPlayer = exoPlayer,
                        status = status,
                        hint = hintText,
                        clockText = clockText,
                        busy = busy,
                    )
                    PlaybackControlPanel(
                        modifier = Modifier
                            .width(320.dp)
                            .fillMaxHeight(),
                        dayStartMs = dayStartMs,
                        todayStart = todayStart,
                        segments = segments,
                        posMs = posMs,
                        dragMs = dragMs,
                        loading = loading,
                        playing = playing,
                        tip = tip,
                        onPrevDay = { loadDay(shiftDay(dayStartMs, -1)) },
                        onNextDay = {
                            if (dayStartMs < todayStart) loadDay(shiftDay(dayStartMs, 1))
                        },
                        onToday = { if (dayStartMs != todayStart) loadDay(todayStart) },
                        onDrag = { dragMs = it },
                        onSeek = { seekTo(it, true) },
                        onTogglePlay = { togglePlay() },
                    )
                }
            } else {
                Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    PlaybackVideoBox(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        exoPlayer = exoPlayer,
                        status = status,
                        hint = hintText,
                        clockText = clockText,
                        busy = busy,
                    )
                    PlaybackControlPanel(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 380.dp),
                        dayStartMs = dayStartMs,
                        todayStart = todayStart,
                        segments = segments,
                        posMs = posMs,
                        dragMs = dragMs,
                        loading = loading,
                        playing = playing,
                        tip = tip,
                        onPrevDay = { loadDay(shiftDay(dayStartMs, -1)) },
                        onNextDay = {
                            if (dayStartMs < todayStart) loadDay(shiftDay(dayStartMs, 1))
                        },
                        onToday = { if (dayStartMs != todayStart) loadDay(todayStart) },
                        onDrag = { dragMs = it },
                        onSeek = { seekTo(it, true) },
                        onTogglePlay = { togglePlay() },
                    )
                }
            }
        }
    }
}

/** 回放画面区：ExoPlayer 画面 + 左上状态胶囊 + 右上回放时刻时钟 + 中央加载/提示。 */
@Composable
private fun PlaybackVideoBox(
    modifier: Modifier,
    exoPlayer: ExoPlayer,
    status: String,
    hint: String,
    clockText: String,
    busy: Boolean,
) {
    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.agg_player_view, null) as PlayerView).apply {
                    keepScreenOn = true
                    player = exoPlayer
                }
            },
            update = { pv -> pv.player = exoPlayer },
        )
        // 左上角状态胶囊
        Text(
            status,
            color = Color.White,
            fontSize = 11.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .background(Color(0x99000000), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        // 右上角回放时刻时钟（锁定显示回放位置，不是系统时间）
        Text(
            clockText,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .background(Color(0x99000000), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        if (busy) {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(26.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    hint,
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (hint.isNotBlank()) {
            Text(
                hint,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 16.dp)
                    .background(Color(0x88000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

/** 回放控制面板：日期切换 + 24 小时时间轴 + 播放/暂停与时间 + 录像片段列表。 */
@Composable
private fun PlaybackControlPanel(
    modifier: Modifier,
    dayStartMs: Long,
    todayStart: Long,
    segments: List<QlyRecordSegment>,
    posMs: Long,
    dragMs: Long?,
    loading: Boolean,
    playing: Boolean,
    tip: String,
    onPrevDay: () -> Unit,
    onNextDay: () -> Unit,
    onToday: () -> Unit,
    onDrag: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
) {
    val isToday = dayStartMs == todayStart
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        // 日期切换行
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onPrevDay) { Text("‹ 前一天") }
            Text(
                fmtDate(dayStartMs) + if (isToday) " · 今天" else "",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onNextDay, enabled = !isToday) { Text("后一天 ›") }
            if (!isToday) {
                TextButton(onClick = onToday) { Text("回到今天") }
            }
        }
        // 24 小时时间轴
        PlaybackTimeline(
            modifier = Modifier.fillMaxWidth(),
            dayStartMs = dayStartMs,
            segments = segments,
            posMs = posMs,
            dragMs = dragMs,
            onDrag = onDrag,
            onSeek = onSeek,
        )
        Spacer(Modifier.height(8.dp))
        // 播放控制行
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onTogglePlay) {
                Text(if (playing) "暂停" else "播放")
            }
            Spacer(Modifier.width(10.dp))
            Text(
                if (posMs > 0) fmtHms(posMs) else "--:--:--",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                tip,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        // 录像片段列表
        when {
            loading -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("正在查询 SD 卡录像时间轴…", fontSize = 12.sp)
                }
            }
            segments.isEmpty() -> {
                Text(
                    "该日期没有 SD 卡录像",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            else -> {
                val total = segments.sumOf { it.endMs - it.startMs }
                Text(
                    "共 ${segments.size} 段，累计 ${fmtDur(total)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 132.dp)) {
                    items(segments) { seg ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSeek(seg.startMs) }
                                .padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${fmtHms(seg.startMs)} - ${fmtHms(seg.endMs)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                fmtDur(seg.endMs - seg.startMs),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "点击时间轴或片段开始回放；暂停后再次点播放将从当前时间继续；拖动时间轴可跳转时间点。回放走设备 SD 卡云端通道，设备需在线。",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 24 小时回放时间轴：底轨 + 蓝色录像分段 + 整点刻度 + 当前位置/拖动预览线，支持点击与拖动跳转。 */
@Composable
private fun PlaybackTimeline(
    modifier: Modifier,
    dayStartMs: Long,
    segments: List<QlyRecordSegment>,
    posMs: Long,
    dragMs: Long?,
    onDrag: (Long?) -> Unit,
    onSeek: (Long) -> Unit,
) {
    val dayEndMs = dayStartMs + QLY_DAY_MS - 1
    var widthPx by remember { mutableIntStateOf(0) }
    val accent = Color(0xFF1A6EE8)
    val danger = Color(0xFFE5484D)
    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .onSizeChanged { widthPx = it.width }
                .pointerInput(segments, dayStartMs) {
                    val marginPx = 10.dp.toPx()
                    val toMs: (Float) -> Long = { x ->
                        val w = maxOf(widthPx - marginPx * 2f, 1f)
                        val ratio = ((x - marginPx) / w).coerceIn(0f, 1f)
                        dayStartMs + (ratio * (dayEndMs - dayStartMs)).toLong()
                    }
                    detectTapGestures { offset ->
                        if (segments.isNotEmpty() && widthPx > 0) onSeek(toMs(offset.x))
                    }
                }
                .pointerInput(segments, dayStartMs) {
                    val marginPx = 10.dp.toPx()
                    val toMs: (Float) -> Long = { x ->
                        val w = maxOf(widthPx - marginPx * 2f, 1f)
                        val ratio = ((x - marginPx) / w).coerceIn(0f, 1f)
                        dayStartMs + (ratio * (dayEndMs - dayStartMs)).toLong()
                    }
                    var localDrag: Long? = null
                    detectDragGestures(
                        onDragStart = { offset ->
                            if (segments.isNotEmpty() && widthPx > 0) {
                                localDrag = toMs(offset.x)
                                onDrag(localDrag)
                            }
                        },
                        onDrag = { change, _ ->
                            if (segments.isNotEmpty() && widthPx > 0) {
                                localDrag = toMs(change.position.x)
                                onDrag(localDrag)
                            }
                        },
                        onDragEnd = {
                            val target = localDrag
                            localDrag = null
                            onDrag(null)
                            if (target != null) onSeek(target)
                        },
                        onDragCancel = {
                            localDrag = null
                            onDrag(null)
                        },
                    )
                },
        ) {
            val margin = 10.dp.toPx()
            val trackTop = 10.dp.toPx()
            val trackH = 28.dp.toPx()
            val w = maxOf(size.width - margin * 2f, 1f)
            // 底轨
            drawRoundRect(
                color = Color(0xFFEDF4FC),
                topLeft = Offset(margin, trackTop),
                size = Size(w, trackH),
                cornerRadius = CornerRadius(14.dp.toPx()),
            )
            // 录像分段（蓝色）
            val span = (dayEndMs - dayStartMs).toFloat()
            segments.forEach { seg ->
                val st = maxOf(seg.startMs, dayStartMs)
                val en = minOf(seg.endMs, dayEndMs)
                if (en > st) {
                    val x1 = margin + ((st - dayStartMs) / span) * w
                    val x2 = margin + ((en - dayStartMs) / span) * w
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(x1, trackTop + 3.dp.toPx()),
                        size = Size(maxOf(x2 - x1, 2.dp.toPx()), trackH - 6.dp.toPx()),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                    )
                }
            }
            // 每 3 小时刻度
            for (hour in 0..24 step 3) {
                val x = margin + (hour / 24f) * w
                drawLine(
                    color = Color(0xFFC9D9EA),
                    start = Offset(x, trackTop + trackH - 4.dp.toPx()),
                    end = Offset(x, trackTop + trackH + 2.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            // 当前位置 / 拖动预览
            val showMs = dragMs ?: if (posMs > 0) posMs else null
            if (showMs != null && showMs in dayStartMs..dayEndMs) {
                val x = margin + ((showMs - dayStartMs) / span) * w
                drawLine(
                    color = danger,
                    start = Offset(x, trackTop - 4.dp.toPx()),
                    end = Offset(x, trackTop + trackH + 4.dp.toPx()),
                    strokeWidth = 2.dp.toPx(),
                )
                drawCircle(
                    color = Color.White,
                    radius = 6.dp.toPx(),
                    center = Offset(x, trackTop + trackH / 2f),
                )
                drawCircle(
                    color = danger,
                    radius = 6.dp.toPx(),
                    center = Offset(x, trackTop + trackH / 2f),
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
        }
        // 整点刻度文字（每 3 小时）
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            for (hour in 0..24 step 3) {
                Text(
                    String.format(Locale.US, "%02d:00", hour),
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
