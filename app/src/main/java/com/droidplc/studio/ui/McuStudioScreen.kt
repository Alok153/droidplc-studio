package com.droidplc.studio.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.McuMode
import com.droidplc.studio.engine.McuSnapshot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Sprint 7 — [ 🤖 ARDUINO / ASM ] dual-mode microcontroller studio:
 * a virtual Arduino Uno R3 board + peripherals deck on top, a dual-language
 * interpreter (Arduino C++ / 8-bit assembly) underneath, a live CPU register
 * inspector and a 9600-baud serial monitor — plus [ 🔗 PLC BRIDGE MODE ]
 * linking the Arduino pins straight into PLC I/O, AI0 and Q0.0.
 */
@Composable
fun McuStudioScreen(vm: PlcViewModel) {
    val mcuSnap by vm.mcu.snapshot.collectAsState()

    var editorText by rememberSaveable { mutableStateOf(TEMPLATES.first().code) }
    var potValue by rememberSaveable { mutableStateOf(512) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBackground),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        item(key = "header") { McuHeaderPanel(mcuSnap) }
        item(key = "modes") { McuModeSwitcher(mcuSnap) { mode -> vm.mcu.setMode(mode) } }
        item(key = "board") { UnoBoardCanvas(mcuSnap) }
        item(key = "deck") {
            PeripheralsDeck(
                snap = mcuSnap,
                potValue = potValue,
                onPotChange = { raw ->
                    potValue = raw
                    vm.mcu.setPot(raw)
                },
                onButton = { pin, pressed -> vm.mcu.setButton(pin, pressed) },
            )
        }
        item(key = "bridge") { BridgePanel(mcuSnap) { on -> vm.mcu.setBridge(on) } }
        item(key = "editor") {
            McuEditorPanel(
                snap = mcuSnap,
                editorText = editorText,
                onEditorChange = { editorText = it },
                onRun = { vm.mcu.compileAndRun(editorText) },
                onStop = { vm.mcu.stop() },
                onStep = { vm.mcu.stepOne() },
                onReset = { vm.mcu.resetAll() },
            )
        }
        item(key = "templates") {
            McuTemplateRow { template ->
                vm.mcu.setMode(template.mode)
                editorText = template.code
            }
        }
        if (mcuSnap.mode == McuMode.ASM) {
            item(key = "cpu") { AsmRegisterBar(mcuSnap) }
        }
        item(key = "serial") { SerialMonitorPanel(mcuSnap) { vm.mcu.clearSerial() } }
        item(key = "tail") { Box(Modifier.height(14.dp)) }
    }
}

// ---------------------------------------------------------------------------
// Shared chrome
// ---------------------------------------------------------------------------

@Composable
private fun McuPanel(color: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .background(color, RoundedCornerShape(12.dp))
            .border(1.dp, WireGrayDim.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        content = content,
    )
}

