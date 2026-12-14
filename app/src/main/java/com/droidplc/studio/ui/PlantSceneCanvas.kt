package com.droidplc.studio.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------------------------------------------------------------------------
// Scene 1: Automated box conveyor with photo-eye counter
// ---------------------------------------------------------------------------

/**
 * Industrial roller conveyor with a box dispenser, glowing photo-eye laser
 * beam (I0.0), pallet crate and a three-lamp status tower (Q0.0/Q0.1/Q0.2).
 */
internal fun DrawScope.drawConveyor(
    snapshot: PlcRuntimeSnapshot,
    boxes: List<Float>,
    scrollPhase: Float,
    beamHit: Boolean,
    measurer: TextMeasurer,
) {
    val w = size.width
    val h = size.height
    val beltY = h * 0.68f
    val beltLeft = w * 0.16f
    val beltRight = w * 0.88f

    // ---------------- dispenser chute (left) ----------------
    val chuteX = w * 0.02f
    val chuteTop = beltY - h * 0.45f
    drawRoundRect(
        PanelDarkAlt,
        Offset(chuteX, chuteTop),
        Size(w * 0.12f, h * 0.5f),
        CornerRadius(10f, 10f),
    )
    drawLine(WireGray, Offset(chuteX + w * 0.10f, chuteTop), Offset(beltLeft, beltY - 6f), strokeWidth = 7f)
    drawLine(WireGray, Offset(chuteX + w * 0.02f, chuteTop + 30f), Offset(beltLeft, beltY - 2f), strokeWidth = 7f)

    // ---------------- rollers ----------------
    val r = h * 0.035f
    val step = r * 2.0f
    var x = beltLeft + r
    while (x < beltRight) {
        val center = Offset(x, beltY)
        drawCircle(WireGrayDim, radius = r, center = center)
        drawCircle(WireGray, radius = r * 0.72f, center = center)
        // rotating tick marks
        val spokes = 4
        for (i in 0 until spokes) {
            val ang = scrollPhase + (i * (2.0 * Math.PI / spokes))
            val dir = Offset(cos(ang).toFloat() * r * 0.7f, sin(ang).toFloat() * r * 0.7f)
            drawLine(WireGray, center, center + dir, strokeWidth = 1.6f)
        }
        x += step
    }
    // belt frame lines under the rollers
    drawLine(WireGray, Offset(beltLeft - r, beltY - r * 1.3f), Offset(beltRight + r * 0.5f, beltY - r * 1.3f), strokeWidth = 3f)
    drawLine(WireGray, Offset(beltLeft - r, beltY + r * 1.3f), Offset(beltRight + r * 0.5f, beltY + r * 1.3f), strokeWidth = 3f)

    // ---------------- boxes ----------------
    val boxW = w * 0.075f
    val boxH = h * 0.14f
    boxes.forEach { bx ->
        val px = bx * (w - boxW * 2f) + boxW * 0.6f
        drawRoundRect(
            Color(0xFFC89666),
            Offset(px, beltY - r * 1.3f - boxH),
            Size(boxW, boxH),
            CornerRadius(5f, 5f),
        )
        drawLine(Color(0xFF8D6E4A), Offset(px + boxW * 0.5f, beltY - r * 1.3f - boxH), Offset(px + boxW * 0.5f, beltY - r * 1.3f), strokeWidth = 2.5f)
        drawRoundRect(
            Color(0xFF8D6E4A),
            Offset(px, beltY - r * 1.3f - boxH),
            Size(boxW, boxH),
            CornerRadius(5f, 5f),
            style = Stroke(width = 1.6f),
        )
    }

    // ---------------- photo-eye laser beam (I0.0) ----------------
    val beamX = w * 0.5f
    drawLine(WireGrayDim, Offset(beamX, beltY - h * 0.46f), Offset(beamX, beltY + r), strokeWidth = 2f, cap = StrokeCap.Round)
    val beamColor = if (beamHit) Color(0xFFFF1744) else Color(0xFF00F5C8)
    drawLine(
        beamColor,
        Offset(beamX, beltY - h * 0.30f),
        Offset(beamX, beltY + r * 0.9f),
        strokeWidth = if (beamHit) 4.5f else 2.5f,
        cap = StrokeCap.Round,
    )
    drawCircle(beamColor, radius = 4.5f, center = Offset(beamX, beltY + r * 0.9f))
    drawText(
        measurer,
        "PHOTO EYE I0.0",
        Offset(beamX - w * 0.10f, beltY - h * 0.52f),
        TextStyle(fontSize = 8.sp, color = if (beamHit) DestructiveRed else CircuitBlue, fontWeight = FontWeight.Bold),
    )

    // ---------------- pallet crate ----------------
    val cv = snapshot.counters.getOrNull(0)?.currentValue ?: 0
    val crateX = beltRight + w * 0.005f
    val crateW = w * 0.10f
    drawRoundRect(Color(0xFF6D4C41), Offset(crateX, beltY - r * 1.3f - boxH * 0.7f), Size(crateW, boxH * 0.7f), CornerRadius(4f, 4f))
    val palletCount = cv.coerceAtMost(6)
    for (i in 0 until palletCount) {
        val col = i % 2
        val row = i / 2
        drawRoundRect(
            Color(0xFFC89666),
            Offset(crateX + col * crateW * 0.5f + 3f, beltY - r * 1.3f - boxH * (row + 1) - boxH * 0.55f),
            Size(crateW * 0.45f, boxH * 0.9f),
            CornerRadius(3f, 3f),
        )
    }
    drawText(
        measurer,
        "CRATE C0 ${cv}/5",
        Offset(crateX - crateW * 0.2f, beltY + r * 2.6f),
        TextStyle(fontSize = 8.5.sp, color = TimerGold, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )

    // ---------------- status tower light ----------------
    val towerX = w * 0.885f
    val towerTop = h * 0.06f
    drawRoundRect(PanelDark, Offset(towerX, towerTop), Size(w * 0.075f, h * 0.25f), CornerRadius(8f, 8f))
    val q0 = snapshot.outputs.getOrNull(0) ?: false // BOX FULL -> red
    val q1 = snapshot.outputs.getOrNull(1) ?: false // BELT RUN -> amber
    val q2 = snapshot.outputs.getOrNull(2) ?: false // -> green (idle batch)
    drawTowerLamp(towerX, towerTop + h * 0.075f, w * 0.075f, TowerLamp.RED, on = q0)
    drawTowerLamp(towerX, towerTop + h * 0.135f, w * 0.075f, TowerLamp.AMBER, on = q1)
    drawTowerLamp(towerX, towerTop + h * 0.195f, w * 0.075f, TowerLamp.GREEN, on = q2 && !q0)

    // ---------------- title ----------------
    drawText(
        measurer,
        "SCENE 1 · BOX CONVEYOR & PALLET COUNTER (CLOSED LOOP)",
        Offset(w * 0.03f, h * 0.02f),
        TextStyle(fontSize = 9.sp, color = TextFaint, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )
}

private enum class TowerLamp { RED, AMBER, GREEN }

private fun DrawScope.drawTowerLamp(x: Float, y: Float, w: Float, lamp: TowerLamp, on: Boolean) {
    val color = when (lamp) {
        TowerLamp.RED -> DestructiveRed
        TowerLamp.AMBER -> TimerGold
        TowerLamp.GREEN -> NeonGreen
    }
    val r = w * 0.20f
    if (on) {
        drawCircle(color.copy(alpha = 0.25f), radius = r * 1.9f, center = Offset(x + w / 2, y))
        drawCircle(color, radius = r, center = Offset(x + w / 2, y))
    } else {
        drawCircle(color.copy(alpha = 0.16f), radius = r * 0.85f, center = Offset(x + w / 2, y))
    }
}

// ---------------------------------------------------------------------------
// Scene 2: Industrial water tank + level control
// ---------------------------------------------------------------------------

internal fun DrawScope.drawTank(
    level: Float,
    fillOn: Boolean,
    drainOn: Boolean,
    alarmOn: Boolean,
    wavePhase: Float,
    measurer: TextMeasurer,
) {
    val w = size.width
    val h = size.height
    val tankLeft = w * 0.20f
    val tankRight = w * 0.78f
    val tankTop = h * 0.14f
    val tankBottom = h * 0.86f
    val tankH = tankBottom - tankTop

    // tank body
    drawRoundRect(PanelDark, Offset(tankLeft, tankTop), Size(tankRight - tankLeft, tankH), CornerRadius(18f, 18f))
    drawRoundRect(
        WireGray,
        Offset(tankLeft, tankTop),
        Size(tankRight - tankLeft, tankH),
        CornerRadius(18f, 18f),
        style = Stroke(width = 3.5f),
    )

    // water column with animated wave
    val levelY = tankBottom - (level.coerceIn(0f, 1000f) / 1000f) * tankH
    val waterPath = WaterBar(tankLeft + 6f, tankRight - 6f, levelY, tankBottom - 6f)
    val waveTop = levelY
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(waterPath.left, waveTop + wave(wavePhase, 0))
        for (i in 1..32) {
            val fx = waterPath.left + (waterPath.right - waterPath.left) * i / 32f
            lineTo(fx, waveTop + wave(wavePhase + i * 0.35f, 0) + 3f)
        }
        lineTo(waterPath.right, tankBottom)
        lineTo(waterPath.left, tankBottom)
        close()
    }
    drawPath(path, Brush.verticalGradient(listOf(Color(0x880288D1), Color(0xDD00B0FF)), startY = tankTop, endY = tankBottom))
    drawText(
        measurer,
        "LEVEL AI0: ${level.roundToInt()} L",
        Offset(tankLeft + 8f, (levelY - 26f).coerceAtLeast(tankTop + 4f)),
        TextStyle(fontSize = 10.sp, color = Color(0xFF81D4FA), fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )
    // level gauge ticks on the left of the tank
    for (frac in listOf(0.2f, 0.8f)) {
        drawLine(WireGrayDim, Offset(tankLeft - 12f, tankBottom - tankH * frac), Offset(tankLeft - 2f, tankBottom - tankH * frac), strokeWidth = 2f)
    }
    drawLine(TimerGold, Offset(tankLeft - 12f, tankTop + tankH * (1f - 0.75f)), Offset(tankLeft - 2f, tankTop + tankH * (1f - 0.75f)), strokeWidth = 2f)

    // ---------------- inlet valve Q0.0 (top) ----------------
    val inletX = w * 0.42f
    drawLine(WireGray, Offset(inletX, tankTop - h * 0.10f), Offset(inletX, tankTop - 4f), strokeWidth = 8f)
    drawCircle(
        if (fillOn) NeonGreen else WireGray,
        radius = 13f,
        center = Offset(inletX, tankTop - h * 0.12f),
    )
    drawText(
        measurer,
        "INLET Q0.0 ${if (fillOn) "OPEN" else "CLOSED"}",
        Offset(w * 0.03f, h * 0.005f),
        TextStyle(fontSize = 9.sp, color = if (fillOn) NeonGreen else TextFaint, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )
    if (fillOn) {
        // pouring particles
        for (i in 0..5) {
            val prog = (wavePhase * 0.22f + i * 0.34f) % 1f
            val py = tankTop + prog * (levelY - tankTop).coerceAtLeast(0f)
            drawCircle(Color(0xFF4FC3F7).copy(alpha = 1f - prog * 0.4f), radius = 3.2f, center = Offset(inletX + sin(prog * 6f) * 5f, py))
        }
    }

    // ---------------- drain valve Q0.1 (bottom right) ----------------
    val drainPipeY = tankBottom - tankH * 0.08f
    drawLine(WireGray, Offset(tankRight, drainPipeY), Offset(w * 0.92f, drainPipeY), strokeWidth = 8f)
    drawCircle(if (drainOn) CircuitBlue else WireGray, radius = 12f, center = Offset(w * 0.90f, drainPipeY))
    drawText(
        measurer,
        "DRAIN Q0.1 ${if (drainOn) "OPEN" else "CLOSED"}",
        Offset(w * 0.63f, h * 0.005f),
        TextStyle(fontSize = 9.sp, color = if (drainOn) CircuitBlue else TextFaint, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )
    if (drainOn) {
        for (i in 0..4) {
            val prog = (wavePhase * 0.30f + i * 0.4f) % 1f
            drawCircle(Color(0xFF4FC3F7).copy(alpha = 0.7f), radius = 2.8f, center = Offset(w * 0.92f + prog * w * 0.06f, drainPipeY + prog * 4f))
        }
    }

    // ---------------- high level alarm strobe Q0.2 ----------------
    if (alarmOn) {
        val phase = (wavePhase * 1.6f).roundToInt() % 2 == 0
        val c = if (phase) DestructiveRed else Color.White
        drawCircle(c.copy(alpha = 0.3f), radius = 26f, center = Offset(tankLeft + 20f, tankTop - 14f))
        drawCircle(c, radius = 14f, center = Offset(tankLeft + 20f, tankTop - 14f))
        drawText(
            measurer,
            "ALARM Q0.2",
            Offset(tankLeft + 42f, tankTop - 24f),
            TextStyle(fontSize = 9.sp, color = c, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace),
        )
    }

    drawText(
        measurer,
        "SCENE 2 · WATER TANK LEVEL CONTROL (AI0 0..1000)",
        Offset(w * 0.03f, h * 0.94f),
        TextStyle(fontSize = 9.sp, color = TextFaint, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )
}

private class WaterBar(val left: Float, val right: Float, val top: Float, val bottom: Float)

private fun wave(phase: Float, seed: Int): Float = sin((phase + seed) * 1.7f) * 4f

// ---------------------------------------------------------------------------
// Scene 3: 3-stage traffic light sequencer with timer progress ring
// ---------------------------------------------------------------------------

internal fun DrawScope.drawTraffic(
    snapshot: PlcRuntimeSnapshot,
    phase: Float,
    measurer: TextMeasurer,
) {
    val w = size.width
    val h = size.height

    // housing
    val houseLeft = w * 0.38f
    val houseTop = h * 0.10f
    val houseW = w * 0.24f
    val houseH = h * 0.66f
    drawRoundRect(PanelDark, Offset(houseLeft, houseTop), Size(houseW, houseH), CornerRadius(22f, 22f))
    drawRoundRect(
        WireGray,
        Offset(houseLeft, houseTop),
        Size(houseW, houseH),
        CornerRadius(22f, 22f),
        style = Stroke(width = 4f),
    )

    val lampR = houseW * 0.30f
    val cx = houseLeft + houseW / 2f
    val green = snapshot.outputs.getOrNull(0) ?: false
    val amber = snapshot.outputs.getOrNull(1) ?: false
    val red = snapshot.outputs.getOrNull(2) ?: false
    drawLamp(cx, houseTop + houseH * 0.16f, lampR, NeonGreen, green, "Q0.0")
    drawLamp(cx, houseTop + houseH * 0.50f, lampR, TimerGold, amber, "Q0.1")
    drawLamp(cx, houseTop + houseH * 0.84f, lampR, DestructiveRed, red, "Q0.2")

    // timer progress ring (T0 green phase)
    val t0 = snapshot.timers.getOrNull(0)
    val ringX = w * 0.72f
    val ringY = h * 0.22f
    val ringR = w * 0.11f
    val frac = if (t0 != null && t0.presetMs > 0) (t0.accumulatedMs.toFloat() / t0.presetMs).coerceIn(0f, 1f) else 0f
    drawCircle(ringRColor(0.25f), radius = ringR, center = Offset(ringX, ringY))
    drawArc(
        color = TimerGold,
        startAngle = -90f,
        sweepAngle = 360f * frac,
        useCenter = false,
        topLeft = Offset(ringX - ringR, ringY - ringR),
        size = Size(ringR * 2, ringR * 2),
        style = Stroke(width = 7f, cap = StrokeCap.Round),
    )
    drawText(
        measurer,
        "T0 ${(t0?.accumulatedMs ?: 0)}/${t0?.presetMs ?: 0}ms",
        Offset(ringX - ringR * 1.6f, ringY + ringR + 10f),
        TextStyle(fontSize = 8.5.sp, color = TimerGold, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )

    // twinkle dots for life
    if (green || amber || red) {
        for (i in 0..7) {
            val p = ((phase * 1.5f + i * 0.3f) % 1f)
            val dX = w * (0.86f + p * 0.1f)
            drawCircle(if (red) DestructiveRed else if (amber) TimerGold else NeonGreen, radius = 3f, center = Offset(dX, h * (0.4f + 0.05f * i)))
        }
    }

    drawText(
        measurer,
        "SCENE 3 · TRAFFIC SEQUENCER  T0 GREEN → T1 AMBER → T2 RED",
        Offset(w * 0.03f, h * 0.94f),
        TextStyle(fontSize = 9.sp, color = TextFaint, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )
}

private fun ringRColor(a: Float) = Color(0xFF37474F).copy(alpha = a)

private fun DrawScope.drawLamp(x: Float, y: Float, r: Float, color: Color, on: Boolean, label: String? = null) {
    if (on) {
        drawCircle(color.copy(alpha = 0.28f), radius = r * 1.75f, center = Offset(x, y))
        drawCircle(color, radius = r, center = Offset(x, y))
        drawCircle(Color.White.copy(alpha = 0.5f), radius = r * 0.3f, center = Offset(x - r * 0.3f, y - r * 0.3f))
    } else {
        drawCircle(color.copy(alpha = 0.13f), radius = r, center = Offset(x, y))
        drawCircle(WireGrayDim, radius = r, center = Offset(x, y), style = Stroke(width = 2f))
    }
    if (label != null) {
        // label drawn by caller to keep drawText separate
    }
}
