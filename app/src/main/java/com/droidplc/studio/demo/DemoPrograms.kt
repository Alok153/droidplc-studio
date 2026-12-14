package com.droidplc.studio.demo

import com.droidplc.studio.model.LadderProgram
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
 * The three built-in demo templates. Demo 1 is loaded by default on startup.
 */
object DemoPrograms {

    /** Demo 1: Classic industrial motor start / stop seal-in latch. */
    fun motorSealIn(): LadderProgram = LadderProgram(
        name = "DEMO 1: MOTOR SEAL-IN",
        rungs = listOf(
            rungOf(
                comment = "MOTOR SEAL-IN LATCH CIRCUIT",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 0, "START BUTTON"),
                    ncContact(MemoryLocation.I, 1, "STOP BUTTON (SAFE)"),
                ),
                parallelBranch = listOf(
                    noContact(MemoryLocation.Q, 0, "MOTOR RUN SEAL"),
                ),
                outputElement = coil(MemoryLocation.Q, 0, "MAIN MOTOR"),
            ),
            rungOf(
                comment = "GREEN RUNNING LAMP",
                mainBranch = listOf(
                    noContact(MemoryLocation.Q, 0, "MOTOR RUNNING"),
                ),
                outputElement = coil(MemoryLocation.Q, 1, "GREEN LAMP"),
            ),
            rungOf(
                comment = "RED STOPPED LAMP",
                mainBranch = listOf(
                    ncContact(MemoryLocation.Q, 0, "MOTOR IDLE"),
                ),
                outputElement = coil(MemoryLocation.Q, 2, "RED LAMP"),
            ),
        ),
    )

    /** Demo 2: Conveyor delayed startup warning siren using a TON timer. */
    fun conveyorSiren(): LadderProgram = LadderProgram(
        name = "DEMO 2: CONVEYOR SIREN",
        rungs = listOf(
            rungOf(
                comment = "WARMUP: START SWITCH RUNS SIREN + TON 3000ms",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 0, "START SWITCH"),
                ),
                outputElement = ton(0, 3000, "WARMUP DELAY T0"),
            ),
            rungOf(
                comment = "WARNING SIREN WHILE SWITCH ON",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 0, "START SWITCH"),
                ),
                outputElement = coil(MemoryLocation.Q, 0, "WARNING SIREN"),
            ),
            rungOf(
                comment = "CONVEYOR RUNS AFTER 3s WARMUP",
                mainBranch = listOf(
                    doneContact(isTimer = true, index = 0, "T0 DONE"),
                ),
                outputElement = coil(MemoryLocation.Q, 1, "MAIN CONVEYOR"),
            ),
        ),
    )

    /** Demo 3: Box packaging counter (CTU) + analog tank level alarm (compare). */
    fun boxCounter(): LadderProgram = LadderProgram(
        name = "DEMO 3: BOX COUNT + TANK",
        rungs = listOf(
            rungOf(
                comment = "COUNT BOXES ON CONVEYOR PULSE SENSOR",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 0, "BOX PULSE SENSOR"),
                ),
                outputElement = ctu(0, 5, "BOX COUNTER C0"),
            ),
            rungOf(
                comment = "BOX FULL INDICATOR",
                mainBranch = listOf(
                    doneContact(isTimer = false, index = 0, "C0 DONE"),
                ),
                outputElement = coil(MemoryLocation.Q, 0, "BOX FULL INDICATOR"),
            ),
            rungOf(
                comment = "RESET THE BATCH COUNTER",
                mainBranch = listOf(
                    noContact(MemoryLocation.I, 1, "RESET BUTTON"),
                ),
                outputElement = resOutput(false, 0, "RESET COUNTER C0"),
            ),
            rungOf(
                comment = "TANK HIGH-LEVEL ALARM (ANALOG)",
                mainBranch = listOf(
                    compare(greater = true, aiChannel = 0, constant = 750, description = "TANK LEVEL"),
                ),
                outputElement = coil(MemoryLocation.Q, 2, "ALARM VALVE"),
            ),
        ),
    )

    val all: List<Pair<String, () -> LadderProgram>> = listOf(
        "MOTOR START / STOP SEAL-IN" to ::motorSealIn,
        "CONVEYOR DELAYED SIREN (TON)" to ::conveyorSiren,
        "BOX CHECKER + TANK ALARM (CTU)" to ::boxCounter,
    )
}
