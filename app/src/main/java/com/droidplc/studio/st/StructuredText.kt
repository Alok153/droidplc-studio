package com.droidplc.studio.st

import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.engine.TimerLive
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind
import com.droidplc.studio.model.RunMode

/**
 * IEC 61131-3 Structured Text <-> LadderRung transpiler.
 *
 * Canonical addressing (brand independent):
 *   I0.0 / I0.1 ...  digital inputs (byte.bit, channel = byte*8 + bit)
 *   Q0.0 / Q1.3 ...  outputs
 *   M2.1         ...  internal flags
 *   TON_T0 / CTU_C0 ... timer / counter FBs (done bit = `.Q`)
 *   AI0          ...  analog input channel 0..1
 *   T#3000ms     ...  timer preset
 */

// ---------------------------------------------------------------------------
// Rendered lines (LIVE MONITOR view)
// ---------------------------------------------------------------------------

enum class StLineKind { HEADER, COMMENT, STATEMENT }

data class StLine(
    val kind: StLineKind,
    val code: String,
    val badge: String = "",
    val glow: Boolean = false,
)

object StGenerator {

    private const val MAX_MAIN_SLOTS = 4

    /** Canonical byte.bit variable for a channel index and memory area. */
    fun bitVar(loc: MemoryLocation, channel: Int): String = when (loc) {
        MemoryLocation.I -> "I${channel / 8}.${channel % 8}"
        MemoryLocation.Q -> "Q${channel / 8}.${channel % 8}"
        MemoryLocation.M -> "M${channel / 8}.${channel % 8}"
    }

    fun contactVar(el: LadderElement): String = when (el.operandKind) {
        OperandKind.TIMER_DONE -> "TON_T${el.bitIndex}.Q"
        OperandKind.COUNTER_DONE -> "CTU_C${el.bitIndex}.Q"
        OperandKind.BIT -> bitVar(el.location, el.bitIndex)
    }

    /** One series/branch cell as an ST boolean predicate. */
    fun pred(el: LadderElement): String = when (el.type) {
        LadderElementType.COMPARE_GT -> "(AI${el.aiChannel} > ${el.compareConstant})"
        LadderElementType.COMPARE_LT -> "(AI${el.aiChannel} < ${el.compareConstant})"
        LadderElementType.NC_CONTACT -> "NOT " + contactVar(el)
        LadderElementType.NO_CONTACT -> contactVar(el)
    }

    /** Full rung power expression, mirroring engine topology (branch || slot0, then series). */
    fun expression(rung: LadderRung): String {
        val preds = rung.mainBranch.map { pred(it) }
        val branch = rung.parallelBranch.firstOrNull()?.let { pred(it) }
        return when {
            preds.isEmpty() && branch == null -> "TRUE"
            preds.isEmpty() -> branch ?: "TRUE"
            branch == null -> preds.joinToString(" AND ")
            preds.size == 1 -> "(${preds[0]} OR $branch)"
            else -> "(${preds[0]} OR $branch)" + preds.drop(1).joinToString("") { " AND $it" }
        }
    }

    private fun outTarget(out: LadderOutputElement): String = bitVar(out.location, out.bitIndex)

    /** The single ST statement line for a rung. */
    fun statement(rung: LadderRung): String {
        val expr = expression(rung)
        val out = rung.outputElement
        return when (out.type) {
            LadderOutputType.COIL -> "${outTarget(out)} := $expr;"
            LadderOutputType.SET_COIL -> "IF $expr THEN ${outTarget(out)} := TRUE; END_IF;"
            LadderOutputType.RESET_COIL -> "IF $expr THEN ${outTarget(out)} := FALSE; END_IF;"
            LadderOutputType.TON_TIMER -> "TON_T${out.timerIndex}(IN := $expr, PT := T#${out.presetMs}ms);"
            LadderOutputType.TOF_TIMER -> "TOF_T${out.timerIndex}(IN := $expr, PT := T#${out.presetMs}ms);"
            LadderOutputType.CTU_COUNTER -> "CTU_C${out.counterIndex}(CU := $expr, PV := ${out.presetCount});"
            LadderOutputType.RES_COUNTER -> {
                val t = if (out.resetIsTimer) "T${out.resetIndex}" else "C${out.resetIndex}"
                "IF $expr THEN RES $t; END_IF;"
            }
        }
    }

