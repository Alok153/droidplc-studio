package com.droidplc.studio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.model.RunMode

/**
 * Live 6+ channel digital oscilloscope & logic analyzer.
 *
 * Ring buffer of 500 samples (~10 s at the engine's 50 Hz scan):
 *   CH1 I0.0   CH2 I0.1   CH3 Q0.0   CH4 Q0.2   CH5 C0.DN  (digital square waves)
 *   CH6 AI0    CH7 AI1                                (analog 0..1000 waveforms)
 * FREEZE stops the recorder; the timebase chips zoom the visible window.
 */

private const val SCOPE_SAMPLES = 500
private val ScopeHz = 50f

private const val CH_I00 = 0
private const val CH_I01 = 1
private const val CH_Q00 = 2
private const val CH_Q02 = 3
private const val CH_CDN = 4
private val scopeChannelLabels = listOf("CH1 I0.0", "CH2 I0.1", "CH3 Q0.0", "CH4 Q0.2", "CH5 C0.DN")
private val scopeChannelColors = listOf(
    NeonGreen,           // CH1
    CircuitBlue,         // CH2
    TimerGold,           // CH3
    Color(0xFFFF4081),   // CH4 magenta
    Color(0xFFB388FF),   // CH5 violet
)

@Composable
fun OscilloscopeScreen(vm: PlcViewModel) {
    var freeze by remember { mutableStateOf(false) }
    var windowSecs by remember { mutableIntStateOf(10) }
    val dig = remember { Array(5) { FloatArray(SCOPE_SAMPLES) } }
    val ana = remember { Array(2) { IntArray(SCOPE_SAMPLES) } }
    var head by remember { mutableIntStateOf(0) }
    var written by remember { mutableIntStateOf(0) }

    // 50 Hz recorder: one sample per engine scan emission while RUN.
    LaunchedEffect(freeze) {
        if (freeze) return@LaunchedEffect
        vm.snapshot.collect { snap ->
            if (snap.mode != RunMode.RUN) return@collect
            dig[CH_I00][head] = if (snap.inputs.getOrNull(0) == true) 1f else 0f
            dig[CH_I01][head] = if (snap.inputs.getOrNull(1) == true) 1f else 0f
            dig[CH_Q00][head] = if (snap.outputs.getOrNull(0) == true) 1f else 0f
            dig[CH_Q02][head] = if (snap.outputs.getOrNull(2) == true) 1f else 0f
            dig[CH_CDN][head] = if (snap.counters.getOrNull(0)?.done == true) 1f else 0f
            ana[0][head] = snap.ai.getOrNull(0) ?: 0
            ana[1][head] = snap.ai.getOrNull(1) ?: 0
            head = (head + 1) % SCOPE_SAMPLES
            written = (written + 1).coerceAtMost(SCOPE_SAMPLES)
        }
    }

    Column(Modifier.fillMaxSize()) {

        // ---------------- recorder controls ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            ScopeChip(
                if (freeze) "⏸️ FROZEN" else "⏸️ FREEZE",
                active = freeze,
            ) { freeze = !freeze }
            ScopeChip("🧹 CLEAR", active = false) {
                head = 0
                written = 0
            }
            listOf(1 to "1s", 2 to "2s", 5 to "5s", 10 to "10s").forEach { (secs, label) ->
                ScopeChip("🔍 ${label}/div", active = windowSecs == secs) {
                    windowSecs = secs
                }
            }
        }

        // ---------------- scope screen ----------------
        val measurer: TextMeasurer = rememberTextMeasurer()
        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .background(Color(0xFF04120C), RoundedCornerShape(12.dp))
                .border(1.dp, WireGrayDim, RoundedCornerShape(12.dp)),
        ) {
            val w = size.width
            val h = size.height
            val visible = (ScopeHz * windowSecs).toInt().coerceAtMost(SCOPE_SAMPLES)
                .coerceAtMost(written.coerceAtLeast(1))
            val digZoneH = h * 0.60f
            val anaTop = h * 0.66f
            val anaH = h * 0.30f

            // grid: 1 s/div columns
            val divs = visible / ScopeHz
            for (i in 0..10) {
                val gx = w * i / 10f
                drawLine(
                    Color(0xFF10331F).copy(alpha = 0.75f),
                    Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f,
                )
            }
            for (i in 0..8) {
                val gy = h * i / 8f
                drawLine(
                    Color(0xFF10331F).copy(alpha = 0.4f),
                    Offset(0f, gy), Offset(w, gy), strokeWidth = 1f,
                )
            }
            if (written > 0) {
                drawText(
                    measurer,
                    "WINDOW ${"%.1f".format(divs)}s  ·  ${ScopeHz}Hz  ·  ${visible} samples",
                    Offset(10f, h * 0.97f),
                    TextStyle(fontSize = 8.sp, color = TextFaint, fontFamily = FontFamily.Monospace),
                )
            }

            // digital lanes (newest sample at right edge)
            val laneH = digZoneH / 5f
            for (k in 0..4) {
                val laneTop = k * laneH
                val hi = laneTop + laneH * 0.35f
                val lo = laneTop + laneH * 0.92f
                val color = scopeChannelColors[k]
                drawText(
                    measurer,
                    scopeChannelLabels[k],
                    Offset(8f, laneTop + 2f),
                    TextStyle(fontSize = 7.5.sp, color = color.copy(alpha = 0.8f), fontWeight = FontWeight.Bold),
                )
                drawLine(color.copy(alpha = 0.25f), Offset(0f, lo), Offset(w, lo), strokeWidth = 1f)
                if (written > 0) {
                    val lane = Path()
                    var prevLevel = if (dig[k][(head - visible + SCOPE_SAMPLES * 2) % SCOPE_SAMPLES] > 0.5f) hi else lo
                    lane.moveTo(0f, prevLevel)
                    for (i in 1 until visible) {
                        val idx = (head - visible + i + SCOPE_SAMPLES * 2) % SCOPE_SAMPLES
                        val level = if (dig[k][idx] > 0.5f) hi else lo
                        val x = w * i / (visible - 1).coerceAtLeast(1).toFloat()
                        if (level != prevLevel) {
                            lane.lineTo(x, prevLevel)   // hold to the edge
                            lane.lineTo(x, level)       // crisp vertical edge
                            prevLevel = level
                        }
                    }
                    lane.lineTo(w, prevLevel)
                    drawPath(lane, color, style = Stroke(width = 2f))
                    // value readout at the cursor (rightmost = latest)
                    drawText(
                        measurer,
                        if (dig[k][(head + SCOPE_SAMPLES - 1) % SCOPE_SAMPLES] > 0.5f) "1" else "0",
                        Offset(w - 14f, laneTop + 2f),
                        TextStyle(fontSize = 8.sp, color = color, fontWeight = FontWeight.Black),
                    )
                }
            }

            // analog traces (AI0 / AI1 full-swing 0..1000)
            if (written > 0) {
                drawAna(measurer, ana[0], head, written, visible, w, anaTop, anaH, CircuitBlue, "AI0")
                drawAna(measurer, ana[1], head, written, visible, w, anaTop, anaH, TimerGold, "AI1")
            } else {
                drawText(
                    measurer,
                    "PRESS RUN IN THE TOP BAR — RECORDER WAITING FOR SCANS…",
                    Offset(w * 0.2f, h * 0.35f),
                    TextStyle(fontSize = 9.sp, color = TextFaint, fontWeight = FontWeight.Bold),
                )
            }
        }

        // ---------------- cursor readouts ----------------
        ReadoutRow(written, head, dig, ana)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAna(
    measurer: TextMeasurer,
    buf: IntArray,
    head: Int,
    written: Int,
    visible: Int,
    w: Float,
    top: Float,
    height: Float,
    color: Color,
    label: String,
) {
    val path = Path()
    var first = true
    for (i in 0 until visible) {
        val idx = (head - visible + i + SCOPE_SAMPLES * 2) % SCOPE_SAMPLES
        val v = buf[idx].coerceIn(0, 1000)
        val x = w * i / (visible - 1).coerceAtLeast(1).toFloat()
        val y = top + height * (1f - v / 1000f)
        if (first) {
            path.moveTo(x, y)
            first = false
        } else {
            path.lineTo(x, y)
        }
    }
    drawPath(path, color, style = Stroke(width = 3f))
    drawText(
        measurer,
        "$label ${buf[(head + SCOPE_SAMPLES - 1) % SCOPE_SAMPLES]} /1000",
        Offset(8f, top + 2f),
        TextStyle(fontSize = 7.5.sp, color = color, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
    )
}

@Composable
private fun ReadoutRow(
    written: Int,
    head: Int,
    dig: Array<FloatArray>,
    ana: Array<IntArray>,
) {
    val lastDig = { ch: Int -> if (written == 0) false else dig[ch][(head + SCOPE_SAMPLES - 1) % SCOPE_SAMPLES] > 0.5f }
    val lastAna = { ch: Int -> if (written == 0) 0 else ana[ch][(head + SCOPE_SAMPLES - 1) % SCOPE_SAMPLES] }
    Text(
        "CURSOR  ·  I0.0=${b1(lastDig(0))}  I0.1=${b1(lastDig(1))}  Q0.0=${b1(lastDig(2))}  Q0.2=${b1(lastDig(3))}  C0.DN=${b1(lastDig(4))}  ·  AI0=${lastAna(0)}  AI1=${lastAna(1)}",
        fontSize = 8.5.sp,
        color = TextPale,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

private fun b1(v: Boolean) = if (v) "1" else "0"

@Composable
private fun ScopeChip(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.Bold,
        color = if (active) Color(0xFF06130B) else TextFaint,
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) NeonGreen else PanelDarkAlt)
            .border(1.dp, if (active) NeonGreen else WireGrayDim, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
    )
}
