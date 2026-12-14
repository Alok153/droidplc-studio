package com.droidplc.studio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.BrandProfile
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.engine.TimerLive
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.OperandKind
import com.droidplc.studio.model.RunMode
import kotlin.math.floor
import kotlin.math.min

/**
 * One rung: fixed header + ladder canvas (tap to edit, long-press to clear).
 *
 * Canvas layout (dp, scaled by u = canvasPxHeight / 150):
 *   y 2   : description label above the top (main) wire
 *   y 14  : address label above the top wire
 *   y 46  : MAIN horizontal power wire (top wire, per IEC 61131-3)
 *   y 104 : PARALLEL OR branch hanging BELOW the main wire (58 dp clearance)
 *   y 118/130 : branch description / address labels (below the branch)
 */
@Composable
fun LadderRungView(
    rung: LadderRung,
    index: Int,
    brand: BrandProfile,
    snapshot: PlcRuntimeSnapshot,
    onEditTarget: (EditTarget) -> Unit,
    onRemoveElement: (EditTarget) -> Unit,
    onToggleParallel: () -> Unit,
    onRename: () -> Unit,
    onRemoveRung: () -> Unit,
) {
    val running = snapshot.mode == RunMode.RUN
    val live = snapshot.liveRun(rung.id)
    val measurer = rememberTextMeasurer()

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${index + 1}. ${rung.comment.ifEmpty { "UNNAMED RUNG" }}",
                style = MaterialTheme.typography.labelSmall,
                color = TextPale,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp),
                maxLines = 1,
            )
            TextButton(
                onClick = onRename,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            ) { Text("NAME", fontSize = 9.sp, color = TextFaint) }
            TextButton(
                onClick = onToggleParallel,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            ) {
                Text(
                    if (rung.parallelBranch.isEmpty()) "+ OR" else "- OR",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (rung.parallelBranch.isEmpty()) CircuitBlue else AmberStatus,
                )
            }
            TextButton(
                onClick = onRemoveRung,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
            ) { Text("DEL", fontSize = 9.sp, color = DestructiveRed) }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(CANVAS_HEIGHT_DP.dp)
                .pointerInput(rung.id, rung.mainBranch.size, rung.parallelBranch.size) {
                    detectTapGestures(
                        onTap = { offset ->
                            val geom = LadderGeometry(size.width.toFloat(), size.height.toFloat())
                            if (geom.inBranchHit(offset.x, offset.y) && rung.parallelBranch.isNotEmpty()) {
                                onEditTarget(EditTarget.ParallelSlot(rung.id))
                            } else {
                                when (val slot = geom.hitSlot(offset.x, rung.mainBranch.size)) {
                                    null -> Unit
                                    -1 -> onEditTarget(EditTarget.OutputSlot(rung.id))
                                    else -> onEditTarget(EditTarget.MainSlot(rung.id, slot))
                                }
                            }
                        },
                        onLongPress = { offset ->
                            val geom = LadderGeometry(size.width.toFloat(), size.height.toFloat())
                            if (geom.inBranchHit(offset.x, offset.y) && rung.parallelBranch.isNotEmpty()) {
                                onRemoveElement(EditTarget.ParallelSlot(rung.id))
                            } else {
                                when (val slot = geom.hitSlot(offset.x, rung.mainBranch.size)) {
                                    null, -1 -> Unit
                                    else -> onRemoveElement(EditTarget.MainSlot(rung.id, slot))
                                }
                            }
                        },
                    )
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val geom = LadderGeometry(size.width, size.height)
                drawLadder(geom, measurer, rung, brand, snapshot, live, running)
            }
        }
    }
}

const val CANVAS_HEIGHT_DP = 150

// ---------------------------------------------------------------------------
// Geometry shared by the drawing pass and tap hit-testing.
// ---------------------------------------------------------------------------

private class LadderGeometry(val w: Float, val h: Float) {
    /** px per dp (canvas is 150 dp tall). */
    val u = h / 150f

    val railX = 18f * u                      // left rail, 16 dp clear of the edge
    val railRightX = w - 24f * u             // right rail, 16 dp clear of the edge
    private val margin = 14f * u
    private val usable = railRightX - railX - margin * 2
    private val outW = maxOf(usable * 0.34f, 64f * u).coerceAtMost(usable * 0.5f)
    val slotW = maxOf((usable - outW) / MAIN_SLOTS, 38f * u)
    val outAreaStartX = railX + margin + slotW * MAIN_SLOTS
    val outputCenterX = outAreaStartX + outW / 2f

