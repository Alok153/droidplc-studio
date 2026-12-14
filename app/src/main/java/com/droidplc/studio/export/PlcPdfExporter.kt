package com.droidplc.studio.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind
import com.droidplc.studio.st.StGenerator
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 100% offline engineering printout based on android.graphics.pdf.PdfDocument:
 *   Page 1..n : title block + complete ladder logic diagram (vector)
 *   then      : I/O wiring & tag allocation table
 *   then      : full IEC 61131-3 Structured Text listing
 */
object PlcPdfExporter {

    private const val A4_W = 595
    private const val A4_H = 842
    private val margin = 40f

    private class Ctx {
        val doc = PdfDocument()
        var page: PdfDocument.Page? = null
        var canvas: Canvas? = null
        var y = 0f

        fun startPage() {
            val pi = PdfDocument.PageInfo.Builder(A4_W, A4_H, doc.pages.size + 1).create()
            page?.let { doc.finishPage(it) }
            val p = doc.startPage(pi)
            page = p
            canvas = p.canvas
            y = margin
        }

        fun onPageOverflow(needed: Float, block: () -> Unit) {
            if (y + needed > A4_H - margin) {
                startPage()
            }
            block()
        }

        fun close() {
            page?.let { doc.finishPage(it) }
            page = null
        }
    }

    // paints
    private val black = Paint().apply { color = Color.BLACK; isAntiAlias = true }
    private val titlePaint = Paint(black).apply { textSize = 15f; isFakeBoldText = true }
    private val headPaint = Paint(black).apply { textSize = 10.5f; isFakeBoldText = true }
    private val bold = Paint(black).apply { isFakeBoldText = true }
    private val small = Paint(black).apply { textSize = 7f }
    private val tiny = Paint(black).apply { textSize = 6f }
    private val gray = Paint(black).apply { color = Color.DKGRAY; textSize = 6.5f }
    private val mono = Paint(black).apply { typeface = android.graphics.Typeface.MONOSPACE; textSize = 6.8f }
    private val line = Paint(black).apply { strokeWidth = 1.2f; style = Paint.Style.STROKE }
    private val thin = Paint(black).apply { strokeWidth = 1.8f; style = Paint.Style.STROKE }
    private val rail = Paint(black).apply { strokeWidth = 2.4f; style = Paint.Style.STROKE }

    fun build(program: LadderProgram, brandLabel: String): ByteArray {
        val c = Ctx()
        c.startPage()

        // ---------------- title block ----------------
        drawTitleBlock(c, program, brandLabel)
        c.y += 6

        // ---------------- ladder logic ----------------
        c.canvas!!.drawText("SECTION 1 · LADDER LOGIC DIAGRAM", margin, c.y, headPaint)
        c.y += 4
        c.canvas!!.drawLine(margin, c.y, A4_W - margin, c.y, line)
        c.y += 10

        program.rungs.forEachIndexed { index, rung ->
            c.onPageOverflow(64f) {}
            drawRung(c, rung, index)
            c.y += 54f
        }

        // ---------------- I/O tag table ----------------
        c.startPage()
        c.canvas!!.drawText("SECTION 2 · I/O WIRING & TAG ALLOCATION", margin, c.y, headPaint)
        c.y += 4
        c.canvas!!.drawLine(margin, c.y, A4_W - margin, c.y, line)
        c.y += 12
        drawTagTable(c, program)

        // ---------------- ST listing ----------------
        c.startPage()
        c.canvas!!.drawText("SECTION 3 · IEC 61131-3 STRUCTURED TEXT LISTING", margin, c.y, headPaint)
        c.y += 4
        c.canvas!!.drawLine(margin, c.y, A4_W - margin, c.y, line)
        c.y += 12
        StGenerator.plainText(program).lines().forEach { raw ->
            var lineText = raw
            if (lineText.isNotEmpty()) {
                c.onPageOverflow(10f) {}
                // hard-wrap very long lines
                val charsPerLine = 92
                while (lineText.length > charsPerLine) {
                    val headPart = lineText.take(charsPerLine)
                    c.canvas!!.drawText(headPart, margin, c.y, mono)
                    c.y += 9f
                    lineText = "  " + lineText.substring(charsPerLine)
                    c.onPageOverflow(10f) {}
                }
                c.canvas!!.drawText(lineText, margin, c.y, mono)
                c.y += 9f
            }
        }

        c.close()
        val out = ByteArrayOutputStream()
        c.doc.writeTo(out)
        c.doc.close()
        return out.toByteArray()
    }

    // ---------------------------------------------------------------------------

