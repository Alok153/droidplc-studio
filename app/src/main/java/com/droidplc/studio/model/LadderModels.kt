package com.droidplc.studio.model

import java.util.UUID

/** Engine run modes: continuous 50 Hz scan or halted. */
enum class RunMode { RUN, STOP }

/** Virtual wiring mode of a physical input: held push-button vs. maintained switch. */
enum class InputMode { LATCH, MOMENTARY }

/** Where an operand bit lives in the memory image. */
enum class MemoryLocation { I, Q, M }

/** How the operand of a contact is resolved. */
enum class OperandKind { BIT, TIMER_DONE, COUNTER_DONE }

/**
 * Instructions that can be placed in a series slot or the parallel OR branch of a rung.
 */
enum class LadderElementType(
    val symbol: String,
    val label: String
) {
    NO_CONTACT("--| |--", "NO Contact (pass when ON)"),
    NC_CONTACT("--|/|--", "NC Contact (pass when OFF)"),
    COMPARE_GT("[K >]", "Analog Greater Than (AI > K)"),
    COMPARE_LT("[K <]", "Analog Less Than (AI < K)"),
}

/**
 * Right-hand (output side) instructions of a rung.
 */
enum class LadderOutputType(
    val symbol: String,
    val label: String
) {
    COIL("( )", "Output Coil"),
    SET_COIL("(S)", "Set / Latch Coil"),
    RESET_COIL("(R)", "Reset / Unlatch Coil"),
    TON_TIMER("TON", "On-Delay Timer"),
    TOF_TIMER("TOF", "Off-Delay Timer"),
    CTU_COUNTER("CTU", "Count-Up Counter"),
    RES_COUNTER("(RES)", "Reset Counter / Timer"),
}

/**
 * A series instruction: contact, or analog compare.
 * For [OperandKind.BIT] the operand resolves to [location].bitIndex,
 * for done-bits the index refers to the timer/counter number.
 */
data class LadderElement(
    val id: String = UUID.randomUUID().toString(),
    val type: LadderElementType,
    val operandKind: OperandKind = OperandKind.BIT,
    val location: MemoryLocation = MemoryLocation.I,
    val bitIndex: Int = 0,
    val aiChannel: Int = 0,
    val compareConstant: Int = 500,
    val description: String = "",
)

/**
 * The right-hand instruction of a rung.
 * COIL/SET/RESET act on Q or M bits; TON/TOF on T0..T7; CTU on C0..C7; RES resets a selected
 * timer or counter.
 */
data class LadderOutputElement(
    val id: String = UUID.randomUUID().toString(),
    val type: LadderOutputType,
    val location: MemoryLocation = MemoryLocation.Q,
    val bitIndex: Int = 0,
    val timerIndex: Int = 0,
    val counterIndex: Int = 0,
    /** true = RES targets a timer (T), false = a counter (C). */
    val resetIsTimer: Boolean = false,
    val resetIndex: Int = 0,
    val presetMs: Long = 1000,
    val presetCount: Int = 5,
    val description: String = "",
)

/**
 * One ladder rung. [mainBranch] holds 0..4 series instructions evaluated left-to-right;
 * [parallelBranch] holds 0 or 1 instruction wired in parallel with the FIRST series slot
 * (classic seal-in topology: rail > [Start || Seal] > Stop > Coil).
 */
data class LadderRung(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "RUNG",
    val comment: String = "",
    val mainBranch: List<LadderElement> = emptyList(),
    val parallelBranch: List<LadderElement> = emptyList(),
    val outputElement: LadderOutputElement,
)

/** A complete user program: an ordered list of rungs executed top to bottom every scan. */
data class LadderProgram(
    val name: String = "UNTITLED",
    val rungs: List<LadderRung> = emptyList(),
)

// ---------------------------------------------------------------------------
// Demo-friendly builders used by DemoPrograms and the palette.
// ---------------------------------------------------------------------------

fun noContact(
    location: MemoryLocation,
    bitIndex: Int,
    description: String = "",
): LadderElement = LadderElement(
    type = LadderElementType.NO_CONTACT,
    location = location,
    bitIndex = bitIndex,
    description = description,
)

fun ncContact(
    location: MemoryLocation,
    bitIndex: Int,
    description: String = "",
): LadderElement = LadderElement(
    type = LadderElementType.NC_CONTACT,
    location = location,
    bitIndex = bitIndex,
    description = description,
)

fun compare(
    greater: Boolean,
    aiChannel: Int,
    constant: Int,
    description: String = "",
): LadderElement = LadderElement(
    type = if (greater) LadderElementType.COMPARE_GT else LadderElementType.COMPARE_LT,
    operandKind = OperandKind.BIT,
    aiChannel = aiChannel,
    compareConstant = constant,
    location = MemoryLocation.I,
    description = description,
)

/** Contact on a timer (TON/TOF) or counter (CTU) done bit. */
fun doneContact(
    isTimer: Boolean,
    index: Int,
    description: String = "",
): LadderElement = LadderElement(
    type = LadderElementType.NO_CONTACT,
    operandKind = if (isTimer) OperandKind.TIMER_DONE else OperandKind.COUNTER_DONE,
    location = MemoryLocation.M,
    bitIndex = index,
    description = description,
)

fun coil(
    location: MemoryLocation,
    bitIndex: Int,
    description: String = "",
): LadderOutputElement = LadderOutputElement(
    type = LadderOutputType.COIL,
    location = location,
    bitIndex = bitIndex,
    description = description,
)

fun setCoil(
    location: MemoryLocation,
    bitIndex: Int,
    description: String = "",
): LadderOutputElement = LadderOutputElement(
    type = LadderOutputType.SET_COIL,
    location = location,
    bitIndex = bitIndex,
    description = description,
)

fun resetCoil(
    location: MemoryLocation,
    bitIndex: Int,
    description: String = "",
): LadderOutputElement = LadderOutputElement(
    type = LadderOutputType.RESET_COIL,
    location = location,
    bitIndex = bitIndex,
    description = description,
)

fun ton(
    timerIndex: Int,
    presetMs: Long,
    description: String = "",
): LadderOutputElement = LadderOutputElement(
    type = LadderOutputType.TON_TIMER,
    timerIndex = timerIndex,
    presetMs = presetMs,
    description = description,
)

fun tof(
    timerIndex: Int,
    presetMs: Long,
    description: String = "",
): LadderOutputElement = LadderOutputElement(
    type = LadderOutputType.TOF_TIMER,
    timerIndex = timerIndex,
    presetMs = presetMs,
    description = description,
)

fun ctu(
    counterIndex: Int,
    preset: Int,
    description: String = "",
): LadderOutputElement = LadderOutputElement(
    type = LadderOutputType.CTU_COUNTER,
    counterIndex = counterIndex,
    presetCount = preset,
    description = description,
)

fun resOutput(
    isTimer: Boolean,
    index: Int,
    description: String = "",
): LadderOutputElement = LadderOutputElement(
    type = LadderOutputType.RES_COUNTER,
    resetIsTimer = isTimer,
    resetIndex = index,
    description = description,
)

fun rungOf(
    comment: String,
    mainBranch: List<LadderElement> = emptyList(),
    parallelBranch: List<LadderElement> = emptyList(),
    outputElement: LadderOutputElement,
): LadderRung = LadderRung(
    title = "RUNG",
    comment = comment,
    mainBranch = mainBranch,
    parallelBranch = parallelBranch,
    outputElement = outputElement,
)
