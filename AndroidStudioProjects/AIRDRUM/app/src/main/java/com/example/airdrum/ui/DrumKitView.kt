package com.example.airdrum.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.airdrum.model.DrumSound
import com.example.airdrum.ui.theme.CymbalCyan
import com.example.airdrum.ui.theme.InkMuted
import com.example.airdrum.ui.theme.InkOutline
import com.example.airdrum.ui.theme.InkSurface
import com.example.airdrum.ui.theme.Lime

private val IdleIconColor = Color(0xFFD9E0E8)
private val LabelIdleColor = Color(0xFFDCE3EA)

/**
 * 可视鼓组：用简笔线稿画出鼓槌实际会用到的 5 种鼓/镲（底鼓无槌触发，已隐藏）。
 * 敲击（或点击）时对应图标放大、变色，带柔光光晕与双层扩散圆环反馈。
 */
@Composable
fun DrumKitPanel(
    activeDrum: DrumSound?,
    velocity: Int,
    hitSequence: Int,
    onDrumClick: (DrumSound) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = InkSurface,
        border = BorderStroke(1.dp, InkOutline),
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.04f), Color.Transparent)
                    )
                )
        ) {
            // 顶部小图例
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LegendItem(color = Lime, text = "向下 · 军鼓")
                LegendItem(color = CymbalCyan, text = "左右 · 镲 / 嗵鼓")
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                // 按鼓组面板实际宽度缩放图标：手机约 1.0，平板/宽屏自动放大
                val scale = (maxWidth / 340.dp).coerceIn(0.8f, 1.5f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // 上排：吊镲、开镲
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        DrumInstrument(DrumSound.CRASH, activeDrum, velocity, hitSequence, 94.dp * scale, onDrumClick)
                        DrumInstrument(DrumSound.HIHAT_OPEN, activeDrum, velocity, hitSequence, 90.dp * scale, onDrumClick)
                    }
                    // 中排：闭镲、军鼓、嗵鼓
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        DrumInstrument(DrumSound.HIHAT_CLOSED, activeDrum, velocity, hitSequence, 86.dp * scale, onDrumClick)
                        DrumInstrument(DrumSound.SNARE, activeDrum, velocity, hitSequence, 100.dp * scale, onDrumClick)
                        DrumInstrument(DrumSound.TOM, activeDrum, velocity, hitSequence, 96.dp * scale, onDrumClick)
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendItem(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = InkMuted
        )
    }
}

