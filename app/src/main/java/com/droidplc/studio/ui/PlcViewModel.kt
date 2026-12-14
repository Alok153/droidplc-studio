package com.droidplc.studio.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.droidplc.studio.data.PlcProjectDatabase
import com.droidplc.studio.data.ProjectJson
import com.droidplc.studio.data.SavedProject
import com.droidplc.studio.demo.DemoPrograms
import com.droidplc.studio.engine.BrandProfile
import com.droidplc.studio.engine.ForceMode
import com.droidplc.studio.engine.McuSimulatorEngine
import com.droidplc.studio.engine.PlcRuntimeEngine
import com.droidplc.studio.engine.PlcMemoryState.Companion.INPUT_BITS
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.hardware.HardwareIoBridge
import com.droidplc.studio.hardware.alarmOutputBits
import com.droidplc.studio.hardware.motorOutputBits
import com.droidplc.studio.model.InputMode
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.LadderRung
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.RunMode
import com.droidplc.studio.st.StGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where an edit gesture happened on the ladder canvas. */
sealed class EditTarget {
    data class MainSlot(val rungId: String, val slotIndex: Int) : EditTarget()
    data class ParallelSlot(val rungId: String) : EditTarget()
    data class OutputSlot(val rungId: String) : EditTarget()
}

/**
 * MVVM hub: owns the engine, program state, brand profile and all editor
 * operations. Engine snapshot drives the live UI at 50 Hz via StateFlow.
 */
class PlcViewModel(appContext: Context) : ViewModel() {

    private val appContext: Context = appContext.applicationContext

    private val engine = PlcRuntimeEngine(DemoPrograms.motorSealIn())

    val snapshot: StateFlow<PlcRuntimeSnapshot> = engine.snapshot

    private val _program = MutableStateFlow(DemoPrograms.motorSealIn())
    val program: StateFlow<LadderProgram> = _program.asStateFlow()

    private val _brand = MutableStateFlow(BrandProfile.SIEMENS)
    val brand: StateFlow<BrandProfile> = _brand.asStateFlow()

    private val _editTarget = MutableStateFlow<EditTarget?>(null)
    val editTarget: StateFlow<EditTarget?> = _editTarget.asStateFlow()

    /** Phone hardware FX bridge (vibration, piezo speaker, strobe, tilt sensor). */
    val hw: HardwareIoBridge = HardwareIoBridge(
        appContext,
        viewModelScope,
        analogWriter = { channel, value -> setAnalog(channel, value) },
    ) { bit, on ->
        setInputBit(bit, on)
    }

    /** Live view of commissioning output forces (FRC badges in the I/O rack). */
    private val _outputForces = MutableStateFlow(engine.currentForces())
    val outputForces: StateFlow<Map<Int, ForceMode>> = _outputForces.asStateFlow()

    /** Long-press on an output LED: NORMAL -> FRC ON -> FRC OFF -> NORMAL. */
    fun cycleOutputForce(bit: Int) {
        val next = when (_outputForces.value[bit]) {
            ForceMode.FORCE_ON -> ForceMode.FORCE_OFF
            ForceMode.FORCE_OFF -> ForceMode.NORMAL
            else -> ForceMode.FORCE_ON
        }
        engine.setOutputForce(bit, next)
        _outputForces.value = engine.currentForces()
    }

    fun toggleTorchStrobe() = hw.toggleTorch()

    fun toggleLightSensor() = hw.toggleLightSensor()

    /** LEARN academy pass chime. */
    fun celebrate() = hw.playSuccess()

    /** SCADA auto-PID: one-shot supervisory output pins (applied on the next scan). */
    fun writeSupervisorPins(pins: Map<Int, Boolean>) = engine.applySupervisorPins(pins)

    /** [ 🎯 ZERO / CALIBRATE ] the light-sensor photo-eye baseline. */
    fun lightRecalibrate() = hw.lightRecalibrate()

    /** ✋ Hand-wave photo-eye on the hardware IR proximity sensor (I0.0 / I0.4). */
    fun toggleHandSensor() = hw.toggleHandSensor()

