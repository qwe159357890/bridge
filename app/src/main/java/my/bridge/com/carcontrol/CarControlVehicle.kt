package my.bridge.com.carcontrol

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import my.bridge.com.R

/**
 * 车控助手「车辆状态」页（纯原生 Compose 复刻 HTML 原型）。
 *
 * 结构：双行导航胶囊 + 健康分卡 + 四轮胎压卡（俯视车图/四轮胎压块/说明）+ 车身状态卡
 * （六项状态 + 四门状态）。
 */
@Composable
internal fun CarControlVehiclePage(
    onBack: () -> Unit,
    scrollState: ScrollState,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        CarControlBackground(page = CarControlTab.Vehicle)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(bottom = 24.dp),
        ) {
            VehicleNavPill(onBack = onBack)
            Spacer(modifier = Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
            ) {
                VehicleHealthCard()
                VehicleTireCard()
                VehicleBodyCard()
            }
        }
    }
}

// 车辆页导航胶囊（返回 + 标题 + 卡徽章 + 五色彩点胶囊 + 数据时间）
@Composable
private fun VehicleNavPill(onBack: () -> Unit) {
    val dotColors = listOf(
        Color(0xFF5079F6),
        Color(0xFFEF789B),
        Color(0xFF4C9AEB),
        Color(0xFFE47F9F),
        Color(0xFF61AC68),
    )
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = Modifier
            .padding(start = 14.dp, end = 14.dp, top = 16.dp)
            .fillMaxWidth()
            .height(48.dp)
            .shadow(4.dp, shape)
            .background(Color.White.copy(alpha = 0.58f), shape)
            .border(1.dp, Color.White.copy(alpha = 0.65f), shape)
            .padding(start = 12.dp, end = 10.dp, top = 5.dp, bottom = 2.dp),
    ) {
        // 标题行
        Row(
            modifier = Modifier.height(27.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 返回箭头
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .pressClickable(scale = 0.9f, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.cc_ic_back),
                    contentDescription = "返回",
                    tint = Color.Unspecified,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "车辆状态",
                color = CcColors.TextDark,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.3.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .offset(y = (-1).dp),
            )
            Spacer(modifier = Modifier.width(9.dp))
            // 卡徽章（相对居中位置下沉 6dp，对齐原型）
            Box(
                modifier = Modifier
                    .offset(y = 6.dp)
                    .size(26.dp)
                    .background(Color.White.copy(alpha = 0.58f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "卡",
                    color = Color(0xFF5C4952),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 15.sp,
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            // 五色圆点白色胶囊（下沉 6dp）
            Row(
                modifier = Modifier
                    .offset(y = 6.dp)
                    .height(27.dp)
                    .background(Color.White.copy(alpha = 0.60f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                dotColors.forEachIndexed { index, color ->
                    val selected = index == 1
                    Box(
                        modifier = Modifier
                            .size(9.5.dp)
                            .drawBehindSelectedDot(selected = selected, color = color),
                    )
                }
            }
        }
        // 数据时间行
        Row(
            modifier = Modifier
                .height(13.dp)
                .padding(start = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(Color(0xFFF43F5E), CircleShape),
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = "数据时间 12-16 18:15",
                color = Color(0xFF8F7F86),
                fontSize = 10.5.sp,
                lineHeight = 13.sp,
            )
        }
    }
}

// 绘制导航五色点（选中点带白隙 + 深色细环）
private fun Modifier.drawBehindSelectedDot(selected: Boolean, color: Color): Modifier =
    this.then(
        Modifier.drawBehind {
            if (selected) {
                val r = size.minDimension / 2f
                drawCircle(color = Color(0xFF583B43), radius = r + 3.2.dp.toPx())
                drawCircle(color = Color.White, radius = r + 1.8.dp.toPx())
            }
        },
    ).background(color, CircleShape)

// 车辆页卡片底：磨砂白 + 白色细描边 + 柔和投影
@Composable
private fun Modifier.vehicleCard(): Modifier {
    val shape = RoundedCornerShape(20.dp)
    return this
        .shadow(4.dp, shape)
        .background(Color.White.copy(alpha = 0.62f), shape)
        .border(1.dp, Color.White.copy(alpha = 0.72f), shape)
}

// 健康分卡片（环形 80 分 + 状态文字 + 四个标签 + 已锁车）
@Composable
private fun VehicleHealthCard() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(110.dp)
            .vehicleCard()
            .padding(start = 18.dp, end = 16.dp, top = 20.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 健康分圆环
        Box(
            modifier = Modifier.size(70.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val stroke = 1.6.dp.toPx()
                drawCircle(
                    color = Color(0xFFE98EA8),
                    radius = size.minDimension / 2f - stroke / 2f,
                    style = DrawStroke(width = stroke),
                )
            }
            Column(
                modifier = Modifier.padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "80",
                    color = Color(0xFF33242B),
                    fontSize = 27.sp,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = 27.sp,
                    letterSpacing = 0.5.sp,
                )
                Text(
                    text = "健康分",
                    color = Color(0xFF8F7F86),
                    fontSize = 10.5.sp,
                    lineHeight = 13.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        // 右侧状态信息（相对居中下沉 5dp）
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 18.dp)
                .offset(y = 5.dp),
        ) {
            Text(
                text = "状态不错",
                color = Color(0xFF4F3D45),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 20.sp,
            )
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HealthTag("锁车", Color.White.copy(alpha = 0.62f), Color(0xFFA09197))
                HealthTag("油量", Color(0xFFF9D7E2), Color(0xFFE2859F))
                HealthTag("胎压", Color.White.copy(alpha = 0.62f), Color(0xFFA09197))
                HealthTag("车机", Color(0xFFF9D2DF), Color(0xFFE36B8E), FontWeight.SemiBold)
            }
            Text(
                text = "已锁车",
                color = Color(0xFFA09197),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

// 健康分标签胶囊（白底灰字 / 粉底粉字）
@Composable
private fun HealthTag(
    text: String,
    background: Color,
    foreground: Color,
    fontWeight: FontWeight = FontWeight.Medium,
) {
    Box(
        modifier = Modifier
            .height(21.dp)
            .background(background, RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = foreground,
            fontSize = 11.sp,
            fontWeight = fontWeight,
            lineHeight = 17.sp,
        )
    }
}

// 四轮胎压卡片（四块胎压 + 中央俯视白色 SUV + 标冷态说明）
@Composable
private fun VehicleTireCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .vehicleCard()
            .padding(start = 14.dp, end = 15.dp, top = 13.dp, bottom = 12.dp),
    ) {
        // 标题行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "四轮胎压",
                color = CcColors.TextDark,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 18.sp,
            )
            Text(
                text = "全部正常",
                color = Color(0xFF4FA46F),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 14.sp,
            )
        }
        // 胎压布局（243dp 高：上排 80 + 间距 83 + 下排 80）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .height(243.dp),
        ) {
            TireTile(
                value = "243",
                unit = "kPa · -2°C",
                position = "左前",
                modifier = Modifier.align(Alignment.TopStart),
            )
            TireTile(
                value = "238",
                unit = "kPa · -1°C",
                position = "右前",
                modifier = Modifier.align(Alignment.TopEnd),
            )
            TireTile(
                value = "243",
                unit = "kPa · -1°C",
                position = "左后",
                modifier = Modifier.align(Alignment.BottomStart),
            )
            TireTile(
                value = "243",
                unit = "kPa · -2°C",
                position = "右后",
                modifier = Modifier.align(Alignment.BottomEnd),
            )
            // 中央俯视白色 SUV（相对布局顶部下沉 10dp）
            Image(
                painter = painterResource(R.drawable.cc_car_top),
                contentDescription = "俯视车辆",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = 10.dp)
                    .width(114.dp)
                    .height(205.dp),
            )
        }
        // 胎压说明文字
        Text(
            text = buildAnnotatedString {
                append("冷态标准 ")
                withStyle(SpanStyle(color = Color(0xFFDE6F8F), fontWeight = FontWeight.SemiBold)) {
                    append("230-250 kPa")
                }
                append("，四轮偏差超 ")
                withStyle(SpanStyle(color = Color(0xFFDE6F8F), fontWeight = FontWeight.SemiBold)) {
                    append("20 kPa")
                }
                append(" 就要查一下")
            },
            color = Color(0xFF8D7E84),
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
        )
    }
}

