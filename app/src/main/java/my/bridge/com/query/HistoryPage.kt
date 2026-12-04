package my.bridge.com.query

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

// 与新闻页一致的品牌色
private val BrandBlue = Color(0xFF1A6EE8)
private val InactiveColor = Color(0xFF8A919F)
private val CardBorder = Color(0xFFEDEFF2)
private val TabSelected = Color(0xFFEAF1FB)

/** 历史今天页顶层 UI 状态（项目惯例：状态驱动覆盖层）。 */
object HistoryUiState {
    var showPage by mutableStateOf(false)
}

/** 分类定义：(键, 展示名)。 */
private val CATEGORYS = listOf(
    "events" to "事件",
    "births" to "出生",
    "deaths" to "逝世",
)

/**
 * 「历史今天」页（v0.3.030，借鉴 wxhelper nonebot 同名插件）。
 *
 * 纯本地零网络：首次进入读 assets JSON 懒加载，顶部日期可前后切换，
 * 三个分类（事件/出生/逝世）Tab 切换，列表编号展示。
 */
@Composable
fun HistoryPage() {
    val context = LocalContext.current
    var data by remember { mutableStateOf<Map<String, HistoryData.DayData>?>(null) }
    var monthDay by remember { mutableStateOf(todayMonthDay()) }
    var category by remember { mutableStateOf("events") }

    // 首次进入 IO 线程懒加载
    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) { HistoryData.load(context) }
        data = loaded
    }

    BackHandler { HistoryUiState.showPage = false }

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
            IconButton(onClick = { HistoryUiState.showPage = false }) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
            Text(
                "历史今天",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        // 日期切换行
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            IconButton(onClick = { monthDay = shiftDay(monthDay, -1) }) {
                Icon(Icons.Filled.ChevronLeft, contentDescription = "上一天", tint = BrandBlue)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    monthDay,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    if (monthDay == todayMonthDay()) "今天" else " ",
                    fontSize = 11.sp,
                    color = BrandBlue,
                )
            }
            IconButton(onClick = { monthDay = shiftDay(monthDay, 1) }) {
                Icon(Icons.Filled.ChevronRight, contentDescription = "下一天", tint = BrandBlue)
            }
        }

        // 分类 Tab
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CATEGORYS.forEach { (key, label) ->
                val selected = category == key
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) TabSelected else Color(0xFFF2F3F5))
                        .clickable { category = key }
                        .padding(horizontal = 18.dp, vertical = 7.dp),
                ) {
                    Text(
                        label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) BrandBlue else Color(0xFF555555),
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // 内容区
        val dayData = data?.get(monthDay)
        when {
            data == null -> LoadingBox()
            dayData == null -> EmptyBox("该日期暂无数据")
            else -> {
                val items = when (category) {
                    "births" -> dayData.births
                    "deaths" -> dayData.deaths
                    else -> dayData.events
                }
                if (items.isEmpty()) EmptyBox("该分类暂无数据")
                else key(category) { HistoryList(items) }
            }
        }
    }
}

/** 条目列表（编号 + 文本）。 */
@Composable
private fun HistoryList(items: List<String>) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(items) { index, item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .background(Color(0xFFF0F2F5), RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (index + 1).toString(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF8C8C8C),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    item,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = Color(0xFF262626),
                )
            }
        }
    }
}

@Composable
private fun LoadingBox() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = BrandBlue, modifier = Modifier.size(32.dp))
            Spacer(Modifier.height(12.dp))
            Text("加载中…", fontSize = 13.sp, color = InactiveColor)
        }
    }
}

@Composable
private fun EmptyBox(msg: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(msg, fontSize = 14.sp, color = InactiveColor)
    }
}

/** 今日 MM-DD。 */
private fun todayMonthDay(): String {
    val c = Calendar.getInstance()
    return "%02d-%02d".format(c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
}

/** 日期前后偏移（年份固定 2000 闰年，保证 2-29 合法）。 */
private fun shiftDay(mmdd: String, delta: Int): String {
    val parts = mmdd.split("-")
    val c = Calendar.getInstance()
    c.set(2000, parts[0].toInt() - 1, parts[1].toInt())
    c.add(Calendar.DAY_OF_MONTH, delta)
    return "%02d-%02d".format(c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
}
