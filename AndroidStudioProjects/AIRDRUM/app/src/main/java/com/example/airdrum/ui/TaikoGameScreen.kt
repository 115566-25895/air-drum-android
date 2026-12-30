package com.example.airdrum.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.airdrum.game.TaikoEngine
import com.example.airdrum.game.TaikoGameState
import com.example.airdrum.game.TaikoJudge
import com.example.airdrum.game.TaikoNoteType
import com.example.airdrum.game.TaikoPhase

private val NOTE_DON = Color(0xFFE5483F)     // 咚：红
private val NOTE_KA = Color(0xFF2E8BE0)      // 咔：蓝
private val JUDGE_PERFECT = Color(0xFFFFD54F)
private val JUDGE_GOOD = Color(0xFFFFA000)
private val JUDGE_MISS = Color(0xFF8C8C8C)
private val LANE_BG = Color(0xFF1B1C20)

/**
 * 太鼓达人式小游戏界面：音符从右向左滚动到判定线，配合鼓槌挥动或屏幕点击敲击。
 * 咚 = 红色音符（鼓槌向下挥），咔 = 蓝色音符（向左或向右挥）。
 */
@Composable
fun TaikoGameScreen(
    state: TaikoGameState,
    onStart: () -> Unit,
    onExit: () -> Unit,
    onScreenHit: (TaikoNoteType) -> Unit,
    onTick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // ---- 顶部信息栏 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("太鼓节奏挑战", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    "鼓槌向下 = 咚（红） · 左右挥 = 咔（蓝） · 也可直接点击屏幕鼓面",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(onClick = onExit) { Text("退出") }
        }

        // ---- 分数 / 连击 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ScoreBlock(title = "得分", value = state.score.toString(), color = MaterialTheme.colorScheme.onSurface)
            ScoreBlock(
                title = "连击",
                value = state.combo.toString(),
                color = if (state.combo >= 10) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            ScoreBlock(title = "最高连击", value = state.maxCombo.toString(), color = MaterialTheme.colorScheme.onSurface)
        }

        // ---- 进度条 ----
        val progress = if (state.durationMs > 0) (state.elapsedMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )

        // ---- 主区域：音符轨道 + 虚拟鼓面 ----
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val isWide = maxWidth >= 600.dp
            if (isWide) {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    TaikoLane(state = state, onTick = onTick, modifier = Modifier.weight(1.4f).fillMaxSize())
                    TaikoPads(
                        state = state,
                        onHit = onScreenHit,
                        vertical = true,
                        modifier = Modifier.weight(1f).fillMaxSize()
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TaikoLane(state = state, onTick = onTick, modifier = Modifier.weight(1f).fillMaxWidth())
                    TaikoPads(
                        state = state,
                        onHit = onScreenHit,
                        vertical = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // 准备 / 结束 遮罩
            if (state.phase != TaikoPhase.PLAYING) {
                TaikoOverlay(state = state, onStart = onStart, modifier = Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun ScoreBlock(title: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = color)
    }
}

/** 音符轨道：音符从右向左滚动，右侧约 1/4 处为判定线 */
@Composable
private fun TaikoLane(
    state: TaikoGameState,
    onTick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = LANE_BG)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 每帧刷新，驱动音符滚动重绘；同时把当前时刻同步给引擎（结束一局）
            var frameTick by remember { mutableStateOf(0L) }
            LaunchedEffect(state.phase) {
                while (state.phase == TaikoPhase.PLAYING) {
                    withFrameMillis { t ->
                        frameTick = t
                        onTick()
                    }
                }
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_EXPRESSION")
                frameTick

                val w = size.width
                val h = size.height
                val judgeX = w * 0.74f
                val laneH = (h * 0.34f).coerceIn(260f, 420f)
                val radius = laneH * 0.17f
                val centerY = h * 0.48f

                // 轨道底带
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.04f),
                    topLeft = Offset(0f, centerY - laneH / 2f),
                    size = androidx.compose.ui.geometry.Size(w, laneH),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(laneH / 2f)
                )
                // 判定线
                drawLine(
                    color = NOTE_DON.copy(alpha = 0.85f),
                    start = Offset(judgeX, centerY - laneH * 0.42f),
                    end = Offset(judgeX, centerY + laneH * 0.42f),
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round
                )
                // 判定线上下的小三角标记
                drawCircle(color = NOTE_DON.copy(alpha = 0.9f), radius = 6.dp.toPx(), center = Offset(judgeX, centerY - laneH * 0.42f))
                drawCircle(color = NOTE_DON.copy(alpha = 0.9f), radius = 6.dp.toPx(), center = Offset(judgeX, centerY + laneH * 0.42f))

                if (state.phase == TaikoPhase.PLAYING) {
                    val pxPerMs = (judgeX - radius) / TaikoEngine.APPROACH_MS
                    val elapsed = state.elapsedMs

                    for (note in state.notes) {
                        val dt = note.timeMs - elapsed
                        if (dt > TaikoEngine.APPROACH_MS + 100) continue          // 尚未进入屏幕
                        if (dt < -(TaikoEngine.GOOD_WINDOW_MS + 40)) continue     // 已过期，不画（保持简洁）
                        val x = judgeX + dt * pxPerMs
                        if (x < -radius || x > w + radius) continue
                        val judge = state.judged[note.id]
                        when (judge) {
                            null -> drawTaikoNote(Offset(x, centerY), radius, note.type)
                            TaikoJudge.MISS -> drawMissNote(Offset(x, centerY), radius, note.type)
                            else -> drawTaikoNote(Offset(x, centerY), radius, note.type, alpha = 0.35f)
                        }
                    }
                }

                // 命中反馈的轨道光圈
                state.lastFeedback?.let { fb ->
                    val age = state.elapsedMs - fb.atMs
                    if (age in 0..400 && state.phase == TaikoPhase.PLAYING) {
                        val p = age / 400f
                        val glow = when (fb.judge) {
                            TaikoJudge.PERFECT -> JUDGE_PERFECT
                            TaikoJudge.GOOD -> JUDGE_GOOD
                            TaikoJudge.MISS -> JUDGE_MISS
                        }
                        drawCircle(
                            color = glow.copy(alpha = (1f - p) * 0.5f),
                            radius = radius * (1.2f + 1.8f * p),
                            center = Offset(judgeX, centerY),
                            style = Stroke(width = 3.dp.toPx())
                        )
                    }
                }
            }

            // 判定飘字：良 / 可 / 不可
            state.lastFeedback?.let { fb ->
                val age = state.elapsedMs - fb.atMs
                if (age in 0..450 && state.phase == TaikoPhase.PLAYING) {
                    val p = age / 450f
                    val color = when (fb.judge) {
                        TaikoJudge.PERFECT -> JUDGE_PERFECT
                        TaikoJudge.GOOD -> JUDGE_GOOD
                        TaikoJudge.MISS -> JUDGE_MISS
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = fb.judge.label,
                            color = color.copy(alpha = 1f - p * 0.6f),
                            fontSize = 44.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        if (fb.combo >= 2) {
                            Text(
                                text = "${fb.combo} 连击",
                                color = Color.White.copy(alpha = 1f - p * 0.6f),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 虚拟鼓面：咔（蓝）与咚（红）；vertical=true 时竖排（宽屏右侧），否则横排 */
@Composable
private fun TaikoPads(
    state: TaikoGameState,
    onHit: (TaikoNoteType) -> Unit,
    vertical: Boolean,
    modifier: Modifier = Modifier
) {
    val kaPressed = state.pressType == TaikoNoteType.KA && state.pressSequence > 0 && state.phase == TaikoPhase.PLAYING
    val donPressed = state.pressType == TaikoNoteType.DON && state.pressSequence > 0 && state.phase == TaikoPhase.PLAYING

    if (vertical) {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TaikoPad(
                label = "咔",
                sub = "左 / 右挥",
                color = NOTE_KA,
                pressed = kaPressed,
                pressSequence = state.pressSequence,
                modifier = Modifier.fillMaxWidth().weight(1f),
                onClick = { onHit(TaikoNoteType.KA) }
            )
            TaikoPad(
                label = "咚",
                sub = "向下挥",
                color = NOTE_DON,
                pressed = donPressed,
                pressSequence = state.pressSequence,
                modifier = Modifier.fillMaxWidth().weight(1f),
                onClick = { onHit(TaikoNoteType.DON) }
            )
        }
    } else {
        Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TaikoPad(
                label = "咔",
                sub = "左 / 右挥",
                color = NOTE_KA,
                pressed = kaPressed,
                pressSequence = state.pressSequence,
                modifier = Modifier.weight(1f).height(96.dp),
                onClick = { onHit(TaikoNoteType.KA) }
            )
            TaikoPad(
                label = "咚",
                sub = "向下挥",
                color = NOTE_DON,
                pressed = donPressed,
                pressSequence = state.pressSequence,
                modifier = Modifier.weight(1f).height(96.dp),
                onClick = { onHit(TaikoNoteType.DON) }
            )
        }
    }
}

/** 虚拟鼓面入场延时：按下后高亮约 120ms 再恢复 */
@Composable
private fun rememberPressFlash(sequence: Int): Boolean {
    var on by remember { mutableStateOf(false) }
    LaunchedEffect(sequence) {
        on = sequence > 0
        if (sequence > 0) {
            kotlinx.coroutines.delay(120)
            on = false
        }
    }
    return on
}

@Composable
private fun TaikoPad(
    label: String,
    sub: String,
    color: Color,
    pressed: Boolean,
    pressSequence: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val flash = rememberPressFlash(if (pressed) pressSequence else 0)
    val bg = if (flash) color.copy(alpha = 1f) else color.copy(alpha = 0.82f)

    Card(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .pointerInput(Unit) { detectTapGestures(onTap = { onClick() }) },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = bg)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = label, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Text(text = sub, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.85f))
        }
    }
}

/** 准备 / 结束 遮罩层 */
@Composable
private fun TaikoOverlay(
    state: TaikoGameState,
    onStart: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.Black.copy(alpha = 0.62f)),
        contentAlignment = Alignment.Center
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.phase == TaikoPhase.READY) {
                    Text("太鼓达人", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "音符从右向左滚动，抵达判定线时敲击：\n红色「咚」用向下挥，蓝色「咔」用左右挥，\n也可以直接点击屏幕上的鼓面。",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onStart) { Text("开始游戏") }
                } else {
                    Text("演奏结束", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "总分 ${state.score} · 最高连击 ${state.maxCombo}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("良 ${state.perfectCount}", color = JUDGE_PERFECT, fontWeight = FontWeight.Bold)
                        Text("可 ${state.goodCount}", color = JUDGE_GOOD, fontWeight = FontWeight.Bold)
                        Text("不可 ${state.missCount}", color = JUDGE_MISS, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(onClick = onStart) { Text("再来一局") }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 音符绘制

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTaikoNote(
    center: Offset,
    radius: Float,
    type: TaikoNoteType,
    alpha: Float = 1f
) {
    val color = if (type == TaikoNoteType.DON) NOTE_DON else NOTE_KA
    drawCircle(color = Color.Black.copy(alpha = 0.35f * alpha), radius = radius * 1.05f, center = center)
    drawCircle(color = color.copy(alpha = alpha), radius = radius, center = center)
    drawCircle(
        color = Color.White.copy(alpha = 0.9f * alpha),
        radius = radius * 0.62f,
        center = center,
        style = Stroke(width = radius * 0.18f)
    )
    drawCircle(color = Color.White.copy(alpha = 0.9f * alpha), radius = radius * 0.18f, center = center)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawMissNote(
    center: Offset,
    radius: Float,
    type: TaikoNoteType
) {
    val color = if (type == TaikoNoteType.DON) NOTE_DON else NOTE_KA
    drawCircle(color = color.copy(alpha = 0.25f), radius = radius, center = center)
    drawCircle(
        color = Color.White.copy(alpha = 0.35f),
        radius = radius * 0.62f,
        center = center,
        style = Stroke(width = radius * 0.18f)
    )
}
