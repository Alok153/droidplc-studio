package com.droidplc.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import com.droidplc.studio.engine.BrandProfile
import com.droidplc.studio.hardware.alarmOutputBits
import com.droidplc.studio.model.RunMode

@Composable
fun MainPlcScreen(vm: PlcViewModel) {
    val snapshot by vm.snapshot.collectAsState()
    val program by vm.program.collectAsState()
    val brand by vm.brand.collectAsState()
    val editing by vm.editTarget.collectAsState()

    var renamingRungId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var brandMenuOpen by remember { mutableStateOf(false) }
    var demoMenuOpen by remember { mutableStateOf(false) }
    var projectsOpen by remember { mutableStateOf(false) }
    var workspace by rememberSaveable { mutableStateOf(WorkspaceMode.LADDER) }
    var plantScene by rememberSaveable { mutableStateOf(PlantScene.CONVEYOR.name) }
    val plantSceneSel = remember(plantScene) { PlantScene.valueOf(plantScene) }

    val running = snapshot.mode == RunMode.RUN
    val hwState by vm.hw.uiState.collectAsState()
    val alarmBits = remember(program) { alarmOutputBits(program) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepBackground)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        TopControls(
            vm = vm,
            running = running,
            snapshot = snapshot,
            brand = brand,
            programName = program.name,
            brandMenuOpen = brandMenuOpen,
            setBrandMenuOpen = { brandMenuOpen = it },
            demoMenuOpen = demoMenuOpen,
            setDemoMenuOpen = { demoMenuOpen = it },
            projectsOpen = projectsOpen,
            setProjectsOpen = { projectsOpen = it },
        )

        StrobeBeaconBar(
            running = running,
            enabled = hwState.master && hwState.strobe,
            alarmBit = alarmBits.firstOrNull { snapshot.outputs.getOrNull(it) == true },
            timerActive = snapshot.timers.any { it.inState || it.done },
            motorOn = (snapshot.outputs.getOrNull(0) ?: false) || (snapshot.outputs.getOrNull(1) ?: false),
        )

        ModeTabs(
            mode = workspace,
            onSelect = { workspace = it },
        )

        // ------------------------- Workbench --------------------------
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .strobeGlowBorder(enabled = running && hwState.master && hwState.strobe),
        ) {
            when (workspace) {
                WorkspaceMode.LADDER -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "hint") {
                    Text(
                        "TAP A CELL TO EDIT  ·  LONG-PRESS CLEARS  ·  “+ OR” ADDS A SEAL-IN BRANCH",
                        fontSize = 8.sp,
                        color = TextFaint,
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 2.dp),
                    )
                }
                items(program.rungs, key = { it.id }) { rung ->
                    val idx = program.rungs.indexOf(rung)
                    LadderRungView(
                        rung = rung,
                        index = idx,
                        brand = brand,
                        snapshot = snapshot,
                        onEditTarget = { vm.openPalette(it) },
                        onRemoveElement = { target ->
                            when (target) {
                                is EditTarget.MainSlot -> vm.clearMainSlot(target.rungId, target.slotIndex)
                                is EditTarget.ParallelSlot -> vm.commitParallel(target.rungId, null)
                                is EditTarget.OutputSlot -> Unit
                            }
                        },
                        onToggleParallel = { vm.toggleParallelBranch(rung.id) },
                        onRename = {
                            renamingRungId = rung.id
                            renameText = rung.comment
                        },
                        onRemoveRung = { vm.removeRung(rung.id) },
                    )
                    Spacer(Modifier.height(2.dp))
                }
                item(key = "add") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp, horizontal = 12.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        OutlinedButton(onClick = { vm.addRung() }) {
                            Text("+ ADD RUNG", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = NeonGreen)
                        }
                    }
                }
            }
                }
                WorkspaceMode.FBD -> {
                    FbdWorkspace(
                        vm = vm,
                        program = program,
                        snapshot = snapshot,
                        brand = brand,
                    )
                }
                WorkspaceMode.ST -> {
                    StWorkspace(
                        vm = vm,
                        program = program,
                        snapshot = snapshot,
                    )
                }
                WorkspaceMode.SFC -> {
                    SfcWorkspace(
                        vm = vm,
                        program = program,
                        snapshot = snapshot,
                    )
                }
                WorkspaceMode.PLANT -> {
                    PlantWorkspace(
                        vm = vm,
                        program = program,
                        snapshot = snapshot,
                        scene = plantSceneSel,
                        onSceneChange = { plantScene = it.name },
                    )
                }
                WorkspaceMode.SCADA -> {
                    ScadaHmiScreen(
                        vm = vm,
                        program = program,
                        snapshot = snapshot,
                    )
                }
                WorkspaceMode.SCOPE -> {
                    OscilloscopeScreen(vm = vm)
                }
                WorkspaceMode.LEARN -> {
                    LearnWorkspace(
                        vm = vm,
                        program = program,
                        snapshot = snapshot,
                    )
                }
                WorkspaceMode.MCU -> {
                    McuStudioScreen(vm = vm)
                }
            }
        }

        VirtualIoPanel(vm = vm, snapshot = snapshot, brand = brand)
    }

    // --------------------------- Palette sheet ---------------------------
    PaletteSheet(vm = vm, program = program, brand = brand)

    // --------------------------- Project manager dialog ---------------------------
    if (projectsOpen) {
        ProjectsDialog(
            vm = vm,
            plantScene = plantSceneSel.ordinal,
            onDismiss = { projectsOpen = false },
        )
    }

    // --------------------------- Rename dialog ---------------------------
    if (renamingRungId != null) {
        AlertDialog(
            onDismissRequest = { renamingRungId = null },
            title = { Text("RUNG COMMENT", fontSize = 14.sp, color = NeonGreen) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    label = { Text("Comment") },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.renameRung(renamingRungId!!, renameText)
                        renamingRungId = null
                    },
                ) { Text("SAVE") }
            },
            dismissButton = {
                TextButton(onClick = { renamingRungId = null }) { Text("CANCEL") }
            },
            containerColor = PanelDark,
        )
    }
}

