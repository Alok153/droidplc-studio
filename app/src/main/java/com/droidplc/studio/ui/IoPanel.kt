package com.droidplc.studio.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.BrandProfile
import com.droidplc.studio.engine.ForceMode
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.model.InputMode

private val ledPalette = listOf(
    NeonGreen, NeonGreen, DestructiveRed, AmberStatus,
    NeonGreen, DestructiveRed, AmberStatus, NeonGreen,
)

/**
 * Bottom docked virtual I/O rack:
 *  - digital input pushbuttons I0..I7 (tap latch / press-and-hold momentary, long-press swaps mode)
 *  - analog input sliders AI0/AI1 (0..1000)
 *  - glowing output lamp row Q0..Q7
 */
@Composable
fun VirtualIoPanel(
    vm: PlcViewModel,
    snapshot: PlcRuntimeSnapshot,
    brand: BrandProfile,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(true) }
    var sensorsOpen by remember { mutableStateOf(false) }
    val forces by vm.outputForces.collectAsState()

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = PanelDark,
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
    ) {
        Column {
            if (!expanded) {
                // Compact single-line status strip: mini LED dots + EXPAND I/O
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "I/O",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = NeonGreen,
                    )
                    Spacer(Modifier.width(10.dp))
                    for (i in 0 until PlcMemoryInputs) {
                        MiniDot(
                            isOn = snapshot.inputs.getOrNull(i) ?: false,
                            color = NeonGreen,
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    for (i in 0 until PlcMemoryOutputs) {
                        MiniDot(
                            isOn = snapshot.outputs.getOrNull(i) ?: false,
                            color = ledPalette[i % ledPalette.size],
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "EXPAND I/O ▴",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = CircuitBlue,
                        modifier = Modifier.padding(start = 6.dp, end = 4.dp),
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expanded = false }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "VIRTUAL I/O RACK",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Black,
                        color = NeonGreen,
                        letterSpacing = 1.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "COLLAPSE ▾",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = CircuitBlue,
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(bottom = 10.dp)) {
                    Text(
                        "DIGITAL INPUTS  I0–I7   ·   tap toggle / hold press   ·   long-press swaps PB↔SW",
                        fontSize = 9.sp,
                        color = TextFaint,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                    ) {
                        for (i in 0 until PlcMemoryInputs) {
                            InputButton(
                                index = i,
                                isOn = snapshot.inputs.getOrNull(i) ?: false,
                                inputMode = snapshot.inputModes.getOrNull(i) ?: InputMode.LATCH,
                                vm = vm,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    ) {
                        val hwState by vm.hw.uiState.collectAsState()
                        Text(
                            "ANALOG INPUTS  0–1000",
                            fontSize = 9.sp,
                            color = TextFaint,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            color = if (hwState.tilt) NeonGreen.copy(alpha = 0.16f) else PanelDarkAlt,
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                width = 1.dp,
                                color = if (hwState.tilt) NeonGreen else WireGrayDim,
                            ),
                        ) {
                            Text(
                                "📱 TILT AI0",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (hwState.tilt) NeonGreen else TextFaint,
                                modifier = Modifier
                                    .clickable { vm.toggleTiltSensor() }
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                            )
                        }
                    }
                    for (ch in 0..1) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) {
                            Text(
                                "${brand.analogInput(ch)}",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = CircuitBlue,
                                modifier = Modifier.width(34.dp),
                            )
                            Slider(
                                value = (snapshot.ai.getOrNull(ch) ?: 0).toFloat(),
                                onValueChange = { vm.setAnalog(ch, it.toInt()) },
                                valueRange = 0f..1000f,
                                steps = 0,
                                colors = SliderDefaults.colors(
                                    thumbColor = CircuitBlue,
                                    activeTrackColor = CircuitBlue.copy(alpha = 0.7f),
                                    inactiveTrackColor = WireGrayDim,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(30.dp),
                            )
                            Text(
                                "${snapshot.ai.getOrNull(ch) ?: 0}",
                                fontSize = 10.sp,
                                color = TextPale,
                                modifier = Modifier.width(34.dp),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Text(
                        "OUTPUT LAMPS  Q0–Q7",
                        fontSize = 9.sp,
                        color = TextFaint,
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp),
                    )
                    Text(
                        "(long-press an LED to FORCE ON / OFF — commissioning)",
                        fontSize = 7.sp,
                        color = WireGrayDim,
                        modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        for (i in 0..7) {
                            LedLamp(
                                index = i,
                                isOn = snapshot.outputs.getOrNull(i) ?: false,
                                color = ledPalette[i % ledPalette.size],
                                force = forces[i] ?: ForceMode.NORMAL,
                                onCycle = { vm.cycleOutputForce(i) },
                            )
                        }
                    }

                    // -- sensors & hardware effects bar --------------------------------
                    Text(
                        "🎛️ SENSORS & HW",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        color = if (sensorsOpen) NeonGreen else CircuitBlue,
                        modifier = Modifier
                            .padding(start = 12.dp, top = 10.dp, bottom = 4.dp)
                            .clickable { sensorsOpen = !sensorsOpen },
                    )
                }
            }
        }
    }

    if (sensorsOpen) {
        SensorsHwDialog(vm = vm, onDismiss = { sensorsOpen = false })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SensorsHwDialog(vm: PlcViewModel, onDismiss: () -> Unit) {
    val hwState by vm.hw.uiState.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("🎛️ SENSORS & HARDWARE", fontSize = 14.sp, color = NeonGreen) },
        text = {
            Column {
                SensorRow(
                    label = "🔦 TORCH STROBE  (Q0.2 → rear LED)",
                    checked = hwState.torch,
                ) { vm.toggleTorchStrobe() }
                SensorRow(
                    label = "✋ HAND SENSOR (IR PROXIMITY) → I0.0 / I0.4",
                    checked = hwState.hand,
                ) { vm.toggleHandSensor() }
                SensorRow(
                    label = "☀️ LUX → AI1  (passive telemetry only)",
                    checked = hwState.light,
                ) { vm.toggleLightSensor() }
                // Live sensor telemetry: IR proximity edge state + EMA-smoothed lux.
                Text(
                    "HAND: ${if (hwState.handNear) "✋ NEAR — hand in IR beam (<5 cm)" else "· FAR — wave to fire I0.0"}",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = if (hwState.handNear) TimerGold else TextFaint,
                    modifier = Modifier.padding(start = 8.dp, bottom = 2.dp),
                )
                Text(
                    "Lux: ${hwState.luxSmoothed.toInt()} / Base: ${hwState.luxBaseline.toInt()}",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = TextFaint,
                    modifier = Modifier.padding(start = 8.dp, bottom = 2.dp),
                )
                Text(
                    "🎯 ZERO / CALIBRATE LUX BASELINE",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = NeonGreen,
                    modifier = Modifier
                        .padding(start = 8.dp, bottom = 8.dp)
                        .clickable { vm.lightRecalibrate() },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "TORCH: pulse the physical rear LED at 2 Hz while Q0.2 alarm is TRUE in RUN. Always forced OFF on STOP.",
                    fontSize = 9.sp,
                    color = TextFaint,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "HAND SENSOR: dedicated hardware IR proximity beam under the top earpiece — immune to room light and AMOLED screen flicker. Wave once = ONE I0.0 pulse (500 ms cooldown, first sample ignored). While HAND is enabled, AUTO-SPAWN BOXES is locked OFF so virtual boxes never secretly pulse I0.0.",
                    fontSize = 9.sp,
                    color = TextFaint,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "LUX → AI1: strictly passive EMA-smoothed ambient lux on AI1 (0..1000). It never touches I0.0/I0.4 — screen brightness changes cannot count boxes.",
                    fontSize = 9.sp,
                    color = TextFaint,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "I/O FORCE: long-press any Q LED above to cycle NORMAL → FRC ON → FRC OFF, yellow FRC badge marks forced channels.",
                    fontSize = 9.sp,
                    color = TimerGold,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("CLOSE") }
        },
        containerColor = PanelDark,
    )
}

@Composable
private fun SensorRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (checked) NeonGreen else TextPale,
            modifier = Modifier.weight(1f),
        )
        Checkbox(checked = checked, onCheckedChange = onToggle)
    }
}

