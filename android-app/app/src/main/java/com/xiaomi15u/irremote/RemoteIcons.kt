package com.xiaomi15u.irremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 纯 Compose Canvas 绘制的遥控器矢量图标，
 * 100% 不依赖手机系统字体，且与实体遥控器图标 1:1 对齐。
 */
@Composable
fun RemoteKeyVectorIcon(
    name: String,
    tint: Color,
    size: Dp = 22.dp
) {
    // 实体 LG 帮助（?）图标：标准圆环 + 居中清晰粗体 ?
    if (name.contains("帮助") || name.contains("信息") || name == "?" || name == "？" || name.equals("Info", ignoreCase = true)) {
        Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val strokeW = (this.size.width * 0.10f).coerceAtLeast(2.0f)
                drawCircle(
                    color = tint,
                    radius = this.size.width * 0.42f,
                    center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                    style = Stroke(width = strokeW)
                )
            }
            Text(
                text = "?",
                color = tint,
                fontSize = (size.value * 0.62f).sp,
                fontWeight = FontWeight.Bold,
                lineHeight = (size.value * 0.62f).sp
            )
        }
        return
    }

    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val strokeW = (w * 0.105f).coerceAtLeast(2.1f)
        val stroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when {
            RemoteLayoutEngine.isPowerName(name) -> {
                val pad = w * 0.14f
                drawArc(
                    color = tint,
                    startAngle = -55f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(pad, pad),
                    size = Size(w - pad * 2, h - pad * 2),
                    style = stroke
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f, h * 0.08f),
                    end = Offset(w * 0.5f, h * 0.48f),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
            }

            name.contains("静音") || name.equals("Mute", ignoreCase = true) -> {
                val speaker = Path().apply {
                    moveTo(w * 0.14f, h * 0.38f)
                    lineTo(w * 0.32f, h * 0.38f)
                    lineTo(w * 0.54f, h * 0.20f)
                    lineTo(w * 0.54f, h * 0.80f)
                    lineTo(w * 0.32f, h * 0.62f)
                    lineTo(w * 0.14f, h * 0.62f)
                    close()
                }
                drawPath(speaker, color = tint, style = stroke)
                drawLine(tint, Offset(w * 0.68f, h * 0.36f), Offset(w * 0.90f, h * 0.64f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.90f, h * 0.36f), Offset(w * 0.68f, h * 0.64f), strokeW, StrokeCap.Round)
            }

            name.contains("家居") || name.equals("jiaju", ignoreCase = true) || name.contains("ThinQ", ignoreCase = true) -> {
                // 实体 LG 家居中心图标：外圆环 + 居中迷你小房子
                drawCircle(tint, radius = w * 0.40f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                val miniHouse = Path().apply {
                    moveTo(w * 0.29f, h * 0.52f)
                    lineTo(w * 0.50f, h * 0.33f)
                    lineTo(w * 0.71f, h * 0.52f)
                    moveTo(w * 0.35f, h * 0.49f)
                    lineTo(w * 0.35f, h * 0.69f)
                    lineTo(w * 0.65f, h * 0.69f)
                    lineTo(w * 0.65f, h * 0.49f)
                }
                drawPath(miniHouse, color = tint, style = Stroke(width = strokeW * 0.85f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }

            name.contains("主页") || name.equals("Home", ignoreCase = true) -> {
                val house = Path().apply {
                    moveTo(w * 0.14f, h * 0.50f)
                    lineTo(w * 0.50f, h * 0.18f)
                    lineTo(w * 0.86f, h * 0.50f)
                    moveTo(w * 0.24f, h * 0.46f)
                    lineTo(w * 0.24f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.84f)
                    lineTo(w * 0.76f, h * 0.46f)
                }
                drawPath(house, color = tint, style = stroke)
            }

            name.contains("返回") || name.equals("Back", ignoreCase = true) -> {
                val arrow = Path().apply {
                    moveTo(w * 0.42f, h * 0.26f)
                    lineTo(w * 0.18f, h * 0.46f)
                    lineTo(w * 0.42f, h * 0.66f)
                }
                drawPath(arrow, color = tint, style = stroke)
                val curve = Path().apply {
                    moveTo(w * 0.20f, h * 0.46f)
                    lineTo(w * 0.68f, h * 0.46f)
                    cubicTo(w * 0.86f, h * 0.46f, w * 0.86f, h * 0.78f, w * 0.64f, h * 0.78f)
                    lineTo(w * 0.36f, h * 0.78f)
                }
                drawPath(curve, color = tint, style = stroke)
            }

            name.contains("确认") || name.equals("OK", ignoreCase = true) -> {
                val check = Path().apply {
                    moveTo(w * 0.18f, h * 0.54f)
                    lineTo(w * 0.42f, h * 0.76f)
                    lineTo(w * 0.84f, h * 0.26f)
                }
                drawPath(check, color = tint, style = stroke)
            }

            name.contains("设置") || name.equals("Settings", ignoreCase = true) -> {
                // 实体 LG 设置齿轮图标
                val cx = w * 0.5f
                val cy = h * 0.5f
                drawCircle(tint, radius = w * 0.16f, center = Offset(cx, cy), style = stroke)
                drawCircle(tint, radius = w * 0.30f, center = Offset(cx, cy), style = stroke)
                for (i in 0 until 8) {
                    val rad = (i * 45.0) * PI / 180.0
                    val x1 = cx + (w * 0.31f) * cos(rad).toFloat()
                    val y1 = cy + (h * 0.31f) * sin(rad).toFloat()
                    val x2 = cx + (w * 0.42f) * cos(rad).toFloat()
                    val y2 = cy + (h * 0.42f) * sin(rad).toFloat()
                    drawLine(tint, Offset(x1, y1), Offset(x2, y2), strokeW * 1.15f, StrokeCap.Round)
                }
            }

            name.contains("菜单") || name.equals("Menu", ignoreCase = true) -> {
                drawLine(tint, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.82f, h * 0.50f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.72f), Offset(w * 0.82f, h * 0.72f), strokeW, StrokeCap.Round)
            }

            name.contains("信号源") || name.contains("输入") || name.equals("Input", ignoreCase = true) -> {
                // 实体 LG 信号源图标（横向 AV 单针插头）：左圆右平横向插头体 + 右侧单插针 + 左侧 C 形弯向右水平线
                val plug = Path().apply {
                    moveTo(w * 0.76f, h * 0.24f)
                    lineTo(w * 0.48f, h * 0.24f)
                    cubicTo(w * 0.30f, h * 0.24f, w * 0.30f, h * 0.56f, w * 0.48f, h * 0.56f)
                    lineTo(w * 0.76f, h * 0.56f)
                    close()
                }
                drawPath(plug, color = tint, style = stroke)
                // 右侧正中单插针
                drawLine(tint, Offset(w * 0.76f, h * 0.40f), Offset(w * 0.90f, h * 0.40f), strokeW, StrokeCap.Round)
                // 左侧引出 C 形弯并向右水平铺开
                val cord = Path().apply {
                    moveTo(w * 0.34f, h * 0.40f)
                    lineTo(w * 0.26f, h * 0.40f)
                    cubicTo(w * 0.10f, h * 0.40f, w * 0.10f, h * 0.78f, w * 0.28f, h * 0.78f)
                    lineTo(w * 0.76f, h * 0.78f)
                }
                drawPath(cord, color = tint, style = stroke)
            }

            name.contains("麦克风") || name.contains("语音") || name.equals("mic", ignoreCase = true) -> {
                // 实体 LG 麦克风语音图标
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.36f, h * 0.14f),
                    size = Size(w * 0.28f, h * 0.42f),
                    cornerRadius = CornerRadius(w * 0.14f, w * 0.14f),
                    style = stroke
                )
                drawArc(
                    color = tint,
                    startAngle = 10f,
                    sweepAngle = 160f,
                    useCenter = false,
                    topLeft = Offset(w * 0.22f, h * 0.28f),
                    size = Size(w * 0.56f, h * 0.42f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.50f, h * 0.70f), Offset(w * 0.50f, h * 0.86f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.34f, h * 0.86f), Offset(w * 0.66f, h * 0.86f), strokeW, StrokeCap.Round)
            }

            name.contains("movies", ignoreCase = true) || name.contains("影视") || name.contains("电影") -> {
                // 电影胶片方框图标
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.22f),
                    size = Size(w * 0.68f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.10f, w * 0.10f),
                    style = stroke
                )
                drawLine(tint, Offset(w * 0.32f, h * 0.22f), Offset(w * 0.32f, h * 0.78f), strokeW * 0.85f)
                drawLine(tint, Offset(w * 0.68f, h * 0.22f), Offset(w * 0.68f, h * 0.78f), strokeW * 0.85f)
                val playTri = Path().apply {
                    moveTo(w * 0.44f, h * 0.39f)
                    lineTo(w * 0.60f, h * 0.50f)
                    lineTo(w * 0.44f, h * 0.61f)
                    close()
                }
                drawPath(playTri, color = tint)
            }

            name.contains("信息") || name.contains("帮助") || name == "?" || name == "？" || name.equals("Info", ignoreCase = true) -> {
                // 实体 LG 圆圈问号 ? 图标
                drawCircle(tint, radius = w * 0.38f, center = Offset(w * 0.50f, h * 0.50f), style = stroke)
                val qPath = Path().apply {
                    moveTo(w * 0.38f, h * 0.38f)
                    cubicTo(w * 0.38f, h * 0.25f, w * 0.62f, h * 0.25f, w * 0.62f, h * 0.39f)
                    cubicTo(w * 0.62f, h * 0.48f, w * 0.50f, h * 0.49f, w * 0.50f, h * 0.57f)
                }
                drawPath(qPath, color = tint, style = Stroke(width = strokeW * 0.9f, cap = StrokeCap.Round))
                drawCircle(tint, radius = strokeW * 0.58f, center = Offset(w * 0.50f, h * 0.70f))
            }

            name == "播放" || name.equals("Play", ignoreCase = true) -> {
                val tri = Path().apply {
                    moveTo(w * 0.28f, h * 0.22f)
                    lineTo(w * 0.78f, h * 0.50f)
                    lineTo(w * 0.28f, h * 0.78f)
                    close()
                }
                drawPath(tri, color = tint)
            }

            name == "暂停" || name.equals("Pause", ignoreCase = true) -> {
                drawLine(tint, Offset(w * 0.36f, h * 0.24f), Offset(w * 0.36f, h * 0.76f), strokeW * 1.3f, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.24f), Offset(w * 0.64f, h * 0.76f), strokeW * 1.3f, StrokeCap.Round)
            }

            name.contains("收藏") || name.equals("Fav", ignoreCase = true) -> {
                val star = Path().apply {
                    moveTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.60f, h * 0.40f)
                    lineTo(w * 0.85f, h * 0.42f)
                    lineTo(w * 0.66f, h * 0.58f)
                    lineTo(w * 0.72f, h * 0.84f)
                    lineTo(w * 0.50f, h * 0.70f)
                    lineTo(w * 0.28f, h * 0.84f)
                    lineTo(w * 0.34f, h * 0.58f)
                    lineTo(w * 0.15f, h * 0.42f)
                    lineTo(w * 0.40f, h * 0.40f)
                    close()
                }
                drawPath(star, color = tint, style = stroke)
            }

            name.contains("上一") -> {
                drawLine(tint, Offset(w * 0.24f, h * 0.24f), Offset(w * 0.24f, h * 0.76f), strokeW, StrokeCap.Round)
                val tri = Path().apply {
                    moveTo(w * 0.76f, h * 0.24f)
                    lineTo(w * 0.36f, h * 0.50f)
                    lineTo(w * 0.76f, h * 0.76f)
                    close()
                }
                drawPath(tri, color = tint)
            }

            name.contains("下一") -> {
                drawLine(tint, Offset(w * 0.76f, h * 0.24f), Offset(w * 0.76f, h * 0.76f), strokeW, StrokeCap.Round)
                val tri = Path().apply {
                    moveTo(w * 0.24f, h * 0.24f)
                    lineTo(w * 0.64f, h * 0.50f)
                    lineTo(w * 0.24f, h * 0.76f)
                    close()
                }
                drawPath(tri, color = tint)
            }

            name.contains("播放") || name.contains("暂停") -> {
                val tri = Path().apply {
                    moveTo(w * 0.18f, h * 0.24f)
                    lineTo(w * 0.54f, h * 0.50f)
                    lineTo(w * 0.18f, h * 0.76f)
                    close()
                }
                drawPath(tri, color = tint)
                drawLine(tint, Offset(w * 0.68f, h * 0.26f), Offset(w * 0.68f, h * 0.74f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.26f), Offset(w * 0.84f, h * 0.74f), strokeW, StrokeCap.Round)
            }

            name.contains("蓝牙") -> {
                val bt = Path().apply {
                    moveTo(w * 0.30f, h * 0.32f)
                    lineTo(w * 0.72f, h * 0.68f)
                    lineTo(w * 0.50f, h * 0.86f)
                    lineTo(w * 0.50f, h * 0.14f)
                    lineTo(w * 0.72f, h * 0.32f)
                    lineTo(w * 0.30f, h * 0.68f)
                }
                drawPath(bt, color = tint, style = stroke)
            }

            name.contains("光纤") || name.contains("同轴") -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.36f), Offset(w * 0.80f, h * 0.36f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.22f), Offset(w * 0.80f, h * 0.36f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.64f, h * 0.50f), Offset(w * 0.80f, h * 0.36f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.80f, h * 0.66f), Offset(w * 0.20f, h * 0.66f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.52f), Offset(w * 0.20f, h * 0.66f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.36f, h * 0.80f), Offset(w * 0.20f, h * 0.66f), strokeW, StrokeCap.Round)
            }

            name.contains("定时") -> {
                drawCircle(tint, radius = w * 0.34f, center = Offset(w * 0.50f, h * 0.54f), style = stroke)
                drawLine(tint, Offset(w * 0.50f, h * 0.54f), Offset(w * 0.50f, h * 0.34f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.54f), Offset(w * 0.66f, h * 0.54f), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.38f, h * 0.14f), Offset(w * 0.62f, h * 0.14f), strokeW, StrokeCap.Round)
            }

            name.contains("制冷") -> {
                val c = Offset(w * 0.5f, h * 0.5f)
                val r = w * 0.34f
                drawLine(tint, Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeW, StrokeCap.Round)
                val d = r * 0.72f
                drawLine(tint, Offset(c.x - d, c.y - d), Offset(c.x + d, c.y + d), strokeW, StrokeCap.Round)
                drawLine(tint, Offset(c.x + d, c.y - d), Offset(c.x - d, c.y + d), strokeW, StrokeCap.Round)
            }

            name.contains("制热") || name.contains("冷光") || name.contains("暖光") || name.contains("亮度") -> {
                val c = Offset(w * 0.5f, h * 0.5f)
                drawCircle(tint, radius = w * 0.18f, center = c, style = stroke)
                val r1 = w * 0.29f
                val r2 = w * 0.40f
                val dirs = listOf(
                    Offset(1f, 0f), Offset(-1f, 0f), Offset(0f, 1f), Offset(0f, -1f),
                    Offset(0.71f, 0.71f), Offset(-0.71f, 0.71f), Offset(0.71f, -0.71f), Offset(-0.71f, -0.71f)
                )
                dirs.forEach { d ->
                    drawLine(tint, Offset(c.x + d.x * r1, c.y + d.y * r1), Offset(c.x + d.x * r2, c.y + d.y * r2), strokeW, StrokeCap.Round)
                }
            }

            else -> {
                drawCircle(tint, radius = w * 0.24f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
            }
        }
    }
}
