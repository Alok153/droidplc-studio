package com.droidplc.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.demo.DemoPrograms
import com.droidplc.studio.demo.PlantPrograms
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind
import com.droidplc.studio.model.RunMode

/**
 * Learn PLC academy: 5 guided lessons with live interactive explainers and
 * auto-graded challenges that inspect the program currently loaded in the PLC.
 */

private data class Lesson(
    val title: String,
    val sections: List<Pair<String, String>>,        // heading -> body
    val code: String,                                 // illustrative snapshot
    val truthTable: Boolean = false,                  // lesson 1 interactive table
    val tryProgram: () -> LadderProgram,
    val grade: (LadderProgram) -> Boolean,
)

private object Challenges {

    private val allElements = { p: LadderProgram ->
        p.rungs.flatMap { it.mainBranch + it.parallelBranch }
    }

    /** L1: uses at least one NO and one NC contact. */
    val noVsNc: (LadderProgram) -> Boolean = { p ->
        val els = allElements(p)
        els.any { it.type == LadderElementType.NO_CONTACT } &&
            els.any { it.type == LadderElementType.NC_CONTACT }
    }

    /** L2: classic seal-in — a Q coil latched by a parallel branch on its own bit. */
    val sealIn: (LadderProgram) -> Boolean = { p ->
        p.rungs.any { rung ->
            val seal = rung.parallelBranch.firstOrNull()
            val out = rung.outputElement
            out.type == LadderOutputType.COIL &&
                out.location == MemoryLocation.Q &&
                seal != null &&
                seal.operandKind == OperandKind.BIT &&
                seal.location == out.location &&
                seal.bitIndex == out.bitIndex
        }
    }

    /** L3: a TON block driven by a done-bit contact (sequencing). */
    val tonSiren: (LadderProgram) -> Boolean = { p ->
        p.rungs.any { it.outputElement.type == LadderOutputType.TON_TIMER } &&
            allElements(p).any { it.operandKind == OperandKind.TIMER_DONE }
    }

    /** L4: a CTU counter fed by the I0.0 optical sensor bit. */
    val ctuPhotoEye: (LadderProgram) -> Boolean = { p ->
        p.rungs.any { rung ->
            val out = rung.outputElement
            out.type == LadderOutputType.CTU_COUNTER &&
                (rung.mainBranch + rung.parallelBranch).any {
                    it.operandKind == OperandKind.BIT &&
                        it.location == MemoryLocation.I &&
                        it.bitIndex == 0
                }
        }
    }

    /** L5: analog comparator on AI0 with an alarm-class output. */
    val analogAlarm: (LadderProgram) -> Boolean = { p ->
        val hasCompare = allElements(p).any {
            it.type == LadderElementType.COMPARE_GT || it.type == LadderElementType.COMPARE_LT
        }
        val hasAlarm = p.rungs.any { rung ->
            rung.outputElement.type == LadderOutputType.COIL &&
                listOf("ALARM", "SIREN", "FULL", "FAULT").any {
                    rung.outputElement.description.uppercase().contains(it)
                }
        }
        hasCompare && hasAlarm
    }
}

