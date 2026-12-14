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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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
import com.droidplc.studio.engine.CounterLive
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.engine.TimerLive
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.OperandKind
import kotlin.math.floor
import kotlin.math.max

/** Workspace tab modes: 4 IEC languages + plant sim + SCADA + oscilloscope + academy + MCU studio.
 *  MCU is appended LAST so persisted ordinal-based tab state stays stable. */
enum class WorkspaceMode { LADDER, FBD, ST, SFC, PLANT, SCADA, SCOPE, LEARN, MCU }

// ---------------------------------------------------------------------------
// Public workspace
// ---------------------------------------------------------------------------

/**
 * Function Block Diagram view of the SAME program the engine runs.
 * Each LadderRung renders as one block-network card:
 *   [input pins] -> ([OR >=1] if branch) -> [AND &] -> [output block]
 * with bezier signal wires that glow while carrying TRUE during RUN.
 * Tap any pin/gate/block to edit via the shared palette — bidirectional sync
 * with the Ladder view is guaranteed because both render the same state.
 */
@Composable
fun FbdWorkspace(
    vm: PlcViewModel,
    program: com.droidplc.studio.model.LadderProgram,
    snapshot: PlcRuntimeSnapshot,
    brand: BrandProfile,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 88.dp),
        ) {
            itemsIndexed(program.rungs, key = { _, r -> r.id }) { idx, rung ->
                FbdNetworkCard(
                    index = idx,
                    rung = rung,
                    brand = brand,
                    snapshot = snapshot,
                    measurer = measurer,
                    onEditTarget = vm::openPalette,
                    onRemoveElement = { target ->
                        when (target) {
                            is EditTarget.MainSlot -> vm.clearMainSlot(target.rungId, target.slotIndex)
                            is EditTarget.ParallelSlot -> vm.commitParallel(target.rungId, null)
                            is EditTarget.OutputSlot -> Unit
                        }
                    },
                    onToggleParallel = { vm.toggleParallelBranch(rung.id) },
                    onAddSlot = {
                        vm.openPalette(
                            EditTarget.MainSlot(
                                rung.id,
                                minOf(rung.mainBranch.size, PlcViewModel.MAX_MAIN_SLOTS - 1),
                            ),
                        )
                    },
                    onRemoveRung = { vm.removeRung(rung.id) },
                )
            }
        }
        ExtendedFloatingActionButton(
            onClick = { vm.addRung() },
            containerColor = NeonGreen,
            contentColor = Color(0xFF06130B),
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
        ) {
            Text("+ BLOCK NETWORK", fontSize = 12.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun FbdNetworkCard(
    index: Int,
    rung: LadderRung,
    brand: BrandProfile,
    snapshot: PlcRuntimeSnapshot,
    measurer: TextMeasurer,
    onEditTarget: (EditTarget) -> Unit,
    onRemoveElement: (EditTarget) -> Unit,
    onToggleParallel: () -> Unit,
    onAddSlot: () -> Unit,
    onRemoveRung: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "NET ${index + 1}. ${rung.comment.ifEmpty { "UNNAMED NETWORK" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp),
                maxLines = 1,
            )
            TextButton(
                onClick = onToggleParallel,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
                Text("+ OR", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CircuitBlue)
            }
            TextButton(
                onClick = onRemoveRung,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) { Text("DEL", fontSize = 9.sp, color = DestructiveRed) }
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            color = PanelDarkAlt,
            shape = RoundedCornerShape(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(fbdCardHeightDp(rung).dp)
                    .pointerInput(rung.id, rung.mainBranch.size, rung.parallelBranch.size) {
                        detectTapGestures(
                            onTap = { offset ->
                                val layout = FbdLayout(
                                    size.width.toFloat(),
                                    density,
                                    rung,
                                )
                                when (layout.hit(offset.x, offset.y)) {
                                    FbdHit.Pin -> {
                                        val i = layout.pinRowAt(offset.y)
                                        if (layout.pinIsBranchRow(i)) {
                                            onEditTarget(EditTarget.ParallelSlot(rung.id))
                                        } else {
                                            onEditTarget(EditTarget.MainSlot(rung.id, i))
                                        }
                                    }

                                    FbdHit.OrGate -> onToggleParallel()
                                    FbdHit.AndGate -> onAddSlot()
                                    FbdHit.Output -> onEditTarget(EditTarget.OutputSlot(rung.id))
                                    null -> Unit
                                }
                            },
                            onLongPress = { offset ->
                                val layout = FbdLayout(
                                    size.width.toFloat(),
                                    density,
                                    rung,
                                )
                                if (layout.hit(offset.x, offset.y) == FbdHit.Pin) {
                                    val i = layout.pinRowAt(offset.y)
                                    if (layout.pinIsBranchRow(i)) {
                                        onRemoveElement(EditTarget.ParallelSlot(rung.id))
                                    } else {
                                        onRemoveElement(EditTarget.MainSlot(rung.id, i))
                                    }
                                }
                            },
                        )
                    },
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val layout = FbdLayout(size.width, density, rung)
                    drawFbdNetwork(layout, measurer, rung, brand, snapshot)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Layout + hit testing (dp math shared with fbdCardHeightDp)
// ---------------------------------------------------------------------------

private enum class FbdHit { Pin, OrGate, AndGate, Output }

private class FbdLayout(val w: Float, val u: Float, val rung: LadderRung) {
    val main = rung.mainBranch
    val branch = rung.parallelBranch.firstOrNull()
    val hasBranch = rung.parallelBranch.isNotEmpty()
    val orUsed = hasBranch && main.isNotEmpty()
    val pinRows: Int = main.size + if (hasBranch) 1 else 0

    val pillH = 24f * u
    val pinX = 12f * u
    val pinTopY = 30f * u
    val pinSpacing = 32f * u

    val pillWMax: Float = run {
        val count = max(pinRows, 1)
        (0 until count).maxOf { pillWidthFor(it) }
    }
    val pinEnd = pinX + pillWMax + 12f * u

    val orL = pinEnd + 8f * u
    val orW = 48f * u
    val andL = if (orUsed) orL + orW + 22f * u else pinEnd + 8f * u
    val andW = 56f * u

    val andInputCount: Int = when {
        main.isEmpty() && hasBranch -> 1
        orUsed -> main.size // [OR-out] + series 1..n
        main.isEmpty() -> 0
        else -> main.size
    }
    val andH = max(44f * u, andInputCount * 16f * u + 12f * u)
    val andCy: Float = if (pinRows > 0) {
        pinTopY + (pinRows - 1) * pinSpacing / 2f + pillH / 2f
    } else {
        52f * u
    }
    val orCy = andCy

    val outH = 56f * u
    val outW = 96f * u
    val outX = w - 12f * u - outW
    val outCy = andCy

    fun pillWidthFor(row: Int): Float {
        val el = elementAt(row) ?: return 58f * u
        val isCompare = el.type == LadderElementType.COMPARE_GT ||
            el.type == LadderElementType.COMPARE_LT
        return (if (isCompare) 82f else 58f) * u
    }

    fun elementAt(row: Int): LadderElement? = if (row < main.size) main.getOrNull(row) else branch

    fun pullRowY(row: Int): Float = pinTopY + row * pinSpacing

    fun pinRowOf(pinIndex: Int): Int = pinIndex

    fun pinIsBranchRow(row: Int): Boolean = hasBranch && row >= main.size

    fun pinRowAt(y: Float): Int {
        if (pinRows == 0) return 0
        return floor((y - pinTopY) / pinSpacing).toInt().coerceIn(0, pinRows - 1)
    }

    fun andInputY(i: Int, n: Int): Float = andCy + (i - (n - 1) / 2.0f) * 16f * u

    fun pinWireStart(row: Int): Pair<Float, Float> {
        val el = elementAt(row)
        val pw = pillWidthFor(row)
        val isNc = el?.type == LadderElementType.NC_CONTACT
        val bubbleOff = if (isNc) 13f * u else 1f * u
        return (pinX + pw + bubbleOff) to pullRowY(row) + pillH / 2f
    }

    fun hit(x: Float, y: Float): FbdHit? {
        if (x >= outX - 12f * u && y >= outCy - outH / 2f - 10f * u) return FbdHit.Output
        if (x <= pinEnd + 2f * u && (pinRows > 0 || y < 100f * u)) return FbdHit.Pin
        if (orUsed && x >= orL - 6f * u && x <= orL + orW + 12f * u && y >= orCy - 32f * u && y <= orCy + 32f * u) {
            return FbdHit.OrGate
        }
        if (x >= andL - 6f * u && x <= andL + andW + 14f * u && y >= andCy - andH / 2f - 6f * u && y <= andCy + andH / 2f + 6f * u) {
            return FbdHit.AndGate
        }
        return null
    }
}

/** Card canvas height in dp — constant order matches [FbdLayout] exactly. */
private fun fbdCardHeightDp(rung: LadderRung): Float {
    val main = rung.mainBranch
    val hasBranch = rung.parallelBranch.isNotEmpty()
    val pinRows = main.size + if (hasBranch) 1 else 0
    val andInputCount = when {
        main.isEmpty() && hasBranch -> 1
        hasBranch && main.isNotEmpty() -> main.size
        main.isEmpty() -> 0
        else -> main.size
    }
    val gateH = max(44f, andInputCount * 16f + 12f)
    val gateCy = if (pinRows > 0) 30f + (pinRows - 1) * 32f / 2f + 12f else 52f
    val pinBottom = if (pinRows > 0) 30f + (pinRows - 1) * 32f + 24f else 0f
    val bottom = max(pinBottom, max(gateCy + gateH / 2f, gateCy + 28f)) + 18f
    return max(bottom, 108f)
}

// ---------------------------------------------------------------------------
// Drawing
// ---------------------------------------------------------------------------

private fun DrawScope.drawFbdNetwork(
    layout: FbdLayout,
    measurer: TextMeasurer,
    rung: LadderRung,
    brand: BrandProfile,
    snapshot: PlcRuntimeSnapshot,
) {
    val u = layout.u
    val live = snapshot.liveRun(rung.id)
    val main = rung.mainBranch
    val branch = rung.parallelBranch.firstOrNull()

    fun pinState(row: Int): Boolean =
        if (layout.pinIsBranchRow(row)) {
            live?.parallelPassing ?: false
        } else {
            live?.cellPassing?.getOrNull(row) ?: false
        }

    val orOut: Boolean = when {
        layout.orUsed -> live?.cellPowerOut?.getOrNull(0) ?: false
        branch != null -> live?.outputPower ?: false
        else -> false
    }
    val andOn = live?.outputPower ?: false
    val outOn = live?.outputEnergized ?: false

    // --- wires first (nodes draw above them) ---------------------------------
    val andStates: MutableList<Boolean> = ArrayList()
    if (layout.orUsed) {
        val p0 = layout.pinWireStart(0)
        signalWire(p0.first, p0.second, layout.orL, layout.orCy - 8f * u, pinState(0))
        val pB = layout.pinWireStart(main.size)
        signalWire(pB.first, pB.second, layout.orL, layout.orCy + 8f * u, pinState(main.size))
        // OR -> AND
        signalWire(layout.orL + layout.orW - 6f * u, layout.orCy, layout.andL, layout.andInputY(0, layout.andInputCount), orOut)
        andStates.add(orOut)
        for (i in 1 until main.size) {
            val ps = layout.pinWireStart(i)
            val on = pinState(i)
            signalWire(ps.first, ps.second, layout.andL, layout.andInputY(i, layout.andInputCount), on)
            andStates.add(on)
        }
    } else if (branch != null) {
        // branch-only network: branch pin straight into AND
        val pB = layout.pinWireStart(0)
        signalWire(pB.first, pB.second, layout.andL, layout.andInputY(0, 1), pinState(0))
        andStates.add(pinState(0))
    } else {
        for (i in 0 until main.size) {
            val ps = layout.pinWireStart(i)
            val on = pinState(i)
            signalWire(ps.first, ps.second, layout.andL, layout.andInputY(i, layout.andInputCount), on)
            andStates.add(on)
        }
    }
    val andInputStates: List<Boolean> = andStates
    signalWire(layout.andL + layout.andW, layout.andCy, layout.outX, layout.outCy, andOn)

    // --- nodes ----------------------------------------------------------------
    val rows = layout.pinRows
    if (rows == 0) {
        drawDashedAddPin(layout, measurer)
    }
    for (row in 0 until rows) {
        val el = layout.elementAt(row) ?: continue
        drawPinPill(layout, measurer, row, el, brand, pinState(row))
    }

    if (layout.orUsed) {
        drawOrGate(layout, measurer, active = orOut)
    }
    drawAndGate(layout, measurer, andInputStates, active = andOn)

    drawOutputBlock(layout, measurer, rung.outputElement, brand, snapshot, outOn)
}

private fun DrawScope.drawPinPill(
    layout: FbdLayout,
    measurer: TextMeasurer,
    row: Int,
    el: LadderElement,
    brand: BrandProfile,
    on: Boolean,
) {
    val u = layout.u
    val pw = layout.pillWidthFor(row)
    val ph = layout.pillH
    val x = layout.pinX
    val y = layout.pullRowY(row)
    val borderColor = if (on) NeonGreen else WireGray

    drawRoundRect(
        color = if (on) NeonGreen.copy(alpha = 0.14f) else PanelDark,
        topLeft = Offset(x, y),
        size = Size(pw, ph),
        cornerRadius = CornerRadius(12f * u, 12f * u),
        style = Stroke(width = if (on) 2.6f else 1.8f),
    )

    val label = if (el.type == LadderElementType.COMPARE_GT || el.type == LadderElementType.COMPARE_LT) {
        compareLabel(el, brand)
    } else if (el.operandKind != OperandKind.BIT) {
        brand.doneBit(el.operandKind, el.bitIndex)
    } else {
        brand.bitLabel(el.location, el.bitIndex)
    }
    drawCenteredFbd(
        measurer,
        label,
        x + pw / 2f,
        y + ph / 2f - 7f * u,
        TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (on) NeonGreen else TextPale, fontFamily = FontFamily.Monospace),
    )

    // IEC negation bubble for NC contacts
    if (el.type == LadderElementType.NC_CONTACT) {
        val cx = x + pw + 6f * u
        val cy = y + ph / 2f
        drawCircle(Color(0xFF0B1210), radius = 6f * u, center = Offset(cx, cy))
        drawCircle(borderColor, radius = 6f * u, center = Offset(cx, cy), style = Stroke(width = 2f))
    }
}

private fun DrawScope.drawDashedAddPin(
    layout: FbdLayout,
    measurer: TextMeasurer,
) {
    val u = layout.u
    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
    val ph = layout.pillH
    val y = layout.pullRowY(0)
    drawRoundRect(
        TextFaint.copy(alpha = 0.4f),
        topLeft = Offset(layout.pinX, y),
        size = Size(58f * u, ph),
        cornerRadius = CornerRadius(12f * u, 12f * u),
        style = Stroke(width = 2f, pathEffect = dash),
    )
    drawCenteredFbd(
        measurer,
        "+ INPUT",
        layout.pinX + 29f * u,
        y + ph / 2f - 7f * u,
        TextStyle(fontSize = 9.sp, fontWeight = FontWeight.Bold, color = TextFaint),
    )
}

// IEC gate blocks -------------------------------------------------------------

private fun DrawScope.drawOrGate(
    layout: FbdLayout,
    measurer: TextMeasurer,
    active: Boolean,
) {
    val l = layout.orL
    val t = layout.orCy - layout.andH * 0.33f
    val hG = layout.andH * 0.66f
    val wG = layout.orW
    val path = Path().apply {
        moveTo(l, t)
        cubicTo(l + wG * 0.55f, t + hG * 0.22f, l + wG * 0.55f, t + hG * 0.78f, l, t + hG)
        quadraticBezierTo(l + wG * 0.5f, t + hG, l + wG, t + hG / 2f)
        quadraticBezierTo(l + wG * 0.5f, t, l, t)
        close()
    }
    drawGate(path, measurer, active, "\u22651", l + wG * 0.5f, layout.orCy)
}

private fun DrawScope.drawAndGate(
    layout: FbdLayout,
    measurer: TextMeasurer,
    inputStates: List<Boolean>,
    active: Boolean,
) {
    val u = layout.u
    val l = layout.andL
    val cy = layout.andCy
    val half = layout.andH / 2f
    val r = half
    val wG = layout.andW
    val path = Path().apply {
        moveTo(l, cy - half)
        lineTo(l + wG - r, cy - half)
        arcTo(
            Rect(l + wG - r, cy - half, l + wG - r + 2f * r, cy + half),
            startAngleDegrees = -90f,
            sweepAngleDegrees = 180f,
            forceMoveTo = false,
        )
        lineTo(l, cy + half)
        close()
    }
    drawGate(path, measurer, active, "&", l + wG * 0.42f, cy)
    for (i in inputStates.indices) {
        drawCircle(
            if (inputStates[i]) NeonGreen else WireGray,
            radius = 3f * u,
            center = Offset(l, layout.andInputY(i, inputStates.size)),
            style = Fill,
        )
    }
}

private fun DrawScope.drawGate(
    path: Path,
    measurer: TextMeasurer,
    active: Boolean,
    label: String,
    labelCx: Float,
    labelCy: Float,
) {
    if (active) {
        drawPath(path, NeonGreen.copy(alpha = 0.15f), style = Fill)
    }
    drawPath(
        path,
        if (active) NeonGreen else WireGray,
        style = Stroke(width = if (active) 3f else 2.2f),
    )
    drawCenteredFbd(
        measurer,
        label,
        labelCx,
        labelCy - 7f,
        TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Black, color = if (active) NeonGreen else TextPale),
    )
}

// Bezier signal wires ----------------------------------------------------------

private fun DrawScope.signalWire(x0: Float, y0: Float, x1: Float, y1: Float, on: Boolean) {
    val dx = ((x1 - x0) * 0.45f).coerceIn(30f, 60f)
    val path = Path().apply {
        moveTo(x0, y0)
        cubicTo(x0 + dx, y0, x1 - dx, y1, x1, y1)
    }
    if (on) {
        drawPath(path, NeonGreen.copy(alpha = 0.18f), style = Stroke(width = 9f, cap = StrokeCap.Round))
        drawPath(path, NeonGreen, style = Stroke(width = 3f, cap = StrokeCap.Round))
    } else {
        drawPath(path, WireGrayDim, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
    }
}

// Output / function block -------------------------------------------------------

private fun DrawScope.drawOutputBlock(
    layout: FbdLayout,
    measurer: TextMeasurer,
    out: LadderOutputElement,
    brand: BrandProfile,
    snapshot: PlcRuntimeSnapshot,
    outOn: Boolean,
) {
    val u = layout.u
    val w = layout.outW
    val h = layout.outH
    val x = layout.outX
    val y = layout.outCy - h / 2f

    var title: String
    var sub: String? = null
    var barFraction = -1f
    var doneGlow = false
    var borderColor: Color
    when (out.type) {
        LadderOutputType.COIL -> {
            title = "= ${brand.bitLabel(out.location, out.bitIndex)}"
            sub = out.description.ifEmpty { null }
            borderColor = if (outOn) NeonGreen else WireGray
        }

        LadderOutputType.SET_COIL -> {
            title = "SR ${brand.bitLabel(out.location, out.bitIndex)}"
            sub = out.description.ifEmpty { null }
            borderColor = if (outOn) NeonGreen else WireGray
        }

        LadderOutputType.RESET_COIL -> {
            title = "RS ${brand.bitLabel(out.location, out.bitIndex)}"
            sub = out.description.ifEmpty { null }
            borderColor = if (outOn) NeonGreen else WireGray
        }

        LadderOutputType.TON_TIMER -> {
            val t = snapshot.timers.getOrNull(out.timerIndex) ?: TimerLive(out.timerIndex, presetMs = out.presetMs)
            doneGlow = t.done
            title = "TON ${brand.timer(out.timerIndex)}"
            sub = "ET ${t.accumulatedMs}/PT ${out.presetMs}ms"
            barFraction = t.accumulatedMs.coerceAtMost(out.presetMs).toFloat() / out.presetMs.coerceAtLeast(1).toFloat()
            borderColor = when {
                t.done -> NeonGreen
                t.inState -> TimerGold
                else -> WireGray
            }
        }

        LadderOutputType.TOF_TIMER -> {
            val t = snapshot.timers.getOrNull(out.timerIndex) ?: TimerLive(out.timerIndex, presetMs = out.presetMs)
            doneGlow = t.done
            title = "TOF ${brand.timer(out.timerIndex)}"
            sub = "ET ${t.accumulatedMs}/PT ${out.presetMs}ms"
            barFraction = t.accumulatedMs.coerceAtMost(out.presetMs).toFloat() / out.presetMs.coerceAtLeast(1).toFloat()
            borderColor = when {
                t.done -> NeonGreen
                t.inState -> TimerGold
                else -> WireGray
            }
        }

        LadderOutputType.CTU_COUNTER -> {
            val c = snapshot.counters.getOrNull(out.counterIndex)
            doneGlow = c?.done ?: false
            title = "CTU ${brand.counter(out.counterIndex)}"
            sub = "CV ${c?.currentValue ?: 0}/${out.presetCount}"
            barFraction = (c?.currentValue ?: 0).toFloat() / out.presetCount.coerceAtLeast(1).toFloat()
            borderColor = if (c?.done == true) NeonGreen else WireGray
        }

        LadderOutputType.RES_COUNTER -> {
            title = "RES " + (if (out.resetIsTimer) brand.timer(out.resetIndex) else brand.counter(out.resetIndex))
            sub = out.description.ifEmpty { null }
            borderColor = if (outOn) NeonGreen else WireGray
        }
    }

    val border = if (doneGlow) NeonGreen else borderColor
    drawRoundRect(
        if (outOn && (out.type == LadderOutputType.COIL || out.type == LadderOutputType.SET_COIL)) {
            NeonGreen.copy(alpha = 0.14f)
        } else {
            PanelDark
        },
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(10f * u, 10f * u),
        style = Fill,
    )
    drawRoundRect(
        border,
        topLeft = Offset(x, y),
        size = Size(w, h),
        cornerRadius = CornerRadius(10f * u, 10f * u),
        style = Stroke(width = if (outOn || doneGlow) 3f else 2.2f),
    )
    drawCenteredFbd(
        measurer,
        title,
        x + w / 2f,
        y + 7f * u,
        TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Black, color = border, fontFamily = FontFamily.Monospace),
    )
    sub?.let {
        drawCenteredFbd(
            measurer,
            it,
            x + w / 2f,
            y + 22f * u,
            TextStyle(fontSize = 8.sp, color = TextPale, fontFamily = FontFamily.Monospace),
        )
    }
    if (barFraction >= 0f) {
        val barLeft = x + 10f * u
        val barW = w - 20f * u
        drawRoundRect(WireGrayDim, Offset(barLeft, y + h - 16f * u), Size(barW, 6f * u), CornerRadius(3f, 3f), style = Fill)
        if (barFraction > 0f) {
            drawRoundRect(
                if (doneGlow) NeonGreen else TimerGold,
                Offset(barLeft, y + h - 16f * u),
                Size(barW * barFraction.coerceIn(0f, 1f), 6f * u),
                CornerRadius(3f, 3f),
                style = Fill,
            )
        }
    }
}

private fun DrawScope.drawCenteredFbd(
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