@Composable
private fun ModeTabs(
    mode: WorkspaceMode,
    onSelect: (WorkspaceMode) -> Unit,
) {
    ScrollableTabRow(
        selectedTabIndex = mode.ordinal,
        edgePadding = 8.dp,
        containerColor = PanelDarkAlt,
        contentColor = NeonGreen,
        divider = {},
    ) {
        val tabs = listOf(
            WorkspaceMode.LADDER to "🪜 LADDER",
            WorkspaceMode.FBD to "🧩 BLOCKS",
            WorkspaceMode.ST to "💻 ST",
            WorkspaceMode.SFC to "📊 SFC",
            WorkspaceMode.PLANT to "🏭 PLANT SIM",
            WorkspaceMode.SCADA to "🖥️ SCADA",
            WorkspaceMode.SCOPE to "📈 SCOPE",
            WorkspaceMode.LEARN to "🎓 LEARN",
            WorkspaceMode.MCU to "🤖 ARDUINO / ASM",
        )
        tabs.forEach { (m, label) ->
            Tab(
                selected = mode == m,
                onClick = { onSelect(m) },
                modifier = Modifier.padding(vertical = 8.dp),
            ) {
                Text(
                    label,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Black,
                    color = if (mode == m) NeonGreen else TextFaint,
                )
            }
        }
    }
}

/** 📳 hardware FX master chip + per-effect quick toggles. */
@Composable
private fun HwFxChip(vm: PlcViewModel) {
    val state by vm.hw.uiState.collectAsState()
    var open by remember { mutableStateOf(false) }
    Box {
        androidx.compose.material3.TextButton(
            onClick = { open = true },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) {
            Text(
                "📳 HW FX: ${if (state.master) "ON" else "OFF"}",
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                color = if (state.master) NeonGreen else TextFaint,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = PanelDark) {
            HwSwitchRow("HW FX MASTER", state.master) { vm.hw.setMaster(it) }
            HwSwitchRow("Haptics · Relays & Motors", state.haptics) { vm.hw.setHaptics(it) }
            HwSwitchRow("Speaker · Alarms & Sirens", state.speaker) { vm.hw.setSpeaker(it) }
            HwSwitchRow("Screen Strobe Beacon", state.strobe) { vm.hw.setStrobe(it) }
            HwSwitchRow("Tilt Sensor → AI0", state.tilt) { vm.toggleTiltSensor() }
        }
    }
}

@Composable
private fun HwSwitchRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (checked) NeonGreen else TextPale,
            modifier = Modifier.weight(1f),
        )
        Checkbox(checked = checked, onCheckedChange = { onToggle(it) })
    }
}

