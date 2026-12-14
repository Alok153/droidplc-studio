package com.droidplc.studio.hardware

import android.app.Application
import android.content.Context
import android.hardware.camera2.CameraManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.RunMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/** Per-effect enable flags of the hardware FX bridge. */
data class HardwareFxState(
    val master: Boolean = true,
    val haptics: Boolean = true,
    val speaker: Boolean = true,
    val strobe: Boolean = true,
    val tilt: Boolean = false,
    val torch: Boolean = false,
    val light: Boolean = false,
    /** ✋ hand sensor (hardware IR proximity) toggle + live near/far telemetry. */
    val hand: Boolean = false,
    val handNear: Boolean = false,
    /** Passive ambient lux telemetry (EMA) — pure display, never drives I/O. */
    val luxSmoothed: Float = 0f,
    val luxBaseline: Float = 0f,
)

/** Output indices whose coil description marks them as a motor drive. */
fun motorOutputBits(program: LadderProgram): Set<Int> {
    val bits = mutableSetOf(0) // Q0.0 always honks the motor hum target per spec
    program.rungs.forEach { rung ->
        val out = rung.outputElement
        if (out.type in machineCoilTypes && out.description.uppercase().contains("MOTOR")) {
            bits.add(out.bitIndex)
        }
    }
    return bits.filter { it in 0 until 16 }.toSet()
}

/** Output indices whose coil description contains alarm/siren keywords. */
fun alarmOutputBits(program: LadderProgram): Set<Int> {
    val keywords = listOf("ALARM", "SIREN", "FULL", "FAULT")
    val bits = mutableSetOf<Int>()
    program.rungs.forEach { rung ->
        val out = rung.outputElement
        val d = out.description.uppercase()
        if (out.type in machineCoilTypes && keywords.any { d.contains(it) }) {
            bits.add(out.bitIndex)
        }
    }
    return bits.filter { it in 0 until 16 }.toSet()
}

private val machineCoilTypes = listOf(
    LadderOutputType.COIL,
    LadderOutputType.SET_COIL,
    LadderOutputType.RESET_COIL,
)

/**
 * Phone-hardware I/O bridge: relay-click haptics on output edges, motor pulse hum,
 * piezo siren/chirp synthesis and the accelerometer tilt -> AI0 sensor feed.
 * Lifecycle aware: app pause stops all transient effects; [release] frees everything.
 */
