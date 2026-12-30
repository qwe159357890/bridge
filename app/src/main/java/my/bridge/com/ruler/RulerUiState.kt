package my.bridge.com.ruler

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 尺子页面显示开关（项目状态驱动全屏覆盖层惯例）。
 *
 * 工具页「尺子」宫格点击置为 true，MainScreen 以全屏覆盖层方式组合
 * [RulerPage] 并隐藏底部工具栏；页内返回键与顶栏返回按钮关闭页面。
 */
object RulerUiState {

    /** 是否显示尺子页。 */
    var showPage by mutableStateOf(false)

    // 打开尺子页
    /**
     * 打开尺子全屏页面。
     */
    fun open() {
        showPage = true
    }

    // 关闭尺子页
    /**
     * 关闭尺子全屏页面并回到工具页。
     */
    fun close() {
        showPage = false
    }
}