    val midY = 46f * u                       // main (top) wire
    val branchY = 104f * u                   // parallel branch BELOW the wire
    val topDescY = 2f * u                    // main labels sit ABOVE the wire
    val topAddrY = 14f * u
    /** Address Y for timer/counter/RES boxes: 16 dp gap below the single tag line. */
    val fxAddrY = 18f * u
    val branchDescY = 118f * u               // branch labels sit BELOW the branch
    val branchAddrY = 130f * u

    fun slotCenter(index: Int): Float = railX + margin + slotW * (index + 0.5f)

    fun wireStartX(): Float = railX + 4f * u

    /** Tap -> series slot index, or -1 for the output area, or null (dead zone). */
    fun hitSlot(x: Float, mainSize: Int): Int? {
        if (x >= outAreaStartX) return -1
        val idx = floor((x - (railX + margin)) / slotW).toInt().coerceIn(0, MAIN_SLOTS - 1)
        return when {
            idx < mainSize -> idx
            idx == mainSize && mainSize < MAIN_SLOTS -> idx
            else -> null
        }
    }

    /** Branch hangs below the main wire now. */
    fun inBranchHit(x: Float, y: Float): Boolean =
        x in (slotCenter(0) - slotW * 0.55f)..(slotCenter(0) + slotW * 0.55f) &&
            y >= midY + 28f * u

    companion object {
        const val MAIN_SLOTS = 4
    }
}

// ---------------------------------------------------------------------------
// Full ladder drawing
// ---------------------------------------------------------------------------

