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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.demo.PlantPrograms
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.RunMode
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The three animated plant scenes of the factory simulator. */
enum class PlantScene(val label: String) {
    CONVEYOR("🚚 CONVEYOR"),
    TANK("💧 WATER TANK"),
    TRAFFIC("🚦 TRAFFIC"),
}

/** A scheduled digital-input pulse (photo-eye 250 ms, ship/reset 200 ms...). */
private class Pulse(val bit: Int, var untilNanos: Long)

@Composable
fun PlantWorkspace(
    vm: PlcViewModel,
    program: LadderProgram,
    snapshot: PlcRuntimeSnapshot,
    scene: PlantScene,
    onSceneChange: (PlantScene) -> Unit,
) {
    var autoSpawn by rememberSaveable { mutableStateOf(false) }
    var manualRun by rememberSaveable { mutableStateOf(false) }
    var autoLoop by rememberSaveable { mutableStateOf(true) }

    // Sprint 7-fix interlock: while the ✋ hand sensor (IR proximity) is active the
    // belt must never auto-spawn virtual boxes — I0.0 belongs to real hand pulses.
    val hwState by vm.hw.uiState.collectAsState()
    LaunchedEffect(hwState.hand) {
        if (hwState.hand) autoSpawn = false
    }

    val liveSnap = rememberUpdatedState(snapshot)
    val boxes = remember { mutableStateListOf<Float>() }   // box x fraction 0..1
    var prevI00 by remember { mutableStateOf(false) }      // I0.0 rising-edge tracker
    var scrollPhase by remember { mutableStateOf(0f) }
    var level by remember { mutableStateOf(500f) }         // AI0 0..1000
    val pulses = remember { mutableStateListOf<Pulse>() }
    var wavePhase by remember { mutableStateOf(0f) }
    var spawnCooldown by remember { mutableStateOf(0f) }
    var banner by remember { mutableStateOf<String?>(null) }
    val measurer: TextMeasurer = rememberTextMeasurer()

    // Instant auto-load: choosing a scene immediately loads its matching PLC logic.
    LaunchedEffect(scene) {
        val logic = when (scene) {
            PlantScene.CONVEYOR -> PlantPrograms.conveyor()
            PlantScene.TANK -> PlantPrograms.tank()
            PlantScene.TRAFFIC -> PlantPrograms.traffic()
        }
        vm.applyProgram(logic, runNow = true)
        banner = when (scene) {
            PlantScene.CONVEYOR -> "Loaded Conveyor Counter PLC Logic"
            PlantScene.TANK -> "Loaded Water Tank Level PLC Logic"
            PlantScene.TRAFFIC -> "Loaded Traffic Sequencer PLC Logic"
        }
        delay(2500L)
        banner = null
    }

    // ---------------- 60 fps physics + closed-loop PLC I/O ----------------
    LaunchedEffect(scene) {
        boxes.clear()
        level = 500f
        var prevNanos = 0L
        while (true) {
            val t = withFrameNanos { it }
            val dt = if (prevNanos == 0L) 0.016f else ((t - prevNanos) / 1_000_000_000f)
            prevNanos = t
            val snap = liveSnap.value
            val now = t / 1_000_000L
            val frames = (dt / 0.016f).coerceIn(0f, 3f)   // spec tick = 16 ms frame

            when (scene) {
                PlantScene.CONVEYOR -> {
                    val counter = snap.counters.getOrNull(0)
                    val palletFull = snap.mode == RunMode.RUN && (counter?.done ?: false)
                    val beltRequest = autoSpawn || manualRun || (snap.inputs.getOrNull(2) ?: false)
                    val beltDrive = beltRequest && !palletFull
                    setInput(vm, 2, beltDrive)                    // I0.2 BELT START
                    // Sprint 7-fix: with the hand sensor active I0.0 belongs to real
                    // hand pulses ONLY — spawn exactly one box per hand wave (rising
                    // edge) at the photo-eye, and never pulse I0.0 from crossing boxes.
                    val i00 = snap.inputs.getOrNull(0) ?: false
                    if (i00 && !prevI00 && hwState.hand && boxes.size < 5) boxes.add(0.52f)
                    prevI00 = i00
                    // Belt runs while RUN and paused ONLY by C0.DN (pallet full)
                    val beltOn = snap.mode == RunMode.RUN && !palletFull &&
                        (beltDrive ||
                            (snap.outputs.getOrNull(1) ?: false) ||   // Q0.1 conveyor motor
                            (snap.outputs.getOrNull(0) ?: false))     // or any Q0.0 run output
                    if (beltOn) {
                        scrollPhase += 2.2f * dt
                        spawnCooldown -= dt
                        if (spawnCooldown <= 0f && boxes.size < 5) {
                            boxes.add(0.03f)
                            spawnCooldown = 1.7f
                        }
                        // advance every box; fire a clean 150 ms I0.0 photo-eye pulse per
                        // crossing — suppressed while the ✋ hand sensor owns I0.0
                        val beamX = 0.52f
                        for (i in boxes.indices) {
                            val prevX = boxes[i]
                            val nx = prevX + 0.085f * dt
                            if (prevX < beamX && nx >= beamX && !hwState.hand) {
                                inputPulse(vm, pulses, 0, now, 150L)
                            }
                            boxes[i] = nx
                        }
                        for (i in boxes.size - 1 downTo 0) {
                            if (boxes[i] > 0.86f) boxes.removeAt(i)   // reached the crate
                        }
                    }
                    releaseExpiredPulses(vm, pulses, now, snap)
                    if (palletFull) setInput(vm, 2, false)             // auto pause of the belt
                }

                PlantScene.TANK -> {
                    if (snap.mode == RunMode.RUN) {
                        val fillOn = snap.outputs.getOrNull(0) ?: false
                        val drainOn = snap.outputs.getOrNull(1) ?: false
                        if (fillOn) level += 6f * frames
                        if (drainOn) level -= 6f * frames
                        level = level.coerceIn(0f, 1000f)
                    }
                    wavePhase += 4f * dt
                    if (snap.mode == RunMode.RUN) {
                        setInput(vm, 0, level < 200f)                 // LOW float switch
                        setInput(vm, 1, level > 800f)                 // HIGH float switch
                        val ai0 = level.roundToInt()
                        if ((snap.ai.getOrNull(0) ?: 0) != ai0) vm.setAnalog(0, ai0)
                    }
                }

                PlantScene.TRAFFIC -> {
                    if (snap.mode == RunMode.RUN) setInput(vm, 0, autoLoop)  // I0.0 cycle start
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {

        // ---------------- scene picker + AUTO-LOAD matching PLC logic ----------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            PlantScene.entries.forEach { s ->
                SceneChip(s.label, selected = scene == s) { onSceneChange(s) }
            }
            Text(
                "⚙️ AUTO-LOAD PLC LOGIC",
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                color = Color(0xFF06130B),
                modifier = Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(NeonGreen)
                    .clickable {
                        val logic = when (scene) {
                            PlantScene.CONVEYOR -> PlantPrograms.conveyor()
                            PlantScene.TANK -> PlantPrograms.tank()
                            PlantScene.TRAFFIC -> PlantPrograms.traffic()
                        }
                        vm.applyProgram(logic, runNow = true)
                    }
                    .padding(horizontal = 9.dp, vertical = 7.dp),
            )
        }

        // ---------------- scene action / option row ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            when (scene) {
                PlantScene.CONVEYOR -> {
                    OptChip("🔄 AUTO-SPAWN BOXES", autoSpawn) { autoSpawn = !autoSpawn }
                    OptChip("▶ START BELT (I0.2)", manualRun) { manualRun = !manualRun }
                    OptChip("📦 SHIP & RESET (I0.1)", false) {
                        inputPulse(vm, pulses, 1, System.nanoTime(), 200L)
                    }
                }

                PlantScene.TANK -> {
                    HoldChip("🚰 FILL HOLD (I0.3)") { vm.setInputBit(3, it) }
                    HoldChip("💧 DRAIN HOLD (I0.2)") { vm.setInputBit(2, it) }
                }

                PlantScene.TRAFFIC -> {
                    OptChip("🔁 AUTO-LOOP (I0.0)", autoLoop) { autoLoop = !autoLoop }
                }
            }
        }

        // ---------------- live HUD ----------------
        Text(
            when (scene) {
                PlantScene.CONVEYOR -> {
                    val cv = snapshot.counters.getOrNull(0)?.currentValue ?: 0
                    val pv = snapshot.counters.getOrNull(0)?.presetValue ?: 5
                    "I0.0=${tf(snapshot.inputs.getOrNull(0))} · C0=$cv/$pv · BELT=${tf(snapshot.outputs.getOrNull(1))} · FULL=${tf(snapshot.outputs.getOrNull(0))}"
                }

                PlantScene.TANK ->
                    "AI0=${snapshot.ai.getOrNull(0) ?: 0} L · FILL=${tf(snapshot.outputs.getOrNull(0))} · DRAIN=${tf(snapshot.outputs.getOrNull(1))} · ALARM=${tf(snapshot.outputs.getOrNull(2))}"

                PlantScene.TRAFFIC -> {
                    val t0 = snapshot.timers.getOrNull(0)
                    val t1 = snapshot.timers.getOrNull(1)
                    val t2 = snapshot.timers.getOrNull(2)
                    "T0=${t0?.accumulatedMs ?: 0}/${t0?.presetMs ?: 0}ms · T1=${t1?.accumulatedMs ?: 0}ms · T2=${t2?.accumulatedMs ?: 0}ms · Q=[${tf(snapshot.outputs.getOrNull(0))},${tf(snapshot.outputs.getOrNull(1))},${tf(snapshot.outputs.getOrNull(2))}]"
                }
            },
            fontSize = 8.5.sp,
            color = CircuitBlue,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 1.dp),
        )

        // ---------------- animated 2D canvas ----------------
        val palletFull = scene == PlantScene.CONVEYOR &&
            snapshot.mode == RunMode.RUN && (snapshot.counters.getOrNull(0)?.done ?: false)

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .background(DeepBackground, RoundedCornerShape(14.dp))
                    .border(1.dp, WireGrayDim, RoundedCornerShape(14.dp)),
            ) {
                when (scene) {
                    PlantScene.CONVEYOR -> drawConveyor(
                        snapshot,
                        boxes,
                        scrollPhase,
                        snapshot.inputs.getOrNull(0) ?: false,
                        measurer,
                    )

                    PlantScene.TANK -> drawTank(
                        level,
                        snapshot.outputs.getOrNull(0) ?: false,
                        snapshot.outputs.getOrNull(1) ?: false,
                        snapshot.outputs.getOrNull(2) ?: false,
                        wavePhase,
                        measurer,
                    )

                    PlantScene.TRAFFIC -> drawTraffic(snapshot, wavePhase, measurer)
                }
            }

            if (palletFull) {
                val transition = rememberInfiniteTransition(label = "flash")
                val alpha by transition.animateFloat(
                    0.35f, 1f,
                    infiniteRepeatable(tween(320, easing = LinearEasing), RepeatMode.Reverse),
                    label = "flashA",
                )
                Text(
                    "⚠ PALLET FULL — SHIP & RESET (I0.1)",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFFFFEBEE),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .background(DestructiveRed.copy(alpha = 0.82f), RoundedCornerShape(10.dp))
                        .border(2.dp, Color.White.copy(alpha = alpha), RoundedCornerShape(10.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }

            if (scene == PlantScene.TANK && (snapshot.outputs.getOrNull(2) ?: false)) {
                Text(
                    "⚠ HIGH LEVEL ALARM — Q0.2 ACTIVE",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                        .background(DestructiveRed.copy(alpha = 0.85f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }

            if (snapshot.mode != RunMode.RUN) {
                Text(
                    "PLC STOPPED — PRESS RUN IN THE TOP BAR",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextFaint,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                        .background(PanelDark.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }

            banner?.let { text ->
                Text(
                    "✅ $text",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFF06130B),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .background(NeonGreen, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Chips
// ---------------------------------------------------------------------------

@Composable
private fun SceneChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 10.sp,
        fontWeight = FontWeight.Black,
        color = if (selected) Color(0xFF06130B) else TextFaint,
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) NeonGreen else PanelDarkAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
    )
}

@Composable
private fun OptChip(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        color = if (active) NeonGreen else TextFaint,
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (active) NeonGreen.copy(alpha = 0.15f) else PanelDarkAlt)
            .border(1.dp, if (active) NeonGreen else WireGrayDim, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

/** Press-and-hold chip: drives a digital input only while the finger is down. */
@Composable
private fun HoldChip(label: String, onHold: (Boolean) -> Unit) {
    var held by remember { mutableStateOf(false) }
    Text(
        label,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        color = if (held) TimerGold else TextFaint,
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (held) TimerGold.copy(alpha = 0.15f) else PanelDarkAlt)
            .border(1.dp, if (held) TimerGold else WireGrayDim, RoundedCornerShape(9.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onHold(true)
                        held = true
                        try {
                            tryAwaitRelease()
                        } finally {
                            onHold(false)
                            held = false
                        }
                    },
                )
            }
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

private fun tf(v: Boolean?) = if (v == true) "TRUE" else "FALSE"

// ---------------------------------------------------------------------------
// Pulse scheduling helpers
// ---------------------------------------------------------------------------

private fun inputPulse(vm: PlcViewModel, pulses: MutableList<Pulse>, bit: Int, nowNanos: Long, ms: Long) {
    if (pulses.any { it.bit == bit }) return
    vm.setInputBit(bit, true)
    pulses.add(Pulse(bit, nowNanos + ms * 1_000_000L))
}

private fun releaseExpiredPulses(
    vm: PlcViewModel,
    pulses: MutableList<Pulse>,
    nowNanos: Long,
    snap: PlcRuntimeSnapshot,
) {
    val expired = pulses.filter { nowNanos >= it.untilNanos }
    pulses.removeAll(expired)
    expired.forEach { pulse ->
        if (snap.inputs.getOrNull(pulse.bit) == true) vm.setInputBit(pulse.bit, false)
    }
}

/** Only touch the engine when the value actually changes (keeps the 50 Hz flow clean). */
private fun setInput(vm: PlcViewModel, bit: Int, value: Boolean) {
    if (vm.snapshot.value.inputs.getOrNull(bit) != value) vm.setInputBit(bit, value)
}
