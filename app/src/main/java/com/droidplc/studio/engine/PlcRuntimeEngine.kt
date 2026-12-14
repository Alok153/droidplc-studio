package com.droidplc.studio.engine

import com.droidplc.studio.model.InputMode
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind
import com.droidplc.studio.model.RunMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * I/O force mode of one output LED — commissioning-grade override, exactly like
 * Siemens / Allen-Bradley online forcing: NONE = follow logic, FORCE_ON =
 * memory image pinned TRUE (logic reads it too), FORCE_OFF = pinned FALSE.
 */
enum class ForceMode { NORMAL, FORCE_ON, FORCE_OFF }

/**
 * Deterministic PLC virtual machine.
 *
 * Executes a full IEC 61131-3 style scan cycle every [PlcMemoryState.SCAN_PERIOD_MS] ms:
 *   A. Read inputs (virtual, already in the memory image).
 *   B. Evaluate every rung left-to-right, top-to-bottom, computing power-flow booleans.
 *   C. Update timers / counters and write coil outputs.
 *   D. Apply output force overrides (commissioning).
 *   E. Publish a [PlcRuntimeSnapshot] to the StateFlow for the UI.
 */
class PlcRuntimeEngine(initialProgram: LadderProgram) {

    private val lock = Any()
    private val memory = PlcMemoryState()
    private var program: LadderProgram = initialProgram
    private var mode: RunMode = RunMode.STOP
    private var cycleCount: Long = 0L
    private var lastScanTimeUs: Long = 0L
    private var liveRungs: List<LiveRun> = emptyList()
    private var loopStarted = false

    private val _snapshot = MutableStateFlow(capture())
    val snapshot = _snapshot.asStateFlow()

    // -- Program -----------------------------------------------------------

    fun setProgram(newProgram: LadderProgram) = synchronized(lock) {
        program = newProgram
        publish()
    }

    // -- Output forcing -------------------------------------------------------

    private val outputForces = LinkedHashMap<Int, ForceMode>()

    /** Cycles an output force override from the I/O rack long-press. */
    fun setOutputForce(bitIndex: Int, mode: ForceMode) = synchronized(lock) {
        if (bitIndex in memory.outputs.indices) {
            if (mode == ForceMode.NORMAL) outputForces.remove(bitIndex) else outputForces[bitIndex] = mode
            publish()
        }
    }

    fun currentForces(): Map<Int, ForceMode> = synchronized(lock) { outputForces.toMap() }

    // -- SCADA supervisory write-pins -------------------------------------------

    /**
     * One-shot output overlay from the Sprint 6 SCADA auto-PID supervisor: applied
     * to the physical output image for the NEXT scan only. If the SCADA master
     * stops polling (tab closed, app backgrounded), its writes lapse and program
     * logic takes the valves back automatically — a fail-safe like real MTU polls.
     */
    @Volatile
    private var supervisorPins: Map<Int, Boolean> = emptyMap()

    fun applySupervisorPins(pins: Map<Int, Boolean>) {
        supervisorPins = pins.filterKeys { it in memory.outputs.indices }
    }

    // -- Run mode -----------------------------------------------------------

    fun setMode(newMode: RunMode) = synchronized(lock) {
        mode = newMode
        if (newMode == RunMode.STOP) {
            liveRungs = emptyList()
        }
        publish()
    }

    fun startLoop(scope: CoroutineScope) {
        val alreadyStarted = synchronized(lock) {
            val started = loopStarted
            loopStarted = true
            started
        }
        if (alreadyStarted) return
        scope.launch {
            while (isActive) {
                val shouldScan = synchronized(lock) { mode == RunMode.RUN }
                if (shouldScan) {
                    executeScan()
                    delay(PlcMemoryState.SCAN_PERIOD_MS)
                } else {
                    delay(60)
                }
            }
        }
    }

    /** One single scan cycle (SINGLE-SCAN STEP button). While RUN the continuous loop drives scans. */
    fun singleScan() = synchronized(lock) {
        executeScan()
        publish()
    }

    /** RESET: clears outputs, flags, timers, counters, the cycle counter, any I/O forces and SCADA pins. */
    fun resetLogic() = synchronized(lock) {
        memory.resetLogic()
        outputForces.clear()
        supervisorPins = emptyMap()
        cycleCount = 0L
        lastScanTimeUs = 0L
        liveRungs = emptyList()
        publish()
    }

