package com.droidplc.studio.st

import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind

/**
 * Parses simple Structured Text (assignments, IF/THEN set/reset, TON/TOF calls,
 * CTU calls, RES lines) back into [LadderRung] objects so the ST editor can
 * push programs into the Ladder + FBD views.
 */
object StParser {

    data class Result(val rungs: List<LadderRung>, val errors: List<String>)

    private const val MAX_RUNGS = 24

    private val reIfSet = Regex(
        """^IF\s+(.+?)\s+THEN\s+([QM])(\d+)\.(\d+)\s*:=\s*(TRUE|FALSE)\s*;\s*END_IF;?$""",
        RegexOption.IGNORE_CASE,
    )
    private val reAssign = Regex("""^([QM])(\d+)\.(\d+)\s*:=\s*([^;]+)\s*;\s*$""")
    private val reTimer = Regex("""^(TON|TOF)_T(\d+)\s*\((.*)\)\s*;\s*$""", RegexOption.IGNORE_CASE)
    private val reCtu = Regex("""^CTU_C(\d+)\s*\((.*)\)\s*;\s*$""")
    private val reRes = Regex("""^IF\s+(.+?)\s+THEN\s+RES\s+([TC])(\d+)\s*;\s*END_IF;?$""", RegexOption.IGNORE_CASE)
    private val reRungComment = Regex("""Rung\s+\d+\s*:\s*(.*)""", RegexOption.IGNORE_CASE)

    fun parse(text: String): Result {
        val rungs = mutableListOf<LadderRung>()
        val errors = mutableListOf<String>()
        var pendingComment = ""

        text.lines().forEachIndexed { i, raw ->
            val line = raw.trim()
            if (line.isEmpty()) return@forEachIndexed
            val upper = line.uppercase()
            if (upper.startsWith("PROGRAM") || upper.startsWith("END_PROGRAM") ||
                upper.startsWith("VAR") || upper.startsWith("END_VAR")
            ) return@forEachIndexed
            if (line.startsWith("//")) {
                val m = reRungComment.find(line)
                pendingComment = if (m != null) m.groupValues[1].trim()
                else line.removePrefix("//").trim()
                return@forEachIndexed
            }

            val parsed: LadderRung? = when {
                reIfSet.matches(line) -> parseIfSet(line, i, errors, pendingComment)
                reRes.matches(line) -> parseRes(line, i, errors, pendingComment)
                reAssign.matches(line) -> parseAssign(line, i, errors, pendingComment)
                reTimer.matches(line) -> parseTimer(line, i, errors, pendingComment)
                reCtu.matches(line) -> parseCtu(line, i, errors, pendingComment)
                else -> null.also { errors += "line ${i + 1}: unsupported statement \"$line\"" }
            }
            if (parsed != null) {
                rungs += parsed
                pendingComment = ""
            }
        }

        if (rungs.isEmpty()) errors.add("no supported statements found")
        var out: List<LadderRung> = rungs
        if (out.size > MAX_RUNGS) {
            errors.add("too many rungs - keeping first $MAX_RUNGS")
            out = out.take(MAX_RUNGS)
        }
        return Result(out, errors)
    }

    // -----------------------------------------------------------------------

    private fun parseAssign(line: String, lineNo: Int, errors: MutableList<String>, comment: String): LadderRung? {
        val m = reAssign.find(line) ?: return null
        val loc = if (m.groupValues[1] == "M") MemoryLocation.M else MemoryLocation.Q
        val channel = m.groupValues[2].toInt() * 8 + m.groupValues[3].toInt()
        val expr = parseExpression(m.groupValues[4], lineNo, errors) ?: return null
        return buildRung(comment, expr, LadderOutputElement(
            type = LadderOutputType.COIL,
            location = loc,
            bitIndex = channel,
            description = "ST TRANSPILED",
        ))
    }

    private fun parseIfSet(line: String, lineNo: Int, errors: MutableList<String>, comment: String): LadderRung? {
        val m = reIfSet.find(line) ?: return null
        val loc = if (m.groupValues[2] == "M") MemoryLocation.M else MemoryLocation.Q
        val channel = m.groupValues[3].toInt() * 8 + m.groupValues[4].toInt()
        val expr = parseExpression(m.groupValues[1], lineNo, errors) ?: return null
        val type = if (m.groupValues[5] == "TRUE") LadderOutputType.SET_COIL else LadderOutputType.RESET_COIL
        return buildRung(comment, expr, LadderOutputElement(
            type = type,
            location = loc,
            bitIndex = channel,
            description = "ST TRANSPILED",
        ))
    }