    private fun drawTitleBlock(c: Ctx, program: LadderProgram, brandLabel: String) {
        val rectTop = margin
        c.canvas!!.drawRect(margin, rectTop, A4_W - margin, rectTop + 74f, line)
        c.canvas!!.drawText("DroidPLC Studio — ENGINEERING PRINTOUT", margin + 8f, rectTop + 18f, titlePaint)
        c.canvas!!.drawText("PROJECT: ${program.name}", margin + 8f, rectTop + 34f, bold.apply { textSize = 9f })
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        c.canvas!!.drawText("BRAND PROFILE: $brandLabel      SCAN RATE: 50 Hz (20 ms/cycle)", margin + 8f, rectTop + 47f, small)
        c.canvas!!.drawText("RUNGS: ${program.rungs.size}      DATE: $date      REV: 1.0", margin + 8f, rectTop + 59f, small)
        // signature box
        val sigLeft = A4_W - margin - 150f
        c.canvas!!.drawRect(sigLeft, rectTop + 22f, A4_W - margin - 8f, rectTop + 62f, line)
        c.canvas!!.drawText("ENGINEER SIGNATURE", sigLeft + 22f, rectTop + 58f, gray)
        c.y = rectTop + 74f + 14f
    }

    /** Draws one rung; advances c.y. Caller adds extra gap afterwards. */
    private fun drawRung(c: Ctx, rung: com.droidplc.studio.model.LadderRung, index: Int) {
        val canvas = c.canvas!!
        val rungTop = c.y + 10f
        val wireY = rungTop + 22f
        val railX = margin
        val startX = railX + 18f

        // power rail + entry segment
        canvas.drawLine(railX, rungTop - 8f, railX, rungTop + 46f, rail)
        canvas.drawLine(railX, wireY, startX, wireY, line)
        canvas.drawText("RN ${index + 1}", railX + 2f, rungTop - 11f, tiny)

        // series contacts
        var x = startX
        val slots = rung.mainBranch.ifEmpty { null }
        val startX2 = x
        rung.mainBranch.forEach { el ->
            val w = elementWidth(el)
            drawSeriesElement(canvas, el, x, wireY, w)
            x += w + 10f
        }
        if (slots != null) canvas.drawLine(x, wireY, x + 14f, wireY, line)

        // parallel OR branch (in parallel with the FIRST series slot)
        rung.parallelBranch.firstOrNull()?.let { branch ->
            val bw = elementWidth(branch)
            val branchX = startX2
            canvas.drawLine(branchX, wireY, branchX, wireY + 15f, line)
            canvas.drawLine(branchX, wireY + 15f, branchX + 6f, wireY + 15f, line)
            drawSeriesElement(canvas, branch, branchX + 6f, wireY + 15f, bw)
            canvas.drawLine(branchX + 6f + bw, wireY + 15f, branchX + bw + 16f, wireY + 15f, line)
            canvas.drawLine(branchX + bw + 16f, wireY + 15f, branchX + bw + 16f, wireY, line)
            if (slots != null) canvas.drawText("|| OR", branchX + 4f, wireY + 30f, tiny)
        }

        // connecting line to the output
        canvas.drawLine(x + 14f, wireY, outputX - 16f, wireY, line)

        // output
        drawOutputElement(canvas, rung.outputElement, wireY)
        canvas.drawLine(outputX - 16f, wireY, outputX - 6f, wireY, line)
        canvas.drawLine(outputX - 6f, wireY, A4_W - margin - 10f, wireY, rail)
        canvas.drawLine(A4_W - margin - 10f, rungTop - 8f, A4_W - margin - 10f, rungTop + 46f, rail)

        canvas.drawText(rung.comment.take(64), startX, rungTop - 3f, Paint(black).apply {
            color = Color.DKGRAY; textSize = 6f
        })
    }

    private val outputX = A4_W - margin - 70f

    private fun elementWidth(el: LadderElement): Float = when (el.type) {
        LadderElementType.COMPARE_GT, LadderElementType.COMPARE_LT -> 46f
        else -> 30f
    }

    private fun bitAddress(loc: MemoryLocation, bit: Int): String =
        "${when (loc) { MemoryLocation.I -> "I"; MemoryLocation.Q -> "Q"; MemoryLocation.M -> "M" }}${bit / 8}.${bit % 8}"

    private fun seriesLabel(el: LadderElement): String {
        val addr = when (el.operandKind) {
            OperandKind.TIMER_DONE -> "T${el.bitIndex}"
            OperandKind.COUNTER_DONE -> "C${el.bitIndex}"
            OperandKind.BIT -> bitAddress(el.location, el.bitIndex)
        }
        val slash = if (el.type == LadderElementType.NC_CONTACT) "/" else ""
        return when (el.type) {
            LadderElementType.COMPARE_GT -> "[AI${el.aiChannel}>${el.compareConstant}]"
            LadderElementType.COMPARE_LT -> "[AI${el.aiChannel}<${el.compareConstant}]"
            else -> "--|$slash|--   $addr"
        }
    }

    private fun drawSeriesElement(canvas: Canvas, el: LadderElement, x: Float, y: Float, w: Float) {
        canvas.drawLine(x, y, x + w, y, thin)
        canvas.drawText(seriesLabel(el), x - 3f, y - 6f, gray)
        val d = el.description.take(24)
        if (d.isNotEmpty()) canvas.drawText(d, x - 3f, y + 12f, gray)
    }

