package my.bridge.com.bus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import my.bridge.com.bus.BusFavoriteLine
import my.bridge.com.bus.BusFavoriteStop
import my.bridge.com.bus.BusRepository
import my.bridge.com.bus.BusUiState

/**
 * 收藏编辑页：收藏线路/站点/路线的分组名称编辑、上下排序与删除。
 */
@Composable
fun BusFavoritesEditPage() {
    val context = LocalContext.current
    val lines = BusRepository.favoriteLines.value
    val stops = BusRepository.favoriteStops.value
    val routes = BusRepository.favoriteRoutes.value

    var editingLineGroup by remember { mutableStateOf<BusFavoriteLine?>(null) }
    var editingStopGroup by remember { mutableStateOf<BusFavoriteStop?>(null) }
    var groupInput by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        BusTopBar(title = "编辑收藏", onBack = { BusUiState.pop() })
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (lines.isEmpty() && stops.isEmpty() && routes.isEmpty()) {
                BusEmpty("暂无收藏内容")
            }
            if (lines.isNotEmpty()) {
                BusSectionTitle("收藏线路（${lines.size}）")
                lines.forEachIndexed { index, fav ->
                    BusCard(padding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BusLineBadge(fav.lineNo.ifBlank { fav.lineName })
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    fav.lineName,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sub = "${fav.startStop} → ${fav.endStop}" +
                                    if (fav.group.isNotBlank()) " · 分组 ${fav.group}" else ""
                                Text(
                                    sub,
                                    fontSize = 11.sp,
                                    color = BusColors.Gray,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = {
                                editingLineGroup = fav
                                groupInput = fav.group
                            }) { Text("分组", fontSize = 11.sp) }
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        val list = lines.toMutableList()
                                        val tmp = list[index - 1]
                                        list[index - 1] = list[index]
                                        list[index] = tmp
                                        BusRepository.updateFavoriteLines(context, list)
                                    }
                                },
                                enabled = index > 0,
                            ) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "上移", tint = BusColors.BrandBlue)
                            }
                            IconButton(
                                onClick = {
                                    if (index < lines.size - 1) {
                                        val list = lines.toMutableList()
                                        val tmp = list[index + 1]
                                        list[index + 1] = list[index]
                                        list[index] = tmp
                                        BusRepository.updateFavoriteLines(context, list)
                                    }
                                },
                                enabled = index < lines.size - 1,
                            ) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "下移", tint = BusColors.BrandBlue)
                            }
                            IconButton(onClick = {
                                val list = lines.toMutableList()
                                list.removeAt(index)
                                BusRepository.updateFavoriteLines(context, list)
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除", tint = BusColors.Red)
                            }
                        }
                    }
                }
            }
            if (stops.isNotEmpty()) {
                BusSectionTitle("收藏站点（${stops.size}）")
                stops.forEachIndexed { index, fav ->
                    BusCard(padding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BusTag("站点", BusColors.Green, BusColors.GreenLight)
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    fav.stopName,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    fav.cityName + if (fav.group.isNotBlank()) " · 分组 ${fav.group}" else "",
                                    fontSize = 11.sp,
                                    color = BusColors.Gray,
                                )
                            }
                            TextButton(onClick = {
                                editingStopGroup = fav
                                groupInput = fav.group
                            }) { Text("分组", fontSize = 11.sp) }
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        val list = stops.toMutableList()
                                        val tmp = list[index - 1]
                                        list[index - 1] = list[index]
                                        list[index] = tmp
                                        BusRepository.updateFavoriteStops(context, list)
                                    }
                                },
                                enabled = index > 0,
                            ) {
                                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "上移", tint = BusColors.BrandBlue)
                            }
                            IconButton(
                                onClick = {
                                    if (index < stops.size - 1) {
                                        val list = stops.toMutableList()
                                        val tmp = list[index + 1]
                                        list[index + 1] = list[index]
                                        list[index] = tmp
                                        BusRepository.updateFavoriteStops(context, list)
                                    }
                                },
                                enabled = index < stops.size - 1,
                            ) {
                                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "下移", tint = BusColors.BrandBlue)
                            }
                            IconButton(onClick = {
                                val list = stops.toMutableList()
                                list.removeAt(index)
                                BusRepository.updateFavoriteStops(context, list)
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除", tint = BusColors.Red)
                            }
                        }
                    }
                }
            }
            if (routes.isNotEmpty()) {
                BusSectionTitle("收藏路线（${routes.size}）")
                routes.forEachIndexed { index, route ->
                    BusCard(padding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Spacer(Modifier.width(4.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${route.originName} → ${route.destName}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (route.title.isNotBlank()) {
                                    Text(route.title, fontSize = 11.sp, color = BusColors.Gray)
                                }
                            }
                            IconButton(onClick = {
                                BusRepository.removeFavoriteRoute(context, route)
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "删除", tint = BusColors.Red)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    // 线路分组编辑弹窗
    editingLineGroup?.let { target ->
        AlertDialog(
            onDismissRequest = { editingLineGroup = null },
            title = { Text("设置线路分组") },
            text = {
                OutlinedTextField(
                    value = groupInput,
                    onValueChange = { groupInput = it },
                    label = { Text("分组名称（留空表示不分组）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val list = lines.map {
                        if (it.cityId == target.cityId && it.lineId == target.lineId) {
                            it.copy(group = groupInput.trim())
                        } else {
                            it
                        }
                    }
                    BusRepository.updateFavoriteLines(context, list)
                    editingLineGroup = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingLineGroup = null }) { Text("取消") }
            },
        )
    }

    // 站点分组编辑弹窗
    editingStopGroup?.let { target ->
        AlertDialog(
            onDismissRequest = { editingStopGroup = null },
            title = { Text("设置站点分组") },
            text = {
                OutlinedTextField(
                    value = groupInput,
                    onValueChange = { groupInput = it },
                    label = { Text("分组名称（留空表示不分组）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val list = stops.map {
                        if (it.cityId == target.cityId && it.stopId == target.stopId) {
                            it.copy(group = groupInput.trim())
                        } else {
                            it
                        }
                    }
                    BusRepository.updateFavoriteStops(context, list)
                    editingStopGroup = null
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingStopGroup = null }) { Text("取消") }
            },
        )
    }
}
