package com.droidplc.studio.demo

import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.compare
import com.droidplc.studio.model.coil
import com.droidplc.studio.model.ctu
import com.droidplc.studio.model.doneContact
import com.droidplc.studio.model.ncContact
import com.droidplc.studio.model.noContact
import com.droidplc.studio.model.resOutput
import com.droidplc.studio.model.rungOf
import com.droidplc.studio.model.ton

/**
 * Dedicated PLC logic programs for the three animated PLANT SIM scenes.
 * Each one forms a complete closed loop with its matching plant scene:
 * the scene writes the physical inputs, the PLC drives the plant outputs.
 */
object PlantPrograms {

    /**
     * Conveyor: I0.0 photo-sensor pulse -> CTU C0 (5 boxes/pallet),
     * I0.2 belt start, I0.1 ship & reset, Q0.0 full lamp, Q0.1 conveyor motor.
     */
    fun conveyor(): LadderProgram = LadderProgram(
        name = "PLANT: BOX CONVEYOR & COUNTER",
        rungs = listOf(
            rungOf(
                comment = "COUNT BOXES ON PHOTO SENSOR PULSE",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 0, "PHOTO SENSOR"),
                ),
                outputElement = ctu(0, 5, "PALLET COUNTER C0"),
            ),
            rungOf(
                comment = "PALLET FULL SIGNAL LAMP",
                mainBranch = listOf(
                    doneContact(isTimer = false, index = 0, "C0 DONE"),
                ),
                outputElement = coil(MemoryLocation.Q, 0, "BOX FULL INDICATOR"),
            ),
            rungOf(
                comment = "CONVEYOR BELT DRIVE MOTOR",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 2, "BELT START"),
                ),
                outputElement = coil(MemoryLocation.Q, 1, "CONVEYOR MOTOR"),
            ),
            rungOf(
                comment = "SHIP PALLET / RESET COUNTER",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 1, "SHIP AND RESET"),
                ),
                outputElement = resOutput(false, 0, "RESET COUNTER C0"),
            ),
        ),
    )

    /**
     * Water tank: AI0 level, I0.2 drain switch, I0.3 fill override,
     * Q0.0 inlet valve (auto fill below 800), Q0.1 drain valve, Q0.2 high alarm.
     */
    fun tank(): LadderProgram = LadderProgram(
        name = "PLANT: WATER TANK LEVEL",
        rungs = listOf(
            rungOf(
                comment = "FILL VALVE - LEVEL BELOW 800 / OVERRIDE",
                mainBranch = listOf(
                    compare(greater = false, aiChannel = 0, constant = 800, description = "LEVEL < 800"),
                ),
                parallelBranch = listOf(
                    noContact(MemoryLocation.I, 3, "FILL OVERRIDE"),
                ),
                outputElement = coil(MemoryLocation.Q, 0, "FILL INLET VALVE"),
            ),
            rungOf(
                comment = "DRAIN VALVE - MAINTAINED SWITCH",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 2, "DRAIN SWITCH"),
                ),
                outputElement = coil(MemoryLocation.Q, 1, "DRAIN VALVE"),
            ),
            rungOf(
                comment = "HIGH-LEVEL ALARM SIREN ABOVE 750",
                mainBranch = listOf(
                    compare(greater = true, aiChannel = 0, constant = 750, description = "LEVEL > 750"),
                ),
                outputElement = coil(MemoryLocation.Q, 2, "ALARM SIREN"),
            ),
            rungOf(
                comment = "OVERFLOW SAFETY - FORCE DRAIN ABOVE 850",
                mainBranch = listOf(
                    compare(greater = true, aiChannel = 0, constant = 850, description = "LEVEL > 850"),
                ),
                outputElement = coil(MemoryLocation.Q, 1, "AUTO DRAIN VALVE"),
            ),
        ),
    )

    /**
     * Traffic / batch sequencer: T0 green 3.0s -> T1 amber 1.2s -> T2 red 2.6s,
     * T2 done resets T0 so the cycle repeats while I0.0 is TRUE (latched start).
     */
    fun traffic(): LadderProgram = LadderProgram(
        name = "PLANT: TRAFFIC LIGHT SEQUENCER",
        rungs = listOf(
            rungOf(
                comment = "CYCLE START - T0 GREEN TIMER 3000ms",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 0, "CYCLE START SW"),
                ),
                outputElement = ton(0, 3000, "GREEN PHASE T0"),
            ),
            rungOf(
                comment = "GREEN GO LAMP WHILE T0 STILL COUNTING",
                mainBranch = listOf(
                    ncTimerDone(index = 0, "T0 NOT DONE"),
                ),
                outputElement = coil(MemoryLocation.Q, 0, "GREEN GO LAMP"),
            ),
            rungOf(
                comment = "AMBER PHASE T1 STARTS AT T0 DONE",
                mainBranch = listOf(
                    doneContact(isTimer = true, index = 0, "T0 DONE"),
                ),
                outputElement = ton(1, 1200, "AMBER PHASE T1"),
            ),
            rungOf(
                comment = "AMBER CAUTION LAMP (T0 DONE, T1 COUNTING)",
                mainBranch = listOf(
                    ncTimerDone(index = 1, "T1 NOT DONE"),
                    doneContact(isTimer = true, index = 0, "T0 DONE"),
                ),
                outputElement = coil(MemoryLocation.Q, 1, "AMBER CAUTION LAMP"),
            ),
            rungOf(
                comment = "RED PHASE T2 STARTS AT T1 DONE",
                mainBranch = listOf(
                    doneContact(isTimer = true, index = 1, "T1 DONE"),
                ),
                outputElement = ton(2, 2600, "RED PHASE T2"),
            ),
            rungOf(
                comment = "RED STOP LAMP (T1 DONE, T2 COUNTING)",
                mainBranch = listOf(
                    doneContact(isTimer = true, index = 1, "T1 DONE"),
                    ncTimerDone(index = 2, "T2 NOT DONE"),
                ),
                outputElement = coil(MemoryLocation.Q, 2, "RED STOP LAMP"),
            ),
            rungOf(
                comment = "CYCLE COMPLETE - RESTART FROM STEP 0",
                mainBranch = listOf(
                    doneContact(isTimer = true, index = 2, "T2 DONE"),
                ),
                outputElement = resOutput(true, 0, "RESET TIMER T0"),
            ),
        ),
    )

    /** NC contact on a timer done bit (passes while the timer is NOT finished). */
    private fun ncTimerDone(index: Int, description: String) = com.droidplc.studio.model.LadderElement(
        type = com.droidplc.studio.model.LadderElementType.NC_CONTACT,
        operandKind = com.droidplc.studio.model.OperandKind.TIMER_DONE,
        location = MemoryLocation.M,
        bitIndex = index,
        description = description,
    )
}