    /** Sprint 7: Arduino C++ / 8-bit assembly virtual microcontroller studio. */
    val mcu = McuSimulatorEngine(
        writePlcInput = { bit, on -> setInputBit(bit, on) },
        writePlcAnalog = { channel, value -> setAnalog(channel, value) },
    )

    init {
        engine.startLoop(viewModelScope)
        viewModelScope.launch {
            snapshot.collect { snap ->
                val p = _program.value
                hw.update(snap, alarmOutputBits(p), motorOutputBits(p))
                mcu.tick(snap)   // 50 Hz virtual Arduino / assembly heartbeat
            }
        }
    }

    // -- Top bar controls ----------------------------------------------------

    fun setRunMode(mode: RunMode) = engine.setMode(mode)

    fun singleScanStep() = engine.singleScan()

    fun resetEngine() {
        engine.resetLogic()
        _outputForces.value = engine.currentForces()
    }

    fun setBrand(brand: BrandProfile) {
        _brand.value = brand
    }

    fun loadDemo(demoIndex: Int) {
        val demo = DemoPrograms.all.getOrNull(demoIndex) ?: return
        val fresh = demo.second()
        engine.setProgram(fresh)
        engine.resetLogic()
        _program.value = fresh
    }

    // -- Canvas edit operations ------------------------------------------------

    fun openPalette(target: EditTarget) {
        _editTarget.value = target
    }

    fun closePalette() {
        _editTarget.value = null
    }

    fun commitMainSlot(target: EditTarget.MainSlot, element: LadderElement?) {
        _program.value = _program.value.copy(
            rungs = _program.value.rungs.map { rung ->
                if (rung.id == target.rungId) {
                    val list = rung.mainBranch.toMutableList()
                    if (element == null) {
                        if (target.slotIndex < list.size) list.removeAt(target.slotIndex)
                    } else {
                        if (target.slotIndex < list.size && target.slotIndex < MAX_MAIN_SLOTS) {
                            list[target.slotIndex] = element
                        } else if (list.size < MAX_MAIN_SLOTS) {
                            list.add(element)
                        }
                    }
                    rung.copy(mainBranch = list)
                } else {
                    rung
                }
            },
        )
        syncEngine()
    }

    fun clearMainSlot(rungId: String, slotIndex: Int) {
        commitMainSlot(EditTarget.MainSlot(rungId, slotIndex), null)
    }

    fun commitParallel(rungId: String, element: LadderElement?) {
        _program.value = _program.value.copy(
            rungs = _program.value.rungs.map { rung ->
                if (rung.id == rungId) {
                    rung.copy(
                        parallelBranch = if (element == null) emptyList() else listOf(element),
                    )
                } else {
                    rung
                }
            },
        )
        syncEngine()
    }

    fun toggleParallelBranch(rungId: String) {
        _program.value = _program.value.copy(
            rungs = _program.value.rungs.map { rung ->
                if (rung.id == rungId) {
                    if (rung.parallelBranch.isEmpty()) {
                        // Seed the seal-in branch with the rung output's own bit when sensible.
                        val out = rung.outputElement
                        val seed = if (out.type == LadderOutputType.COIL &&
                            (out.location == MemoryLocation.Q ||
                                out.location == MemoryLocation.M)
                        ) {
                            LadderElement(
                                type = LadderElementType.NO_CONTACT,
                                location = out.location,
                                bitIndex = out.bitIndex,
                                description = "SEAL",
                            )
                        } else {
                            LadderElement(
                                type = LadderElementType.NO_CONTACT,
                                location = MemoryLocation.I,
                                bitIndex = 0,
                                description = "SEAL",
                            )
                        }
                        rung.copy(parallelBranch = listOf(seed))
                    } else {
                        rung.copy(parallelBranch = emptyList())
                    }
                } else {
                    rung
                }
            },
        )
        syncEngine()
    }

    fun commitOutput(rungId: String, element: LadderOutputElement) {
        _program.value = _program.value.copy(
            rungs = _program.value.rungs.map { rung ->
                if (rung.id == rungId) rung.copy(outputElement = element) else rung
            },
        )
        syncEngine()
    }

