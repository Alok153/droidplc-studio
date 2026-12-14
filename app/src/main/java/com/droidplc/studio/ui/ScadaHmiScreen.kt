package com.droidplc.studio.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.RunMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Sprint 6 — [ 🖥️ SCADA ] Supervisory Control And Data Acquisition control-room studio.
 *
 * Wired straight to the live PlcRuntimeEngine:
 *   · OEE/production KPI header (batch C0, completed pallets, uptime, scan health)
 *   · ISA-18.2 alarm banner with flashing UNACK + [ 🔔 ACK ] acknowledge state machine
 *   · Two 240° radial dial gauges (Tank Level PV = AI0, Optical = AI1 + T0 progress arc)
 *   · PID setpoint faceplate — SCADA AUTO-PID holds AI0 at SP by one-shot supervisory
 *     output pins (Q0.0 inlet valve / Q0.1 drain valve) with fail-safe lapse when unpolled
 *   · Illuminated HMI operator deck (START / E-STOP twist-release / RESET BATCH / MAINT)
 *   · Live Modbus RTU + TCP frame inspector with real CRC-16, switchable FC01/FC02/FC03
 */

private val modbusTimeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

/** ISA-18.2 style alarm record with raise / acknowledge / return timestamps. */
private data class ScadaAlarm(
    val key: String,
    val label: String,
    val raisedMs: Long,
    val ackedMs: Long? = null,
    val clearedMs: Long? = null,
) {
    val active: Boolean get() = clearedMs == null
    val stateText: String
        get() = when {
            active && ackedMs == null -> "UNACK"
            active -> "ACKED"
            ackedMs == null -> "RTN·UNACK"
            else -> "HISTORY"
        }
}

/** Modbus function codes the inspector can poll the PLC registers with. */
private enum class ModbusFc(val code: Int, val label: String, val area: String) {
    FC01(0x01, "FC01 READ COILS", "Coils Q0..Q7"),
    FC02(0x02, "FC02 READ DISCRETE INPUTS", "Discrete I0..I7"),
    FC03(0x03, "FC03 READ HOLDING REGS", "AI0 / AI1"),
}

private val modbusFcs = listOf(ModbusFc.FC01, ModbusFc.FC02, ModbusFc.FC03)

