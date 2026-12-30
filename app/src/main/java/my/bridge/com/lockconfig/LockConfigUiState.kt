package my.bridge.com.lockconfig

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 门锁配置页面显示开关（项目状态驱动全屏覆盖层惯例）。
 *
 * 工具页「门锁配置」宫格点击置为 true，MainScreen 以全屏覆盖层方式组合
 * [LockConfigPage] 并隐藏底部工具栏；页内返回键与顶栏返回按钮关闭页面。
 */
object LockConfigUiState {

    /** 是否显示门锁配置页。 */
    var showPage by mutableStateOf(false)

    // 打开门锁配置页
    /**
     * 打开门锁配置全屏页面。
     */
    fun open() {
        showPage = true
    }

    // 关闭门锁配置页
    /**
     * 关闭门锁配置全屏页面并回到工具页。
     */
    fun close() {
        showPage = false
    }
}