private val lessons = listOf(
    Lesson(
        title = "NO vs NC CONTACTS",
        sections = listOf(
            "WHAT A CONTACT IS" to
                "A contact is a virtual switch in power flow. NO (Normally Open, --| |--) passes power " +
                "only when its operand bit is TRUE. NC (Normally Closed, --|/|--) passes power only when it is FALSE.",
            "TRUTH TABLE" to (
                "NO:   A=0 → power STOPS      A=1 → power FLOWS\n" +
                "NC:   A=0 → power FLOWS      A=1 → power STOPS"
                ),
            "INDUSTRIAL MEANING" to
                "STOP buttons are wired NC: a broken wire cuts power and STOPS the machine (safe/fail state). " +
                "START buttons are NO: they only pass power while pressed.",
        ),
        code = "I0.0 --| |--   NO  (passes when ON)\nI0.1 --|/|--   NC  (passes when OFF)",
        truthTable = true,
        tryProgram = { DemoPrograms.motorSealIn() },
        grade = Challenges.noVsNc,
    ),
    Lesson(
        title = "SEAL-IN MOTOR LATCH",
        sections = listOf(
            "THE PROBLEM" to
                "A momentary green START pushbutton only closes while your finger holds it. Wired alone, the motor " +
                "would stop the instant you let go.",
            "THE SEAL-IN SOLUTION" to
                "Wire the coil's own bit Q0.0 as an OR branch parallel to START (the seal contact). Once the motor " +
                "runs, Q0.0 keeps current flowing by itself. A NC STOP button in series anywhere on the rung breaks " +
                "the circuit and drops the latch.",
            "THE PATTERN" to
                "rail > [START || Q0.0(seal)] > STOP(NC) > Q0.0\n" +
                "Engineers call this a 'latch', 'holding circuit' or 'start/stop ladder'.",
        ),
        code = "Q0.0 := (I0.0 OR Q0.0) AND NOT I0.1;",
        tryProgram = { DemoPrograms.motorSealIn() },
        grade = Challenges.sealIn,
    ),
    Lesson(
        title = "ON-DELAY TIMERS (TON)",
        sections = listOf(
            "HOW TON WORKS" to
                "TON_T0(IN, PT) accumulates time only while IN is TRUE. When ET reaches the preset PT, the done " +
                "flag T0.DN turns TRUE. If IN goes FALSE, everything resets to zero instantly.",
            "INDUSTRIAL SAFETY USE" to
                "Conveyors and crushers sound a warning SIREN for 3 seconds BEFORE they are allowed to move: " +
                "Rung 1 fires the TON while the switch is on, Rung 2 releases the drive through T0.DN.",
            "PHASE SEQUENCING" to
                "Done bits chain timers: T0.DN starts T1, T1.DN starts T2 — the traffic light sequencer is built this way.",
        ),
        code = "TON_T0(IN := I0.0, PT := T#3000ms);\nQ0.1 := T0.Q;  // conveyor after warmup",
        tryProgram = { DemoPrograms.conveyorSiren() },
        grade = Challenges.tonSiren,
    ),
    Lesson(
        title = "COUNTERS (CTU) & PHOTO-EYES",
        sections = listOf(
            "CTU COUNTS EDGES" to
                "CTU_C0(CU, R, PV) increments once per RISING edge (FALSE->TRUE) of CU — not while held. " +
                "That is why the photo-eye returns between every box (a clean 150 ms pulse each crossing).",
            "WHY EDGES MATTER" to
                "If CU stayed TRUE, the counter would race to PV in one scan. Edge detection = one box, one count.",
            "THE RESET" to
                "A separate rung drives R (or RES) from a SHIP button: pallet full at 5/5 -> ship and clear the batch.",
        ),
        code = "CTU_C0(CU := I0.0, R := I0.1, PV := 5);\nQ0.0 := C0.Q;   // BOX 5/5 -> full",
        tryProgram = { DemoPrograms.boxCounter() },
        grade = Challenges.ctuPhotoEye,
    ),
    Lesson(
        title = "ANALOG SENSORS (AI) & ALARMS",
        sections = listOf(
            "4-20mA / 0-10V" to
                "Industrial transmitters send process values as current or voltage. DroidPLC normalizes them to " +
                "a 0..1000 integer on AI0 / AI1 — 500 means 50% of range.",
            "COMPARATOR INSTRUCTIONS" to
                "[K >] (AI0 > K) passes power while the value is above the constant K; [K <] passes while below. " +
                "Comparators are your virtual level probes, pressure switches and thermostats.",
            "BATCH-ALARM PATTERN" to
                "One rung: AI0 > 750 -> ALARM coil -> red strobe + speaker siren + haptics on a real phone!",
        ),
        code = "Q0.2 := (AI0 > 750);   // high level alarm\nQ0.0 := (AI0 < 800);   // fill valve",
        tryProgram = { PlantPrograms.tank() },
        grade = Challenges.analogAlarm,
    ),
)