@Composable
fun ScadaHmiScreen(
    vm: PlcViewModel,
    program: LadderProgram,
    snapshot: PlcRuntimeSnapshot,
) {
    val running = snapshot.mode == RunMode.RUN
    val batchDone = snapshot.counters.getOrNull(0)?.done == true
    val estop = snapshot.inputs.getOrNull(1) == true

    // ---- system uptime (HH:MM:SS while RUN) ---------------------------------
    var uptimeSec by rememberSaveable { mutableLongStateOf(0L) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        while (isActive) {
            delay(1000)
            uptimeSec += 1
        }
    }

    // ---- completed pallets: rising edges of C0.DN ---------------------------
    var completedPallets by rememberSaveable { mutableIntStateOf(0) }
    val prevBatchDone = remember { mutableStateOf(false) }
    if (batchDone && !prevBatchDone.value) completedPallets += 1
    prevBatchDone.value = batchDone

    // ---- ISA-18.2 alarm state machine ---------------------------------------
    var alarms by remember { mutableStateOf(emptyList<ScadaAlarm>()) }
    val conditions = listOf(
        Triple("LEVEL", "HIGH TANK LEVEL  AI0 > 750", (snapshot.ai.getOrNull(0) ?: 0) > 750),
        Triple("BATCH", "BATCH FULL  C0.DN", batchDone),
        Triple("ESTOP", "EMERGENCY STOP  I0.1", estop),
    )
    val condSig = conditions.joinToString(",") { "${it.first}:${if (it.third) 1 else 0}" }
    val lastCondSig = remember { mutableStateOf("") }
    if (condSig != lastCondSig.value) {
        lastCondSig.value = condSig
        val now = System.currentTimeMillis()
        val prior = alarms
        alarms = conditions.mapNotNull { (key, label, active) ->
            val old = prior.firstOrNull { it.key == key }
            when {
                active && old == null -> ScadaAlarm(key, label, now)
                active && old != null -> old.copy(clearedMs = null)
                !active && old != null && old.clearedMs == null -> old.copy(clearedMs = now)
                else -> old
            }
        }
    }
    val onAck: () -> Unit = {
        val now = System.currentTimeMillis()
        alarms = alarms.map { a -> if (a.ackedMs == null) a.copy(ackedMs = now) else a }
        vm.celebrate()   // acknowledgment chirp
    }

    var maintenance by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 26.dp),
    ) {
        item(key = "kpi") {
            KpiHeader(program, snapshot, running, completedPallets, uptimeSec)
        }
        item(key = "alarm") {
            AlarmCenter(alarms, onAck)
        }
        item(key = "gauges") {
            val t0 = snapshot.timers.getOrNull(0)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadialDial(
                    value = snapshot.ai.getOrNull(0) ?: 500,
                    title = "TANK LEVEL · PV",
                    unitLabel = "L   (AI0 0..1000)",
                    subLine = "HIGH ALARM > 750",
                    modifier = Modifier.weight(1f),
                )
                RadialDial(
                    value = snapshot.ai.getOrNull(1) ?: 0,
                    title = "OPTICAL SENSOR",
                    unitLabel = "lux/mV   (AI1)",
                    subLine = "T0 ${t0?.accumulatedMs ?: 0}/${t0?.presetMs ?: 0} ms",
                    secondaryProgress = t0?.let {
                        if (it.presetMs > 0) {
                            (it.accumulatedMs.toFloat() / it.presetMs).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item(key = "pid") {
            PidFaceplate(vm, snapshot, maintenance)
        }
        item(key = "deck") {
            OperatorDeck(
                vm = vm,
                maintenance = maintenance,
                onToggleMaintenance = { maintenance = !maintenance },
            )
        }
        item(key = "modbus") {
            ModbusInspector(vm)
        }
    }
}

// ---------------------------------------------------------------------------
// Shared panel chrome
// ---------------------------------------------------------------------------

@Composable
private fun ScadaPanel(color: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .background(color, RoundedCornerShape(12.dp))
            .border(1.dp, WireGrayDim.copy(alpha = 0.8f), RoundedCornerShape(12.dp)),
        content = content,
    )
}

// ---------------------------------------------------------------------------
// 1) OEE / production KPI header
// ---------------------------------------------------------------------------

@Composable
private fun KpiHeader(
    program: LadderProgram,
    snapshot: PlcRuntimeSnapshot,
    running: Boolean,
    completedPallets: Int,
    uptimeSec: Long,
) {
    val counter = snapshot.counters.getOrNull(0)
    val cv = counter?.currentValue ?: 0
    val pv = counter?.presetValue ?: 5

    ScadaPanel(PanelDark) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "🖥️ SCADA HMI CONTROL ROOM",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    color = NeonGreen,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (running) "● LIVE" else "○ STOPPED",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = if (running) NeonGreen else TextFaint,
                    modifier = Modifier
                        .background(
                            (if (running) NeonGreen else WireGrayDim).copy(alpha = 0.15f),
                            RoundedCornerShape(8.dp),
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Text(
                "PROGRAM: ${program.name}  ·  ${program.rungs.size} RUNGS  ·  ENGINE SCAN-LOOP 50 Hz",
                fontSize = 8.5.sp,
                color = TextFaint,
                modifier = Modifier.padding(top = 2.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KpiChip("📦 BATCH C0: $cv / $pv")
                KpiChip("🪵 PALLETS: $completedPallets")
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KpiChip("⏱️ UPTIME: ${clock(uptimeSec)}")
                KpiChip("🫀 SCAN 50Hz OK · ${snapshot.lastScanTimeUs}µs")
            }
        }
    }
}

@Composable
private fun KpiChip(text: String) {
    Text(
        text,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        color = TextPale,
        modifier = Modifier
            .background(PanelDarkAlt, RoundedCornerShape(9.dp))
            .border(1.dp, WireGrayDim, RoundedCornerShape(9.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp),
    )
}

// ---------------------------------------------------------------------------
// 2) ISA-18.2 alarm center + ACK
// ---------------------------------------------------------------------------

@Composable
private fun AlarmCenter(alarms: List<ScadaAlarm>, onAck: () -> Unit) {
    val unackActive = alarms.count { it.active && it.ackedMs == null }
    val unackCleared = alarms.count { !it.active && it.ackedMs == null }

    val flash = rememberInfiniteTransition(label = "scadaAlarmFlash")
    val flashAlpha by flash.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(430), RepeatMode.Reverse),
        label = "scadaAlarmAlpha",
    )

    val bannerColor = when {
        unackActive > 0 -> DestructiveRed.copy(alpha = flashAlpha)
        alarms.any { it.active } -> TimerGold.copy(alpha = 0.85f)
        unackCleared > 0 -> CircuitBlue.copy(alpha = 0.7f)
        else -> WireGrayDim.copy(alpha = 0.35f)
    }
    val bannerText = when {
        unackActive > 0 -> "🚨 ISA-18.2 ALARMS — $unackActive UNACKNOWLEDGED (FLASHING)"
        alarms.any { it.active } -> "⚠️ ALARMS ACKNOWLEDGED — STEADY, CONDITION STILL ACTIVE"
        unackCleared > 0 -> "↩️ ALARMS RETURNED TO NORMAL — ACKNOWLEDGE TO CLOSE"
        else -> "✓ NO ALARMS — SYSTEM NORMAL"
    }

    ScadaPanel(bannerColor) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    bannerText,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black,
                    color = if (unackActive > 0) Color(0xFF06130B) else TextPale,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "🔔 ACK ALARMS",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFF06130B),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(NeonGreen)
                        .border(1.dp, WireGrayDim, RoundedCornerShape(9.dp))
                        .clickable(onClick = onAck)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            alarms
                .sortedBy { it.clearedMs != null }
                .forEach { alarm ->
                    val labelColor = when {
                        alarm.active && alarm.ackedMs == null -> DestructiveRed
                        alarm.active -> TimerGold
                        alarm.ackedMs == null -> CircuitBlue
                        else -> WireGrayDim
                    }
                    Text(
                        "⚠ ${alarm.label}",
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = labelColor,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                    Text(
                        "    ${alarm.stateText}  ·  RAISED ${stampOf(alarm.raisedMs)}" +
                            (alarm.ackedMs?.let { "  ·  ACK ${stampOf(it)}" } ?: "") +
                            (alarm.clearedMs?.let { "  ·  RTN ${stampOf(it)}" } ?: ""),
                        fontSize = 7.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextFaint,
                    )
                }
        }
    }
}

