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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import my.bridge.com.bus.BusCity
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusUiState

/**
 * 城市选择页：支持城市名/拼音模糊搜索，点击切换当前城市。
 */
@Composable
fun BusCityPickerPage() {
    val context = LocalContext.current
    var cities by remember { mutableStateOf<List<BusCity>>(emptyList()) }
    var keyword by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    val currentCity = BusRepository.currentCity.value

    LaunchedEffect(Unit) {
        loading = true
        cities = runCatching { BusRepository.ensureCities(context) }.getOrDefault(emptyList())
        loading = false
    }

    val filtered = remember(cities, keyword) {
        val kw = keyword.trim()
        if (kw.isEmpty()) {
            cities.sortedWith(compareByDescending<BusCity> { it.isHot }.thenBy { it.cityName })
        } else {
            cities.filter {
                it.cityName.contains(kw, ignoreCase = true) ||
                    it.pinyin.contains(kw, ignoreCase = true)
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        BusTopBar(title = "选择城市", onBack = { BusUiState.pop() })
        OutlinedTextField(
            value = keyword,
            onValueChange = { keyword = it },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            singleLine = true,
            placeholder = { Text("输入城市名或拼音，如 北京 / beijing") },
        )
        if (loading) {
            BusLoading("正在加载城市列表…")
        } else if (filtered.isEmpty()) {
            BusEmpty("未找到匹配城市")
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(filtered.size) { index ->
                    val city = filtered[index]
                    val selected = currentCity?.cityId == city.cityId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                BusRepository.selectCity(context, city)
                                BusUiState.pop()
                            }
                            .padding(horizontal = 10.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            city.cityName,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) BusColors.BrandBlue else MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.width(6.dp))
                        if (city.isHot) {
                            BusTag("热门")
                        }
                        if (city.supportSubway) {
                            Spacer(Modifier.width(4.dp))
                            BusTag("地铁", BusColors.SubwayColor, BusColors.SubwayColor.copy(alpha = 0.12f))
                        }
                        Spacer(Modifier.weight(1f))
                        if (selected) {
                            Text("当前", fontSize = 12.sp, color = BusColors.BrandBlue)
                        }
                    }
                }
            }
        }
    }
}