    private fun outAddress(out: LadderOutputElement): String = when (out.type) {
        LadderOutputType.TON_TIMER, LadderOutputType.TOF_TIMER -> "T${out.timerIndex}"
        LadderOutputType.CTU_COUNTER -> "C${out.counterIndex}"
        LadderOutputType.RES_COUNTER -> if (out.resetIsTimer) "T${out.resetIndex}" else "C${out.resetIndex}"
        else -> bitAddress(out.location, out.bitIndex)
    }

    private fun outLabel(out: LadderOutputElement): String = when (out.type) {
        LadderOutputType.COIL -> "( ) ${outAddress(out)}"
        LadderOutputType.SET_COIL -> "[S] ${outAddress(out)}"
        LadderOutputType.RESET_COIL -> "[R] ${outAddress(out)}"
        LadderOutputType.TON_TIMER -> "TON ${outAddress(out)} ${out.presetMs}ms"
        LadderOutputType.TOF_TIMER -> "TOF ${outAddress(out)} ${out.presetMs}ms"
        LadderOutputType.CTU_COUNTER -> "CTU ${outAddress(out)} PV=${out.presetCount}"
        LadderOutputType.RES_COUNTER -> "RES ${outAddress(out)}"
    }

    private fun drawOutputElement(canvas: Canvas, out: LadderOutputElement, y: Float) {
        when (out.type) {
            LadderOutputType.COIL, LadderOutputType.SET_COIL, LadderOutputType.RESET_COIL ->
                canvas.drawCircle(outputX, y, 9f, thin)
            else ->
                canvas.drawRect(outputX - 16f, y - 9f, outputX + 30f, y + 9f, thin)
        }
        val d = out.description.take(26)
        canvas.drawText(outLabel(out), outputX - 16f, y - 12f, gray)
        if (d.isNotEmpty()) canvas.drawText(d, outputX - 16f, y + 19f, gray)
    }

    // ---------------- I/O tag table ----------------

    private class TagRow(val addr: String, val area: String, val desc: String)

    private fun tagRows(program: LadderProgram): List<TagRow> {
        val rows = mutableListOf<TagRow>()
        program.rungs.forEach { rung ->
            (rung.mainBranch + rung.parallelBranch).forEach { el ->
                when (el.type) {
                    LadderElementType.COMPARE_GT, LadderElementType.COMPARE_LT ->
                        rows.add(TagRow("AI${el.aiChannel}", "ANALOG", el.description))

                    else -> when (el.operandKind) {
                        OperandKind.TIMER_DONE ->
                            rows.add(TagRow("T${el.bitIndex}.Q", "TIMER FLAG", el.description))

                        OperandKind.COUNTER_DONE ->
                            rows.add(TagRow("C${el.bitIndex}.Q", "COUNTER FLAG", el.description))

                        OperandKind.BIT -> {
                            val area = when (el.location) {
                                MemoryLocation.I -> "INPUT"
                                MemoryLocation.Q -> "OUTPUT"
                                MemoryLocation.M -> "FLAG"
                            }
                            rows.add(TagRow(bitAddress(el.location, el.bitIndex), area, el.description))
                        }
                    }
                }
            }
            val out = rung.outputElement
            rows.add(
                TagRow(
                    outAddress(out),
                    when (out.type) {
                        LadderOutputType.TON_TIMER -> "TIMER"
                        LadderOutputType.TOF_TIMER -> "TIMER"
                        LadderOutputType.CTU_COUNTER -> "COUNTER"
                        LadderOutputType.RES_COUNTER -> if (out.resetIsTimer) "RESET T" else "RESET C"
                        LadderOutputType.SET_COIL -> "OUTPUT (S)"
                        LadderOutputType.RESET_COIL -> "OUTPUT (R)"
                        LadderOutputType.COIL -> "OUTPUT"
                    },
                    out.description,
                ),
            )
        }
        // de-dup by address keeping first description
        val seen = LinkedHashMap<String, TagRow>()
        rows.forEach { if (seen[it.addr] == null) seen[it.addr] = it }
        return seen.values.toList()
    }

    private fun drawTagTable(c: Ctx, program: LadderProgram) {
        val rows = tagRows(program)
        val colAddr = margin
        val colArea = margin + 70f
        val colDesc = margin + 170f
        val colEnd = A4_W - margin

        c.canvas!!.drawText("ADDR", colAddr, c.y, bold.apply { textSize = 8f })
        c.canvas!!.drawText("AREA", colArea, c.y, bold.apply { textSize = 8f })
        c.canvas!!.drawText("DESCRIPTION", colDesc, c.y, bold.apply { textSize = 8f })
        c.y += 4f
        c.canvas!!.drawLine(margin, c.y, colEnd, c.y, line)
        c.y += 9f

        rows.forEach { row ->
            c.onPageOverflow(10f) {}
            c.canvas!!.drawText(row.addr, colAddr, c.y, bold.apply { textSize = 7.5f })
            c.canvas!!.drawText(row.area, colArea, c.y, small)
            c.canvas!!.drawText(row.desc.take(52), colDesc, c.y, small)
            c.y += 10f
        }
    }

}