@Composable
private fun McuChip(
    label: String,
    active: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Text(
        label,
        fontSize = 9.sp,
        fontWeight = FontWeight.Black,
        fontFamily = FontFamily.Monospace,
        color = if (active) DeepBackground else TextPale,
        maxLines = 2,
        modifier = modifier
            .background(if (active) tint else PanelDarkAlt, RoundedCornerShape(9.dp))
            .border(1.dp, if (active) tint else WireGrayDim.copy(alpha = 0.9f), RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
    )
}

// ---------------------------------------------------------------------------
// Header + mode switcher
// ---------------------------------------------------------------------------

@Composable
private fun McuHeaderPanel(snap: McuSnapshot) {
    McuPanel(PanelDark) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "🤖 ARDUINO / ASM MCU STUDIO",
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                color = NeonGreen,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (snap.running) "● RUNNING" else "○ HALTED",
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                color = if (snap.running) NeonGreen else TextFaint,
                modifier = Modifier
                    .background(
                        (if (snap.running) NeonGreen else WireGrayDim).copy(alpha = 0.15f),
                        RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
        Text(
            "UNO R3 · ATmega328P · 14 D-PINS · 6 PWM · AI ADC · 50 Hz CLOCKS",
            fontSize = 8.5.sp,
            color = TextFaint,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun McuModeSwitcher(snap: McuSnapshot, onSet: (McuMode) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        McuChip(
            label = "♾️ ARDUINO C++ (Uno R3)",
            active = snap.mode == McuMode.ARDUINO,
            tint = CircuitBlue,
            modifier = Modifier.weight(1f),
        ) { onSet(McuMode.ARDUINO) }
        McuChip(
            label = "⚙️ 8-BIT ASSEMBLY (AVR/8051)",
            active = snap.mode == McuMode.ASM,
            tint = TimerGold,
            modifier = Modifier.weight(1f),
        ) { onSet(McuMode.ASM) }
    }
}

// ---------------------------------------------------------------------------
// Virtual Arduino Uno R3 board
// ---------------------------------------------------------------------------

private val UnoPcbTeal = Color(0xFF00878F)
private val PinGlow = Color(0xFF00E5A8)
private val PinOff = Color(0xFF10312B)
private val PwmAmber = Color(0xFFFFC400)

@Composable
private fun UnoBoardCanvas(snap: McuSnapshot) {
    val measurer: TextMeasurer = rememberTextMeasurer()

    McuPanel(PanelDark) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(RoundedCornerShape(10.dp)),
        ) {
            val w = size.width
            val h = size.height

            // ---- PCB body --------------------------------------------------
            drawRoundRect(color = UnoPcbTeal, cornerRadius = CornerRadius(16.dp.toPx() / 2))
            drawRoundRect(
                color = Color.White.copy(alpha = 0.05f),
                topLeft = Offset(w * 0.012f, h * 0.014f),
                size = Size(w * 0.976f, h * 0.972f),
                cornerRadius = CornerRadius(12f, 12f),
            )

            // ---- USB block / power block / ATmega chip ---------------------
            drawRoundRect(
                color = Color(0xFFB9C6CC),
                topLeft = Offset(w * 0.03f, h * 0.05f),
                size = Size(w * 0.13f, h * 0.15f),
                cornerRadius = CornerRadius(6f, 6f),
            )
            drawRoundRect(
                color = Color(0xFF262B26),
                topLeft = Offset(w * 0.19f, h * 0.05f),
                size = Size(w * 0.07f, h * 0.15f),
                cornerRadius = CornerRadius(9f, 9f),
            )
            drawRoundRect(
                color = Color(0xFF0E120E),
                topLeft = Offset(w * 0.32f, h * 0.03f),
                size = Size(w * 0.35f, h * 0.20f),
                cornerRadius = CornerRadius(5f, 5f),
            )
            drawText(
                measurer,
                "ATmega328P",
                topLeft = Offset(w * 0.335f, h * 0.075f),
                style = TextStyle(
                    fontSize = 7.sp,
                    color = Color(0xFF9FE7C8),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                ),
            )
            drawText(
                measurer,
                "ARDUINO UNO R3",
                topLeft = Offset(w * 0.695f, h * 0.04f),
                style = TextStyle(
                    fontSize = 7.sp,
                    color = Color.White.copy(alpha = 0.85f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                ),
            )

            // ---- onboard L / TX / RX LEDs ----------------------------------
            val ledR = 4.5f
            val indicatorSpecs = listOf(
                "L" to snap.pins[13],
                "TX" to snap.serialBlink,
                "RX" to snap.serialBlink,
            )
            indicatorSpecs.forEachIndexed { i, (label, on) ->
                val cx = w * (0.735f + i * 0.082f)
                val cy = h * 0.135f
                if (on) drawCircle(PinGlow.copy(alpha = 0.30f), ledR * 2.1f, Offset(cx, cy))
                drawCircle(if (on) PinGlow else PinOff, ledR, Offset(cx, cy))
                drawText(
                    measurer,
                    label,
                    topLeft = Offset(cx - 6f, cy + 7f),
                    style = TextStyle(
                        fontSize = 6.sp,
                        color = Color.White.copy(alpha = 0.9f),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                    ),
                )
            }

            // ---- digital pins D0..D13 ---------------------------------------
            val pinCount = 14
            val rowStartX = w * 0.035f
            val cell = (w * 0.93f) / pinCount
            val pinSize = min(cell * 0.55f, h * 0.085f)
            val pinY = h * 0.395f
            for (i in 0 until pinCount) {
                val cx = rowStartX + cell * i + cell / 2
                val on = snap.pins[i]
                drawText(
                    measurer,
                    "D$i",
                    topLeft = Offset(cx - 7f, pinY - 24f),
                    style = TextStyle(
                        fontSize = 6.sp,
                        color = Color.White.copy(alpha = 0.75f),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                    ),
                )
                if (on) {
                    drawCircle(PinGlow.copy(alpha = 0.25f), pinSize * 1.35f, Offset(cx, pinY))
                }
                drawRoundRect(
                    color = if (on) PinGlow else PinOff,
                    topLeft = Offset(cx - pinSize / 2, pinY - pinSize / 2),
                    size = Size(pinSize, pinSize),
                    cornerRadius = CornerRadius(3f, 3f),
                )
            }
            drawText(
                measurer,
                "DIGITAL ROW   ·   BRIDGE: D13→I0.0   D12→I0.1   Q0.0→D2",
                topLeft = Offset(w * 0.035f, pinY + 15f),
                style = TextStyle(
                    fontSize = 6.sp,
                    color = Color(0xFFE8FBF3).copy(alpha = 0.85f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                ),
            )

            // ---- PWM duty bars (~D3 D5 D6 D9 D10 D11) -----------------------
            val pwmPins = listOf(3, 5, 6, 9, 10, 11)
            val barTop = h * 0.625f
            val barHeight = h * 0.135f
            drawText(
                measurer,
                "PWM ~DUTY 0..255",
                topLeft = Offset(w * 0.035f, barTop - 15f),
                style = TextStyle(
                    fontSize = 6.sp,
                    color = Color(0xFFE8FBF3).copy(alpha = 0.7f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                ),
            )
            val pwmZoneStart = w * 0.035f
            val pwmZoneWidth = w * 0.525f
            val barCell = pwmZoneWidth / pwmPins.size
            pwmPins.forEachIndexed { idx, pin ->
                val duty = snap.pwm.getOrNull(idx) ?: 0
                val x0 = pwmZoneStart + barCell * idx
                val barW = barCell * 0.60f
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.35f),
                    topLeft = Offset(x0, barTop),
                    size = Size(barW, barHeight),
                    cornerRadius = CornerRadius(3f, 3f),
                )
                val fillH = barHeight * (duty / 255f)
                if (fillH > 1f) {
                    drawRoundRect(
                        color = PwmAmber,
                        topLeft = Offset(x0, barTop + barHeight - fillH),
                        size = Size(barW, fillH),
                        cornerRadius = CornerRadius(3f, 3f),
                    )
                }
                drawText(
                    measurer,
                    "~D$pin",
                    topLeft = Offset(x0 - 1f, barTop + barHeight + 3f),
                    style = TextStyle(
                        fontSize = 6.sp,
                        color = Color.White.copy(alpha = 0.8f),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                    ),
                )
            }

            // ---- analog inputs A0..A5 ---------------------------------------
            val aStart = w * 0.59f
            val aCell = (w * 0.375f) / 6f
            val aY = h * 0.70f
            drawText(
                measurer,
                "ADC IN",
                topLeft = Offset(aStart, aY - 15f),
                style = TextStyle(
                    fontSize = 6.sp,
                    color = Color(0xFFE8FBF3).copy(alpha = 0.7f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                ),
            )
            for (ch in 0..5) {
                drawText(
                    measurer,
                    "A$ch:${snap.analogs.getOrNull(ch) ?: 0}",
                    topLeft = Offset(aStart + aCell * ch, aY),
                    style = TextStyle(
                        fontSize = 5.5.sp,
                        color = Color(0xFFE8FBF3),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                    ),
                )
            }
            drawText(
                measurer,
                "POT A0 → analogRead(A0)",
                topLeft = Offset(w * 0.59f, h * 0.82f),
                style = TextStyle(
                    fontSize = 5.5.sp,
                    color = Color(0xFFE8FBF3).copy(alpha = 0.8f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                ),
            )

            // ---- power silks -------------------------------------------------
            drawText(
                measurer,
                "5V · 3V3 · GND · RESET — 16 MHz QUARTZ · SERIAL 9600 BAUD",
                topLeft = Offset(w * 0.035f, h * 0.925f),
                style = TextStyle(
                    fontSize = 6.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Peripheral deck: 7-segment · servo · 16x2 LCD · pushbuttons · A0 pot
// ---------------------------------------------------------------------------

private val SevenSegPatterns = listOf(
    setOf('a', 'b', 'c', 'd', 'e', 'f'),      // 0
    setOf('b', 'c'),                           // 1
    setOf('a', 'b', 'd', 'e', 'g'),            // 2
    setOf('a', 'b', 'c', 'd', 'g'),            // 3
    setOf('b', 'c', 'f', 'g'),                 // 4
    setOf('a', 'c', 'd', 'f', 'g'),            // 5
    setOf('a', 'c', 'd', 'e', 'f', 'g'),       // 6
    setOf('a', 'b', 'c'),                      // 7
    setOf('a', 'b', 'c', 'd', 'e', 'f', 'g'),  // 8
    setOf('a', 'b', 'c', 'd', 'f', 'g'),       // 9
    setOf('a', 'b', 'c', 'e', 'f', 'g'),       // A
    setOf('c', 'd', 'e', 'f', 'g'),            // b
    setOf('a', 'd', 'e', 'f'),                 // C
    setOf('b', 'c', 'd', 'e', 'g'),            // d
    setOf('a', 'd', 'e', 'f', 'g'),            // E
    setOf('a', 'e', 'f', 'g'),                 // F
)

@Composable
private fun PeripheralsDeck(
    snap: McuSnapshot,
    potValue: Int,
    onPotChange: (Int) -> Unit,
    onButton: (Int, Boolean) -> Unit,
) {
    McuPanel(PanelDark) {
        val measurer: TextMeasurer = rememberTextMeasurer()
        Text(
            "🔌 CONNECTED VIRTUAL PERIPHERALS",
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            color = TimerGold,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SevenSegCanvas(digit = snap.sevenSeg)
                Text(
                    "7-SEG · D2..D8",
                    fontSize = 7.sp,
                    color = TextFaint,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ServoCanvas(angle = snap.servoAngle, measurer = measurer)
                Text(
                    "SERVO D9 · ${snap.servoAngle}°",
                    fontSize = 7.sp,
                    color = TextFaint,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Top,
            ) {
                IndustrialLcd(top = snap.lcdTop, bottom = snap.lcdBottom)
                Text(
                    "16x2 CHARACTER LCD",
                    fontSize = 7.sp,
                    color = TextFaint,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PressChip(
                label = "⬇ PUSH D2",
                onHold = { onButton(2, true) },
                onRelease = { onButton(2, false) },
            )
            PressChip(
                label = "⬇ PUSH D3",
                onHold = { onButton(3, true) },
                onRelease = { onButton(3, false) },
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "🎚️ POT A0 = $potValue / 1023",
            fontSize = 8.sp,
            fontWeight = FontWeight.Black,
            color = CircuitBlue,
            fontFamily = FontFamily.Monospace,
        )
        Slider(
            value = potValue / 1023f,
            onValueChange = { onPotChange((it * 1023f).roundToInt()) },
            valueRange = 0f..1f,
        )
    }
}

@Composable
private fun SevenSegCanvas(digit: Int) {
    Canvas(
        modifier = Modifier
            .size(width = 56.dp, height = 92.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF140D0C)),
    ) {
        val w = size.width
        val hh = size.height
        val lit = SevenSegPatterns.getOrNull(digit.coerceIn(0, 15)) ?: emptySet()
        val onSeg = Color(0xFFFF2A2A)
        val offSeg = Color(0xFFFF2A2A).copy(alpha = 0.10f)

        fun seg(p1: Offset, p2: Offset, name: Char) {
            drawLine(
                color = if (name in lit) onSeg else offSeg,
                start = p1,
                end = p2,
                strokeWidth = w * 0.13f,
                cap = StrokeCap.Round,
            )
        }
        seg(Offset(w * 0.28f, hh * 0.09f), Offset(w * 0.72f, hh * 0.09f), 'a')
        seg(Offset(w * 0.76f, hh * 0.15f), Offset(w * 0.76f, hh * 0.45f), 'b')
        seg(Offset(w * 0.76f, hh * 0.55f), Offset(w * 0.76f, hh * 0.85f), 'c')
        seg(Offset(w * 0.28f, hh * 0.91f), Offset(w * 0.72f, hh * 0.91f), 'd')
        seg(Offset(w * 0.24f, hh * 0.55f), Offset(w * 0.24f, hh * 0.85f), 'e')
        seg(Offset(w * 0.24f, hh * 0.15f), Offset(w * 0.24f, hh * 0.45f), 'f')
        seg(Offset(w * 0.30f, hh * 0.50f), Offset(w * 0.70f, hh * 0.50f), 'g')
    }
}

@Composable
private fun ServoCanvas(angle: Int, measurer: TextMeasurer) {
    Canvas(
        modifier = Modifier
            .size(width = 92.dp, height = 92.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF101E1A)),
    ) {
        val w = size.width
        val hh = size.height
        val cx = w / 2f
        val cy = hh * 0.62f
        val radius = min(w, hh) * 0.34f

        // servo body base
        drawRoundRect(
            color = Color(0xFF1B3029),
            topLeft = Offset(0f, hh * 0.55f),
            size = Size(w, hh * 0.45f),
            cornerRadius = CornerRadius(6f, 6f),
        )
        // 0..180° sweep track (top semicircle)
        drawArc(
            color = WireGrayDim,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - radius, cy - radius),
            size = Size(radius * 2f, radius * 2f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f),
        )
        // ticks every 30°
        listOf(0, 30, 60, 90, 120, 150, 180).forEach { t ->
            val rad = Math.toRadians(180.0 + t)
            drawLine(
                color = WireGray,
                start = Offset(
                    cx + (radius - 3f) * kotlin.math.cos(rad).toFloat(),
                    cy + (radius - 3f) * kotlin.math.sin(rad).toFloat(),
                ),
                end = Offset(
                    cx + (radius + 5f) * kotlin.math.cos(rad).toFloat(),
                    cy + (radius + 5f) * kotlin.math.sin(rad).toFloat(),
                ),
                strokeWidth = 1.5f,
            )
        }
        // 0/90/180 scale labels
        listOf(0 to "0°", 90 to "90°", 180 to "180°").forEach { (t, label) ->
            val rad = Math.toRadians(180.0 + t)
            drawText(
                measurer,
                label,
                topLeft = Offset(
                    cx + (radius + 12f) * kotlin.math.cos(rad).toFloat() - 9f,
                    cy + (radius + 12f) * kotlin.math.sin(rad).toFloat() - 5f,
                ),
                style = TextStyle(
                    fontSize = 6.sp,
                    color = TextFaint,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                ),
            )
        }
        // arm
        val armRad = Math.toRadians(180.0 + angle)
        val armLen = radius * 0.88f
        drawLine(
            color = NeonGreen,
            start = Offset(cx, cy),
            end = Offset(
                cx + armLen * kotlin.math.cos(armRad).toFloat(),
                cy + armLen * kotlin.math.sin(armRad).toFloat(),
            ),
            strokeWidth = 4.5f,
            cap = StrokeCap.Round,
        )
        drawCircle(CircuitBlue, 5.5f, Offset(cx, cy))
    }
}

@Composable
private fun IndustrialLcd(top: String, bottom: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF8CB544), RoundedCornerShape(6.dp))
            .border(2.dp, Color(0xFF2C3A17), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        LcdRowText(top)
        LcdRowText(bottom)
    }
}

@Composable
private fun LcdRowText(row: String) {
    Text(
        row.padEnd(16).take(16),
        fontSize = 10.5.sp,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Black,
        color = Color(0xFF1B240F),
    )
}

@Composable
private fun PressChip(label: String, onHold: () -> Unit, onRelease: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    Text(
        label,
        fontSize = 10.sp,
        fontWeight = FontWeight.Black,
        fontFamily = FontFamily.Monospace,
        color = if (pressed) DeepBackground else TextPale,
        modifier = Modifier
            .background(if (pressed) NeonGreen else PanelDarkAlt, RoundedCornerShape(9.dp))
            .border(1.dp, if (pressed) NeonGreen else WireGrayDim.copy(alpha = 0.9f), RoundedCornerShape(9.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onHold()
                        tryAwaitRelease()
                        pressed = false
                        onRelease()
                    },
                )
            }
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

// ---------------------------------------------------------------------------
// [ 🔗 PLC BRIDGE MODE ]
// ---------------------------------------------------------------------------

@Composable
private fun BridgePanel(snap: McuSnapshot, onSet: (Boolean) -> Unit) {
    McuPanel(PanelDark) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "🔗 PLC BRIDGE MODE",
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                color = if (snap.bridge) NeonGreen else TextFaint,
                modifier = Modifier.weight(1f),
            )
            McuChip(
                label = if (snap.bridge) "ON — LINKED" else "OFF",
                active = snap.bridge,
                tint = NeonGreen,
            ) { onSet(!snap.bridge) }
        }
        Text(
            "D13→I0.0 · D12→I0.1 · PWM D9→AI0 · Q0.0→D2 — the board shares the " +
                "PLC's 50 Hz scan loop, so both machines talk in real time.",
            fontSize = 8.sp,
            color = TextFaint,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Code editor + controls
// ---------------------------------------------------------------------------

@Composable
private fun McuEditorPanel(
    snap: McuSnapshot,
    editorText: String,
    onEditorChange: (String) -> Unit,
    onRun: () -> Unit,
    onStop: () -> Unit,
    onStep: () -> Unit,
    onReset: () -> Unit,
) {
    McuPanel(PanelDark) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "⌨️ SOURCE EDITOR",
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                color = NeonGreen,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (snap.mode == McuMode.ASM) "AVR / 8051 ASM" else "ARDUINO C++",
                fontSize = 8.sp,
                fontWeight = FontWeight.Black,
                fontFamily = FontFamily.Monospace,
                color = if (snap.mode == McuMode.ASM) TimerGold else CircuitBlue,
            )
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = editorText,
            onValueChange = onEditorChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            textStyle = TextStyle(
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = TextPale,
            ),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            McuChip("▶ RUN", snap.running, NeonGreen) { onRun() }
            McuChip("⏹ STOP", false, WireGrayDim) { onStop() }
            if (snap.mode == McuMode.ASM) {
                McuChip("⏭ STEP", false, CircuitBlue) { onStep() }
            }
            McuChip("⟲ RESET", false, DestructiveRed) { onReset() }
        }
        snap.error?.let { err ->
            Spacer(Modifier.height(6.dp))
            Text(
                "⚠ $err",
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                color = DestructiveRed,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (snap.mode == McuMode.ASM) {
                "ISA: LDI MOV ADD SUB INC DEC AND OR XOR CMP CPI JMP RJMP " +
                    "BREQ BRNE JZ JNZ SBI CBI OUT IN NOP · regs R0..R7 · PORTB / PIND"
            } else {
                "API: pinMode digitalWrite digitalRead analogRead analogWrite delay " +
                    "Serial.println servo.write lcd.print lcd.setCursor sevenSegWrite · if/else · vars"
            },
            fontSize = 7.5.sp,
            color = TextFaint,
            fontFamily = FontFamily.Monospace,
        )
    }
}

// ---------------------------------------------------------------------------
// 4 one-tap templates
// ---------------------------------------------------------------------------

private data class McuTemplate(
    val title: String,
    val subtitle: String,
    val mode: McuMode,
    val code: String,
)

private val TEMPLATES = listOf(
    McuTemplate(
        "Arduino 1 · Blink D13 + Servo Sweep + 16x2 LCD Counter",
        "digitalWrite · delay · lcd · servo · 7-seg",
        McuMode.ARDUINO,
        """
        // ARDUINO 1 · Blink D13 + Servo Sweep + 16x2 LCD Counter
        int count = 0;

        void setup() {
          pinMode(13, OUTPUT);
          Serial.begin(9600);
          lcd.print("MCU STUDIO R3");
        }

        void loop() {
          digitalWrite(13, HIGH);
          delay(250);
          digitalWrite(13, LOW);
          delay(250);
          count = count + 1;
          lcd.setCursor(0, 1);
          lcd.print(count);
          servo.write((count % 2) * 90 + 45);
          sevenSegWrite(count % 10);
          Serial.println(count);
        }
        """.trimIndent(),
    ),
    McuTemplate(
        "Arduino 2 · A0 Temp Sensor → PWM Fan Control + PLC Bridge",
        "analogRead · analogWrite · if/else · bridge AI0",
        McuMode.ARDUINO,
        """
        // ARDUINO 2 · A0 Temp Sensor -> PWM Fan Control + PLC Bridge
        void setup() {
          Serial.begin(9600);
          lcd.print("A0 FAN CTRL");
        }

        void loop() {
          int temp = analogRead(A0);
          analogWrite(9, temp / 4);        // PWM D9 duty -> PLC AI0 (BRIDGE MODE)
          servo.write(temp / 6);
          sevenSegWrite(temp / 64);
          if (temp > 600) {
            digitalWrite(13, HIGH);
            Serial.println("HOT  FAN HIGH");
          } else {
            digitalWrite(13, LOW);
            Serial.println("COOL FAN PWM");
          }
          delay(100);
        }
        """.trimIndent(),
    ),
    McuTemplate(
        "Assembly 1 · 8-Bit Binary LED Chaser & Counter (OUT / BRNE)",
        "LDI · INC · ADD · OUT PORTB · BRNE",
        McuMode.ASM,
        """
        ; ASM 1 · 8-Bit Binary LED Chaser & Counter (LDI/INC/OUT/BRNE)
        LDI R0, 0
        LDI R1, 1
        TOP: OUT PORTB, R1
        INC R0
        ADD R1, R1
        CPI R0, 10
        BRNE TOP
        LDI R0, 0
        LDI R1, 1
        JMP TOP
        """.trimIndent(),
    ),
    McuTemplate(
        "Assembly 2 · Pin Input Polling & ALU Math (IN / PIND / SBI)",
        "IN PIND · AND · CPI · ADD · OUT PORTB",
        McuMode.ASM,
        """
        ; ASM 2 · Pin Input Polling & ALU Math (IN/CPI/ADD/OUT)
        ; Hold PUSH D2 — the CPU counts Q0.0 pulses on the PORTB bus.
        LDI R7, 64
        POLL: IN R1, PIND
        LDI R2, 4
        AND R2, R1
        CPI R2, 0
        BREQ NOBTN
        LDI R3, 1
        ADD R4, R3
        OUT PORTB, R4
        NOBTN: NOP
        JMP POLL
        """.trimIndent(),
    ),
)

@Composable
private fun McuTemplateRow(onLoad: (McuTemplate) -> Unit) {
    McuPanel(PanelDarkAlt) {
        Text(
            "📋 1-TAP TEMPLATES (4)",
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            color = CircuitBlue,
        )
        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TEMPLATES.forEach { template ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PanelDark, RoundedCornerShape(9.dp))
                        .border(1.dp, WireGrayDim.copy(alpha = 0.9f), RoundedCornerShape(9.dp))
                        .clickable { onLoad(template) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            template.title,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Black,
                            color = TextPale,
                        )
                        Text(
                            template.subtitle,
                            fontSize = 7.5.sp,
                            color = TextFaint,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    Text(
                        if (template.mode == McuMode.ASM) "⚙️ ASM" else "♾️ C++",
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Black,
                        color = if (template.mode == McuMode.ASM) TimerGold else CircuitBlue,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Live CPU register & flag inspector (assembly mode)
// ---------------------------------------------------------------------------

@Composable
private fun AsmRegisterBar(snap: McuSnapshot) {
    McuPanel(PanelDark) {
        Text(
            "🧮 LIVE CPU REGISTERS & FLAGS — 1 INSTRUCTION PER 50 Hz CLOCK",
            fontSize = 10.sp,
            fontWeight = FontWeight.Black,
            color = TimerGold,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RegChip("PC", snap.pc.toString(), CircuitBlue)
            RegChip("SP", "0x" + snap.sp.toString(16).uppercase(), WireGray)
            RegChip("Z", if (snap.zFlag) "1" else "0", if (snap.zFlag) NeonGreen else WireGray)
            RegChip("C", if (snap.cFlag) "1" else "0", if (snap.cFlag) TimerGold else WireGray)
            for (r in 0..7) {
                RegChip(
                    "R$r",
                    "0x" + snap.registers.getOrNull(r).let { (it ?: 0).coerceIn(0, 255) }
                        .toString(16).uppercase().padStart(2, '0'),
                    if ((snap.registers.getOrNull(r) ?: 0) != 0) TextPale else WireGray,
                )
            }
            val portb = (0..7).joinToString("") { if (snap.pins.getOrNull(it) == true) "1" else "0" }
            RegChip("PORTB", portb, PinGlow)
        }
    }
}

@Composable
private fun RegChip(name: String, value: String, valueColor: Color) {
    Column(
        modifier = Modifier
            .background(PanelDarkAlt, RoundedCornerShape(8.dp))
            .border(1.dp, WireGrayDim, RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            name,
            fontSize = 6.5.sp,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.Monospace,
            color = TextFaint,
        )
        Text(
            value,
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            fontFamily = FontFamily.Monospace,
            color = valueColor,
        )
    }
}

// ---------------------------------------------------------------------------
// Serial monitor (9600 baud)
// ---------------------------------------------------------------------------

@Composable
private fun SerialMonitorPanel(snap: McuSnapshot, onClear: () -> Unit) {
    McuPanel(PanelDarkAlt) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "📺 SERIAL MONITOR",
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                color = CircuitBlue,
                modifier = Modifier.weight(1f),
            )
            Text(
                "9600 BAUD · 8N1",
                fontSize = 8.sp,
                color = TextFaint,
                fontFamily = FontFamily.Monospace,
            )
            Spacer(Modifier.width(8.dp))
            McuChip("CLEAR", false, WireGrayDim) { onClear() }
        }
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .background(Color(0xFF060D0A), RoundedCornerShape(8.dp))
                .border(1.dp, WireGrayDim.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
        ) {
            val lines = snap.serialLines.takeLast(12)
            if (lines.isEmpty()) {
                Text(
                    "· waiting for Serial.println() output…",
                    fontSize = 7.5.sp,
                    color = TextFaint,
                    fontFamily = FontFamily.Monospace,
                )
            } else {
                lines.forEach { line ->
                    Text(
                        line,
                        fontSize = 7.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = TextPale,
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "RX " + if (snap.serialBlink) "●" else "○",
                fontSize = 7.sp,
                color = if (snap.serialBlink) PinGlow else TextFaint,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f),
            )
            Text(
                "TX flash = ${snap.serialLines.size} lines buffered",
                fontSize = 7.sp,
                color = TextFaint,
                fontFamily = FontFamily.Monospace,
            )
        }
    }
}