    fun addRung() {
        val rungs = _program.value.rungs
        if (rungs.size >= MAX_RUNGS) return
        val newRung = LadderRung(
            comment = "NEW RUNG ${rungs.size + 1}",
            outputElement = LadderOutputElement(
                type = LadderOutputType.COIL,
                location = MemoryLocation.Q,
                bitIndex = (rungs.size % INPUT_BITS),
                description = "COIL Q${rungs.size % INPUT_BITS}",
            ),
        )
        _program.value = _program.value.copy(name = "USER PROGRAM", rungs = rungs + newRung)
        syncEngine()
    }

    fun removeRung(rungId: String) {
        val rungs = _program.value.rungs
        if (rungs.size <= MIN_RUNGS) return
        _program.value = _program.value.copy(rungs = rungs.filter { it.id != rungId })
        syncEngine()
    }

    fun renameRung(rungId: String, comment: String) {
        _program.value = _program.value.copy(
            rungs = _program.value.rungs.map { r ->
                if (r.id == rungId) r.copy(comment = comment.uppercase()) else r
            },
        )
        syncEngine()
    }

    /** Always push the latest program into the engine so a live scan evaluates fresh logic. */
    private fun syncEngine() {
        engine.setProgram(_program.value)
    }

    // -- Virtual I/O rack ------------------------------------------------------

    fun toggleInput(bitIndex: Int) = engine.toggleInput(bitIndex)

    fun setInputBit(bitIndex: Int, value: Boolean) = engine.setInputBit(bitIndex, value)

    fun setInputMode(bitIndex: Int, inputMode: InputMode) = engine.setInputMode(bitIndex, inputMode)

    fun setAnalog(channel: Int, value: Int) = engine.setAnalog(channel, value)

    // -- Structured Text round-trip ---------------------------------------------

    /** Replaces the whole program with rungs parsed from the ST editor. */
    fun applyStRungs(rungs: List<LadderRung>) {
        _program.value = _program.value.copy(name = "USER ST PROGRAM", rungs = rungs)
        syncEngine()
    }

    // -- Program loading / project manager ---------------------------------------

    /** Loads a whole program (plant auto-logic, projects) and resets the units. */
    fun applyProgram(program: LadderProgram, runNow: Boolean = false) {
        _program.value = program
        engine.setProgram(program)
        engine.resetLogic()
        // Stale physical state from a previous scene/project must not leak in.
        repeat(16) { engine.setInputBit(it, false) }
        engine.setAnalog(0, 500)
        engine.setAnalog(1, 500)
        if (runNow) setRunMode(RunMode.RUN)
    }

    fun exportStText(): String = StGenerator.plainText(_program.value)

    /** Builds the offline engineering PDF printout (title block + ladder + I/O table + ST). */
    fun buildEngineeringPdf(): ByteArray =
        com.droidplc.studio.export.PlcPdfExporter.build(_program.value, _brand.value.label)

    /** 100% offline SQLite storage of user projects. */
    val projectDb = PlcProjectDatabase(appContext)

    fun saveProject(name: String, plantScene: Int): Long {
        val json = ProjectJson.encode(_program.value, _brand.value, plantScene)
        return projectDb.save(name.ifEmpty { "UNTITLED PROJECT" }, json)
    }

    fun listProjects(): List<SavedProject> = projectDb.list()

    fun deleteProject(id: Long) = projectDb.delete(id)

    /** Restores a saved project. Returns false when the JSON is not decodable. */
    fun loadProject(json: String): Boolean {
        val bundle = ProjectJson.decode(json) ?: return false
        setBrand(bundle.brand)
        applyProgram(bundle.program)
        return true
    }

    /** SFC editor: replaces the trigger condition (series contacts) of a rung. */
    fun setRungTrigger(rungId: String, trigger: List<LadderElement>) {
        _program.value = _program.value.copy(
            rungs = _program.value.rungs.map { rung ->
                if (rung.id == rungId) {
                    rung.copy(mainBranch = trigger)
                } else {
                    rung
                }
            },
        )
        syncEngine()
    }

    // -- Hardware FX -------------------------------------------------------------

    fun toggleTiltSensor() = hw.toggleTilt()

    override fun onCleared() {
        hw.release()
        super.onCleared()
    }

    companion object {
        const val MAX_MAIN_SLOTS = 4
        const val MAX_RUNGS = 24
        const val MIN_RUNGS = 1
    }
}
