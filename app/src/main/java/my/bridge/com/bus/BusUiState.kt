package my.bridge.com.bus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 实时公交页面内路由条目（栈式覆盖在根页面之上）。
 */
sealed class BusNavEntry {
    object Search : BusNavEntry()
    object CityPicker : BusNavEntry()
    object FavoritesEdit : BusNavEntry()

    // 线路详情（可带候车站上下文）
    data class Line(
        val line: BusLineDirection,
        val lineName: String = "",
        val targetStopId: String = "",
        val targetStopName: String = "",
        val targetOrder: Int = 0,
    ) : BusNavEntry()

    // 站点详情
    data class Stop(val stop: BusStopInfo) : BusNavEntry()
}

/**
 * 首页收藏路线点击后预填到路线规划页的数据。
 */
data class BusPendingRoute(
    val originName: String,
    val originLat: Double,
    val originLng: Double,
    val destName: String,
    val destLat: Double,
    val destLng: Double,
)

/**
 * 实时公交顶层 UI 状态（项目惯例：状态驱动的全屏覆盖层）。
 * showPage 控制覆盖层显示/隐藏；tab 为底部 3 Tab；stack 为子页面栈。
 */
object BusUiState {

    // 路线页待预填的收藏路线（消费后清空）
    var pendingRoute by mutableStateOf<BusPendingRoute?>(null)

    var showPage by mutableStateOf(false)

    // 0=公交首页 1=路线规划 2=我的
    var tab by mutableIntStateOf(0)

    val stack = mutableStateListOf<BusNavEntry>()

    // 最近一次定位（WGS84，供车来了接口使用）
    var lastLocationWgs by mutableStateOf<BusLatLng?>(null)

    // 最近一次定位（GCJ02，供高德地图/算路使用）
    var lastLocationGcj by mutableStateOf<BusLatLng?>(null)

    // 打开公交页
    /**
     * 打开实时公交覆盖层（重置子页栈并回到首页 Tab）
     */
    fun open() {
        stack.clear()
        tab = 0
        showPage = true
    }

    // 关闭公交页
    /**
     * 关闭实时公交覆盖层并清空子页栈
     */
    fun close() {
        stack.clear()
        showPage = false
    }

    // 压入子页
    /**
     * 压入一个子页面
     *
     * @param entry 子页面路由条目
     */
    fun push(entry: BusNavEntry) {
        stack.add(entry)
    }

    // 弹出子页
    /**
     * 弹出栈顶子页面
     *
     * @return true 表示已弹出一个子页；false 表示栈为空
     */
    fun pop(): Boolean {
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    // 清空子页栈
    /**
     * 清空子页栈
     */
    fun clearStack() {
        stack.clear()
    }
}
