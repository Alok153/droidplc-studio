package com.droidplc.studio.engine

import com.droidplc.studio.model.InputMode
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.RunMode

// ---------------------------------------------------------------------------
// Live runtime values -------------------------------------------------------
// ---------------------------------------------------------------------------

/** Live IEC timer state (TON or TOF). */
data class TimerLive(
    val index: Int,
    val presetMs: Long = 0,
    val accumulatedMs: Long = 0,
    val inState: Boolean = false,
    val done: Boolean = false,
    val isTof: Boolean = false,
)

/** Live IEC CTU counter state. */
data class CounterLive(
    val index: Int,
    val presetValue: Int = 0,
    val currentValue: Int = 0,
    val done: Boolean = false,
)

/**
 * Per-scan power-flow flags for one rung, computed left to right.
 */
data class LiveRun(
    val rungId: String,
    /** Power arriving at each series cell (wire before the cell's symbol). */
    val cellPowerIn: List<Boolean> = emptyList(),
    /** Power leaving each series cell (wire after the cell's symbol). */
    val cellPowerOut: List<Boolean> = emptyList(),
    /** Is the series contact itself passing (conducting) right now? */
    val cellPassing: List<Boolean> = emptyList(),
    /** Is the parallel (seal) branch contact passing right now? */
    val parallelPassing: Boolean = false,
    /** Does the parallel branch carry power to its downstream node? */
    val parallelCarrying: Boolean = false,
    /** Power at the coil (wire into the output symbol). */
    val outputPower: Boolean = false,
    /** Output element actually writing its bit this scan (ON). */
    val outputEnergized: Boolean = false,
)

/** Immutable snapshot of the whole runtime, emitted to the UI at 50 Hz. */
data class PlcRuntimeSnapshot(
    val mode: RunMode,
    val cycleCount: Long,
    val lastScanTimeUs: Long,
    val inputs: List<Boolean>,
    val inputModes: List<InputMode>,
    val ai: List<Int>,
    val outputs: List<Boolean>,
    val m: List<Boolean>,
    val timers: List<TimerLive>,
    val counters: List<CounterLive>,
    val rungLive: List<LiveRun>,
) {
    fun liveRun(rungId: String): LiveRun? = rungLive.firstOrNull { it.rungId == rungId }
}

// ---------------------------------------------------------------------------
// Internal memory image -----------------------------------------------------
// ---------------------------------------------------------------------------

class TimerState {
    var presetMs: Long = 1000
    var accumulatedMs: Long = 0
    var inState: Boolean = false
    var done: Boolean = false
    var isTof: Boolean = false

    fun reset() {
        accumulatedMs = 0
        inState = false
        done = false
    }
}

class CounterState {
    var presetValue: Int = 5
    var currentValue: Int = 0
    var prevClk: Boolean = false
    var done: Boolean = false

    fun reset() {
        currentValue = 0
        prevClk = false
        done = false
    }
}

/**
 * Full PLC memory image: 16 digital inputs, 16 outputs, 32 internal flags,
 * 2 analog channels, 8 timers and 8 counters.
 */
class PlcMemoryState {
    val inputs = BooleanArray(INPUT_BITS)
    val inputModes = Array(INPUT_BITS) { InputMode.LATCH }
    val outputs = BooleanArray(OUTPUT_BITS)
    val flags = BooleanArray(M_BITS)
    val ai = IntArray(AI_CHANNELS) { 500 }
    val timers = Array(TIMER_COUNT) { TimerState() }
    val counters = Array(COUNTER_COUNT) { CounterState() }

    /** Read any bit operand. */
    fun readBit(location: MemoryLocation, index: Int): Boolean = when (location) {
        MemoryLocation.I -> inputs.getOrNull(index) ?: false
        MemoryLocation.Q -> outputs.getOrNull(index) ?: false
        MemoryLocation.M -> flags.getOrNull(index) ?: false
    }

    /** RESET: clears outputs, flags, timers and counters. Physical inputs untouched. */
    fun resetLogic() {
        outputs.fill(false)
        flags.fill(false)
        timers.forEach { it.reset() }
        counters.forEach { it.reset() }
    }

    companion object {
        const val INPUT_BITS = 16
        const val OUTPUT_BITS = 16
        const val M_BITS = 32
        const val AI_CHANNELS = 2
        const val TIMER_COUNT = 8
        const val COUNTER_COUNT = 8
        const val SCAN_PERIOD_MS = 20L // 50 Hz
    }
}