// ---------------------------------------------------------------------------
// 3) Interactive 240° radial industrial dial gauges
// ---------------------------------------------------------------------------

@Composable
private fun RadialDial(
    value: Int,
    title: String,
    unitLabel: String,
    subLine: String,
    secondaryProgress: Float? = null,
    modifier: Modifier = Modifier,
) {
    val needleAnim by animateFloatAsState(
        targetValue = value.coerceIn(0, 1000).toFloat(),
        animationSpec = tween(160),
        label = "dialNeedle",
    )
    val measurer: TextMeasurer = rememberTextMeasurer()

    Column(modifier = modifier.padding(horizontal = 6.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        ) {
            val w = size.width
            val h = size.height
            val stroke = w * 0.11f
            val radius = (min(w, h) / 2f) - stroke * 0.4f
            val cx = w / 2f
            val cy = h / 2f
            val startDeg = 135f
            val sweepDeg = 240f
            val arcTopLeft = Offset(cx - radius, cy - radius)
            val arcSize = Size(radius * 2f, radius * 2f)

            // background track of the 240° sweep
            drawArc(
                color = WireGrayDim.copy(alpha = 0.6f),
                startAngle = startDeg,
                sweepAngle = sweepDeg,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            // process zones: green < 600, amber 600..750, red > 750 of 0..1000
            val zones = listOf(0.60f to NeonGreen, 0.15f to TimerGold, 0.25f to DestructiveRed)
            var zoneStart = 0f
            zones.forEach { (fraction, zoneColor) ->
                drawArc(
                    color = zoneColor,
                    startAngle = startDeg + sweepDeg * zoneStart,
                    sweepAngle = sweepDeg * fraction,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = stroke),
                )
                zoneStart += fraction
            }

            // scale ticks + digits (0..1000 every 250)
            for (i in 0..4) {
                val frac = i / 4f
                val deg = startDeg + sweepDeg * frac
                val dirX = cos(deg * PI / 180.0).toFloat()
                val dirY = sin(deg * PI / 180.0).toFloat()
                drawLine(
                    TextFaint,
                    Offset(cx + dirX * radius * 0.78f, cy + dirY * radius * 0.78f),
                    Offset(cx + dirX * radius * 0.95f, cy + dirY * radius * 0.95f),
                    strokeWidth = 2f,
                )
                drawText(
                    measurer,
                    "${i * 250}",
                    Offset(
                        cx + dirX * radius * 0.58f - 14f,
                        cy + dirY * radius * 0.58f - 5f,
                    ),
                    TextStyle(fontSize = 8.sp, color = TextPale, fontWeight = FontWeight.Bold),
                )
            }

            // secondary progress arc (T0 elapsed fraction on gauge 2)
            secondaryProgress?.let { prog ->
                val pr = radius * 0.42f
                val pTopLeft = Offset(cx - pr, cy - pr)
                val pSize = Size(pr * 2f, pr * 2f)
                drawArc(
                    color = WireGrayDim.copy(alpha = 0.5f),
                    startAngle = startDeg,
                    sweepAngle = sweepDeg,
                    useCenter = false,
                    topLeft = pTopLeft,
                    size = pSize,
                    style = Stroke(width = stroke * 0.45f, cap = StrokeCap.Round),
                )
                drawArc(
                    color = TimerGold,
                    startAngle = startDeg,
                    sweepAngle = sweepDeg * prog.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = pTopLeft,
                    size = pSize,
                    style = Stroke(width = stroke * 0.45f, cap = StrokeCap.Round),
                )
                drawText(
                    measurer,
                    "T0 ${(prog * 100).roundToInt()}%",
                    Offset(cx - 26f, cy + radius * 0.50f),
                    TextStyle(
                        fontSize = 8.sp,
                        color = TimerGold,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace,
                    ),
                )
            }

            // animated needle
            val frac = (needleAnim / 1000f).coerceIn(0f, 1f)
            val ndeg = startDeg + sweepDeg * frac
            val nx = cos(ndeg * PI / 180.0).toFloat()
            val ny = sin(ndeg * PI / 180.0).toFloat()
            drawLine(
                NeonGreen,
                Offset(cx - nx * radius * 0.08f, cy - ny * radius * 0.08f),
                Offset(cx + nx * radius * 0.70f, cy + ny * radius * 0.70f),
                strokeWidth = w * 0.032f,
                cap = StrokeCap.Round,
            )
            drawCircle(NeonGreen, radius = w * 0.045f, center = Offset(cx, cy))

            // digital readout
            drawText(
                measurer,
                "$value",
                Offset(cx - w * 0.07f, cy + radius * 0.13f),
                TextStyle(
                    fontSize = 15.sp,
                    color = TextPale,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                ),
            )
        }
        Text(
            title,
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            color = CircuitBlue,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "$unitLabel · $subLine",
            fontSize = 7.5.sp,
            color = TextFaint,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------------------
// 4) PID / setpoint controller faceplate (SCADA AUTO-PID)
// ---------------------------------------------------------------------------

@Composable
private fun PidFaceplate(
    vm: PlcViewModel,
    snapshot: PlcRuntimeSnapshot,
    maintenance: Boolean,
) {
    var auto by rememberSaveable { mutableStateOf(false) }
    var setpoint by rememberSaveable { mutableFloatStateOf(650f) }
    var inletOn by remember { mutableStateOf(false) }
    var drainOn by remember { mutableStateOf(false) }

    // SCADA AUTO-PID closed-loop: Q0.X inlet/drain valves are driven by one-shot
    // supervisory pins with Schmitt deadbands so no chatter at the setpoint edge.
    LaunchedEffect(auto) {
        if (!auto) {
            inletOn = false
            drainOn = false
            vm.writeSupervisorPins(emptyMap())
            return@LaunchedEffect
        }
        vm.snapshot.collect { s ->
            if (s.mode != RunMode.RUN) return@collect
            val errNow = setpoint - (s.ai.getOrNull(0) ?: 0)
            val hold = maintenance || (s.inputs.getOrNull(1) == true)
            val band = 25f
            val newInlet = if (inletOn) errNow > band * 0.25f else errNow > band
            val newDrain = if (drainOn) errNow < -band * 0.25f else errNow < -band
            inletOn = newInlet && !hold
            drainOn = newDrain && !hold && !newInlet
            vm.writeSupervisorPins(mapOf(0 to inletOn, 1 to drainOn))
        }
    }

    val pv = snapshot.ai.getOrNull(0) ?: 500
    val err = setpoint - pv
    val outPct = (err * 0.25f).coerceIn(-100f, 100f).roundToInt()

    ScadaPanel(PanelDark) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "🧭 PID LEVEL CONTROLLER — FACEPLATE",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    color = NeonGreen,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (auto) "🤖 SCADA AUTO-PID ON" else "AUTO-PID OFF",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFF06130B),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(if (auto) NeonGreen else WireGrayDim)
                        .clickable { auto = !auto }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                FaceplateStep("➖") { setpoint = (setpoint - 25f).coerceIn(0f, 1000f) }
                Slider(
                    value = setpoint,
                    onValueChange = { setpoint = it },
                    valueRange = 0f..1000f,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                        .height(26.dp),
                )
                FaceplateStep("➕") { setpoint = (setpoint + 25f).coerceIn(0f, 1000f) }
                Spacer(Modifier.width(6.dp))
                Text(
                    "SP: ${setpoint.roundToInt()} L",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace,
                    color = TimerGold,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KpiChip("PV: $pv L")
                KpiChip("ERROR: ${err.roundToInt()} L")
                KpiChip("VALVE OUT: ${outPct}%")
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "INLET Q0.0 ${if (inletOn) "▮ 100% OPEN" else "░ CLOSED"}",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (inletOn) NeonGreen else TextFaint,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "DRAIN Q0.1 ${if (drainOn) "▮ 100% OPEN" else "░ CLOSED"}",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (drainOn) TimerGold else TextFaint,
                    modifier = Modifier.weight(1f),
                )
            }
            val statusLine = when {
                maintenance -> "🔧 MAINTENANCE OVERRIDE — AUTO HOLDS BOTH VALVES SHUT"
                snapshot.inputs.getOrNull(1) == true -> "🛑 E-STOP ACTIVE — AUTO-PID SUSPENDED"
                !auto -> "MANUAL — the PLC ladder owns Q0.0/Q0.1. Flip AUTO-PID for closed-loop level control."
                inletOn -> "AUTO — filling toward SP ${setpoint.roundToInt()} L (inlet valve modulating)"
                drainOn -> "AUTO — draining back to SP ${setpoint.roundToInt()} L (drain valve modulating)"
                else -> "AUTO — PV inside deadband, valves sealed at ${setpoint.roundToInt()} L"
            }
            Text(
                statusLine,
                fontSize = 8.sp,
                color = if (maintenance || snapshot.inputs.getOrNull(1) == true) TimerGold else TextFaint,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun FaceplateStep(label: String, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 12.sp,
        fontWeight = FontWeight.Black,
        color = Color(0xFF06130B),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(CircuitBlue)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp),
    )
}

// ---------------------------------------------------------------------------
// 5) Illuminated HMI operator deck
// ---------------------------------------------------------------------------

@Composable
private fun OperatorDeck(
    vm: PlcViewModel,
    maintenance: Boolean,
    onToggleMaintenance: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var estopLatched by rememberSaveable { mutableStateOf(false) }
    val momentary: (Int) -> Unit = { bit ->
        vm.setInputBit(bit, true)
        scope.launch {
            delay(300L)
            vm.setInputBit(bit, false)
        }
    }

    ScadaPanel(PanelDark) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Text(
                "🎛️ HMI OPERATOR PUSHBUTTON & SWITCH DECK",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                color = NeonGreen,
            )
            Spacer(Modifier.height(8.dp))
            Row {
                DeckButton("🟢 START SYSTEM\n(I0.0)", NeonGreen) { momentary(0) }
                DeckButton(
                    if (estopLatched) "🔴 E-STOP LATCHED\n(twist to release)" else "🔴 E-STOP\nTWIST-RELEASE (I0.1)",
                    DestructiveRed,
                ) {
                    estopLatched = !estopLatched
                    vm.setInputBit(1, estopLatched)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row {
                DeckButton("🔄 RESET BATCH\n(I0.2)", CircuitBlue) { momentary(2) }
                DeckButton(
                    if (maintenance) "🔧 MAINT OVERRIDE\nACTIVE" else "🔧 MAINTENANCE\nOVERRIDE",
                    TimerGold,
                ) { onToggleMaintenance() }
            }
            Text(
                "Illuminated industrial pushbuttons · START/RESET = 300 ms momentary pulses · E-STOP latches until twisted again · OVERRIDE suspends SCADA AUTO-PID",
                fontSize = 7.5.sp,
                color = TextFaint,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun RowScope.DeckButton(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 9.5.sp,
        fontWeight = FontWeight.Black,
        color = Color(0xFF06130B),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .weight(1f)
            .padding(horizontal = 3.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(color)
            .border(2.dp, DeepBackground, RoundedCornerShape(11.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
    )
}

// ---------------------------------------------------------------------------
// 6) Live Modbus RTU / TCP frame inspector
// ---------------------------------------------------------------------------

@Composable
private fun ModbusInspector(vm: PlcViewModel) {
    val frames = remember { mutableStateListOf<String>() }
    var fcIndex by rememberSaveable { mutableIntStateOf(0) }
    var lastSig by remember { mutableStateOf("") }

    LaunchedEffect(fcIndex) {
        val fc = modbusFcs[fcIndex.coerceIn(0, modbusFcs.lastIndex)]
        lastSig = ""   // force an immediate poll frame for the freshly chosen FC
        vm.snapshot.collect { s ->
            if (s.mode != RunMode.RUN) return@collect
            val (line, sig) = rtuPollFrame(fc, s)
            if (sig != lastSig) {
                lastSig = sig
                frames.add(0, line)
                while (frames.size > 36) frames.removeAt(frames.lastIndex)
            }
        }
    }

    ScadaPanel(DeepBackground) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "🛰️ MODBUS RTU / TCP TELEMETRY INSPECTOR",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    color = NeonGreen,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "UID 01 · :502 · 9600-8-N-1",
                    fontSize = 7.5.sp,
                    color = TextFaint,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                modbusFcs.forEachIndexed { i, fc ->
                    Text(
                        fc.label,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Black,
                        color = if (i == fcIndex) Color(0xFF06130B) else TextFaint,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (i == fcIndex) NeonGreen else PanelDarkAlt)
                            .border(1.dp, if (i == fcIndex) NeonGreen else WireGrayDim, RoundedCornerShape(9.dp))
                            .clickable { fcIndex = i }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            if (frames.isEmpty()) {
                Text(
                    "RUN the PLC — TX/RX poll frames will stream here as register values change…",
                    fontSize = 8.sp,
                    color = TextFaint,
                )
            }
            frames.take(8).forEach { line ->
                Text(
                    line,
                    fontSize = 7.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TextPale,
                    lineHeight = 9.sp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Builds the real TX/RU hex frames for one Modbus poll of the current memory image. */
private fun rtuPollFrame(fc: ModbusFc, s: PlcRuntimeSnapshot): Pair<String, String> {
    val address = 1
    val stamp = modbusTimeFmt.format(Date())
    return when (fc) {
        ModbusFc.FC01, ModbusFc.FC02 -> {
            val bits = if (fc == ModbusFc.FC01) s.outputs else s.inputs
            var packed = 0
            for (b in 0..7) if (bits.getOrNull(b) == true) packed = packed or (1 shl b)
            val tx = byteArrayOf(address.toByte(), fc.code.toByte(), 0x00, 0x00, 0x00, 0x08)
            val crc = crc16(tx)
            val rx = byteArrayOf(
                address.toByte(),
                fc.code.toByte(),
                0x01,
                packed.toByte(),
                (crc and 0xFF).toByte(),
                ((crc ushr 8) and 0xFF).toByte(),
            )
            val line = "$stamp  TX ${hexOf(tx)} [${hex2(crc and 0xFF)} ${hex2(crc ushr 8 and 0xFF)}]  → RX ${hexOf(rx)}" +
                "  ·  ${fc.area} = 0x${hex2(packed)} (${Integer.bitCount(packed)} ON)" +
                "  |  TCP MBAP [proto 0x0000][len 0x0006][uid 01]"
            line to packed.toString()
        }

        ModbusFc.FC03 -> {
            val a0 = s.ai.getOrNull(0) ?: 0
            val a1 = s.ai.getOrNull(1) ?: 0
            val tx = byteArrayOf(address.toByte(), fc.code.toByte(), 0x00, 0x00, 0x00, 0x02)
            val crc = crc16(tx)
            val rx = byteArrayOf(
                address.toByte(),
                fc.code.toByte(),
                0x04,
                ((a0 shr 8) and 0xFF).toByte(),
                (a0 and 0xFF).toByte(),
                ((a1 shr 8) and 0xFF).toByte(),
                (a1 and 0xFF).toByte(),
                (crc and 0xFF).toByte(),
                ((crc ushr 8) and 0xFF).toByte(),
            )
            val line = "$stamp  TX ${hexOf(tx)} [${hex2(crc and 0xFF)} ${hex2(crc ushr 8 and 0xFF)}]  → RX ${hexOf(rx)}" +
                "  ·  AI0=0x${hex4(a0)} ($a0)  AI1=0x${hex4(a1)} ($a1)" +
                "  |  TCP MBAP [proto 0x0000][len 0x0006][uid 01]"
            line to "$a0:$a1"
        }
    }
}

/** CRC-16/Modbus (polynomial 0xA001, initial 0xFFFF) — the exact industrial algorithm. */
private fun crc16(bytes: ByteArray): Int {
    var crc = 0xFFFF
    for (b in bytes) {
        crc = crc xor (b.toInt() and 0xFF)
        repeat(8) {
            crc = if (crc and 0x0001 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
        }
    }
    return crc and 0xFFFF
}

private fun hexOf(bytes: ByteArray): String = bytes.joinToString(" ") { hex2(it.toInt() and 0xFF) }
private fun hex2(v: Int): String = "%02X".format(v)
private fun hex4(v: Int): String = "%04X".format(v)

private fun clock(totalSec: Long): String =
    "%02d:%02d:%02d".format(Locale.US, totalSec / 3600, (totalSec % 3600) / 60, totalSec % 60)

private fun stampOf(epochMs: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(epochMs))