private fun DrawScope.drawLadder(
    geom: LadderGeometry,
    measurer: TextMeasurer,
    rung: LadderRung,
    brand: BrandProfile,
    snapshot: PlcRuntimeSnapshot,
    live: com.droidplc.studio.engine.LiveRun?,
    running: Boolean,
) {
    val u = geom.u
    val railColor = if (running) NeonGreen else WireGrayDim
    drawLine(railColor, Offset(geom.railX, 0f), Offset(geom.railX, size.height), 5f * u, StrokeCap.Square)
    drawLine(railColor, Offset(geom.railRightX, 0f), Offset(geom.railRightX, size.height), 5f * u, StrokeCap.Square)

    val main = rung.mainBranch
    val branch = rung.parallelBranch.firstOrNull()

    fun halfOf(el: LadderElement): Float = when (el.type) {
        LadderElementType.NO_CONTACT, LadderElementType.NC_CONTACT -> 13f * u
        else -> min(geom.slotW * 0.31f, 44f * u)
    }

    // Series cells + wires ------------------------------------------------------
    for (i in main.indices) {
        val el = main[i]
        val cx = geom.slotCenter(i)
        val half = halfOf(el)
        val powerIn = live?.cellPowerIn?.getOrNull(i) ?: false
        val active = powerIn && (live?.cellPassing?.getOrNull(i) ?: false)

        if (i > 0) {
            val prevHalf = halfOf(main[i - 1])
            powerWire(
                Offset(geom.slotCenter(i - 1) + prevHalf, geom.midY),
                Offset(cx - half, geom.midY),
                powerIn,
            )
        }

        when (el.type) {
            LadderElementType.NO_CONTACT -> drawContact(geom, cx - half, geom.midY, half, nc = false, energized = active)
            LadderElementType.NC_CONTACT -> drawContact(geom, cx - half, geom.midY, half, nc = true, energized = active)
            else -> drawCompareBox(geom, measurer, cx, geom.midY, half, el, brand, energized = active)
        }

        drawElementLabels(geom, measurer, cx, el, brand)

        val powerOut = live?.cellPowerOut?.getOrNull(i) ?: false
        val toX = if (i == main.size - 1) {
            geom.outputCenterX - outputHalfOf(rung.outputElement, geom)
        } else {
            geom.slotCenter(i + 1) - halfOf(main[i + 1])
        }
        powerWire(Offset(cx + half, geom.midY), Offset(toX, geom.midY), powerOut)
    }

    // Entrance wire rail -> first cell ------------------------------------------
    if (main.isNotEmpty()) {
        powerWire(
            Offset(geom.wireStartX(), geom.midY),
            Offset(geom.slotCenter(0) - 13f * u, geom.midY),
            live?.cellPowerIn?.getOrNull(0) ?: false,
        )
    }

    // Parallel (seal-in) branch BELOW the main wire, over slot 0 -------------------
    if (branch != null) {
        val leftX = geom.slotCenter(0) - geom.slotW * 0.34f
        val rightX = geom.slotCenter(0) + geom.slotW * 0.34f
        val branchIn = live?.cellPowerIn?.getOrNull(0) ?: false
        val branchPass = live?.parallelPassing ?: false
        val merged = live?.cellPowerOut?.getOrNull(0) ?: false

        // feed the rail into the branch node when there is no series cell above it
        if (main.isEmpty()) {
            powerWire(Offset(geom.wireStartX(), geom.midY), Offset(leftX, geom.midY), branchIn)
        }
        powerWire(Offset(leftX, geom.midY), Offset(leftX, geom.branchY), branchIn)        // down
        powerWire(Offset(leftX, geom.branchY), Offset(rightX, geom.branchY), branchIn)    // across
        if (branch.type == LadderElementType.COMPARE_GT || branch.type == LadderElementType.COMPARE_LT) {
            drawCompareBox(geom, measurer, geom.slotCenter(0), geom.branchY, min(geom.slotW * 0.31f, 44f * u), branch, brand, energized = branchIn && branchPass)
        } else {
            drawContact(geom, geom.slotCenter(0) - 12f * u, geom.branchY, 12f * u, nc = branch.type == LadderElementType.NC_CONTACT, energized = branchIn && branchPass)
        }
        powerWire(Offset(rightX, geom.branchY), Offset(rightX, geom.midY), merged)        // up

        // branch labels hang below the branch — clear of the main-row labels
        if (branch.description.isNotEmpty()) {
            drawCentered(measurer, branch.description, geom.slotCenter(0), geom.branchDescY, TextStyle(fontSize = 8.sp, color = TextFaint, fontWeight = FontWeight.Bold))
        }
        drawCentered(
            measurer,
            if (branch.type == LadderElementType.COMPARE_GT || branch.type == LadderElementType.COMPARE_LT) {
                compareLabel(branch, brand)
            } else {
                addressOf(branch, brand)
            },
            geom.slotCenter(0),
            geom.branchAddrY,
            TextStyle(fontSize = 9.5.sp, color = CircuitBlue, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
        )
    }

    // Placeholder "+ ADD" slots ---------------------------------------------------
    for (i in main.size until LadderGeometry.MAIN_SLOTS) {
        if (main.isEmpty() && branch != null && i == 0) continue
        drawAddSlot(geom, measurer, geom.slotCenter(i), geom.midY, geom.slotW)
    }

    // Output side -----------------------------------------------------------------
    val out = rung.outputElement
    val outHalf = outputHalfOf(out, geom)
    val outputPower = live?.outputPower ?: false
    val outEnergized = live?.outputEnergized ?: false

    val entranceFromX: Float = when {
        main.isNotEmpty() -> geom.slotCenter(main.size - 1) + halfOf(main.last())
        branch != null -> geom.slotCenter(0) + geom.slotW * 0.34f
        else -> geom.wireStartX()
    }
    powerWire(
        Offset(entranceFromX, geom.midY),
        Offset(geom.outputCenterX - outHalf, geom.midY),
        outputPower,
    )

    when (out.type) {
        LadderOutputType.COIL, LadderOutputType.SET_COIL, LadderOutputType.RESET_COIL ->
            drawCoil(measurer, geom.outputCenterX, geom.midY, outHalf, out, outEnergized)

        LadderOutputType.TON_TIMER, LadderOutputType.TOF_TIMER -> {
            val t = snapshot.timers.getOrNull(out.timerIndex) ?: TimerLive(out.timerIndex, presetMs = out.presetMs)
            val fraction = t.accumulatedMs.coerceAtMost(out.presetMs).toFloat() / out.presetMs.coerceAtLeast(1).toFloat()
            drawTimerBox(measurer, geom, geom.outputCenterX, geom.midY, outHalf, out, t, fraction)
        }

        LadderOutputType.CTU_COUNTER -> {
            val c = snapshot.counters.getOrNull(out.counterIndex)
            val cur = c?.currentValue ?: 0
            val frac = cur.toFloat() / out.presetCount.coerceAtLeast(1).toFloat()
            drawCounterBox(measurer, geom, geom.outputCenterX, geom.midY, outHalf, out, cur, c?.done ?: false, frac)
        }

        LadderOutputType.RES_COUNTER ->
            drawResBox(measurer, geom, geom.outputCenterX, geom.midY, outHalf, out, outputPower)
    }

    // Output labels ABOVE the wire, clamped inside the screen.
    // Timer/counter/RES boxes get exactly ONE single-line tag above their address
    // (16 dp gap above the address text) so two strings never share a Y coordinate.
    val fxBox = out.type == LadderOutputType.TON_TIMER || out.type == LadderOutputType.TOF_TIMER ||
        out.type == LadderOutputType.CTU_COUNTER || out.type == LadderOutputType.RES_COUNTER
    if (out.description.isNotEmpty()) {
        drawCentered(measurer, out.description, geom.outputCenterX, geom.topDescY, TextStyle(fontSize = 8.sp, color = TextFaint, fontWeight = FontWeight.Bold))
    }
    if (fxBox) {
        drawCentered(measurer, outAddress(out, brand), geom.outputCenterX, geom.fxAddrY, TextStyle(fontSize = 9.5.sp, color = TimerGold, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace))
    } else {
        drawCentered(measurer, outAddress(out, brand), geom.outputCenterX, geom.topAddrY, TextStyle(fontSize = 9.5.sp, color = TimerGold, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace))
    }
}

// ---------------------------------------------------------------------------
// Element labels (description + address) ABOVE the main wire
// ---------------------------------------------------------------------------

private fun DrawScope.drawElementLabels(
    geom: LadderGeometry,
    measurer: TextMeasurer,
    cx: Float,
    el: LadderElement,
    brand: BrandProfile,
) {
    if (el.description.isNotEmpty()) {
        drawCentered(
            measurer,
            el.description,
            cx,
            geom.topDescY,
            TextStyle(fontSize = 8.sp, color = TextFaint, fontWeight = FontWeight.Bold),
        )
    }
    val addr = addressOf(el, brand)
    if (addr.isNotEmpty()) {
        drawCentered(
            measurer,
            addr,
            cx,
            geom.topAddrY,
            TextStyle(fontSize = 9.5.sp, color = CircuitBlue, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
        )
    }
}

// ---------------------------------------------------------------------------
// Wire drawing
// ---------------------------------------------------------------------------

private fun DrawScope.powerWire(start: Offset, end: Offset, energized: Boolean) {
    if (energized) {
        drawLine(
            NeonGreen.copy(alpha = 0.20f),
            start,
            end,
            strokeWidth = 11f,
            cap = StrokeCap.Round,
        )
        drawLine(NeonGreen, start, end, strokeWidth = 3.4f, cap = StrokeCap.Round)
    } else {
        drawLine(WireGrayDim, start, end, strokeWidth = 2.4f, cap = StrokeCap.Round)
    }
}

// ---------------------------------------------------------------------------
// Contact / compare / placeholders
// ---------------------------------------------------------------------------

private fun DrawScope.drawContact(
    geom: LadderGeometry,
    x: Float, // left contact bar x
    cy: Float,
    half: Float,
    nc: Boolean,
    energized: Boolean,
) {
    val u = geom.u
    val color = if (energized) NeonGreen else WireGray
    val stroke = if (energized) 3.6f else 2.8f
    val barH = 15f * u
    drawLine(color, Offset(x, cy - barH), Offset(x, cy + barH), stroke)
    drawLine(color, Offset(x + half * 2, cy - barH), Offset(x + half * 2, cy + barH), stroke)
    if (nc) {
        drawLine(color, Offset(x + 4f * u, cy + barH - 4f * u), Offset(x + half * 2 - 4f * u, cy - barH + 4f * u), stroke)
    }
}

private fun DrawScope.drawCompareBox(
    geom: LadderGeometry,
    measurer: TextMeasurer,
    cx: Float,
    cy: Float,
    half: Float,
    el: LadderElement,
    brand: BrandProfile,
    energized: Boolean,
) {
    val u = geom.u
    val color = if (energized) NeonGreen else WireGray
    drawRoundRect(
        color = color,
        topLeft = Offset(cx - half, cy - 20f * u),
        size = Size(half * 2, 40f * u),
        cornerRadius = CornerRadius(6f * u, 6f * u),
        style = if (energized) Stroke(width = 3f) else Stroke(width = 2.2f),
    )
    val text = compareLabel(el, brand)
    drawCentered(measurer, text, cx, cy - 8f * u, TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = color, fontFamily = FontFamily.Monospace))
}

private fun DrawScope.drawAddSlot(
    geom: LadderGeometry,
    measurer: TextMeasurer,
    cx: Float,
    cy: Float,
    slotW: Float,
) {
    val u = geom.u
    val dash = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))
    drawRoundRect(
        color = TextFaint.copy(alpha = 0.35f),
        topLeft = Offset(cx - slotW * 0.34f, cy - 22f * u),
        size = Size(slotW * 0.68f, 44f * u),
        cornerRadius = CornerRadius(9f, 9f),
        style = Stroke(width = 2f, pathEffect = dash),
    )
    drawCentered(
        measurer,
        "+ ADD",
        cx,
        cy - 8f * u,
        TextStyle(fontSize = 10.sp, color = TextFaint.copy(alpha = 0.8f), fontWeight = FontWeight.Bold),
    )
}

