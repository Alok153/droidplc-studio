package com.droidplc.studio.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Sprint 7 — dual-mode 8-bit microcontroller simulator studio:
 *   · ♾️ Arduino Uno R3 (ATmega328P) C++ mini-interpreter: setup()/loop() with
 *     pinMode / digitalWrite / digitalRead / analogRead / analogWrite / delay /
 *     Serial.println / servo.write / lcd.print / lcd.setCursor / sevenSegWrite,
 *     if/else blocks, variables and arithmetic at 50 Hz (one loop pass per scan).
 *   · ⚙️ 8-bit assembly engine (AVR/8051 flavor): LDI/MOV/ADD/SUB/INC/DEC/
 *     AND/OR/XOR/CMP/CPI/JMP(BREQ/BRNE/RJMP)/SBI/CBI/OUT/IN/NOP with a live
 *     register & flags view (R0..R7, PC, SP, PORTB, Z, C), single-step or 50 Hz.
 *   · [ 🔗 PLC BRIDGE MODE ]: D13 → I0.0, D12 → I0.1, PWM D9 → AI0, Q0.0 → D2.
 *
 * The VM calls [tick] every PLC engine scan; the bridge sync and the machine
 * clocks run even when the MCU tab is closed, like a real board staying powered.
 */

enum class McuMode { ARDUINO, ASM }

data class McuSnapshot(
    val mode: McuMode = McuMode.ARDUINO,
    val running: Boolean = false,
    val bridge: Boolean = false,
    val error: String? = null,
    /** Effective digital pin state D0..D13 (outputs | deck buttons | bridge). */
    val pins: List<Boolean> = List(14) { false },
    /** PWM duty 0..255 for the six ~pins D3 D5 D6 D9 D10 D11 (in that order). */
    val pwm: List<Int> = List(6) { 0 },
    /** Analog inputs A0..A5, 0..1023 (10-bit ADC). */
    val analogs: List<Int> = List(6) { 0 },
    val registers: List<Int> = List(8) { 0 },
    val pc: Int = 0,
    val sp: Int = 0x7F,
    val zFlag: Boolean = false,
    val cFlag: Boolean = false,
    val serialLines: List<String> = emptyList(),
    val serialBlink: Boolean = false,
    val lcdTop: String = "                ",
    val lcdBottom: String = "                ",
    /** Hex digit 0..15 currently shown by the 7-segment display. */
    val sevenSeg: Int = 0,
    val servoAngle: Int = 0,
)

