package com.droidplc.studio.engine

import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind

/**
 * Multi-brand address notation. Formatters translate the abstract memory image
 * (I, Q, M, T, C, AI) into vendor specific display strings.
 */
enum class BrandProfile(val label: String) {
    SIEMENS("Siemens"),
    ALLEN_BRADLEY("Allen-Bradley"),
    MITSUBISHI("Mitsubishi"),
    UNIVERSAL_IEC("IEC Standard");

    /** e.g. `I0.0` / `I:0/0` / `X0` / `%IX0.0` */
    fun input(bitIndex: Int): String = when (this) {
        SIEMENS -> "I${bitIndex / 8}.${bitIndex % 8}"
        ALLEN_BRADLEY -> "I:0/$bitIndex"
        MITSUBISHI -> "X${octal(bitIndex)}"
        UNIVERSAL_IEC -> "%IX${bitIndex / 8}.${bitIndex % 8}"
    }

    /** e.g. `Q0.0` / `O:0/0` / `Y0` / `%QX0.0` */
    fun output(bitIndex: Int): String = when (this) {
        SIEMENS -> "Q${bitIndex / 8}.${bitIndex % 8}"
        ALLEN_BRADLEY -> "O:0/$bitIndex"
        MITSUBISHI -> "Y${octal(bitIndex)}"
        UNIVERSAL_IEC -> "%QX${bitIndex / 8}.${bitIndex % 8}"
    }

    /** e.g. `M0.0` / `B3:0/0` / `M0` / `%MX0.0` */
    fun memory(bitIndex: Int): String = when (this) {
        SIEMENS -> "M${bitIndex / 8}.${bitIndex % 8}"
        ALLEN_BRADLEY -> "B3:0/$bitIndex"
        MITSUBISHI -> "M$bitIndex"
        UNIVERSAL_IEC -> "%MX${bitIndex / 8}.${bitIndex % 8}"
    }

    /** e.g. `T0` / `T4:0` / `T0` / `TON_0` */
    fun timer(index: Int): String = when (this) {
        SIEMENS -> "T$index"
        ALLEN_BRADLEY -> "T4:$index"
        MITSUBISHI -> "T$index"
        UNIVERSAL_IEC -> "TON_$index"
    }

    /** e.g. `C0` / `C5:0` / `C0` / `CTU_0` */
    fun counter(index: Int): String = when (this) {
        SIEMENS -> "C$index"
        ALLEN_BRADLEY -> "C5:$index"
        MITSUBISHI -> "C$index"
        UNIVERSAL_IEC -> "CTU_$index"
    }

    /** e.g. `AI0` / `AI0` / `W:0` / `%IW0` */
    fun analogInput(channel: Int): String = when (this) {
        SIEMENS -> "AI$channel"
        ALLEN_BRADLEY -> "AI$channel"
        MITSUBISHI -> "AI$channel"
        UNIVERSAL_IEC -> "%IW$channel"
    }

    /** Done-bit display, e.g. `T0 DN` / `C5:0 DN`. */
    fun doneBit(kind: OperandKind, index: Int): String = when (kind) {
        OperandKind.TIMER_DONE -> "${timer(index)} DN"
        OperandKind.COUNTER_DONE -> "${counter(index)} DN"
        OperandKind.BIT -> ""
    }

    /** Display string for a contact operand (bit or done bit). */
    fun bitLabel(location: MemoryLocation, bitIndex: Int): String = when (location) {
        MemoryLocation.I -> input(bitIndex)
        MemoryLocation.Q -> output(bitIndex)
        MemoryLocation.M -> memory(bitIndex)
    }

    /** Mitsubishi uses octal X/Y banks: 0..7, 10..17. Others decimal. */
    private fun octal(bitIndex: Int): Int {
        val bank = bitIndex / 8
        val low = bitIndex % 8
        return bank * 10 + low
    }
}
