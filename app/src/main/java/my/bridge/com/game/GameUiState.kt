package my.bridge.com.game

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

import my.bridge.com.R

/**
 * 游戏模块屏幕方向设置。
 *
 * @param label 界面展示中文名称
 */
enum class GameOrientation(val label: String) {

    /** 跟随系统自动旋转（默认）。 */
    SYSTEM("跟随系统"),

    /** 固定竖屏。 */
    PORTRAIT("竖屏"),

    /** 固定横屏（允许横屏传感器翻转）。 */
    LANDSCAPE("横屏");

    companion object {

        // 根据持久化名称解析方向设置
        /**
         * 根据持久化名称解析屏幕方向设置
         *
         * @param name 持久化名称（SYSTEM/PORTRAIT/LANDSCAPE）
         * @return 对应方向设置，非法值默认跟随系统
         */
        fun fromName(name: String?): GameOrientation =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

/**
 * 游戏中心页面状态开关（项目状态驱动覆盖层惯例）。
 *
 * 工具页「🎮 游戏」宫格点击置 [showHub] 为 true；
 * 游戏中心点击「五子棋」置 [showGomoku] 为 true，点击「斗地主」置 [showDoudizhu] 为 true；
 * 对局页返回先关闭对局页回到游戏中心，游戏中心返回再关闭覆盖层回到工具页。
 */
object GameUiState {

    /** 是否显示游戏中心九宫格页。 */
    var showHub by mutableStateOf(false)

    /** 是否显示五子棋对局页。 */
    var showGomoku by mutableStateOf(false)

    /** 是否显示斗地主对局页。 */
    var showDoudizhu by mutableStateOf(false)

    /** 游戏中心与五子棋共用的屏幕方向设置（持久化于 gomoku_prefs）。 */
    var orientation by mutableStateOf(GameOrientation.SYSTEM)

    // 打开游戏中心
    /**
     * 打开游戏中心九宫格页面
     *
     * 由工具页「游戏」入口调用，保证游戏中心处于显示状态。
     */
    fun openHub() {
        showHub = true
    }

    // 打开五子棋对局页
    /**
     * 打开五子棋对局页
     *
     * 同时保证游戏中心保持显示，返回对局页后能落回九宫格页面。
     */
    fun openGomoku() {
        showHub = true
        showGomoku = true
    }

    // 关闭五子棋对局页
    /**
     * 关闭五子棋对局页返回游戏中心
     *
     * 仅关闭对局页，不关闭游戏中心。
     */
    fun closeGomoku() {
        showGomoku = false
    }

    // 打开斗地主对局页
    /**
     * 打开斗地主对局页
     *
     * 同时保证游戏中心保持显示，返回对局页后能落回九宫格页面。
     */
    fun openDoudizhu() {
        showHub = true
        showDoudizhu = true
    }

    // 关闭斗地主对局页
    /**
     * 关闭斗地主对局页返回游戏中心
     *
     * 仅关闭对局页，不关闭游戏中心。
     */
    fun closeDoudizhu() {
        showDoudizhu = false
    }

    // 关闭游戏中心
    /**
     * 关闭游戏中心覆盖层返回工具页
     *
     * 同时清理对局页状态，避免残留覆盖层。
     */
    fun closeHub() {
        showGomoku = false
        showDoudizhu = false
        showHub = false
    }
}

/**
 * 游戏中心九宫格条目模型。
 *
 * @param id 条目唯一标识
 * @param name 游戏名称或占位文案
 * @param subtitle 副标题说明
 * @param emoji 展示用图标表情（无自定义图标时使用）
 * @param enabled 是否已开放（false 为敬请期待占位）
 * @param iconRes 自定义图片图标（优先于 emoji，默认 null）
 */
data class GameHubItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val emoji: String,
    val enabled: Boolean,
    val iconRes: Int? = null,
)

/**
 * 游戏中心九宫格数据源（3×3 共 9 项）。
 *
 * 当前「五子棋」「斗地主」开放；其余 7 项为后续游戏预留占位，
 * 新增游戏时只需替换对应项的 [GameHubItem.enabled]、图标与页面路由。
 */
val GameHubItems: List<GameHubItem> = listOf(
    GameHubItem("gomoku", "五子棋", "人机对战 · 三档难度", "⚫", true),
    GameHubItem("doudizhu", "斗地主", "经典叫抢加倍 · 三档 AI", "🃏", true, R.drawable.ic_doudizhu),
    GameHubItem("slot3", "敬请期待", "更多游戏筹备中", "♟️", false),
    GameHubItem("slot4", "敬请期待", "更多游戏筹备中", "🧩", false),
    GameHubItem("slot5", "敬请期待", "更多游戏筹备中", "🎯", false),
    GameHubItem("slot6", "敬请期待", "更多游戏筹备中", "🀄", false),
    GameHubItem("slot7", "敬请期待", "更多游戏筹备中", "🃏", false),
    GameHubItem("slot8", "敬请期待", "更多游戏筹备中", "🎮", false),
    GameHubItem("slot9", "敬请期待", "更多游戏筹备中", "✨", false),
)