@Composable
fun LearnWorkspace(
    vm: PlcViewModel,
    program: LadderProgram,
    snapshot: PlcRuntimeSnapshot,
) {
    var selected by rememberSaveable { mutableStateOf(0) }
    var passed by rememberSaveable { mutableStateOf(BooleanArray(5)) }
    // Editing a BooleanArray inside rememberSaveable needs immutable snapshots; wrap in list state
    val passedFlags = remember(passed) { passed.toList() }
    var challengeMsg by remember { mutableStateOf<String?>(null) }
    var challengeOk by remember { mutableStateOf(false) }

    val lesson = lessons[selected.coerceIn(0, lessons.size - 1)]

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 18.dp),
    ) {
        // lesson picker
        item(key = "picker") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                lessons.forEachIndexed { i, l ->
                    Text(
                        "${i + 1}·${l.title.take(12)}${if (passedFlags[i]) " ✓" else ""}",
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        color = if (i == selected) Color(0xFF06130B) else if (passedFlags[i]) NeonGreen else TextFaint,
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(
                                when {
                                    i == selected -> NeonGreen
                                    passedFlags[i] -> NeonGreen.copy(alpha = 0.14f)
                                    else -> PanelDarkAlt
                                },
                            )
                            .border(1.dp, if (passedFlags[i]) NeonGreen else WireGrayDim, RoundedCornerShape(9.dp))
                            .clickable { selected = i; challengeMsg = null }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
        }

        item(key = "title") {
            Text(
                "🎓 LESSON ${selected + 1}/${lessons.size}: ${lesson.title}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                color = NeonGreen,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
            )
        }

        items(lesson.sections.size, key = { "sec$it" }) { sec ->
            val (head, body) = lesson.sections[sec]
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 3.dp),
            ) {
                Text(
                    head,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = CircuitBlue,
                    letterSpacing = 0.5.sp,
                )
                Text(
                    body,
                    fontSize = 10.sp,
                    color = TextPale,
                    lineHeight = 14.sp,
                    modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                )
            }
        }

        if (lesson.truthTable) {
            item(key = "truth") { TruthTable(snapshot) }
        }

        item(key = "code") {
            Surface(
                color = PanelDarkAlt,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Text(
                    lesson.code,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    color = TimerGold,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        item(key = "actions") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    "🚀 LOAD & TRY IT",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFF06130B),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(CircuitBlue)
                        .clickable { vm.applyProgram(lesson.tryProgram(), runNow = true) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "🏆 VERIFY MY CIRCUIT",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = Color(0xFF06130B),
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(NeonGreen)
                        .clickable {
                            val ok = lesson.grade(vm.program.value)
                            challengeOk = ok
                            challengeMsg = if (ok) "CHALLENGE PASSED!" else "NOT YET — build what the lesson teaches, then verify again."
                            if (ok) {
                                passed = passed.copyOf().also { it[selected] = true }
                                vm.celebrate()
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
        }

        item(key = "result") {
            challengeMsg?.let { msg ->
                Text(
                    if (challengeOk) "✅ CHALLENGE PASSED! — $msg" else "❌ $msg",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    color = if (challengeOk) NeonGreen else DestructiveRed,
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .background(
                            (if (challengeOk) NeonGreen else DestructiveRed).copy(alpha = 0.12f),
                            RoundedCornerShape(10.dp),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
            if (passedFlags[selected]) {
                Text(
                    "🏆 Solved · green = passed lessons. Push the PLC further: edit it in the LADDER or ST tabs!",
                    fontSize = 9.sp,
                    color = TextFaint,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
                )
            }
        }

        item(key = "hint") {
            TextButton(
                onClick = { vm.setRunMode(RunMode.RUN) },
                modifier = Modifier.padding(horizontal = 10.dp),
            ) {
                Text("▶ RUN THE PLANT", fontSize = 10.sp)
            }
        }
    }
}

/** Lesson 1 live truth table using the real I0.0 / I0.1 physical bits. */
@Composable
private fun TruthTable(snapshot: PlcRuntimeSnapshot) {
    val a = snapshot.inputs.getOrNull(0) ?: false
    val bBit = snapshot.inputs.getOrNull(1) ?: false
    val rows = listOf(false to false, false to true, true to false, true to true)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .background(PanelDarkAlt, RoundedCornerShape(10.dp))
            .padding(10.dp),
    ) {
        Text(
            "LIVE TRUTH TABLE  (blue row = your current I0.0/I0.1)",
            fontSize = 9.sp,
            fontWeight = FontWeight.Black,
            color = CircuitBlue,
        )
        Text(
            "A        B     |  NO --| |--   NC --|/|--\n-----------------------------",
            fontSize = 9.sp,
            color = TextFaint,
            fontFamily = FontFamily.Monospace,
        )
        rows.forEach { (av, bv) ->
            val isLive = a == av && bBit == bv
            Text(
                "${if (av) "1" else "0"}        ${if (bv) "1" else "0"}     |   " +
                    "${if (av) "FLOW" else "stop"}        " +
                    if (bv) "stop" else "FLOW",
                fontSize = 9.sp,
                color = if (isLive) NeonGreen else TextPale,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (isLive) FontWeight.Black else FontWeight.Normal,
            )
        }
    }
}