// 单个胎压块（半透明白底 + 白色描边 + 左对齐三行文字）
@Composable
private fun TireTile(
    value: String,
    unit: String,
    position: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .width(102.dp)
            .height(80.dp)
            .shadow(2.dp, shape)
            .background(Color.White.copy(alpha = 0.42f), shape)
            .border(1.dp, Color.White.copy(alpha = 0.80f), shape)
            .padding(start = 12.dp, end = 8.dp, top = 9.dp, bottom = 7.dp),
    ) {
        Text(
            text = value,
            color = Color(0xFF33242B),
            fontSize = 25.sp,
            fontWeight = FontWeight.ExtraBold,
            lineHeight = 26.sp,
            letterSpacing = 0.2.sp,
        )
        Text(
            text = unit,
            color = Color(0xFF8F8086),
            fontSize = 10.sp,
            lineHeight = 12.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
        Text(
            text = position,
            color = Color(0xFF8F8086),
            fontSize = 11.sp,
            lineHeight = 13.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

// 车身状态卡片（六项状态网格 + 车门标题 + 四门线性图标）
@Composable
private fun VehicleBodyCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 7.dp)
            .vehicleCard()
            .padding(start = 15.dp, end = 15.dp, top = 14.dp, bottom = 18.dp),
    ) {
        // 标题行
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "车身状态",
                color = CcColors.TextDark,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 18.sp,
            )
            Text(
                text = "发动机熄火",
                color = Color(0xFF8D7E84),
                fontSize = 11.5.sp,
                lineHeight = 14.sp,
            )
        }
        // 六项状态（左右各再缩进 8dp）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 18.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                BodyStateCell("车门", "全关", Modifier.weight(1f))
                BodyStateCell("车窗", "全关", Modifier.weight(1f))
                BodyStateCell("尾门", "已关", Modifier.weight(1f))
            }
            Spacer(modifier = Modifier.height(26.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                BodyStateCell("天窗", "已关", Modifier.weight(1f))
                BodyStateCell("空调", "24°C", Modifier.weight(1f))
                BodyStateCell("发动机", "熄火", Modifier.weight(1f))
            }
        }
        // 车门标题
        Text(
            text = "车门",
            color = Color(0xFF8D7E84),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 14.sp,
            modifier = Modifier.padding(top = 22.dp),
        )
        // 四门状态
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("左前门", "右前门", "左后门", "右后门").forEach { name ->
                DoorStateItem(name = name, modifier = Modifier.weight(1f))
            }
        }
    }
}

// 车身状态单项（灰色标签 + 深色数值）
@Composable
private fun BodyStateCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            color = Color(0xFFA09197),
            fontSize = 11.sp,
            lineHeight = 13.sp,
        )
        Text(
            text = value,
            color = Color(0xFF3A2C33),
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 17.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

// 车门状态单项（线性门图标 + 门名 + 已关）
@Composable
private fun DoorStateItem(name: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.cc_ic_door),
            contentDescription = name,
            tint = Color.Unspecified,
            modifier = Modifier.size(width = 30.dp, height = 26.dp),
        )
        Text(
            text = name,
            color = Color(0xFFA09197),
            fontSize = 9.5.sp,
            lineHeight = 11.5.sp,
            modifier = Modifier.padding(top = 3.dp),
        )
        Text(
            text = "已关",
            color = Color(0xFF473A40),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 13.sp,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