@Composable
private fun DrumInstrument(
    drum: DrumSound,
    activeDrum: DrumSound?,
    velocity: Int,
    hitSequence: Int,
    iconSize: Dp,
    onClick: (DrumSound) -> Unit
) {
    val isActive = activeDrum == drum
    val accent = when (drum) {
        DrumSound.CRASH, DrumSound.HIHAT_OPEN, DrumSound.HIHAT_CLOSED -> CymbalCyan
        else -> Lime
    }
    val iconColor = if (isActive) accent else IdleIconColor
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1.12f else 1f,
        animationSpec = tween(90),
        label = "drumScale"
    )
    val glow by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = tween(160),
        label = "drumGlow"
    )
    val ripple = remember { Animatable(1f) }

    LaunchedEffect(hitSequence, isActive) {
        if (isActive && hitSequence > 0) {
            ripple.snapTo(0f)
            ripple.animateTo(1f, tween(340))
        }
    }

    val rippleProgress = ripple.value

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick(drum) }
            .padding(vertical = 4.dp)
    ) {
        Box(
            modifier = Modifier.size(iconSize),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
            ) {
                val minDim = size.minDimension
                val center = Offset(size.width / 2f, size.height / 2f)

                // 激活时的柔和径向光晕
                if (glow > 0.01f) {
                    val glowRadius = minDim * 0.62f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.34f * glow),
                                accent.copy(alpha = 0.10f * glow),
                                Color.Transparent
                            ),
                            center = center,
                            radius = glowRadius
                        ),
                        radius = glowRadius,
                        center = center
                    )
                }

                // 命中扩散圆环（内圈实、外圈淡）
                if (rippleProgress < 1f) {
                    val ringProgress = (rippleProgress - 0.22f).coerceAtLeast(0f) / 0.78f
                    if (ringProgress > 0f) {
                        val ringRadius = minDim * (0.40f + 0.36f * ringProgress)
                        drawCircle(
                            color = accent.copy(alpha = (1f - ringProgress) * 0.35f),
                            radius = ringRadius,
                            center = center,
                            style = Stroke(width = 1.6.dp.toPx())
                        )
                    }
                    val mainRadius = minDim * (0.38f + 0.34f * rippleProgress)
                    drawCircle(
                        color = accent.copy(alpha = (1f - rippleProgress) * 0.7f),
                        radius = mainRadius,
                        center = center,
                        style = Stroke(width = 2.2.dp.toPx())
                    )
                }

                val strokeWidth = 2.4.dp.toPx()
                val tint = if (isActive) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.035f)
                when (drum) {
                    DrumSound.KICK -> Unit // 底鼓暂不显示
                    DrumSound.SNARE -> drawSnare(iconColor, strokeWidth, tint)
                    DrumSound.TOM -> drawTom(iconColor, strokeWidth, tint)
                    DrumSound.CRASH -> drawCrash(iconColor, strokeWidth, tint)
                    DrumSound.HIHAT_OPEN -> drawHiHat(iconColor, strokeWidth, tint, open = true)
                    DrumSound.HIHAT_CLOSED -> drawHiHat(iconColor, strokeWidth, tint, open = false)
                }
            }
        }

        // 名称胶囊：激活时染色强调
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (isActive) accent.copy(alpha = 0.18f) else Color.Transparent)
                .padding(horizontal = 10.dp, vertical = 3.dp)
        ) {
            Text(
                text = drum.displayNameCn,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (isActive) accent else LabelIdleColor
            )
        }
        Text(
            text = if (isActive && velocity > 0) "力度 $velocity" else "MIDI ${drum.note}",
            style = MaterialTheme.typography.labelSmall,
            color = if (isActive) accent.copy(alpha = 0.85f) else InkMuted
        )
    }
}

// ------------------------------------------------------------------ 简笔线稿绘制

/** 军鼓：圆柱鼓身 + 顶面 + 拉杆 */
private fun DrawScope.drawSnare(color: Color, sw: Float, tint: Color) {
    val w = size.width
    val left = w * 0.14f
    val right = w * 0.86f
    val topY = size.height * 0.36f
    val bottomY = size.height * 0.78f
    val eh = size.height * 0.11f

    // 顶面
    drawOval(color = tint, topLeft = Offset(left, topY - eh), size = Size(right - left, eh * 2))
    drawOval(
        color = color,
        topLeft = Offset(left, topY - eh),
        size = Size(right - left, eh * 2),
        style = Stroke(sw)
    )
    // 鼓身
    drawLine(color = color, start = Offset(left, topY), end = Offset(left, bottomY), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(color = color, start = Offset(right, topY), end = Offset(right, bottomY), strokeWidth = sw, cap = StrokeCap.Round)
    drawArc(
        color = color,
        startAngle = 0f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(left, bottomY - eh),
        size = Size(right - left, eh * 2),
        style = Stroke(sw)
    )
    // 鼓耳 / 拉杆
    for (fx in listOf(0.30f, 0.50f, 0.70f)) {
        drawLine(
            color = color,
            start = Offset(w * fx, topY + (bottomY - topY) * 0.22f),
            end = Offset(w * fx, bottomY - (bottomY - topY) * 0.08f),
            strokeWidth = sw * 0.75f,
            cap = StrokeCap.Round
        )
    }
}

/** 嗵鼓：略倾斜的深筒 */
private fun DrawScope.drawTom(color: Color, sw: Float, tint: Color) {
    val w = size.width
    val left = w * 0.20f
    val right = w * 0.80f
    val topY = size.height * 0.28f
    val bottomY = size.height * 0.74f
    val eh = size.height * 0.10f

    rotate(degrees = -14f, pivot = Offset(w / 2f, size.height * 0.5f)) {
        drawOval(color = tint, topLeft = Offset(left, topY - eh), size = Size(right - left, eh * 2))
        drawOval(
            color = color,
            topLeft = Offset(left, topY - eh),
            size = Size(right - left, eh * 2),
            style = Stroke(sw)
        )
        drawLine(color = color, start = Offset(left, topY), end = Offset(left, bottomY), strokeWidth = sw, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(right, topY), end = Offset(right, bottomY), strokeWidth = sw, cap = StrokeCap.Round)
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(left, bottomY - eh),
            size = Size(right - left, eh * 2),
            style = Stroke(sw)
        )
        // 两个鼓耳
        for (fx in listOf(0.32f, 0.68f)) {
            drawLine(
                color = color,
                start = Offset(w * fx, topY + (bottomY - topY) * 0.22f),
                end = Offset(w * fx, bottomY - (bottomY - topY) * 0.08f),
                strokeWidth = sw * 0.75f,
                cap = StrokeCap.Round
            )
        }
    }
}