// ---------------------------------------------------------------------------
// Output symbols
// ---------------------------------------------------------------------------

private fun outputHalfOf(out: com.droidplc.studio.model.LadderOutputElement, geom: LadderGeometry): Float =
    when (out.type) {
        LadderOutputType.COIL, LadderOutputType.SET_COIL, LadderOutputType.RESET_COIL -> 16f * geom.u
        LadderOutputType.RES_COUNTER -> 22f * geom.u
        else -> ((geom.railRightX - 8f * geom.u - geom.outAreaStartX) / 2f).coerceIn(42f * geom.u, 120f * geom.u)
    }

private fun DrawScope.drawCoil(
    measurer: TextMeasurer,
    cx: Float,
    cy: Float,
    half: Float,
    out: com.droidplc.studio.model.LadderOutputElement,
    energized: Boolean,
) {
    val color = if (energized) NeonGreen else WireGray
    if (energized) {
        drawCircle(NeonGreen.copy(alpha = 0.16f), radius = half * 1.8f, center = Offset(cx, cy))
    }
    val r = 13f
    drawArc(
        color = color,
        startAngle = 100f,
        sweepAngle = 160f,
        useCenter = false,
        topLeft = Offset(cx - r - 3f, cy - r),
        size = Size(r * 2, r * 2),
        style = Stroke(width = 3.4f),
    )
    drawArc(
        color = color,
        startAngle = 280f,
        sweepAngle = 160f,
        useCenter = false,
        topLeft = Offset(cx - r + 3f, cy - r),
        size = Size(r * 2, r * 2),
        style = Stroke(width = 3.4f),
    )
    val letter = when (out.type) {
        LadderOutputType.SET_COIL -> "S"
        LadderOutputType.RESET_COIL -> "R"
        else -> ""
    }
    if (letter.isNotEmpty()) {
        drawCentered(measurer, letter, cx, cy - 5f, TextStyle(fontSize = 10.sp, color = color, fontWeight = FontWeight.Black))
    }
}

