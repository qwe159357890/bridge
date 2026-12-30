package my.bridge.com.calculator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 计算器页面显示开关（项目状态驱动全屏覆盖层惯例）。
 *
 * 工具页「🧮 计算器」宫格点击置为 true，MainScreen 以全屏覆盖层方式组合
 * [CalculatorPage] 并隐藏底部工具栏；页内返回键与顶栏返回按钮关闭页面。
 */
object CalculatorUiState {

    /** 是否显示计算器页。 */
    var showPage by mutableStateOf(false)

    // 打开计算器页
    /**
     * 打开计算器全屏页面。
     */
    fun open() {
        showPage = true
    }

    // 关闭计算器页
    /**
     * 关闭计算器全屏页面并回到工具页。
     */
    fun close() {
        showPage = false
    }
}