    // -- Virtual I/O ---------------------------------------------------------

    fun setInputBit(bitIndex: Int, value: Boolean) = synchronized(lock) {
        if (bitIndex in memory.inputs.indices) {
            memory.inputs[bitIndex] = value
            publish()
        }
    }

    fun toggleInput(bitIndex: Int) = synchronized(lock) {
        if (bitIndex in memory.inputs.indices) {
            memory.inputs[bitIndex] = !memory.inputs[bitIndex]
            publish()
        }
    }

    fun setInputMode(bitIndex: Int, inputMode: InputMode) = synchronized(lock) {
        if (bitIndex in memory.inputModes.indices) {
            memory.inputModes[bitIndex] = inputMode
            if (inputMode == InputMode.MOMENTARY) memory.inputs[bitIndex] = false
            publish()
        }
    }

    fun setAnalog(channel: Int, value: Int) = synchronized(lock) {
        if (channel in memory.ai.indices) {
            memory.ai[channel] = value.coerceIn(0, 1000)
            publish()
        }
    }

    // -- Scan cycle -----------------------------------------------------------

    private fun executeScan() {
        val t0 = System.nanoTime()
        val dt = PlcMemoryState.SCAN_PERIOD_MS
        val live = ArrayList<LiveRun>(program.rungs.size)
        for (rung in program.rungs) {
            live.add(evaluateRung(rung, dt))
        }
        liveRungs = live
        // D. Commissioning force overrides pin the physical output image.
        for ((bit, mode) in outputForces) {
            memory.outputs[bit] = mode == ForceMode.FORCE_ON
        }
        // E. SCADA supervisory overlay: one-shot per scan, lapses when unpolled.
        val pins = supervisorPins
        if (pins.isNotEmpty()) {
            for ((bit, on) in pins) {
                memory.outputs[bit] = on
            }
            supervisorPins = emptyMap()
        }
        cycleCount++
        lastScanTimeUs = (System.nanoTime() - t0) / 1000
    }

    /**
     * Step B/C: evaluate one rung left-to-right and compute power flow for
     * every cell, the parallel branch and the output of the rung.
     */
    private fun evaluateRung(rung: LadderRung, dtMs: Long): LiveRun {
        val main = rung.mainBranch
        val passing = main.map { contactPasses(it) }
        val powerIn = BooleanArray(main.size) { false }
        var p = true
        for (i in main.indices) {
            powerIn[i] = p
            p = p && passing[i]
        }

        // Parallel OR branch wired in parallel with the FIRST series slot:
        //   rail > [ main[0] || parallel ] > main[1..n] > coil
        // The merge replaces the power at the node right after slot 0, then that
        // power must still be gated through the remaining series contacts.
        val par = rung.parallelBranch.firstOrNull()
        var parallelPassing = false
        var powerAfterSlot0 = if (main.isNotEmpty()) powerIn[0] && passing[0] else false
        if (par != null) {
            parallelPassing = contactPasses(par)
            powerAfterSlot0 = if (main.isNotEmpty()) (powerIn[0] && passing[0]) || parallelPassing else parallelPassing
            p = powerAfterSlot0
            for (i in 1 until main.size) {
                p = p && passing[i]
            }
        }
        val outputPower = p

        // Power out of each cell = the wire segment leaving its symbol.
        val cellPowerOut = BooleanArray(main.size) { false }
        for (i in main.indices) {
            when {
                i == 0 -> if (main.size == 1) outputPower else powerAfterSlot0
                i == main.size - 1 -> outputPower
                else -> powerAfterSlot0 && passing.drop(1).take(i).all { it }
            }.let { cellPowerOut[i] = it }
        }

        val energized = applyOutput(rung.outputElement, outputPower, dtMs)

        return LiveRun(
            rungId = rung.id,
            cellPowerIn = powerIn.toList(),
            cellPowerOut = cellPowerOut.toList(),
            cellPassing = passing,
            parallelPassing = parallelPassing,
            parallelCarrying = par != null && (parallelPassing || (main.isNotEmpty() && powerIn[0])),
            outputPower = outputPower,
            outputEnergized = energized,
        )
    }

