package my.bridge.com.compass

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 指南针页面显示开关（项目状态驱动全屏覆盖层惯例）。
 *
 * 工具页「指南针」宫格点击置为 true，MainScreen 以全屏覆盖层方式组合
 * [CompassPage] 并隐藏底部工具栏；页内返回键与顶栏返回按钮关闭页面。
 */
object CompassUiState {

    /** 是否显示指南针页。 */
    var showPage by mutableStateOf(false)

    // 打开指南针页
    /**
     * 打开指南针全屏页面。
     */
    fun open() {
        showPage = true
    }

    // 关闭指南针页
    /**
     * 关闭指南针全屏页面并回到工具页。
     */
    fun close() {
        showPage = false
    }
}