private const val PlcMemoryInputs = 8
private const val PlcMemoryOutputs = 8

/** Tiny on/off indicator dot used by the collapsed I/O strip. */
@Composable
private fun MiniDot(
    isOn: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.size(10.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                color = if (isOn) color else WireGrayDim,
                radius = size.width / 2f,
                center = Offset(size.width / 2f, size.height / 2f),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InputButton(
    index: Int,
    isOn: Boolean,
    inputMode: InputMode,
    vm: PlcViewModel,
    modifier: Modifier = Modifier,
) {
    val isMomentary = inputMode == InputMode.MOMENTARY

    Column(
        modifier = modifier.padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val shape = RoundedCornerShape(9.dp)

        Surface(
            shape = shape,
            color = if (isOn) NeonGreen.copy(alpha = 0.16f) else PanelDarkAlt,
            border = androidx.compose.foundation.BorderStroke(
                width = if (isOn) 2.dp else 1.dp,
                color = if (isOn) NeonGreen else WireGrayDim,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .pointerInput(index, isMomentary) {
                    if (isMomentary) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            vm.setInputBit(index, true)
                            waitForUpOrCancellation()
                            vm.setInputBit(index, false)
                        }
                    }
                }
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = LocalIndication.current,
                    onClick = { if (!isMomentary) vm.toggleInput(index) },
                    onLongClick = {
                        vm.setInputMode(
                            index,
                            if (isMomentary) InputMode.LATCH else InputMode.MOMENTARY,
                        )
                    },
                ),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    "I$index",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = if (isOn) NeonGreen else TextPale,
                )
                Text(
                    if (isMomentary) "PB ▲▼" else "SW ⬤",
                    fontSize = 7.sp,
                    color = if (isOn) TextPale else TextFaint,
                )
            }
        }

        Text(
            if (isMomentary) "HOLD" else "LATCH",
            fontSize = 7.sp,
            color = TextFaint,
            modifier = Modifier
                .padding(top = 1.dp)
                .clickable {
                    vm.setInputMode(
                        index,
                        if (isMomentary) InputMode.LATCH else InputMode.MOMENTARY,
                    )
                },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LedLamp(
    index: Int,
    isOn: Boolean,
    color: Color,
    force: ForceMode = ForceMode.NORMAL,
    onCycle: () -> Unit = {},
) {
    val forced = force != ForceMode.NORMAL
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            modifier = Modifier
                .size(width = 30.dp, height = 30.dp)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = LocalIndication.current,
                    onClick = {},
                    onLongClick = onCycle,
                ),
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            if (isOn) {
                drawCircle(color.copy(alpha = 0.12f), radius = size.width * 0.55f, center = Offset(cx, cy))
                drawCircle(color.copy(alpha = 0.25f), radius = size.width * 0.38f, center = Offset(cx, cy))
            }
            drawCircle(
                if (isOn) color else WireGrayDim,
                radius = size.width * 0.27f,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = if (isOn) color.copy(alpha = 0.9f) else WireGray,
                radius = size.width * 0.31f,
                center = Offset(cx, cy),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f),
            )
        }
        Text("Q$index", fontSize = 8.sp, color = if (isOn) color else TextFaint, fontWeight = FontWeight.Bold)
        if (forced) {
            Text(
                when (force) {
                    ForceMode.FORCE_ON -> "FRC ON"
                    ForceMode.FORCE_OFF -> "FRC OFF"
                    else -> ""
                },
                fontSize = 6.sp,
                fontWeight = FontWeight.Black,
                color = Color(0xFFFFEB3B),
            )
        } else if (isOn) {
            Text("ON", fontSize = 6.sp, color = color)
        } else {
            Text("OFF", fontSize = 6.sp, color = TextFaint)
        }
    }
}
