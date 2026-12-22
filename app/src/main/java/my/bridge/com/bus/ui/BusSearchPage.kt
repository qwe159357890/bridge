package my.bridge.com.bus.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber

import my.bridge.com.bus.BusGeo
import my.bridge.com.bus.BusNavEntry
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusSearchResult
import my.bridge.com.bus.BusUiState

/**
 * 搜索页：拼音/汉字模糊搜索线路与站点，展示搜索历史。
 */
@Composable
fun BusSearchPage() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var keyword by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<BusSearchResult?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    val history = BusRepository.searchHistory.value

    // 防抖搜索
    LaunchedEffect(keyword, tick) {
        val kw = keyword.trim()
        if (kw.isEmpty()) {
            result = null
            error = null
            loading = false
            return@LaunchedEffect
        }
        delay(350)
        loading = true
        error = null
        try {
            val loc = BusUiState.lastLocationWgs
            result = BusRepository.search(context, kw, loc?.lat, loc?.lng)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w("[实时公交] 搜索失败：${e.message}")
            error = e.message ?: "搜索失败"
            result = null
        } finally {
            loading = false
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BusTopBar(title = "搜索线路 / 站点", onBack = { BusUiState.pop() })
        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            singleLine = true,
            placeholder = { Text("输入线路名、站点名或拼音首字母") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                if (keyword.isNotBlank()) {
                    BusRepository.addSearchHistory(context, keyword)
                    tick++
                }
            }),
        )
        val current = result
        when {
            keyword.isBlank() -> {
                Column(modifier = Modifier.padding(horizontal = 12.dp)) {
                    if (history.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BusSectionTitle("搜索历史", Modifier.weight(1f))
                            TextButton(onClick = { BusRepository.clearSearchHistory(context) }) {
                                Text("清空", fontSize = 12.sp)
                            }
                        }
                        history.forEach { item ->
                            Text(
                                item,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { keyword = item }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                            )
                        }
                    } else {
                        BusEmpty("输入线路、站点名称或拼音搜索")
                    }
                }
            }
            loading -> BusLoading("正在搜索…")
            error != null -> BusError(error ?: "搜索失败", onRetry = { tick++ })
            current != null && current.lines.isEmpty() && current.stops.isEmpty() -> BusEmpty("未找到「${keyword}」相关线路或站点")
            current != null -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (current.lines.isNotEmpty()) {
                        item { BusSectionTitle("线路（${current.lines.size}）") }
                        items(current.lines.size) { index ->
                            val summary = current.lines[index]
                            BusCard(padding = androidx.compose.foundation.layout.PaddingValues(10.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        BusLineBadge(summary.lineNo.ifBlank { summary.name }, selected = true)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            summary.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    summary.directions.forEach { dir ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    BusRepository.addSearchHistory(context, keyword)
                                                    BusUiState.push(
                                                        BusNavEntry.Line(
                                                            line = dir,
                                                            lineName = summary.name,
                                                        )
                                                    )
                                                }
                                                .padding(vertical = 6.dp, horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                "往 ${dir.endStop}",
                                                fontSize = 13.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                "${dir.startStop} → ${dir.endStop}",
                                                fontSize = 11.sp,
                                                color = BusColors.Gray,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (current.stops.isNotEmpty()) {
                        item { BusSectionTitle("站点（${current.stops.size}）") }
                        items(current.stops.size) { index ->
                            val stop = current.stops[index]
                            BusCard(padding = androidx.compose.foundation.layout.PaddingValues(10.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            BusRepository.addSearchHistory(context, keyword)
                                            BusUiState.push(BusNavEntry.Stop(stop))
                                        }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            stop.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        if (stop.subwayLineNames.isNotEmpty()) {
                                            Text(
                                                "地铁换乘：" + stop.subwayLineNames.joinToString("/"),
                                                fontSize = 11.sp,
                                                color = BusColors.Gray,
                                            )
                                        }
                                    }
                                    val dist = BusGeo.formatDistance(stop.distanceMeters)
                                    if (dist.isNotBlank()) {
                                        Text(dist, fontSize = 12.sp, color = BusColors.Gray)
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(12.dp)) }
                }
            }
            else -> BusEmpty("请输入关键词")
        }
    }
}
