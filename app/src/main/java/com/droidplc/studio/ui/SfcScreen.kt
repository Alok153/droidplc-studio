package com.droidplc.studio.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.LiveRun
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind
import com.droidplc.studio.st.StGenerator

/**
 * Sequential Function Chart (IEC 61131-3 SFC) view of the active ladder
 * program: every rung becomes a STEP (its output = action), entered through a
 * TRANSITION (its power expression = entry condition).
 *
 * Sync is live in both directions:
 *  - Tap a TRANSITION  -> quick pick a new trigger (replaces series contacts).
 *  - Tap a STEP        -> rename the step comment.
 * The active step (its action writing its bit right now) glows neon green with
 * animated downward flow arrows.
 */

/** One selectable trigger option for the transition editor. */
private data class SfcTrigger(
    val label: String,
    val build: () -> LadderElement,
) {
    /** Equality by label keeps dialog state simple. */
    override fun equals(other: Any?): Boolean = other is SfcTrigger && other.label == label
    override fun hashCode(): Int = label.hashCode()
}

private val sfcTriggers: List<SfcTrigger> = listOf(
    SfcTrigger("I0.0  (INPUT 1)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.NO_CONTACT, location = MemoryLocation.I, bitIndex = 0, description = "SFC")
    },
    SfcTrigger("I0.1  (INPUT 2)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.NO_CONTACT, location = MemoryLocation.I, bitIndex = 1, description = "SFC")
    },
    SfcTrigger("I0.2  (INPUT 3)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.NO_CONTACT, location = MemoryLocation.I, bitIndex = 2, description = "SFC")
    },
    SfcTrigger("NOT I0.1  (SAFETY INVERSE)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.NC_CONTACT, location = MemoryLocation.I, bitIndex = 1, description = "SFC")
    },
    SfcTrigger("Q0.0  (OUTPUT SEAL)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.NO_CONTACT, location = MemoryLocation.Q, bitIndex = 0, description = "SFC")
    },
    SfcTrigger("T0.DN  (TIMER 0 DONE)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.NO_CONTACT, operandKind = OperandKind.TIMER_DONE, location = MemoryLocation.M, bitIndex = 0, description = "SFC")
    },
    SfcTrigger("C0.DN  (COUNTER 0 DONE)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.NO_CONTACT, operandKind = OperandKind.COUNTER_DONE, location = MemoryLocation.M, bitIndex = 0, description = "SFC")
    },
    SfcTrigger("AI0 > 750  (HIGH LEVEL)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.COMPARE_GT, aiChannel = 0, compareConstant = 750, description = "SFC")
    },
    SfcTrigger("AI0 < 300  (LOW LEVEL)") {
        LadderElement(type = com.droidplc.studio.model.LadderElementType.COMPARE_LT, aiChannel = 0, compareConstant = 300, description = "SFC")
    },
)