private fun DrawScope.drawTimerBox(
    measurer: TextMeasurer,
    geom: LadderGeometry,
    cx: Float,
    cy: Float,
    half: Float,
    out: com.droidplc.studio.model.LadderOutputElement,
    t: TimerLive,
    fraction: Float,
) {
    val u = geom.u
    val w = half * 2
    val left = cx - half
    val top = cy - 12f * u
    val active = t.inState || t.done
    val border = when {
        t.done -> NeonGreen
        active -> TimerGold
        else -> WireGray
    }
    drawRoundRect(border, Offset(left, top), Size(w, 44f * u), CornerRadius(8f, 8f), style = Stroke(width = if (active) 3.2f else 2.2f))
    val kind = if (out.type == LadderOutputType.TON_TIMER) "TON" else "TOF"
    drawCentered(measurer, "$kind T${out.timerIndex}  ${out.presetMs}ms", cx, top + 5f * u, TextStyle(fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = border, fontFamily = FontFamily.Monospace))
    // live progress bar: accumulated / preset
    val barLeft = left + 8f * u
    val barW = w - 16f * u
    drawRoundRect(WireGrayDim, Offset(barLeft, top + 24f * u), Size(barW, 7f * u), CornerRadius(3f, 3f), style = Fill)
    if (fraction > 0f) {
        drawRoundRect(if (t.done) NeonGreen else TimerGold, Offset(barLeft, top + 24f * u), Size(barW * fraction.coerceIn(0f, 1f), 7f * u), CornerRadius(3f, 3f), style = Fill)
    }
}

