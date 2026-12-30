package my.bridge.com.stopwatch

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 秒表页面显示开关（项目状态驱动全屏覆盖层惯例）。
 *
 * 工具页「秒表」宫格点击置为 true，MainScreen 以全屏覆盖层方式组合
 * [StopwatchPage] 并隐藏底部工具栏；页内返回键与顶栏返回按钮关闭页面。
 */
object StopwatchUiState {

    /** 是否显示秒表页。 */
    var showPage by mutableStateOf(false)

    // 打开秒表页
    /**
     * 打开秒表全屏页面。
     */
    fun open() {
        showPage = true
    }

    // 关闭秒表页
    /**
     * 关闭秒表全屏页面并回到工具页。
     */
    fun close() {
        showPage = false
    }
}
