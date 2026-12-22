package my.bridge.com.bus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import my.bridge.com.bus.BusNavEntry
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusUiState

/**
 * 实时公交根页面：底部 3 Tab（公交 / 路线 / 我的）+ 子页路由栈 + 统一返回键。
 */
@Composable
fun BusPage() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        BusRepository.init(context)
        BusRepository.setForegroundVisible(context, true)
    }
    DisposableEffect(Unit) {
        onDispose { BusRepository.setForegroundVisible(context, false) }
    }
    BackHandler {
        if (BusUiState.pop()) return@BackHandler
        if (BusUiState.tab != 0) {
            BusUiState.tab = 0
        } else {
            BusUiState.close()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            val entry = BusUiState.stack.lastOrNull()
            if (entry != null) {
                when (entry) {
                    is BusNavEntry.Search -> BusSearchPage()
                    is BusNavEntry.CityPicker -> BusCityPickerPage()
                    is BusNavEntry.FavoritesEdit -> BusFavoritesEditPage()
                    is BusNavEntry.Line -> BusLinePage(entry)
                    is BusNavEntry.Stop -> BusStopPage(entry.stop)
                }
            } else {
                when (BusUiState.tab) {
                    0 -> BusHomePage()
                    1 -> BusRoutePage()
                    else -> BusMePage()
                }
            }
        }
        if (BusUiState.stack.isEmpty()) {
            BusBottomBar()
        }
    }
}

// 底部 3 Tab 导航栏
@Composable
private fun BusBottomBar() {
    val items = listOf("🚌" to "公交", "🗺️" to "路线", "👤" to "我的")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(MaterialTheme.colorScheme.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, pair ->
            val selected = BusUiState.tab == index
            val color = if (selected) BusColors.BrandBlue else BusColors.Gray
            Column(
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
                    .clickable {
                        BusUiState.clearStack()
                        BusUiState.tab = index
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Text(pair.first, fontSize = 18.sp)
                Spacer(Modifier.height(2.dp))
                Text(
                    pair.second,
                    fontSize = 10.sp,
                    color = color,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}