class HardwareIoBridge(
    appContext: Context,
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val analogWriter: (channel: Int, value: Int) -> Unit,
    private val digitalWriter: (bit: Int, on: Boolean) -> Unit = { _, _ -> },
) : SensorEventListener {

    private val app: Context = appContext.applicationContext
    private val state = MutableStateFlow(HardwareFxState())
    val uiState: StateFlow<HardwareFxState> = state.asStateFlow()

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    private var tone: ToneGenerator? = null
    private var motorJob: Job? = null
    private var sirenJob: Job? = null
    private var torchJob: Job? = null
    private var paused = false
    private var disposed = false
    private var baselined = false

    // -- torch (physical rear LED strobe beacon) ------------------------------
    private val cameraManager: CameraManager? =
        app.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private fun setTorchLed(on: Boolean) {
        try {
            cameraManager?.setTorchMode("0", on)
        } catch (e: Exception) {
            // no flash unit / camera in use - silently ignore
        }
    }

    private val lastOutputs = BooleanArray(16)
    private val lastCounters = IntArray(8)

    // -- tilt sensor --------------------------------------------------------

    private val sensorManager: SensorManager? =
        app.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private var smoothAy = 0f
    private var smoothSeeded = false

    private val lifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityPaused(activity: android.app.Activity) = pauseTransient()
        override fun onActivityResumed(activity: android.app.Activity) = resumeTransient()
        override fun onActivityCreated(activity: android.app.Activity, bundle: android.os.Bundle?) = Unit
        override fun onActivityStarted(activity: android.app.Activity) = Unit
        override fun onActivityStopped(activity: android.app.Activity) = Unit
        override fun onActivitySaveInstanceState(activity: android.app.Activity, bundle: android.os.Bundle) = Unit
        override fun onActivityDestroyed(activity: android.app.Activity) = Unit
    }

    init {
        (app as? Application)?.registerActivityLifecycleCallbacks(lifecycleCallbacks)
    }

    // -- UI toggles ------------------------------------------------------------

    fun setMaster(on: Boolean) = state.update { it.copy(master = on) }

    fun setHaptics(on: Boolean) = state.update { it.copy(haptics = on) }

    fun setSpeaker(on: Boolean) = state.update { it.copy(speaker = on) }

    fun setStrobe(on: Boolean) = state.update { it.copy(strobe = on) }

    fun toggleTilt() {
        state.update { it.copy(tilt = !it.tilt) }
        if (state.value.tilt) registerTilt() else unregisterTilt()
    }

    /** Torch strobe: rear LED pulses at 2 Hz while Q0.2 is TRUE during RUN. */
    fun toggleTorch() = state.update { it.copy(torch = !it.torch) }

    /** Ambient lux -> AI1, strictly passive telemetry (never touches I0.0 / I0.4). */
    fun toggleLightSensor() {
        state.update { it.copy(light = !it.light) }
        if (state.value.light) registerLight() else unregisterLight()
    }

    /** ✋ Hand-wave photo-eye on the hardware IR proximity sensor (I0.0 / I0.4). */
    fun toggleHandSensor() {
        state.update { it.copy(hand = !it.hand) }
        if (state.value.hand) registerHandSensor() else unregisterHandSensor()
    }

    /** Short celebratory chime for the LEARN academy challenge pass. */
    fun playSuccess() {
        if (state.value.master && state.value.speaker) {
            try {
                tone()?.startTone(ToneGenerator.TONE_PROP_ACK, 180)
            } catch (e: Exception) {
                // audio busy - ignore
            }
        }
    }

    // -- engine feed -----------------------------------------------------------

    /**
     * Called on every engine snapshot (50 Hz). Detects output edges, counter
     * increments and alarm/motor states and maps them onto the phone hardware.
     */
    fun update(snap: PlcRuntimeSnapshot, alarmBits: Set<Int>, motorBits: Set<Int>) {
        if (disposed || paused) return
        val st = state.value
        val running = snap.mode == RunMode.RUN

        if (!baselined) {
            snap.outputs.forEachIndexed { i, v -> lastOutputs[i] = v }
            snap.counters.forEach { c -> lastCounters[c.index.coerceIn(0, 7)] = c.currentValue }
            baselined = true
        }
        if (!running) {
            stopLoops()
            snap.outputs.forEachIndexed { i, v -> lastOutputs[i] = v }
            snap.counters.forEach { c -> lastCounters[c.index.coerceIn(0, 7)] = c.currentValue }
            return
        }

        // Relay contact snap / release haptics on every Q edge
        snap.outputs.forEachIndexed { i, bit ->
            if (bit != lastOutputs[i] && st.master && st.haptics) {
                oneShot(if (bit) 35L else 15L, if (bit) 255 else 120)
            }
            lastOutputs[i] = bit
        }

        // Scanner chirp when any counter increments (box passed the sensor)
        if (st.master && st.speaker) {
            snap.counters.forEach { c ->
                val idx = c.index.coerceIn(0, 7)
                if (c.currentValue > lastCounters[idx]) chirp()
                lastCounters[idx] = c.currentValue
            }
        } else {
            snap.counters.forEach { c -> lastCounters[c.index.coerceIn(0, 7)] = c.currentValue }
        }

        // Motor pulse hum
        val motorOn = motorBits.any { snap.outputs.getOrNull(it) == true }
        ensureMotorLoop(st.master && st.haptics && motorOn)

        // Alarm / siren beeps
        val alarmOn = alarmBits.any { snap.outputs.getOrNull(it) == true }
        ensureSirenLoop(st.master && st.speaker && alarmOn)

        // Rear LED torch strobe at 2 Hz on the primary alarm output (Q0.2)
        val torchNeeded = st.master && st.torch && running &&
            (snap.outputs.getOrNull(2) == true)
        ensureTorchLoop(torchNeeded)
    }

    // -- lifecycle --------------------------------------------------------------

    /** App paused: silence everything until the next user-visible resume. */
    fun pauseTransient() {
        paused = true
        stopLoops()
    }

    /** Engine flow keeps streaming, so loops restart themselves on the next update. */
    fun resumeTransient() {
        paused = false
    }

    fun release() {
        disposed = true
        stopLoops()
        unregisterTilt()
        unregisterLight()
        unregisterHandSensor()
        tone?.release()
        tone = null
        (app as? Application)?.unregisterActivityLifecycleCallbacks(lifecycleCallbacks)
    }

    private fun stopLoops() {
        motorJob?.cancel(); motorJob = null
        sirenJob?.cancel(); sirenJob = null
        torchJob?.cancel(); torchJob = null
        setTorchLed(false) // never leave the flash burning when stopped/paused
    }

    // -- effect loops ------------------------------------------------------------

    private fun ensureMotorLoop(on: Boolean) {
        if (on && vibrator != null && motorJob == null) {
            motorJob = scope.launch {
                while (isActive) {
                    oneShot(25L, 80)
                    delay(400L)
                }
            }
        } else if (!on && motorJob != null) {
            motorJob?.cancel(); motorJob = null
        }
    }

    private fun ensureSirenLoop(on: Boolean) {
        if (on && sirenJob == null) {
            sirenJob = scope.launch {
                while (isActive) {
                    tone()?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 150)
                    delay(500L)
                }
            }
        } else if (!on && sirenJob != null) {
            sirenJob?.cancel(); sirenJob = null
        }
    }

    /** Physical beacon: 2 Hz rear-LED flash (250 ms ON / 250 ms OFF). */
    private fun ensureTorchLoop(on: Boolean) {
        if (on && torchJob == null) {
            torchJob = scope.launch {
                while (isActive) {
                    setTorchLed(true)
                    delay(250L)
                    setTorchLed(false)
                    delay(250L)
                }
            }
        } else if (!on && torchJob != null) {
            torchJob?.cancel(); torchJob = null
            setTorchLed(false)
        }
    }

    private fun oneShot(ms: Long, amplitude: Int) {
        vibrator?.vibrate(VibrationEffect.createOneShot(ms, amplitude))
    }

    private fun chirp() {
        try {
            tone()?.startTone(ToneGenerator.TONE_PROP_BEEP, 40)
        } catch (e: Exception) {
            // audio device busy - skip
        }
    }

    private fun tone(): ToneGenerator? {
        if (tone == null) {
            tone = try {
                ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            } catch (e: Exception) {
                null
            }
        }
        return tone
    }

    // -- tilt + light sensors ---------------------------------------------------

    private var lightSensorRef: Sensor? = null
    private var lightSeeded = false
    private var smoothedLux = 0f
    private var baselineLux = 0f

    // Sprint 7-fix: the hand-wave photo-eye now lives on the dedicated hardware IR
    // proximity sensor (TYPE_PROXIMITY) — 100% immune to room lighting, AMOLED
    // screen brightness flicker and UI redraws that plagued TYPE_LIGHT triggers.
    private var proximitySensorRef: Sensor? = null
    private var wasNear = false
    private var isFirstProximityEvent = true
    private var lastPulseMs = 0L

    private fun registerTilt() {
        val sm = sensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        smoothSeeded = false
        if (sm != null && sensor != null) {
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        }
    }

    private fun unregisterTilt() {
        val sm = sensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm != null && accel != null) sm.unregisterListener(this, accel)
    }

    private fun registerLight() {
        val sm = sensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_LIGHT)
        if (sm != null && sensor != null) {
            lightSensorRef = sensor
            lightSeeded = false
            smoothedLux = 0f
            baselineLux = 0f
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        }
    }

    private fun unregisterLight() {
        val sm = sensorManager
        val sensor = lightSensorRef
        lightSensorRef = null
        if (sm != null && sensor != null) sm.unregisterListener(this, sensor)
        // Light is strictly passive telemetry now — no I/O bits to release.
        state.update { it.copy(luxSmoothed = 0f, luxBaseline = 0f) }
    }

    private fun registerHandSensor() {
        val sm = sensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        if (sm != null && sensor != null) {
            proximitySensorRef = sensor
            wasNear = false
            isFirstProximityEvent = true   // the enable-sample never fires a pulse
            lastPulseMs = 0L
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
        }
    }

    private fun unregisterHandSensor() {
        val sm = sensorManager
        val sensor = proximitySensorRef
        proximitySensorRef = null
        wasNear = false
        if (sm != null && sensor != null) {
            sm.unregisterListener(this, sensor)
        } else {
            sm?.unregisterListener(this)
        }
        digitalWriter(0, false)
        digitalWriter(4, false)
        state.update { it.copy(handNear = false) }
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> onTiltChanged(event)
            Sensor.TYPE_LIGHT -> onLightChanged(event)
            Sensor.TYPE_PROXIMITY -> onProximityChanged(event)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    // Tilt: accelerometer Y axis (-9.8 .. +9.8) -> AI0 = 0..1000
    private fun onTiltChanged(event: SensorEvent) {
        val y = event.values.getOrNull(1) ?: return
        smoothAy = if (!smoothSeeded) {
            smoothSeeded = true
            y
        } else {
            smoothAy * 0.80f + y * 0.20f
        }
        val unit = ((smoothAy + 9.8f) / 19.6f).coerceIn(0f, 1f)
        analogWriter(0, (unit * 1000f).roundToInt())
    }

    /**
     * Sprint 7-fix: TYPE_LIGHT is now STRICLY passive telemetry — EMA-smoothed
     * ambient lux mapped to AI1 (0..1000) for gauges and comparators. It NEVER
     * touches I0.0 / I0.4, so AMOLED screen flicker or UI brightness changes
     * can never count boxes.
     */
    private fun onLightChanged(event: SensorEvent) {
        val rawLux = event.values.getOrNull(0) ?: return

        smoothedLux = if (!lightSeeded) {
            lightSeeded = true
            rawLux
        } else {
            0.35f * rawLux + 0.65f * smoothedLux
        }
        if (baselineLux <= 0f) baselineLux = max(smoothedLux, 15f)
        if (smoothedLux > baselineLux) baselineLux = smoothedLux

        val maxLux = (lightSensorRef?.maximumRange ?: 2000f).coerceAtLeast(200f)
        analogWriter(1, ((smoothedLux / maxLux) * 1000f).coerceIn(0f, 1000f).roundToInt())

        state.update { st ->
            st.copy(luxSmoothed = smoothedLux, luxBaseline = baselineLux)
        }
    }

    /** [ 🎯 ZERO / CALIBRATE ]: re-baseline the passive lux telemetry. */
    fun lightRecalibrate() {
        if (smoothedLux > 0f) {
            baselineLux = max(smoothedLux, 15f)
            state.update { it.copy(luxBaseline = baselineLux) }
        }
    }

    /**
     * ✋ Sprint 7-fix hand-wave photo-eye on the hardware IR proximity sensor.
     * The IR beam only sees mass within ~5 cm of the top earpiece, so lighting
     * can never spoof it. Strict edge detection:
     *   · the very first callback after enabling the toggle ONLY records state,
     *   · false→true edge (hand enters the beam) + >500 ms cooldown → I0.0 TRUE
     *     and I0.4 TRUE (one pulse per deliberate approach),
     *   · true→false edge (hand removed) → both bits released immediately.
     */
    private fun onProximityChanged(event: SensorEvent) {
        val maxRange = event.sensor.maximumRange.coerceAtLeast(0.1f)
        val isNear = (event.values.getOrNull(0) ?: maxRange) < maxRange

        if (isFirstProximityEvent) {
            isFirstProximityEvent = false
            wasNear = isNear
            state.update { it.copy(handNear = isNear) }
            return
        }

        val nowMs = System.currentTimeMillis()
        when {
            isNear && !wasNear -> {
                if (nowMs - lastPulseMs > 500L) {
                    lastPulseMs = nowMs
                    digitalWriter(0, true)
                    digitalWriter(4, true)
                }
            }

            !isNear && wasNear -> {
                digitalWriter(0, false)
                digitalWriter(4, false)
            }
        }
        wasNear = isNear
        state.update { it.copy(handNear = isNear) }
    }
}