    fun plainText(program: LadderProgram): String = buildString {
        appendLine("// === ${program.name} - IEC 61131-3 STRUCTURED TEXT ===")
        appendLine("PROGRAM Main")
        program.rungs.forEachIndexed { i, rung ->
            appendLine("")
            appendLine("// Rung ${i + 1}: ${rung.comment.ifEmpty { "UNNAMED RUNG" }}")
            appendLine(statement(rung))
        }
        appendLine("")
        appendLine("END_PROGRAM")
    }

    /** Full LIVE MONITOR rendering with inline runtime badges + glow per statement. */
    fun render(program: LadderProgram, snap: PlcRuntimeSnapshot): List<StLine> {
        val lines = mutableListOf<StLine>()
        val running = snap.mode == RunMode.RUN
        lines += StLine(StLineKind.HEADER, "// === ${program.name} - IEC 61131-3 ST ===")
        lines += StLine(StLineKind.STATEMENT, "PROGRAM Main")
        program.rungs.forEachIndexed { i, rung ->
            val live = snap.liveRun(rung.id)
            lines += StLine(StLineKind.COMMENT, "// Rung ${i + 1}: ${rung.comment.ifEmpty { "UNNAMED RUNG" }}")
            lines += StLine(StLineKind.STATEMENT, statement(rung), badge = badgeFor(rung, snap, live?.outputEnergized ?: false), glow = glowFor(rung, snap, running, live))
        }
        lines += StLine(StLineKind.HEADER, "END_PROGRAM")
        return lines
    }

    private fun badgeFor(rung: LadderRung, snap: PlcRuntimeSnapshot, energized: Boolean): String {
        val out = rung.outputElement
        return when (out.type) {
            LadderOutputType.COIL -> {
                val ai = aiChannelIn(rung)
                val aiText = ai?.let { "AI$it=${snap.ai.getOrNull(it) ?: 0}  " } ?: ""
                "$aiText${outTarget(out)} = ${if (energized) "TRUE" else "FALSE"}"
            }
            LadderOutputType.SET_COIL, LadderOutputType.RESET_COIL -> {
                val on = when (out.location) {
                    MemoryLocation.Q -> snap.outputs.getOrNull(out.bitIndex) ?: false
                    MemoryLocation.M -> snap.m.getOrNull(out.bitIndex) ?: false
                    else -> false
                }
                "${outTarget(out)} = ${if (on) "TRUE" else "FALSE"}"
            }
            LadderOutputType.TON_TIMER, LadderOutputType.TOF_TIMER -> {
                val t = snap.timers.getOrNull(out.timerIndex) ?: TimerLive(out.timerIndex, out.presetMs)
                "T${out.timerIndex}: ET ${t.accumulatedMs}/PT ${out.presetMs}ms"
            }
            LadderOutputType.CTU_COUNTER -> {
                val cv = snap.counters.getOrNull(out.counterIndex)?.currentValue ?: 0
                "C${out.counterIndex}: CV $cv/PV ${out.presetCount}"
            }
            LadderOutputType.RES_COUNTER -> {
                val t = if (out.resetIsTimer) "T${out.resetIndex}" else "C${out.resetIndex}"
                "RES $t ${if (energized) "RESET!" else "READY"}"
            }
        }
    }

    private fun glowFor(rung: LadderRung, snap: PlcRuntimeSnapshot, running: Boolean, live: com.droidplc.studio.engine.LiveRun?): Boolean {
        if (!running || live == null) return false
        val out = rung.outputElement
        return when (out.type) {
            LadderOutputType.SET_COIL -> {
                val on = when (out.location) {
                    MemoryLocation.Q -> snap.outputs.getOrNull(out.bitIndex) ?: false
                    MemoryLocation.M -> snap.m.getOrNull(out.bitIndex) ?: false
                    else -> false
                }
                on
            }
            LadderOutputType.TON_TIMER, LadderOutputType.TOF_TIMER ->
                snap.timers.getOrNull(out.timerIndex)?.let { it.inState || it.done } ?: false
            LadderOutputType.CTU_COUNTER -> (snap.counters.getOrNull(out.counterIndex)?.currentValue ?: 0) > 0
            else -> live.outputPower
        }
    }

    private fun aiChannelIn(rung: LadderRung): Int? =
        (rung.mainBranch + rung.parallelBranch).firstOrNull {
            it.type == LadderElementType.COMPARE_GT || it.type == LadderElementType.COMPARE_LT
        }?.aiChannel
}