/** 吊镲：倾斜镲片 + 镲帽 + 三脚支架 */
private fun DrawScope.drawCrash(color: Color, sw: Float, tint: Color) {
    val w = size.width
    val h = size.height
    val cx = w / 2f

    rotate(degrees = -14f, pivot = Offset(cx, h * 0.38f)) {
        drawOval(
            color = tint,
            topLeft = Offset(w * 0.12f, h * 0.33f),
            size = Size(w * 0.76f, h * 0.13f)
        )
        drawOval(
            color = color,
            topLeft = Offset(w * 0.12f, h * 0.33f),
            size = Size(w * 0.76f, h * 0.13f),
            style = Stroke(sw)
        )
        // 镲帽
        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.38f, h * 0.27f),
            size = Size(w * 0.24f, h * 0.12f),
            style = Stroke(sw)
        )
    }
    // 支架
    drawLine(color = color, start = Offset(cx, h * 0.42f), end = Offset(cx, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(color = color, start = Offset(cx, h * 0.76f), end = Offset(cx - w * 0.20f, h * 0.93f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(color = color, start = Offset(cx, h * 0.76f), end = Offset(cx + w * 0.20f, h * 0.93f), strokeWidth = sw, cap = StrokeCap.Round)
}

/** 踩镲：open=true 时上下镲片分开，false 时贴合 */
private fun DrawScope.drawHiHat(color: Color, sw: Float, tint: Color, open: Boolean) {
    val w = size.width
    val h = size.height
    val cx = w / 2f
    val cymW = w * 0.80f
    val left = cx - cymW / 2f
    val cymH = h * 0.10f
    val upperY = if (open) h * 0.24f else h * 0.30f
    val lowerY = if (open) h * 0.46f else h * 0.39f

    // 下镲
    rotate(degrees = 6f, pivot = Offset(cx, lowerY + cymH / 2f)) {
        drawOval(color = tint, topLeft = Offset(left, lowerY), size = Size(cymW, cymH))
        drawOval(color = color, topLeft = Offset(left, lowerY), size = Size(cymW, cymH), style = Stroke(sw))
    }
    // 上镲
    rotate(degrees = -6f, pivot = Offset(cx, upperY + cymH / 2f)) {
        drawOval(color = tint, topLeft = Offset(left, upperY), size = Size(cymW, cymH))
        drawOval(color = color, topLeft = Offset(left, upperY), size = Size(cymW, cymH), style = Stroke(sw))
    }
    // 镲帽
    drawArc(
        color = color,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(cx - w * 0.11f, upperY - h * 0.05f),
        size = Size(w * 0.22f, h * 0.10f),
        style = Stroke(sw)
    )
    // 支架
    drawLine(color = color, start = Offset(cx, lowerY + cymH), end = Offset(cx, h * 0.86f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(color = color, start = Offset(cx, h * 0.78f), end = Offset(cx - w * 0.18f, h * 0.93f), strokeWidth = sw, cap = StrokeCap.Round)
    drawLine(color = color, start = Offset(cx, h * 0.78f), end = Offset(cx + w * 0.18f, h * 0.93f), strokeWidth = sw, cap = StrokeCap.Round)
}
