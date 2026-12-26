package my.bridge.com.whitenoise

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 白噪音页面显示开关（项目状态驱动覆盖层惯例）。
 *
 * 工具页宫格点击、通知点击均置为 true，MainScreen 以全屏覆盖层方式组合 [WhiteNoisePage]；
 * 页内返回键与顶栏返回按钮置回 false。页面关闭不会停止后台播放。
 */
object WhiteNoiseUiState {

    /** 是否显示白噪音页。 */
    var showPage by mutableStateOf(false)
}
