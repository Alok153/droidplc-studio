package com.droidplc.studio

import com.droidplc.studio.demo.DemoPrograms
import com.droidplc.studio.engine.BrandProfile
import com.droidplc.studio.engine.PlcRuntimeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Headless verification of the PLC scan engine (pure Kotlin, no Android deps).
 * Each [PlcRuntimeEngine.singleScan] call equals one 20 ms scan cycle.
 */
class PlcEngineTest {

    private lateinit var engine: PlcRuntimeEngine

    @Before
    fun setup() {
        engine = PlcRuntimeEngine(DemoPrograms.motorSealIn())
        engine.resetLogic()
    }

    /** n scans = n * 20 ms elapsed PLC time */
    private fun scan(n: Int = 1) = repeat(n) { engine.singleScan() }

    // -- Brand formatters -----------------------------------------------------

    @Test
    fun brandAddressFormatting() {
        assertEquals("I0.0", BrandProfile.SIEMENS.input(0))
        assertEquals("I1.7", BrandProfile.SIEMENS.input(15))
        assertEquals("M3.7", BrandProfile.SIEMENS.memory(31))
        assertEquals("I:0/12", BrandProfile.ALLEN_BRADLEY.input(12))
        assertEquals("O:0/5", BrandProfile.ALLEN_BRADLEY.output(5))
        assertEquals("B3:0/2", BrandProfile.ALLEN_BRADLEY.memory(2))
        assertEquals("T4:3", BrandProfile.ALLEN_BRADLEY.timer(3))
        assertEquals("C5:7", BrandProfile.ALLEN_BRADLEY.counter(7))
        assertEquals("X0", BrandProfile.MITSUBISHI.input(0))
        assertEquals("X7", BrandProfile.MITSUBISHI.input(7))
        assertEquals("X10", BrandProfile.MITSUBISHI.input(8))
        assertEquals("X17", BrandProfile.MITSUBISHI.input(15))
        assertEquals("Y17", BrandProfile.MITSUBISHI.output(15))
        assertEquals("M31", BrandProfile.MITSUBISHI.memory(31))
        assertEquals("%IX1.7", BrandProfile.UNIVERSAL_IEC.input(15))
        assertEquals("%QX0.1", BrandProfile.UNIVERSAL_IEC.output(1))
        assertEquals("TON_0", BrandProfile.UNIVERSAL_IEC.timer(0))
        assertEquals("CTU_5", BrandProfile.UNIVERSAL_IEC.counter(5))
    }

    // -- Demo 1: motor seal-in --------------------------------------------------

    @Test
    fun demo1_motorStartSealAndStop() {
        // START button pressed for one scan -> motor coil energizes
        engine.setInputBit(0, true)
        scan()
        assertTrue("Motor should run with start pressed", engine.snapshot.value.outputs[0])
        assertTrue(engine.snapshot.value.outputs[1]) // green lamp on

        // release START -> seal-in branch keeps motor running
        engine.setInputBit(0, false)
        scan()
        assertTrue("Seal-in should latch motor", engine.snapshot.value.outputs[0])
        assertTrue("Green lamp stays on", engine.snapshot.value.outputs[1])
        assertFalse(engine.snapshot.value.outputs[2]) // red lamp off while running

        // press STOP (NC opens -> rung false) -> motor drops
        engine.setInputBit(1, true)
        scan()
        assertFalse("Stop must kill the motor", engine.snapshot.value.outputs[0])
        assertFalse(engine.snapshot.value.outputs[1])
        assertTrue("Red stopped lamp must light", engine.snapshot.value.outputs[2])
    }

    // -- Demo 2: TON timer ------------------------------------------------------

    @Test
    fun demo2_tonTimerDelaysConveyor() {
        engine.setProgram(DemoPrograms.conveyorSiren())
        engine.resetLogic()

        engine.setInputBit(0, true)
        scan(10)
        assertFalse("T0 not done before 3000ms", engine.snapshot.value.timers[0].done)
        assertTrue("Siren runs with start", engine.snapshot.value.outputs[0])
        assertFalse("Conveyor must wait for T0", engine.snapshot.value.outputs[1])

        // 150 scans = 3000 ms -> timer done
        scan(150)
        assertTrue("T0 done after 3s", engine.snapshot.value.timers[0].done)
        assertTrue("Conveyor starts after 3s", engine.snapshot.value.outputs[1])
        assertEquals(3000, engine.snapshot.value.timers[0].accumulatedMs)
        assertTrue(engine.snapshot.value.timers[0].accumulatedMs >= 2980)

        // release -> everything resets
        engine.setInputBit(0, false)
        scan()
        assertFalse(engine.snapshot.value.timers[0].done)
        assertFalse(engine.snapshot.value.outputs[0])
        assertFalse(engine.snapshot.value.outputs[1])
    }

    // -- Demo 3: CTU counter + analog compare -------------------------------------

    @Test
    fun demo3_ctuCountsRisingEdges() {
        engine.setProgram(DemoPrograms.boxCounter())
        engine.resetLogic()

        // 4 pulses: C0 at 4, done bit still false
        repeat(4) {
            engine.setInputBit(0, true)
            scan()
            engine.setInputBit(0, false)
            scan()
        }
        assertEquals(4, engine.snapshot.value.counters[0].currentValue)
        assertFalse(engine.snapshot.value.counters[0].done)
        assertFalse(engine.snapshot.value.outputs[0]) // box-full indicator off

        // 5th pulse -> done
        engine.setInputBit(0, true)
        scan()
        engine.setInputBit(0, false)
        scan()
        assertEquals(5, engine.snapshot.value.counters[0].currentValue)
        assertTrue(engine.snapshot.value.counters[0].done)
        assertTrue(engine.snapshot.value.outputs[0])
    }