@Composable
fun SfcWorkspace(
    vm: PlcViewModel,
    program: LadderProgram,
    snapshot: PlcRuntimeSnapshot,
) {
    var renameRungId by rememberSaveable { mutableStateOf<String?>(null) }
    var renameText by rememberSaveable { mutableStateOf("") }
    var triggerRungId by rememberSaveable { mutableStateOf<String?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 8.dp, bottom = 16.dp),
    ) {
        item(key = "banner") {
            Text(
                "SEQUENTIAL FUNCTION CHART  (SFC)  ·  tap a STEP / TRANSITION to edit",
                fontSize = 8.sp,
                color = TextFaint,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
            )
        }

        // PWR RAIL entry
        item(key = "entry") { SfcEntryNode() }

        itemsIndexed(program.rungs, key = { _, rung -> rung.id }) { index, rung ->
            val live = snapshot.liveRun(rung.id)
            val active = stepActive(rung, snapshot, live)

            // TRANSITION (entry condition of this step)
            SfcTransition(
                condition = StGenerator.expression(rung),
                active = previousStepActive(program, index, snapshot),
                modifier = Modifier.clickable {
                    triggerRungId = rung.id
                },
            )

            // STEP (action)
            SfcStep(
                index = index,
                title = rung.comment.ifEmpty { "STEP $index" },
                action = StGenerator.statement(rung),
                active = active,
                modifier = Modifier.clickable {
                    renameRungId = rung.id
                    renameText = rung.comment
                },
            )
        }

        item(key = "tail") {
            Box(Modifier.height(18.dp))
        }
    }

    // ---------------- STEP rename dialog ----------------
    if (renameRungId != null) {
        AlertDialog(
            onDismissRequest = { renameRungId = null },
            title = { Text("STEP NAME", fontSize = 14.sp, color = NeonGreen) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Comment") },
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.renameRung(renameRungId!!, renameText)
                    renameRungId = null
                }) { Text("SAVE") }
            },
            dismissButton = {
                TextButton(onClick = { renameRungId = null }) { Text("CANCEL") }
            },
            containerColor = PanelDark,
        )
    }

    // ---------------- TRANSITION trigger picker ----------------
    triggerRungId?.let { rungId ->
        val rung = program.rungs.firstOrNull { it.id == rungId }
        if (rung == null) {
            triggerRungId = null
        } else {
            AlertDialog(
                onDismissRequest = { triggerRungId = null },
                title = { Text("TRANSITION TRIGGER", fontSize = 14.sp, color = NeonGreen) },
                text = {
                    Column {
                        Text(
                            "STEP: ${rung.comment.ifEmpty { "STEP" }}",
                            fontSize = 10.sp,
                            color = TextFaint,
                            fontFamily = FontFamily.Monospace,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "pick a condition (replaces this step's series contacts)",
                            fontSize = 9.sp,
                            color = TextFaint,
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            sfcTriggers.forEach { trig ->
                                Surface(
                                    color = PanelDarkAlt,
                                    shape = RoundedCornerShape(8.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, WireGrayDim),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        trig.label,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = CircuitBlue,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier
                                            .clickable {
                                                vm.setRungTrigger(rungId, listOf(trig.build()))
                                                triggerRungId = null
                                            }
                                            .padding(horizontal = 10.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {},
                containerColor = PanelDark,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Step node + transition + arrows
// ---------------------------------------------------------------------------

@Composable
private fun SfcEntryNode() {
    Text(
        "◤ PWR RAIL (POWER ON)",
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        color = CircuitBlue,
        fontFamily = FontFamily.Monospace,
        modifier = Modifier
            .padding(start = 26.dp, bottom = 2.dp),
    )
}

@Composable
private fun SfcTransition(
    condition: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(modifier)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SfcArrow(active)
        Spacer(Modifier.width(8.dp))
        Text(
            "⇩  IF  $condition",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = if (active) TimerGold else TextFaint,
            modifier = Modifier
                .weight(1f)
                .background(
                    if (active) TimerGold.copy(alpha = 0.12f) else PanelDarkAlt,
                    RoundedCornerShape(8.dp),
                )
                .border(
                    1.dp,
                    if (active) TimerGold else WireGrayDim,
                    RoundedCornerShape(8.dp),
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun SfcStep(
    index: Int,
    title: String,
    action: String,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val bg = if (active) NeonGreen.copy(alpha = 0.16f) else PanelDarkAlt
    val border = if (active) NeonGreen else WireGrayDim
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 1.dp)
            .then(modifier)
            .background(bg, RoundedCornerShape(10.dp))
            .border(2.dp, border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            "[ STEP $index · ${title.uppercase()} ]",
            fontSize = 11.sp,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.Monospace,
            color = if (active) NeonGreen else TextPale,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            "   ACTION: $action",
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            color = if (active) NeonGreen.copy(alpha = 0.85f) else CircuitBlue,
        )
    }
}

/** Animated downward flow arrow chip on the left edge of transitions. */
@Composable
private fun SfcArrow(active: Boolean) {
    if (active) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "sfc")
        val alpha by transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(durationMillis = 600),
                androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "sfcAlpha",
        )
        Text(
            "▼",
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            color = NeonGreen.copy(alpha = alpha),
            textAlign = TextAlign.Center,
        )
    } else {
        Text("▼", fontSize = 13.sp, color = WireGrayDim)
    }
}

// ---------------------------------------------------------------------------
// Activity evaluation
// ---------------------------------------------------------------------------

/** Is this rung's STEP active right now (its action holds its bit)? */
private fun stepActive(rung: LadderRung, snap: PlcRuntimeSnapshot, live: LiveRun?): Boolean {
    if (live == null) return false
    val out = rung.outputElement
    return when (out.type) {
        LadderOutputType.COIL, LadderOutputType.RES_COUNTER -> live.outputEnergized || live.outputPower
        LadderOutputType.SET_COIL, LadderOutputType.RESET_COIL -> when (out.location) {
            MemoryLocation.Q -> snap.outputs.getOrNull(out.bitIndex) ?: false
            MemoryLocation.M -> snap.m.getOrNull(out.bitIndex) ?: false
            else -> false
        }
        LadderOutputType.TON_TIMER, LadderOutputType.TOF_TIMER ->
            snap.timers.getOrNull(out.timerIndex)?.let { it.inState || it.done } ?: false
        LadderOutputType.CTU_COUNTER ->
            (snap.counters.getOrNull(out.counterIndex)?.currentValue ?: 0) > 0
    }
}

/** The transition INTO step [index] is "active" when the previous step holds its bit. */
private fun previousStepActive(program: LadderProgram, index: Int, snap: PlcRuntimeSnapshot): Boolean {
    if (index <= 0) return snap.mode == com.droidplc.studio.model.RunMode.RUN
    val prev = program.rungs[index - 1]
    return stepActive(prev, snap, snap.liveRun(prev.id))
}