    /** Does this contact/compare element conduct power right now? */
    private fun contactPasses(element: LadderElement): Boolean = when (element.type) {
        LadderElementType.NO_CONTACT -> readBitOperand(element)
        LadderElementType.NC_CONTACT -> !readBitOperand(element)
        LadderElementType.COMPARE_GT -> (memory.ai.getOrNull(element.aiChannel) ?: 0) > element.compareConstant
        LadderElementType.COMPARE_LT -> (memory.ai.getOrNull(element.aiChannel) ?: 0) < element.compareConstant
    }

    private fun readBitOperand(element: LadderElement): Boolean = when (element.operandKind) {
        OperandKind.BIT -> memory.readBit(element.location, element.bitIndex)
        OperandKind.TIMER_DONE -> memory.timers.getOrNull(element.bitIndex)?.done ?: false
        OperandKind.COUNTER_DONE -> memory.counters.getOrNull(element.bitIndex)?.done ?: false
    }

    /**
     * Step C: write coils and drive timer / counter function blocks.
     * Returns true when the element writes its output bit this scan.
     */
    private fun applyOutput(
        out: LadderOutputElement,
        power: Boolean,
        dtMs: Long,
    ): Boolean = when (out.type) {
        LadderOutputType.COIL -> {
            writeBit(out.location, out.bitIndex, power)
            power
        }

        LadderOutputType.SET_COIL -> {
            if (power) writeBit(out.location, out.bitIndex, true)
            power
        }

        LadderOutputType.RESET_COIL -> {
            if (power) writeBit(out.location, out.bitIndex, false)
            power
        }

        LadderOutputType.TON_TIMER -> {
            val t = memory.timers.getOrNull(out.timerIndex) ?: return false
            t.isTof = false
            t.presetMs = out.presetMs
            if (power) {
                t.inState = true
                t.accumulatedMs = (t.accumulatedMs + dtMs).coerceAtMost(out.presetMs)
                t.done = t.accumulatedMs >= out.presetMs
            } else {
                t.inState = false
                t.accumulatedMs = 0
                t.done = false
            }
            power
        }

        LadderOutputType.TOF_TIMER -> {
            val t = memory.timers.getOrNull(out.timerIndex) ?: return false
            t.isTof = true
            t.presetMs = out.presetMs
            if (power) {
                t.inState = true
                t.accumulatedMs = 0
                t.done = true
            } else {
                t.inState = false
                // Off-delay: keep done TRUE while the delay is elapsing.
                t.accumulatedMs = (t.accumulatedMs + dtMs).coerceAtMost(out.presetMs)
                t.done = t.accumulatedMs < out.presetMs
            }
            power
        }

        LadderOutputType.CTU_COUNTER -> {
            val c = memory.counters.getOrNull(out.counterIndex) ?: return false
            c.presetValue = out.presetCount
            val risingEdge = power && !c.prevClk
            c.prevClk = power
            if (risingEdge && c.currentValue < CTU_MAX) {
                c.currentValue++
            }
            c.done = c.currentValue >= c.presetValue
            power
        }

        LadderOutputType.RES_COUNTER -> {
            if (power) {
                if (out.resetIsTimer) {
                    memory.timers.getOrNull(out.resetIndex)?.reset()
                } else {
                    memory.counters.getOrNull(out.resetIndex)?.reset()
                }
            }
            power
        }
    }

    private fun writeBit(location: MemoryLocation, index: Int, value: Boolean) {
        when (location) {
            MemoryLocation.Q -> if (index in memory.outputs.indices) memory.outputs[index] = value
            MemoryLocation.M -> if (index in memory.flags.indices) memory.flags[index] = value
            MemoryLocation.I -> Unit // inputs are read-only to logic
        }
    }

    // -- Snapshot -------------------------------------------------------------

    private fun capture(): PlcRuntimeSnapshot = PlcRuntimeSnapshot(
        mode = mode,
        cycleCount = cycleCount,
        lastScanTimeUs = lastScanTimeUs,
        inputs = memory.inputs.toList(),
        inputModes = memory.inputModes.toList(),
        ai = memory.ai.toList(),
        outputs = memory.outputs.toList(),
        m = memory.flags.toList(),
        timers = memory.timers.mapIndexed { i, t ->
            TimerLive(i, t.presetMs, t.accumulatedMs, t.inState, t.done, t.isTof)
        },
        counters = memory.counters.mapIndexed { i, c ->
            CounterLive(i, c.presetValue, c.currentValue, c.done)
        },
        rungLive = liveRungs,
    )

    private fun publish() {
        _snapshot.value = capture()
    }

    companion object {
        const val CTU_MAX = 9999
    }
}