class McuSimulatorEngine(
    private val writePlcInput: (Int, Boolean) -> Unit = { _, _ -> },
    private val writePlcAnalog: (channel: Int, value: Int) -> Unit = { _, _ -> },
) {

    private val _snapshot = MutableStateFlow(McuSnapshot())
    val snapshot: StateFlow<McuSnapshot> = _snapshot.asStateFlow()

    // ---- external wiring ------------------------------------------------------
    fun setMode(newMode: McuMode) {
        mode = newMode
        publish()
    }

    fun setBridge(on: Boolean) {
        bridge = on
        publish()
    }

    fun setButton(pin: Int, pressed: Boolean) {
        if (pin in pinButton.indices) {
            pinButton[pin] = pressed
            publish()
        }
    }

    fun setPot(value: Int) = setAnalogInput(0, value)

    fun setAnalogInput(channel: Int, value: Int) {
        if (channel in analogs.indices) {
            analogs[channel] = value.coerceIn(0, 1023)
            publish()
        }
    }

    // ---- run control ----------------------------------------------------------
    fun compileAndRun(source: String) {
        resetMachineState()
        error = null
        val parseError = when (mode) {
            McuMode.ARDUINO -> parseArduino(source)
            McuMode.ASM -> {
                parseAsm(source)
                null
            }
        }
        if (parseError != null) {
            error = parseError
        } else {
            running = true
        }
        publish()
    }

    fun stop() {
        running = false
        publish()
    }

    /** Single-step the assembly program one clock cycle. */
    fun stepOne() {
        if (asmCode.isEmpty() && error == null) {
            error = "no assembly program — load a template and RUN first"
            publish()
            return
        }
        error = null
        executeAsmInstruction()
        publish()
    }

    fun resetAll() {
        resetMachineState()
        running = false
        publish()
    }

    fun clearSerial() {
        serial.clear()
        publish()
    }

    // ---------------------------------------------------------------------------
    // Machine state
    // ---------------------------------------------------------------------------

    private val _machineLock = Any()

    private var mode = McuMode.ARDUINO
    private var running = false
    private var bridge = false
    private var error: String? = null

    private val pinOut = BooleanArray(14)       // Arduino-driven outputs
    private val pinButton = BooleanArray(14)    // deck pushbuttons (D2/D3)
    private val pinModes = IntArray(14)         // 0 INPUT / 1 OUTPUT / 2 PULLUP
    private val pwmVal = IntArray(6)            // D3,D5,D6,D9,D10,D11
    private val analogs = IntArray(6)           // A0..A5, 0..1023
    private val serial = ArrayList<String>()
    private var lastSerialMs = 0L

    private val lcdCells = Array(2) { CharArray(16) { ' ' } }
    private var lcdCol = 0
    private var lcdRow = 0
    private var sevenSeg = 0
    private var servoAngle = 0

    // 8-bit CPU (assembly)
    private val regs = IntArray(8)
    private var pc = 0
    private var zFlag = false
    private var cFlag = false
    private var asmCode: List<AsmIns> = emptyList()
    private var asmLabels: Map<String, Int> = emptyMap()

    private var bridgeD2 = false                // PLC Q0.0 reflected on D2

    private fun resetMachineState() {
        pinOut.fill(false)
        pinButton.fill(false)
        pinModes.fill(0)
        pwmVal.fill(0)
        analogs.fill(0)
        serial.clear()
        lastSerialMs = 0L
        for (row in lcdCells) row.fill(' ')
        lcdCol = 0
        lcdRow = 0
        sevenSeg = 0
        servoAngle = 0
        regs.fill(0)
        pc = 0
        zFlag = false
        cFlag = false
        asmCode = emptyList()
        asmLabels = emptyMap()
        bridgeD2 = false
        globalStmts = emptyList()
        setupStmts = emptyList()
        loopStmts = emptyList()
        vars.clear()
        frames.clear()
        setupDone = false
        waitState = CxxWait.NONE
        waitUntil = 0L
    }

    // ---------------------------------------------------------------------------
    // The 25 ms master heartbeat — driven by the PLC VM's 50 Hz scan collector.
    // ---------------------------------------------------------------------------

    fun tick(plc: PlcRuntimeSnapshot) {
        synchronized(_machineLock) {
            val nowMs = System.currentTimeMillis()

            // ---- [ 🔗 PLC BRIDGE MODE ] -------------------------------------
            if (bridge) {
                bridgeD2 = plc.outputs.getOrNull(0) ?: false   // Q0.0 → D2
                writePlcInput(0, pinEffective(13))            // D13 → I0.0
                writePlcInput(1, pinEffective(12))            // D12 → I0.1
                val d9Duty = pwmVal[pwmSlotOf(9)]
                writePlcAnalog(0, (d9Duty * 1000) / 255)      // PWM D9 → AI0
            } else {
                bridgeD2 = false
            }

            if (!running || error != null) {
                publish(nowMs)
                return
            }

            when (mode) {
                McuMode.ARDUINO -> advanceArduino(nowMs)
                McuMode.ASM -> executeAsmInstruction()   // one clock per scan (50 Hz)
            }
            publish(nowMs)
        }
    }

    private fun pinEffective(pin: Int): Boolean {
        if (pin !in pinOut.indices) return false
        return pinOut[pin] || pinButton[pin] || (bridge && pin == 2 && bridgeD2)
    }

    private fun pwmSlotOf(pin: Int): Int = when (pin) {
        3 -> 0
        5 -> 1
        6 -> 2
        9 -> 3
        10 -> 4
        11 -> 5
        else -> -1
    }

    private fun publish(nowMs: Long = System.currentTimeMillis()) {
        _snapshot.value = McuSnapshot(
            mode = mode,
            running = running && error == null,
            bridge = bridge,
            error = error,
            pins = (0..13).map { pinEffective(it) },
            pwm = pwmVal.toList(),
            analogs = analogs.toList(),
            registers = regs.toList(),
            pc = pc,
            sp = 0x7F,
            zFlag = zFlag,
            cFlag = cFlag,
            serialLines = serial.toList(),
            serialBlink = nowMs - lastSerialMs < 220L,
            lcdTop = String(lcdCells[0]),
            lcdBottom = String(lcdCells[1]),
            sevenSeg = sevenSeg,
            servoAngle = servoAngle,
        )
    }

    // ---------------------------------------------------------------------------
    // Arduino C++ interpreter runtime
    // ---------------------------------------------------------------------------

    private var globalStmts: List<CxxStmt> = emptyList()
    private var setupStmts: List<CxxStmt> = emptyList()
    private var loopStmts: List<CxxStmt> = emptyList()
    private val vars = HashMap<String, Int>()
    private val frames = ArrayList<Frame>()
    private var setupDone = false
    private enum class CxxWait { NONE, SETUP, LOOP }
    private var waitState = CxxWait.NONE
    private var waitUntil = 0L

    private sealed class CxxStmt {
        class Block(val stmts: List<CxxStmt>) : CxxStmt()
        class VarDecl(val name: String, val init: CxxExpr?) : CxxStmt()
        class Assign(val name: String, val expr: CxxExpr) : CxxStmt()
        class If(val cond: CxxExpr, val then: List<CxxStmt>, val els: List<CxxStmt>?) : CxxStmt()
        class Call(val name: String, val args: List<CxxExpr>, val line: Int) : CxxStmt()
    }

    private sealed class CxxExpr {
        class Num(val v: Int) : CxxExpr()
        class Str(val s: String) : CxxExpr()
        class Var(val name: String) : CxxExpr()
        class Call(val name: String, val args: List<CxxExpr>) : CxxExpr()
        class Bin(val op: String, val l: CxxExpr, val r: CxxExpr) : CxxExpr()
        class Un(val op: String, val e: CxxExpr) : CxxExpr()
    }

    private class Frame(val stmts: List<CxxStmt>) {
        var ip = 0
    }

    private class AsmIns(
        val op: String,
        val a: String = "",
        val b: String = "",
        val line: Int = 0,
    )

    private fun advanceArduino(nowMs: Long) {
        if (waitState != CxxWait.NONE) {
            if (nowMs < waitUntil) return
            waitState = CxxWait.NONE
        }

        if (frames.isEmpty()) {
            if (!setupDone) {
                setupDone = true
                // execute top-level `int x = …;` initializers exactly once
                for (g in globalStmts) {
                    if (g is CxxStmt.VarDecl && g.init != null) {
                        vars[g.name] = evalCxx(g.init)
                    }
                }
                if (setupStmts.isNotEmpty()) {
                    frames.add(Frame(setupStmts))
                } else if (loopStmts.isNotEmpty()) {
                    frames.add(Frame(loopStmts))
                } else {
                    return
                }
            } else {
                if (loopStmts.isEmpty()) return
                frames.add(Frame(loopStmts))
            }
        }

        var budget = 900   // safety cap against pathological programs
        while (budget-- > 0) {
            if (error != null) return
            val frame = frames.lastOrNull() ?: return
            if (frame.ip >= frame.stmts.size) {
                frames.removeAt(frames.lastIndex)
                return   // one loop pass per 50 Hz tick
            }
            val stmt = frame.stmts[frame.ip++]
            when (stmt) {
                is CxxStmt.Block -> frames.add(Frame(stmt.stmts))

                is CxxStmt.VarDecl ->
                    vars[stmt.name] = stmt.init?.let { evalCxx(it) } ?: 0

                is CxxStmt.Assign ->
                    vars[stmt.name] = evalCxx(stmt.expr)

                is CxxStmt.If -> {
                    val cond = evalCxx(stmt.cond)
                    if (cond != 0) {
                        frames.add(Frame(stmt.then))
                    } else if (stmt.els != null) {
                        frames.add(Frame(stmt.els))
                    }
                }

                is CxxStmt.Call ->
                    if (execCall(stmt.name, stmt.args, stmt.line, nowMs)) return
            }
        }
    }

    private fun execCall(name: String, args: List<CxxExpr>, line: Int, nowMs: Long): Boolean {
        fun num(i: Int): Int = if (args.size > i) evalCxx(args[i]) else 0
        fun str(i: Int): String = if (args.size > i) stringify(args[i]) else ""

        when (name) {
            // value-returning calls are fine as bare statements too (no-op)
            "digitalRead", "analogRead", "millis", "micros" -> Unit

            "pinMode" -> {
                val p = num(0)
                if (p in pinModes.indices) pinModes[p] = num(1)
            }

            "digitalWrite" -> {
                val p = num(0)
                if (p in pinOut.indices) pinOut[p] = num(1) != 0
            }

            "analogWrite" -> {
                val p = num(0)
                val slot = pwmSlotOf(p)
                if (slot >= 0) pwmVal[slot] = num(1).coerceIn(0, 255)
                if (p in pinOut.indices && num(1) > 0) pinOut[p] = true
            }

            "delay" -> {
                waitState = if (frames.size <= 1) CxxWait.SETUP else CxxWait.LOOP
                waitUntil = nowMs + num(0).coerceAtLeast(0)
                return true   // pause the tick until the simulated delay elapses
            }

            "servo.write" -> servoAngle = num(0).coerceIn(0, 180)

            "sevenSegWrite" -> sevenSeg = num(0) and 0xF

            "lcd.print" -> printLcd(str(0))

            "lcd.setCursor" -> {
                lcdCol = num(0).coerceIn(0, 15)
                lcdRow = num(1).coerceIn(0, 1)
            }

            "Serial.begin" -> Unit

            "Serial.println", "Serial.print" -> {
                serial.add(str(0))
                while (serial.size > 30) serial.removeAt(0)
                lastSerialMs = nowMs
            }

            else -> {
                if (error == null) error = "line $line: unknown call '$name(…)'"
            }
        }
        return false
    }

    private fun printLcd(text: String) {
        for (c in text) {
            if (lcdCol > 15) {
                lcdRow++
                lcdCol = 0
            }
            if (lcdRow > 1) return
            lcdCells[lcdRow][lcdCol] = c
            lcdCol++
        }
    }

    private fun stringify(e: CxxExpr): String = when (e) {
        is CxxExpr.Str -> e.s
        is CxxExpr.Num -> e.v.toString()
        is CxxExpr.Var -> (vars[e.name] ?: 0).toString()
        else -> evalCxx(e).toString()
    }

    private fun evalCxx(e: CxxExpr): Int = when (e) {
        is CxxExpr.Num -> e.v
        is CxxExpr.Var -> vars[e.name] ?: 0
        is CxxExpr.Str -> 0
        is CxxExpr.Call -> when (e.name) {
            "digitalRead" -> {
                val p = e.args.getOrNull(0)?.let { evalCxx(it) } ?: 0
                if (pinEffective(p)) 1 else 0
            }

            "analogRead" -> {
                val ch = (e.args.getOrNull(0)?.let { evalCxx(it) } ?: 0).coerceIn(0, 5)
                analogs[ch]
            }

            "millis" -> (System.currentTimeMillis() % 1_000_000L).toInt()

            else -> 0
        }

        is CxxExpr.Un -> when (e.op) {
            "-" -> -evalCxx(e.e)
            "!" -> if (evalCxx(e.e) == 0) 1 else 0
            else -> 0
        }

        is CxxExpr.Bin -> {
            val l = evalCxx(e.l)
            val r = evalCxx(e.r)
            when (e.op) {
                "+" -> l + r
                "-" -> l - r
                "*" -> l * r
                "/" -> if (r != 0) l / r else 0
                "%" -> if (r != 0) l % r else 0
                "==" -> if (l == r) 1 else 0
                "!=" -> if (l != r) 1 else 0
                "<" -> if (l < r) 1 else 0
                ">" -> if (l > r) 1 else 0
                "<=" -> if (l <= r) 1 else 0
                ">=" -> if (l >= r) 1 else 0
                "&&" -> if (l != 0 && r != 0) 1 else 0
                "||" -> if (l != 0 || r != 0) 1 else 0
                else -> 0
            }
        }
    }

    // ---------------------------------------------------------------------------
    // 8-bit assembly engine
    // ---------------------------------------------------------------------------

    private fun parseAsm(source: String) {
        val code = ArrayList<AsmIns>()
        val labels = HashMap<String, Int>()
        source.lines().forEachIndexed { idx, rawLine ->
            val line = rawLine.substringBefore(';').trim()
            if (line.isEmpty()) return@forEachIndexed
            var work = line
            while (work.contains(':')) {
                val label = work.substringBefore(':').trim().split(' ', '\t').last()
                if (label.length <= 12) {
                    asmLabelLocation(labels, label, code.size)
                    work = work.substringAfter(':', "").trim()
                    if (work.isEmpty()) break
                } else break
            }
            if (work.isEmpty()) return@forEachIndexed
            val parts = work.split(',', ' ', '\t').map { it.trim() }.filter { it.isNotEmpty() }
            code.add(
                AsmIns(
                    parts[0].uppercase(),
                    parts.getOrElse(1) { "" },
                    parts.getOrElse(2) { "" },
                    idx + 1,
                ),
            )
        }
        asmCode = code
        asmLabels = labels
    }

    private fun asmLabelLocation(labels: MutableMap<String, Int>, label: String, index: Int) {
        labels[label.uppercase().removePrefix(":")] = index
    }

    private fun regOf(token: String): Int? {
        val t = token.uppercase().removePrefix("R")
        return t.toIntOrNull()?.takeIf { it in regs.indices }
    }

    private fun immOf(token: String): Int? {
        val t = token.trim()
        return when {
            t.startsWith("0x", ignoreCase = true) -> t.substring(2).toIntOrNull(16)
            t.startsWith("'") -> t.getOrNull(1)?.code
            else -> t.toIntOrNull()
        }
    }

    private fun executeAsmInstruction() {
        if (asmCode.isEmpty()) {
            if (running) error = "no assembly program loaded — load a template and RUN"
            return
        }
        val ins = asmCode.getOrNull(pc)
        if (ins == null) {
            pc = 0   // wrap: an embedded main never falls off the end
            return
        }
        val sequential = pc + 1
        pc = when (ins.op) {
            "LDI" -> {
                regOf(ins.a)?.let { r -> regs[r] = immOf(ins.b)?.coerceIn(0, 255) ?: 0 }
                sequential
            }

            "MOV" -> {
                val src = regOf(ins.b)
                regOf(ins.a)?.let { if (src != null) regs[it] = regs[src] }
                sequential
            }

            "ADD", "SUB", "AND", "OR", "XOR" -> {
                val r = regOf(ins.a)
                val operand = regOf(ins.b) ?: immOf(ins.b)
                if (r != null && operand != null) {
                    val raw = when (ins.op) {
                        "ADD" -> regs[r] + operand
                        "SUB" -> regs[r] - operand
                        "AND" -> regs[r] and operand
                        "OR" -> regs[r] or operand
                        else -> regs[r] xor operand
                    }
                    cFlag = when (ins.op) {
                        "ADD" -> raw > 255
                        "SUB" -> raw < 0
                        else -> false
                    }
                    regs[r] = raw.coerceIn(0, 255)
                    zFlag = regs[r] == 0
                }
                sequential
            }

            "INC", "DEC" -> {
                regOf(ins.a)?.let { r ->
                    regs[r] = if (ins.op == "INC") (regs[r] + 1).coerceIn(0, 255) else (regs[r] - 1).coerceIn(0, 255)
                    zFlag = regs[r] == 0
                    cFlag = false
                }
                sequential
            }

            "CMP", "CPI" -> {
                val a = regOf(ins.a)?.let { regs[it] }
                val b = regOf(ins.b) ?: immOf(ins.b)
                if (a != null && b != null) {
                    val diff = a - b
                    zFlag = diff == 0
                    cFlag = diff < 0
                }
                sequential
            }

            "JMP", "RJMP", "CALL" -> asmLabels[ins.a.uppercase()] ?: sequential

            "BREQ", "BRNE", "JZ", "JNZ" -> {
                val target = asmLabels[ins.a.uppercase()]
                val take = if (ins.op == "BREQ" || ins.op == "JZ") zFlag else !zFlag
                if (take && target != null) target else sequential
            }

            "SBI", "CBI" -> {
                val bit = immOf(ins.b) ?: -1
                if (ins.a.uppercase() == "PORTB" && bit in pinOut.indices) {
                    pinOut[bit] = ins.op == "SBI"
                }
                sequential
            }

            "OUT" -> {
                val src = regOf(ins.b)
                if (ins.a.uppercase() == "PORTB" && src != null) {
                    val value = regs[src]
                    for (b in 0..7) pinOut[b] = ((value shr b) and 1) == 1
                }
                sequential
            }

            "IN" -> {
                regOf(ins.a)?.let { dst ->
                    var bits = 0
                    for (b in 0..7) if (pinEffective(b)) bits = bits or (1 shl b)
                    regs[dst] = bits   // PIND = deck buttons D0..D7 + PLC bridge Q0.0→D2
                }
                sequential
            }

            "NOP" -> sequential

            else -> {
                error = "line ${ins.line}: unknown instruction '${ins.op}'"
                sequential
            }
        }
    }

    // ---------------------------------------------------------------------------
    // Arduino C++ front-end: lexer + recursive-descent parser
    // ---------------------------------------------------------------------------

    private class McuParseError(message: String) : Exception(message)

    private enum class TokKind { ID, NUM, STR, OP, EOF }

    private class Tok(val text: String, val kind: TokKind, val line: Int)

    private val cxxTypes = setOf(
        "int", "float", "double", "long", "short", "char", "bool", "boolean",
        "unsigned", "void", "const", "static",
    )

    private val cxxConstants = mapOf(
        "HIGH" to 1, "LOW" to 0,
        "INPUT" to 0, "OUTPUT" to 1, "INPUT_PULLUP" to 2,
        "A0" to 0, "A1" to 1, "A2" to 2, "A3" to 3, "A4" to 4, "A5" to 5,
        "LED_BUILTIN" to 13,
        "true" to 1, "false" to 0,
    )

    private fun lexArduino(source: String): List<Tok> {
        val toks = ArrayList<Tok>()
        var line = 1
        var i = 0
        val t = source.length
        while (i < t) {
            val c = source[i]
            when {
                c == '\n' -> {
                    line++
                    i++
                }

                c == ' ' || c == '\t' || c == '\r' -> i++

                c == '/' && i + 1 < t && source[i + 1] == '/' -> while (i < t && source[i] != '\n') i++

                c == '/' && i + 1 < t && source[i + 1] == '*' -> {
                    i += 2
                    while (i + 1 < t && !(source[i] == '*' && source[i + 1] == '/')) {
                        if (source[i] == '\n') line++
                        i++
                    }
                    i += 2
                }

                c.isDigit() -> {
                    val start = i
                    while (i < t && (source[i].isDigit() || source[i] == '.')) i++
                    toks.add(Tok(source.substring(start, i).substringBefore('.'), TokKind.NUM, line))
                }

                c.isLetter() || c == '_' -> {
                    val start = i
                    while (i < t && (source[i].isLetterOrDigit() || source[i] == '_')) i++
                    toks.add(Tok(source.substring(start, i), TokKind.ID, line))
                }

                c == '"' -> {
                    i++
                    val start = i
                    var out = StringBuilder()
                    while (i < t && source[i] != '"') {
                        if (source[i] == '\\' && i + 1 < t) {
                            when (source[i + 1]) {
                                'n' -> out.append('\n')
                                't' -> out.append('\t')
                                else -> out.append(source[i + 1])
                            }
                            i += 2
                        } else {
                            if (source[i] == '\n') line++
                            out.append(source[i])
                            i++
                        }
                    }
                    i++
                    toks.add(Tok(out.toString(), TokKind.STR, line))
                    out.clear()
                }

                else -> {
                    val two = if (i + 1 < t) source.substring(i, i + 2) else ""
                    if (two == "==" || two == "!=" || two == "<=" || two == ">=" || two == "&&" || two == "||") {
                        toks.add(Tok(two, TokKind.OP, line))
                        i += 2
                    } else {
                        toks.add(Tok(c.toString(), TokKind.OP, line))
                        i++
                    }
                }
            }
        }
        toks.add(Tok("", TokKind.EOF, line))
        return toks
    }

    /** Returns null on success or a human-readable error message. */
    private fun parseArduino(source: String): String? = try {
        val parser = CxxParser(source)
        parser.parseProgram()
        globalStmts = parser.globals
        setupStmts = parser.setup
        loopStmts = parser.loop
        null
    } catch (e: McuParseError) {
        e.message ?: "Arduino C++ parse error"
    }

    /**
     * Mutual-recursion recursive-descent parser. Member functions may call one
     * another in any order — impossible with local functions in Kotlin.
     */
    private inner class CxxParser(source: String) {
        private val toks = lexArduino(source)
        private var pos = 0

        val globals = ArrayList<CxxStmt>()
        var setup: List<CxxStmt> = emptyList()
        var loop: List<CxxStmt> = emptyList()

        fun peek(): Tok = toks.getOrNull(pos) ?: toks.last()
        fun next(): Tok = toks.getOrNull(pos)?.also { pos++ } ?: toks.last()
        fun eat(text: String): Boolean =
            if (toks.getOrNull(pos)?.text == text) {
                pos++
                true
            } else {
                false
            }
        fun fail(msg: String): Nothing = throw McuParseError("line ${peek().line}: $msg")

        // dotted names like lcd.print / servo.write resolve to one call symbol
        fun fullName(first: Tok): String {
            var name = first.text
            while (peek().text == "." && toks.getOrNull(pos + 1)?.kind == TokKind.ID) {
                next()                       // '.'
                name += "." + next().text    // member
            }
            return name
        }

            fun parsePrimary(): CxxExpr {
                val t = peek()
                return when {
                    t.kind == TokKind.NUM -> {
                        next()
                        CxxExpr.Num(t.text.toIntOrNull() ?: 0)
                    }

                    t.kind == TokKind.STR -> {
                        next()
                        CxxExpr.Str(t.text)
                    }

                    t.kind == TokKind.ID && t.text in cxxConstants -> {
                        next()
                        CxxExpr.Num(cxxConstants[t.text] ?: 0)
                    }

                    t.kind == TokKind.ID -> {
                        next()
                        if (peek().text == "(") {
                            next()
                            val args = ArrayList<CxxExpr>()
                            if (!eat(")")) {
                                while (true) {
                                    args.add(parseExpr())
                                    if (!eat(",")) break
                                }
                                if (!eat(")")) fail("expected ')' in call to ${t.text}()")
                            }
                            CxxExpr.Call(fullName(t), args)
                        } else {
                            CxxExpr.Var(fullName(t))
                        }
                    }

                    t.text == "(" -> {
                        next()
                        val inner = parseExpr()
                        if (!eat(")")) fail("expected ')' in expression")
                        inner
                    }

                    t.text == "!" || t.text == "-" -> {
                        next()
                        CxxExpr.Un(t.text, parsePrimary())
                    }

                    else -> fail("unexpected token '${t.text.ifEmpty { "<eof>" }}'")
                }
            }

            val precedenceLevels = listOf(
                listOf("||"),
                listOf("&&"),
                listOf("==", "!="),
                listOf("<", ">", "<=", ">="),
                listOf("+", "-"),
                listOf("*", "/", "%"),
            )

            fun parseBin(level: Int): CxxExpr {
                if (level >= precedenceLevels.size) return parsePrimary()
                var acc = parseBin(level + 1)
                while (true) {
                    val t = peek()
                    if (t.kind != TokKind.OP || t.text !in precedenceLevels[level]) break
                    next()
                    acc = CxxExpr.Bin(t.text, acc, parseBin(level + 1))
                }
                return acc
            }

            fun parseExpr(): CxxExpr = parseBin(0)

            fun parseBlockBody(): List<CxxStmt> {
                val out = ArrayList<CxxStmt>()
                while (true) {
                    val t = peek()
                    if (t.kind == TokKind.EOF) fail("missing '}'")
                    if (t.text == "}") {
                        next()
                        return out
                    }
                    out.add(parseStatement())
                }
            }

            fun parseStatement(): CxxStmt {
                val t = peek()
                return when {
                    t.text == "{" -> {
                        next()
                        CxxStmt.Block(parseBlockBody())
                    }

                    t.text == "if" -> {
                        next()
                        if (!eat("(")) fail("expected '(' after if")
                        val cond = parseExpr()
                        if (!eat(")")) fail("expected ')' after if condition")
                        val thenBranch =
                            if (peek().text == "{") {
                                next()
                                parseBlockBody()
                            } else {
                                listOf(parseStatement())
                            }
                        var elseBranch: List<CxxStmt>? = null
                        if (peek().text == "else") {
                            next()
                            elseBranch =
                                if (peek().text == "{") {
                                    next()
                                    parseBlockBody()
                                } else {
                                    listOf(parseStatement())
                                }
                        }
                        CxxStmt.If(cond, thenBranch, elseBranch)
                    }

                    t.kind == TokKind.ID && t.text in cxxTypes -> {
                        next()
                        if (peek().text == "(") {   // helper function definition — skip it
                            next()
                            var depth = 1
                            while (depth > 0) {
                                val pt = next()
                                if (pt.kind == TokKind.EOF) fail("unterminated parameter list")
                                when (pt.text) {
                                    "(" -> depth++
                                    ")" -> depth--
                                }
                            }
                            if (!eat("{")) {   // may be a prototype; tolerate 'name();'
                                if (!eat(";")) fail("expected '{' in ${t.text} definition")
                                return CxxStmt.VarDecl("__ignore__", null)
                            }
                            parseBlockBody()
                            CxxStmt.VarDecl("__ignore__", null)
                        } else {
                            val name = peek()
                            if (name.kind != TokKind.ID) fail("expected variable name after '${t.text}'")
                            next()
                            val init = if (eat("=")) parseExpr() else null
                            if (!eat(";")) fail("expected ';' after ${name.text} declaration")
                            CxxStmt.VarDecl(name.text, init)
                        }
                    }

                    t.kind == TokKind.ID -> {
                        next()
                        val name = fullName(t)
                        when {
                            peek().text == "(" -> {
                                next()
                                val args = ArrayList<CxxExpr>()
                                if (!eat(")")) {
                                    while (true) {
                                        args.add(parseExpr())
                                        if (!eat(",")) break
                                    }
                                    if (!eat(")")) fail("expected ')' in call to $name()")
                                }
                                if (!eat(";")) fail("expected ';' after $name(…)")
                                CxxStmt.Call(name, args, t.line)
                            }

                            eat("=") -> {
                                val value = parseExpr()
                                if (!eat(";")) fail("expected ';' after assignment to ${t.text}")
                                CxxStmt.Assign(t.text, value)
                            }

                            else -> fail("unsupported statement near '${t.text}'")
                        }
                    }

                    else -> fail("unsupported statement near '${t.text.ifEmpty { "<eof>" }}'")
                }
            }

        /** Top level: function definitions (setup/loop) and global variable declarations. */
        fun parseProgram() {
            while (true) {
                val t = peek()
                if (t.kind == TokKind.EOF) break
                when {
                    t.kind == TokKind.ID && t.text in cxxTypes -> {
                        next()
                        val nameTok = peek()
                        if (nameTok.kind != TokKind.ID) fail("expected name after type '${t.text}'")
                        next()
                        if (peek().text == "(") {
                            // full function definition: setup() / loop() / helper()
                            next()
                            var depth = 1
                            while (depth > 0) {
                                val pt = next()
                                if (pt.kind == TokKind.EOF) fail("unterminated parameter list for ${nameTok.text}()")
                                when (pt.text) {
                                    "(" -> depth++
                                    ")" -> depth--
                                }
                            }
                            val body: List<CxxStmt> =
                                if (eat("{")) parseBlockBody()
                                else if (eat(";")) emptyList()
                                else fail("expected '{' in ${nameTok.text}() definition")
                            when (nameTok.text) {
                                "setup" -> setup = body
                                "loop" -> loop = body
                                else -> Unit // user helper definitions tolerated but ignored
                            }
                        } else {
                            val init = if (eat("=")) parseExpr() else null
                            if (!eat(";")) fail("expected ';' after ${nameTok.text} declaration")
                            globals.add(CxxStmt.VarDecl(nameTok.text, init))
                        }
                    }

                    else -> {
                        globals.add(parseStatement())
                    }
                }
            }
        }
    }
}