@Composable
private fun TopControls(
    vm: PlcViewModel,
    running: Boolean,
    snapshot: com.droidplc.studio.engine.PlcRuntimeSnapshot,
    brand: BrandProfile,
    programName: String,
    brandMenuOpen: Boolean,
    setBrandMenuOpen: (Boolean) -> Unit,
    demoMenuOpen: Boolean,
    setDemoMenuOpen: (Boolean) -> Unit,
    projectsOpen: Boolean,
    setProjectsOpen: (Boolean) -> Unit,
) {
    Surface(color = PanelDarkAlt, modifier = Modifier.fillMaxWidth()) {
        Column {
            // Row 1: transport controls + status badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TransportButton(
                    label = "RUN",
                    active = running,
                    activeColor = NeonGreen,
                    onClick = { vm.setRunMode(RunMode.RUN) },
                )
                TransportButton(
                    label = "STOP",
                    active = !running,
                    activeColor = AmberStatus,
                    onClick = { vm.setRunMode(RunMode.STOP) },
                )
                TransportButton(
                    label = "SINGLE SCAN",
                    active = false,
                    activeColor = CircuitBlue,
                    onClick = { vm.singleScanStep() },
                )
                TransportButton(
                    label = "RESET",
                    active = false,
                    activeColor = DestructiveRed,
                    onClick = { vm.resetEngine() },
                )
                Spacer(Modifier.width(8.dp))
                StatusBadge(running, snapshot)
                Spacer(Modifier.width(8.dp))
                HwFxChip(vm)
            }

            // Row 2: brand picker + demo loader + program name
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    TextButton(onClick = { setBrandMenuOpen(true) }) {
                        Icon(
                            Icons.Filled.ArrowDropDown,
                            contentDescription = null,
                            tint = CircuitBlue,
                        )
                        Text(
                            "${brand.label} ▾",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = CircuitBlue,
                        )
                    }
                    BrandDropdown(brandMenuOpen, { setBrandMenuOpen(false) }, brand, vm)
                }
                Spacer(Modifier.width(6.dp))
                Box {
                    TextButton(onClick = { setDemoMenuOpen(true) }) {
                        Text(
                            "DEMOS ▾",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TimerGold,
                        )
                    }
                    DemoDropdown(demoMenuOpen, { setDemoMenuOpen(false) }, vm)
                }
                Spacer(Modifier.weight(1f))
                Text(
                    programName,
                    fontSize = 9.sp,
                    color = TextFaint,
                    modifier = Modifier.padding(end = 8.dp),
                    maxLines = 1,
                )
                TextButton(
                    onClick = { setProjectsOpen(true) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                ) {
                    Text(
                        "💾 PROJECTS",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = CircuitBlue,
                    )
                }
            }
        }
    }
}

@Composable
private fun BrandDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    brand: BrandProfile,
    vm: PlcViewModel,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        BrandProfile.entries.forEach { b ->
            DropdownMenuItem(
                text = {
                    Text(
                        b.label,
                        color = if (b == brand) NeonGreen else TextPale,
                        fontSize = 13.sp,
                        fontWeight = if (b == brand) FontWeight.Bold else FontWeight.Normal,
                    )
                },
                onClick = {
                    vm.setBrand(b)
                    onDismiss()
                },
            )
        }
    }
}

@Composable
private fun DemoDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    vm: PlcViewModel,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Text(
            "LOAD DEMO TEMPLATE",
            fontSize = 9.sp,
            color = TextFaint,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        )
        com.droidplc.studio.demo.DemoPrograms.all.forEachIndexed { index, (label, _) ->
            DropdownMenuItem(
                text = { Text(label, fontSize = 12.sp, color = TimerGold, fontWeight = FontWeight.Bold) },
                onClick = {
                    vm.loadDemo(index)
                    onDismiss()
                },
            )
        }
    }
}

@Composable
private fun TransportButton(
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(9.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 5.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (active) activeColor else PanelDark,
            contentColor = if (active) Color(0xFF06130B) else TextFaint,
        ),
        border = androidx.compose.foundation.BorderStroke(
            width = if (active) 0.dp else 1.dp,
            color = if (active) activeColor else WireGrayDim,
        ),
        modifier = Modifier.padding(end = 6.dp),
    ) {
        Text(label, fontSize = 10.5.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun StatusBadge(
    running: Boolean,
    snapshot: com.droidplc.studio.engine.PlcRuntimeSnapshot,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (running) NeonGreen.copy(alpha = 0.14f) else AmberStatus.copy(alpha = 0.12f),
        modifier = Modifier.padding(start = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .background(Color.Transparent)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(
                if (running) "RUNNING 50Hz" else "STOPPED",
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                color = if (running) NeonGreen else AmberStatus,
            )
            Text(
                "SCAN ${snapshot.lastScanTimeUs}µs · CYC ${snapshot.cycleCount}",
                fontSize = 7.5.sp,
                color = TextFaint,
            )
        }
    }
}