private fun DrawScope.drawCounterBox(
    measurer: TextMeasurer,
    geom: LadderGeometry,
    cx: Float,
    cy: Float,
    half: Float,
    out: com.droidplc.studio.model.LadderOutputElement,
    current: Int,
    done: Boolean,
    fraction: Float,
) {
    val u = geom.u
    val w = half * 2
    val left = cx - half
    val top = cy - 12f * u
    val border = if (done) NeonGreen else WireGray
    drawRoundRect(border, Offset(left, top), Size(w, 44f * u), CornerRadius(8f, 8f), style = Stroke(width = if (done) 3.2f else 2.2f))
    drawCentered(measurer, "CTU C${out.counterIndex}  $current / ${out.presetCount}", cx, top + 5f * u, TextStyle(fontSize = 9.5.sp, fontWeight = FontWeight.Bold, color = border, fontFamily = FontFamily.Monospace))
    val barLeft = left + 8f * u
    val barW = w - 16f * u
    drawRoundRect(WireGrayDim, Offset(barLeft, top + 24f * u), Size(barW, 7f * u), CornerRadius(3f, 3f), style = Fill)
    if (fraction > 0f) {
        drawRoundRect(if (done) NeonGreen else CircuitBlue, Offset(barLeft, top + 24f * u), Size(barW * fraction.coerceIn(0f, 1f), 7f * u), CornerRadius(3f, 3f), style = Fill)
    }
}

private fun DrawScope.drawResBox(
    measurer: TextMeasurer,
    geom: LadderGeometry,
    cx: Float,
    cy: Float,
    half: Float,
    out: com.droidplc.studio.model.LadderOutputElement,
    energized: Boolean,
) {
    val u = geom.u
    val color = if (energized) NeonGreen else WireGray
    drawRoundRect(color, Offset(cx - half, cy - 12f * u), Size(half * 2, 24f * u), CornerRadius(5f, 5f), style = Stroke(width = if (energized) 3f else 2.2f))
    val target = if (out.resetIsTimer) "T${out.resetIndex}" else "C${out.resetIndex}"
    drawCentered(measurer, "RES $target", cx, cy - 7f * u, TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = color, fontFamily = FontFamily.Monospace))
}

// ---------------------------------------------------------------------------
// Text helpers (all labels are clamped inside the visible canvas width)
// ---------------------------------------------------------------------------

private fun DrawScope.drawCentered(
    measurer: TextMeasurer,
    text: String,
    cx: Float,
    topY: Float,
    style: TextStyle,
) {
    if (text.isEmpty()) return
    val result = measurer.measure(AnnotatedString(text), style)
    val wpx = result.size.width.toFloat()
    val maxLeft = (size.width - wpx - 2f).coerceAtLeast(2f)
    val left = (cx - wpx / 2f).coerceIn(2f, maxLeft)
    drawText(result, color = style.color, topLeft = Offset(left, topY))
}

internal fun compareLabel(el: LadderElement, brand: BrandProfile): String =
    "${brand.analogInput(el.aiChannel)}${if (el.type == LadderElementType.COMPARE_GT) ">" else "<"}${el.compareConstant}"

private fun addressOf(el: LadderElement, brand: BrandProfile): String = when {
    el.type == LadderElementType.COMPARE_GT || el.type == LadderElementType.COMPARE_LT -> ""
    el.operandKind == OperandKind.BIT -> brand.bitLabel(el.location, el.bitIndex)
    else -> brand.doneBit(el.operandKind, el.bitIndex)
}

private fun outAddress(out: com.droidplc.studio.model.LadderOutputElement, brand: BrandProfile): String =
    when (out.type) {
        LadderOutputType.COIL, LadderOutputType.SET_COIL, LadderOutputType.RESET_COIL ->
            brand.bitLabel(out.location, out.bitIndex)
        LadderOutputType.TON_TIMER, LadderOutputType.TOF_TIMER -> brand.timer(out.timerIndex)
        LadderOutputType.CTU_COUNTER -> brand.counter(out.counterIndex)
        LadderOutputType.RES_COUNTER ->
            if (out.resetIsTimer) brand.timer(out.resetIndex) else brand.counter(out.resetIndex)
    }