    private fun parseRes(line: String, lineNo: Int, errors: MutableList<String>, comment: String): LadderRung? {
        val m = reRes.find(line) ?: return null
        val expr = parseExpression(m.groupValues[1], lineNo, errors) ?: return null
        return buildRung(comment, expr, LadderOutputElement(
            type = LadderOutputType.RES_COUNTER,
            resetIsTimer = m.groupValues[2] == "T",
            resetIndex = m.groupValues[3].toInt(),
            description = "ST TRANSPILED",
        ))
    }

    private fun parseTimer(line: String, lineNo: Int, errors: MutableList<String>, comment: String): LadderRung? {
        val m = reTimer.find(line) ?: return null
        val isTon = m.groupValues[1].uppercase() == "TON"
        val timerIdx = m.groupValues[2].toInt()
        val args = parseArgs(m.groupValues[3])
        val inExpr = args["IN"] ?: run { errors.add("line ${lineNo + 1}: TON call missing IN"); return null }
        val presetMs = args["PT"]?.let { Regex("""T#(\d+)ms""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)?.toLong() }
        val expr = parseExpression(inExpr, lineNo, errors) ?: return null
        return buildRung(comment, expr, LadderOutputElement(
            type = if (isTon) LadderOutputType.TON_TIMER else LadderOutputType.TOF_TIMER,
            timerIndex = timerIdx,
            presetMs = presetMs ?: 1000,
            description = "ST TRANSPILED",
        ))
    }

    private fun parseCtu(line: String, lineNo: Int, errors: MutableList<String>, comment: String): LadderRung? {
        val m = reCtu.find(line) ?: return null
        val counterIdx = m.groupValues[1].toInt()
        val args = parseArgs(m.groupValues[2])
        val cuExpr = args["CU"] ?: run { errors.add("line ${lineNo + 1}: CTU call missing CU"); return null }
        val expr = parseExpression(cuExpr, lineNo, errors) ?: return null
        return buildRung(comment, expr, LadderOutputElement(
            type = LadderOutputType.CTU_COUNTER,
            counterIndex = counterIdx,
            presetCount = args["PV"]?.toIntOrNull() ?: 5,
            description = "ST TRANSPILED",
        ))
    }

    /** Splits `A := x, B := y` into a map at top level (ignoring commas inside parens). */
    private fun parseArgs(s: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        splitTopLevel(s, ",").forEach { arg ->
            val idx = topLevelIndexOf(arg, ":=")
            if (idx >= 0) {
                map[arg.substring(0, idx).trim().uppercase()] = arg.substring(idx + 2).trim()
            }
        }
        return map
    }

    private fun buildRung(comment: String, expr: ExprParsed, output: LadderOutputElement): LadderRung {
        val main = expr.main.take(4)
        return LadderRung(
            title = "RUNG",
            comment = comment.ifEmpty { "ST RUNG" },
            mainBranch = main,
            parallelBranch = listOfNotNull(expr.branch),
            outputElement = output,
        )
    }

    // -----------------------------------------------------------------------
    // Boolean expression -> series cells + parallel branch
    // -----------------------------------------------------------------------

    private class ExprParsed(val main: List<LadderElement>, val branch: LadderElement?)

    /**
     * Accepts `A NOT(B)... ` patterns:
     *   `(X0 OR Y1) AND NOT X2 AND (AI0 > 750)`
     * The top-level OR group becomes the parallel branch (OR side = slot 0 rest).
     */
    private fun parseExpression(text: String, lineNo: Int, errors: MutableList<String>): ExprParsed? {
        var s = text.trim()
        if (s.isEmpty()) {
            errors.add("line ${lineNo + 1}: empty expression")
            return null
        }

        // Leading parenthesized OR group: `(A OR B) AND C AND D`
        if (s.startsWith("(")) {
            val close = matchingClose(s)
            if (close > 0) {
                val inner = s.substring(1, close).trim()
                val orAt = topLevelIndexOf(inner, " OR ")
                if (orAt >= 0) {
                    val headEl = parseAtomic(inner.substring(0, orAt).trim(), lineNo, errors) ?: return null
                    val branchEl = parseAtomic(inner.substring(orAt + 4).trim(), lineNo, errors) ?: return null
                    var tail = s.substring(close + 1).trim()
                    if (tail.uppercase().startsWith("AND")) tail = tail.substring(3).trim()
                    val rest = if (tail.isEmpty()) emptyList()
                    else splitTopLevel(tail, " AND ").mapNotNull { parseAtomic(it, lineNo, errors) }
                    return ExprParsed(listOf(headEl) + rest, branchEl)
                }
                // plain parenthesized expression — unwrap and continue below
                s = inner
            }
        }

        val terms = splitTopLevel(s, " AND ").mapNotNull { parseAtomic(it, lineNo, errors) }
        if (terms.isEmpty()) {
            errors.add("line ${lineNo + 1}: cannot parse expression \"$text\"")
            return null
        }
        return ExprParsed(terms, null)
    }

    private fun parseAtomic(token: String, lineNo: Int, errors: MutableList<String>): LadderElement? {
        var t = token.trim()
        while (t.startsWith("(") && matchingClose(t) == t.length - 1) {
            t = t.substring(1, t.length - 1).trim()
        }
        if (t.isEmpty()) return null

        if (t.uppercase().startsWith("NOT ")) {
            val inner = parseAtomic(t.substring(4).trim(), lineNo, errors) ?: return null
            if (inner.type == LadderElementType.NO_CONTACT && inner.operandKind == OperandKind.BIT) {
                return LadderElement(
                    type = LadderElementType.NC_CONTACT,
                    operandKind = OperandKind.BIT,
                    location = inner.location,
                    bitIndex = inner.bitIndex,
                    description = "ST",
                )
            }
            errors.add("line ${lineNo + 1}: NOT only supports bit contacts")
            return null
        }

        Regex("""^([IQM])(\d+)\.(\d+)$""").find(t.uppercase())?.let { m ->
            val loc = when (m.groupValues[1]) {
                "I" -> MemoryLocation.I
                "Q" -> MemoryLocation.Q
                else -> MemoryLocation.M
            }
            return LadderElement(
                type = LadderElementType.NO_CONTACT,
                operandKind = OperandKind.BIT,
                location = loc,
                bitIndex = m.groupValues[2].toInt() * 8 + m.groupValues[3].toInt(),
                description = "ST",
            )
        }

        Regex("""^(TON|CTU)_([TC])(\d+)\.Q$""").find(t.uppercase())?.let { m ->
            val isTimer = m.groupValues[1] == "TON" || m.groupValues[2] == "T"
            return LadderElement(
                type = LadderElementType.NO_CONTACT,
                operandKind = if (isTimer) OperandKind.TIMER_DONE else OperandKind.COUNTER_DONE,
                location = MemoryLocation.M,
                bitIndex = m.groupValues[3].toInt(),
                description = "ST",
            )
        }

        Regex("""^AI(\d+)\s*([<>])\s*(\d+)$""").find(t)?.let { m ->
            return LadderElement(
                type = if (m.groupValues[2] == ">") LadderElementType.COMPARE_GT else LadderElementType.COMPARE_LT,
                operandKind = OperandKind.BIT,
                aiChannel = m.groupValues[1].toInt(),
                compareConstant = m.groupValues[3].toInt(),
                description = "ST",
            )
        }

        errors.add("line ${lineNo + 1}: cannot parse token \"$t\"")
        return null
    }

    // -----------------------------------------------------------------------
    // Scan helpers (depth-aware splitting)
    // -----------------------------------------------------------------------

    private fun matchingClose(s: String): Int {
        var depth = 0
        for (i in s.indices) {
            when (s[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun topLevelIndexOf(s: String, needle: String): Int {
        var depth = 0
        for (i in s.indices) {
            when (s[i]) {
                '(' -> depth++
                ')' -> depth--
                else -> {
                    if (depth == 0 && s.regionMatches(i, needle, 0, needle.length)) return i
                }
            }
        }
        return -1
    }

    private fun splitTopLevel(s: String, sep: String): List<String> {
        if (s.isBlank()) return emptyList()
        val out = mutableListOf<String>()
        var start = 0
        var depth = 0
        var i = 0
        while (i < s.length) {
            when (s[i]) {
                '(' -> depth++
                ')' -> depth--
                else -> {
                    if (depth == 0 && s.regionMatches(i, sep, 0, sep.length)) {
                        out.add(s.substring(start, i).trim())
                        start = i + sep.length
                        i += sep.length
                        continue
                    }
                }
            }
            i++
        }
        out.add(s.substring(start).trim())
        return out.filter { it.isNotEmpty() }
    }
}
