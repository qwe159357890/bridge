package my.bridge.com.game

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import my.bridge.com.game.doudizhu.DdzOrientation

/** 游戏中心页面背景色（明亮浅灰）。 */
private val HubBackground = Color(0xFFF5F6F8)

/** 卡片边框颜色。 */
private val HubCardBorder = Color(0xFFE6E8EC)

/** 开放游戏图标底色（品牌浅蓝）。 */
private val HubActiveTint = Color(0xFFEAF1FB)

/** 占位游戏图标底色。 */
private val HubDisabledTint = Color(0xFFF1F2F4)

/** 主要文字颜色。 */
private val HubTextPrimary = Color(0xFF1F2329)

/** 次要文字颜色。 */
private val HubTextSecondary = Color(0xFF8A919F)

// 渲染游戏中心九宫格页面
/**
 * 游戏中心九宫格页面（工具页「🎮 游戏」入口进入的全屏覆盖层）。
 *
 * 3×3 卡片网格：当前仅「五子棋」开放，其余 8 项为敬请期待占位；
 * 返回键关闭覆盖层回到工具页（若五子棋对局页打开则由对局页优先消费返回键）。
 */
@Composable
fun GameHubPage() {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    // 对局页未打开时，返回键关闭游戏中心回到工具页
    BackHandler(enabled = !GameUiState.showGomoku && !GameUiState.showDoudizhu) {
        GameUiState.closeHub()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(HubBackground),
    ) {
        // 顶部标题栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { GameUiState.closeHub() }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回工具页",
                    tint = HubTextPrimary,
                )
            }
            Text(
                text = "游戏",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = HubTextPrimary,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "轻松一刻",
                fontSize = 12.sp,
                color = HubTextSecondary,
                modifier = Modifier.padding(end = 16.dp),
            )
        }

        // 副标题说明
        Text(
            text = "选择一款游戏开始放松，更多玩法正在筹备中",
            fontSize = 13.sp,
            color = HubTextSecondary,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )

        // 3×3 九宫格
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(
                items = GameHubItems,
                key = { _, item -> item.id },
            ) { _, item ->
                GameHubCard(
                    item = item,
                    onClick = {
                        when {
                            item.enabled && item.id == "gomoku" -> GameUiState.openGomoku()
                            item.enabled && item.id == "doudizhu" -> {
                                // 点击即锁定横屏，页面首帧渲染前就完成方向切换
                                DdzOrientation.lockLandscape(activity)
                                GameUiState.openDoudizhu()
                            }

                            else -> Toast.makeText(context, "「${item.name}」敬请期待", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
    }
}

// 渲染单个游戏卡片
/**
 * 游戏中心单个宫格卡片
 *
 * @param item 条目元数据
 * @param onClick 点击回调
 */
@Composable
private fun GameHubCard(item: GameHubItem, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color.White,
        border = BorderStroke(1.dp, HubCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (item.enabled) HubActiveTint else HubDisabledTint),
                contentAlignment = Alignment.Center,
            ) {
                if (item.iconRes != null) {
                    Image(
                        painter = painterResource(item.iconRes),
                        contentDescription = item.name,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(42.dp),
                    )
                } else {
                    Text(
                        text = item.emoji,
                        fontSize = 25.sp,
                    )
                }
            }
            Spacer(Modifier.height(9.dp))
            Text(
                text = item.name,
                fontSize = 14.sp,
                fontWeight = if (item.enabled) FontWeight.SemiBold else FontWeight.Normal,
                color = if (item.enabled) HubTextPrimary else HubTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = item.subtitle,
                fontSize = 10.sp,
                color = HubTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// 查找宿主 Activity
/**
 * 从 Context 链中查找宿主 Activity
 *
 * @return 宿主 Activity；上下文链中没有 Activity 时返回 null
 */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