    @Test
    fun demo3_counterResetAndTankAlarm() {
        engine.setProgram(DemoPrograms.boxCounter())
        engine.resetLogic()

        repeat(3) {
            engine.setInputBit(0, true)
            scan()
            engine.setInputBit(0, false)
            scan()
        }
        assertEquals(3, engine.snapshot.value.counters[0].currentValue)

        // RESET button -> counter cleared
        engine.setInputBit(1, true)
        scan()
        assertEquals(0, engine.snapshot.value.counters[0].currentValue)
        assertFalse(engine.snapshot.value.counters[0].done)
        engine.setInputBit(1, false)
        scan()

        // tank alarm via analog compare
        engine.setAnalog(0, 760)
        scan()
        assertTrue("Alarm valve on when AI0 > 750", engine.snapshot.value.outputs[2])
        engine.setAnalog(0, 700)
        scan()
        assertFalse("Alarm valve off when AI0 <= 750", engine.snapshot.value.outputs[2])
    }

    // -- Extra instruction semantics ----------------------------------------------

    @Test
    fun setResetCoilsLatch() {
        engine.resetLogic()
        val latch = com.droidplc.studio.model.LadderProgram(
            name = "SR LATCH",
            rungs = listOf(
                com.droidplc.studio.model.rungOf(
                    comment = "SET",
                    mainBranch = listOf(com.droidplc.studio.model.noContact(com.droidplc.studio.model.MemoryLocation.I, 0, "SET")),
                    outputElement = com.droidplc.studio.model.setCoil(com.droidplc.studio.model.MemoryLocation.M, 5, "LATCHED FLAG"),
                ),
                com.droidplc.studio.model.LadderRung(
                    comment = "RESET",
                    mainBranch = listOf(com.droidplc.studio.model.noContact(com.droidplc.studio.model.MemoryLocation.I, 1, "RESET")),
                    outputElement = com.droidplc.studio.model.resetCoil(com.droidplc.studio.model.MemoryLocation.M, 5, "LATCHED FLAG"),
                ),
            ),
        )
        engine.setProgram(latch)

        engine.setInputBit(0, true)
        scan()
        engine.setInputBit(0, false)
        scan()
        assertTrue("S coil must stay latched", engine.snapshot.value.m[5])

        engine.setInputBit(1, true)
        scan()
        assertFalse("R coil must unlatch", engine.snapshot.value.m[5])
        engine.setInputBit(1, false)
        scan()
        assertFalse("Unlatched stays off", engine.snapshot.value.m[5])
    }

    @Test
    fun powerFlowFlagsFollowLogic() {
        val prog = com.droidplc.studio.model.LadderProgram(
            name = "FLAG CHECK",
            rungs = listOf(
                com.droidplc.studio.model.rungOf(
                    comment = "DIRECT COIL",
                    mainBranch = listOf(
                        com.droidplc.studio.model.noContact(com.droidplc.studio.model.MemoryLocation.I, 4, "SW"),
                        com.droidplc.studio.model.ncContact(com.droidplc.studio.model.MemoryLocation.I, 5, "INHIBIT"),
                    ),
                    parallelBranch = listOf(
                        com.droidplc.studio.model.noContact(com.droidplc.studio.model.MemoryLocation.Q, 7, "SEAL"),
                    ),
                    outputElement = com.droidplc.studio.model.coil(com.droidplc.studio.model.MemoryLocation.Q, 7, "OUT"),
                ),
            ),
        )
        engine = PlcRuntimeEngine(prog)

        // I4 ON, I5 OFF (NC passes), M0 OFF -> first scan energizes coil
        engine.setInputBit(4, true)
        engine.singleScan()
        assertTrue(engine.snapshot.value.outputs[7])
        val scan1 = engine.snapshot.value.gsr(prog).first()
        assertTrue(scan1.cellPowerIn[0])
        assertTrue(scan1.cellPassing[0])   // NO I4 passes
        assertTrue(scan1.cellPassing[1])   // NC I5 passes (bit still false)
        assertFalse("Seal not established yet", scan1.parallelPassing)
        assertTrue(scan1.outputPower)
        assertTrue(scan1.outputEnergized)

        // second scan: M0 is now on, so the seal branch is passing too
        engine.singleScan()
        val scan2 = engine.snapshot.value.gsr(prog).first()
        assertTrue("Seal-in branch now conducting", scan2.parallelPassing)
        assertTrue(engine.snapshot.value.outputs[7])

        // inhibit opens -> all power down (seal drops one scan later, classic race)
        engine.setInputBit(5, true)
        engine.singleScan()
        assertFalse("Coil inhibited", engine.snapshot.value.outputs[7])
        engine.singleScan()
        val off = engine.snapshot.value.gsr(prog).first()
        assertFalse(off.outputPower)
        assertFalse(off.outputEnergized)
        assertFalse("Seal broken by now", off.parallelPassing)
        assertFalse(engine.snapshot.value.outputs[7])
    }
}

private fun com.droidplc.studio.engine.PlcRuntimeSnapshot.gsr(prog: com.droidplc.studio.model.LadderProgram): List<com.droidplc.studio.engine.LiveRun> =
    prog.rungs.mapNotNull { liveRun(it.id) }
