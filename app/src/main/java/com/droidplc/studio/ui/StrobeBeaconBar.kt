package com.droidplc.studio.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class BeaconMode { ALARM, TIMER, RUN }

private val StrobeRed = Color(0xFFFF1744)
private val StrobeWhite = Color(0xFFF5F7FA)

/**
 * Industrial light tower strip below the top control bar:
 *  - ALARM: red/white strobe at 4 Hz
 *  - timer accumulating: pulsing amber beacon
 *  - motor / system running: solid green beacon
 * Renders nothing when STOPPED or when the strobe FX flag is off.
 */
@Composable
fun StrobeBeaconBar(
    running: Boolean,
    enabled: Boolean,
    alarmBit: Int?,
    timerActive: Boolean,
    motorOn: Boolean,
) {
    if (!running || !enabled) return
    val mode = when {
        alarmBit != null -> BeaconMode.ALARM
        timerActive -> BeaconMode.TIMER
        motorOn -> BeaconMode.RUN
        else -> return
    }

    val transition = rememberInfiniteTransition(label = "beacon")
    val strobePhase by transition.animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(durationMillis = 125, easing = LinearEasing)),
        label = "strobe",
    )
    val pulse by transition.animateFloat(
        0.35f, 1f,
        infiniteRepeatable(tween(durationMillis = 650, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse",
    )
    val redFlash = strobePhase < 0.55f

    val bg: Color
    val borderColor: Color
    val textColor: Color
    val dotColor: Color
    val label: String
    when (mode) {
        BeaconMode.ALARM -> {
            bg = if (redFlash) StrobeRed else StrobeWhite
            borderColor = if (redFlash) StrobeRed else StrobeWhite
            textColor = if (redFlash) StrobeWhite else Color(0xFF7A0020)
            dotColor = if (redFlash) StrobeWhite else StrobeRed
            label = "⚠️ INDUSTRIAL ALARM / STROBE BEACON ACTIVE [" +
                "Q${(alarmBit ?: 2) / 8}.${(alarmBit ?: 2) % 8}]"
        }
        BeaconMode.TIMER -> {
            bg = TimerGold.copy(alpha = 0.14f + 0.26f * pulse)
            borderColor = TimerGold.copy(alpha = 0.5f + 0.5f * pulse)
            textColor = TimerGold
            dotColor = TimerGold
            label = "⏳ DELAY TIMER ACTIVE — TON ACCUMULATING ET"
        }
        BeaconMode.RUN -> {
            bg = NeonGreen.copy(alpha = 0.10f)
            borderColor = NeonGreen.copy(alpha = 0.45f + 0.55f * pulse)
            textColor = NeonGreen
            dotColor = NeonGreen
            label = "🟢 PLANT OUTPUT ENERGIZED"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .height(28.dp)
            .background(bg, RoundedCornerShape(8.dp))
            .border(2.dp, borderColor, RoundedCornerShape(8.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BeaconDot(dotColor, glow = if (mode == BeaconMode.TIMER) pulse else 1f)
            Text(
                label,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = textColor,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                maxLines = 1,
            )
            BeaconDot(dotColor, glow = if (mode == BeaconMode.TIMER) pulse else 1f)
        }
    }
}

@Composable
private fun BeaconDot(color: Color, glow: Float) {
    Canvas(modifier = Modifier.size(14.dp)) {
        drawCircle(color.copy(alpha = 0.30f * glow), radius = size.width * 0.42f, center = Offset(size.width / 2f, size.height / 2f))
        drawCircle(color.copy(alpha = 0.16f * glow), radius = size.width * 0.30f, center = Offset(size.width / 2f, size.height / 2f))
        drawCircle(color, radius = size.width * 0.18f, center = Offset(size.width / 2f, size.height / 2f))
    }
}

/** Subtle glowing animated border around the active workspace while RUN + strobe FX. */
internal fun Modifier.strobeGlowBorder(enabled: Boolean): Modifier = composed {
    if (!enabled) {
        this
    } else {
        val transition = rememberInfiniteTransition(label = "glow")
        val alpha by transition.animateFloat(
            0.14f, 0.55f,
            infiniteRepeatable(tween(durationMillis = 900, easing = LinearEasing), RepeatMode.Reverse),
            label = "glowAlpha",
        )
        this.border(2.dp, NeonGreen.copy(alpha = alpha), RoundedCornerShape(14.dp))
    }
}
