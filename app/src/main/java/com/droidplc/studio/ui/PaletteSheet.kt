package com.droidplc.studio.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.BrandProfile
import com.droidplc.studio.model.LadderElement
import com.droidplc.studio.model.LadderElementType
import com.droidplc.studio.model.LadderOutputElement
import com.droidplc.studio.model.LadderOutputType
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.model.MemoryLocation
import com.droidplc.studio.model.OperandKind
import java.util.UUID

/**
 * Touch-first component palette in a docked bottom sheet.
 * Type row on top, live configuration below, APPLY commits the edit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaletteSheet(
    vm: PlcViewModel,
    program: LadderProgram,
    brand: BrandProfile,
) {
    val target by vm.editTarget.collectAsState()
    if (target == null) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { vm.closePalette() },
        sheetState = sheetState,
        containerColor = PanelDark,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        val tgt = target ?: return@ModalBottomSheet
        key(tgt) {
            PaletteContent(tgt, vm, program, brand)
        }
    }
}

@Composable
private fun PaletteContent(
    target: EditTarget,
    vm: PlcViewModel,
    program: LadderProgram,
    brand: BrandProfile,
) {
    val rung = program.rungs.firstOrNull { it.id == target.rungIdToUse() } ?: return

    val isOutput = target is EditTarget.OutputSlot
    val element: LadderElement? = when (target) {
        is EditTarget.MainSlot -> rung.mainBranch.getOrNull(target.slotIndex)
        is EditTarget.ParallelSlot -> rung.parallelBranch.firstOrNull()
        is EditTarget.OutputSlot -> null
    }
    val outElement: LadderOutputElement? = (target as? EditTarget.OutputSlot)?.let { rung.outputElement }

    val contactTypes = LadderElementType.entries
    val outputTypes = LadderOutputType.entries

    var description by remember {
        mutableStateOf(element?.description ?: outElement?.description ?: "")
    }

    var selContactType by remember {
        mutableStateOf(element?.type ?: LadderElementType.NO_CONTACT)
    }
    var selOperandKind by remember {
        mutableStateOf(element?.operandKind ?: OperandKind.BIT)
    }
    var selLocation by remember {
        mutableStateOf(element?.location ?: MemoryLocation.I)
    }
    var selBitIndex by remember { mutableStateOf(element?.bitIndex ?: 0) }
    var aiChannel by remember { mutableStateOf(element?.aiChannel ?: 0) }
    var compareValue by remember {
        mutableStateOf(element?.compareConstant ?: 500)
    }

    var selOutType by remember { mutableStateOf(outElement?.type ?: LadderOutputType.COIL) }
    var outLocation by remember {
        mutableStateOf(outElement?.location ?: MemoryLocation.Q)
    }
    var outBitIndex by remember {
        mutableStateOf(outElement?.bitIndex ?: 0)
    }
    var timerIndex by remember {
        mutableStateOf(outElement?.timerIndex ?: 0)
    }
    var presetMs by remember {
        mutableStateOf((outElement?.presetMs ?: 1000L).toFloat())
    }
    var counterIndex by remember {
        mutableStateOf(outElement?.counterIndex ?: 0)
    }
    var presetCount by remember {
        mutableStateOf(outElement?.presetCount ?: 5)
    }
    var resetIsTimer by remember {
        mutableStateOf(outElement?.resetIsTimer ?: false)
    }
    var resetIndex by remember {
        mutableStateOf(outElement?.resetIndex ?: 0)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text(
            heading(target, rung.comment, index = rungIndexOf(program, target)),
            fontSize = 12.sp,
            fontWeight = FontWeight.Black,
            color = NeonGreen,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )

        if (!isOutput) {
            Text(
                "INSTRUCTION TYPE",
                fontSize = 9.sp,
                color = TextFaint,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
            Row(
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .horizontalScroll(rememberScrollState()),
            ) {
                contactTypes.forEach { t ->
                    FilterChip(
                        selected = selContactType == t,
                        onClick = {
                            selContactType = t
                            if (t == LadderElementType.COMPARE_GT || t == LadderElementType.COMPARE_LT) {
                                selOperandKind = OperandKind.BIT
                                aiChannel = if (aiChannel <= 1) aiChannel else 0
                                compareValue = 500
                            }
                        },
                        label = { Text(t.symbol, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NeonGreen.copy(alpha = 0.2f),
                            selectedLabelColor = NeonGreen,
                            labelColor = TextPale,
                        ),
                        modifier = Modifier.padding(3.dp),
                    )
                }
            }
        } else {
            Text(
                "FUNCTION BLOCK / COIL TYPE",
                fontSize = 9.sp,
                color = TextFaint,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
            Row(
                modifier = Modifier
                    .padding(horizontal = 10.dp)
                    .horizontalScroll(rememberScrollState()),
            ) {
                outputTypes.forEach { t ->
                    FilterChip(
                        selected = selOutType == t,
                        onClick = { selOutType = t },
                        label = { Text(t.symbol, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = NeonGreen.copy(alpha = 0.2f),
                            selectedLabelColor = NeonGreen,
                            labelColor = TextPale,
                        ),
                        modifier = Modifier.padding(3.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        // ---------------- config per selected type -------------------------
        if (!isOutput) {
            when (selContactType) {
                LadderElementType.NO_CONTACT, LadderElementType.NC_CONTACT -> {
                    OperandRack(
                        brand = brand,
                        allowInput = true,
                        allowOutput = true,
                        allowMemory = true,
                        allowTimers = true,
                        allowCounters = true,
                        selKind = selOperandKind,
                        selLocation = selLocation,
                        selBitIndex = selBitIndex,
                        onSelect = { kind, loc, idx ->
                            selOperandKind = kind
                            selLocation = loc
                            selBitIndex = idx
                        },
                    )
                }

                LadderElementType.COMPARE_GT, LadderElementType.COMPARE_LT -> {
                    Text(
                        "ANALOG CHANNEL",
                        fontSize = 9.sp,
                        color = TextFaint,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                    Row(modifier = Modifier.padding(horizontal = 16.dp)) {
                        for (ch in 0..1) {
                            FilterChip(
                                selected = aiChannel == ch,
                                onClick = { aiChannel = ch },
                                label = { Text(brand.analogInput(ch), fontSize = 11.sp) },
                                colors = chipColors(),
                                modifier = Modifier.padding(3.dp),
                            )
                        }
                    }
                    StepperRow(
                        label = "THRESHOLD K",
                        value = compareValue,
                        step = 10,
                        range = 0..1000,
                    ) { compareValue = it }
                }
            }

            DescriptionField(description) { description = it }
            ActionRow(
                onApply = {
                    when (target) {
                        is EditTarget.MainSlot -> {
                            val el = buildContactElement(
                                selContactType,
                                selOperandKind,
                                selLocation,
                                selBitIndex,
                                aiChannel,
                                compareValue,
                                description,
                            )
                            vm.commitMainSlot(target, el)
                        }

                        is EditTarget.ParallelSlot -> {
                            val el = buildContactElement(
                                selContactType,
                                selOperandKind,
                                selLocation,
                                selBitIndex,
                                aiChannel,
                                compareValue,
                                description,
                            )
                            vm.commitParallel(target.rungId, el)
                        }

                        else -> Unit
                    }
                    vm.closePalette()
                },
                onCancel = { vm.closePalette() },
                onClear = if (target is EditTarget.MainSlot && element != null) {
                    { vm.clearMainSlot(target.rungId, target.slotIndex); vm.closePalette() }
                } else if (target is EditTarget.ParallelSlot && element != null) {
                    { vm.commitParallel(target.rungId, null); vm.closePalette() }
                } else {
                    null
                },
            )
        } else {
            when (selOutType) {
                LadderOutputType.COIL, LadderOutputType.SET_COIL, LadderOutputType.RESET_COIL -> {
                    OperandRack(
                        brand = brand,
                        allowInput = false,
                        allowOutput = true,
                        allowMemory = true,
                        allowTimers = false,
                        allowCounters = false,
                        selKind = OperandKind.BIT,
                        selLocation = outLocation,
                        selBitIndex = outBitIndex,
                        onSelect = { _, loc, idx ->
                            outLocation = loc
                            outBitIndex = idx
                        },
                    )
                }

                LadderOutputType.TON_TIMER, LadderOutputType.TOF_TIMER -> {
                    BaseIndexChips(
                        title = "TIMER INDEX",
                        options = (0 until TimersCount).toList(),
                        selected = timerIndex,
                        label = { brand.timer(it) },
                        onSelect = { timerIndex = it },
                    )
                    TimerPresetSlider(presetMs) { presetMs = it }
                }

                LadderOutputType.CTU_COUNTER -> {
                    BaseIndexChips(
                        title = "COUNTER INDEX",
                        options = (0 until CounterCount).toList(),
                        selected = counterIndex,
                        label = { brand.counter(it) },
                        onSelect = { counterIndex = it },
                    )
                    StepperRow(
                        label = "PRESET COUNT",
                        value = presetCount,
                        step = 1,
                        range = 1..999,
                    ) { presetCount = it }
                }

                LadderOutputType.RES_COUNTER -> {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp),
                    ) {
                        FilterChip(
                            selected = resetIsTimer,
                            onClick = { resetIsTimer = true },
                            label = { Text("TIMER T", fontSize = 11.sp) },
                            colors = chipColors(),
                        )
                        FilterChip(
                            selected = !resetIsTimer,
                            onClick = { resetIsTimer = false },
                            label = { Text("COUNTER C", fontSize = 11.sp) },
                            colors = chipColors(),
                        )
                    }
                    BaseIndexChips(
                        title = if (resetIsTimer) "TIMER INDEX" else "COUNTER INDEX",
                        options = (0 until TimersCount).toList(),
                        selected = resetIndex,
                        label = { if (resetIsTimer) brand.timer(it) else brand.counter(it) },
                        onSelect = { resetIndex = it },
                    )
                }
            }

            DescriptionField(description) { description = it }
            ActionRow(
                onApply = {
                    if (target is EditTarget.OutputSlot) {
                        val out = buildOutputElement(
                            selOutType,
                            outLocation,
                            outBitIndex,
                            timerIndex,
                            presetMs.toLong(),
                            counterIndex,
                            presetCount,
                            resetIsTimer,
                            resetIndex,
                            description,
                        )
                        vm.commitOutput(target.rungId, out)
                    }
                    vm.closePalette()
                },
                onCancel = { vm.closePalette() },
                onClear = null,
            )
        }
    }
}

private const val TimersCount = 8
private const val CounterCount = 8
private const val MaxBits = 16
private const val MaxFlags = 32

private fun EditTarget.rungIdToUse(): String = when (this) {
    is EditTarget.MainSlot -> rungId
    is EditTarget.ParallelSlot -> rungId
    is EditTarget.OutputSlot -> rungId
}

private fun rungIndexOf(program: LadderProgram, target: EditTarget): Int =
    program.rungs.indexOfFirst { it.id == target.rungIdToUse() }

private fun heading(target: EditTarget, commentary: String, index: Int): String {
    val rungName = if (commentary.isNotEmpty()) commentary else "RUNG ${index + 1}"
    return when (target) {
        is EditTarget.MainSlot -> "SLOT ${target.slotIndex + 1}  ·  $rungName"
        is EditTarget.ParallelSlot -> "PARALLEL OR BRANCH  ·  $rungName"
        is EditTarget.OutputSlot -> "OUTPUT CELL  ·  $rungName"
    }
}

@Composable
private fun chipColors(): androidx.compose.material3.SelectableChipColors = FilterChipDefaults.filterChipColors(
    selectedContainerColor = NeonGreen.copy(alpha = 0.2f),
    selectedLabelColor = NeonGreen,
    labelColor = TextPale,
)

private fun buildContactElement(
    type: LadderElementType,
    operandKind: OperandKind,
    location: MemoryLocation,
    bitIndex: Int,
    aiChannel: Int,
    compareValue: Int,
    description: String,
): LadderElement {
    val isCompare = type == LadderElementType.COMPARE_GT || type == LadderElementType.COMPARE_LT
    val kind = if (isCompare) OperandKind.BIT else operandKind
    return LadderElement(
        type = type,
        operandKind = kind,
        location = if (isCompare) MemoryLocation.I else location,
        bitIndex = if (isCompare) 0 else bitIndex,
        aiChannel = aiChannel.coerceIn(0, 1),
        compareConstant = compareValue.coerceIn(0, 1000),
        description = description.uppercase(),
    )
}

private fun buildOutputElement(
    type: LadderOutputType,
    location: MemoryLocation,
    bitIndex: Int,
    timerIndex: Int,
    presetMs: Long,
    counterIndex: Int,
    presetCount: Int,
    resetIsTimer: Boolean,
    resetIndex: Int,
    description: String,
): LadderOutputElement = LadderOutputElement(
    type = type,
    location = if (type == LadderOutputType.COIL ||
        type == LadderOutputType.SET_COIL ||
        type == LadderOutputType.RESET_COIL
    ) {
        location
    } else {
        MemoryLocation.Q
    },
    bitIndex = bitIndex,
    timerIndex = timerIndex.coerceIn(0, TimersCount - 1),
    presetMs = presetMs.coerceIn(100, 60000),
    counterIndex = counterIndex.coerceIn(0, CounterCount - 1),
    presetCount = presetCount.coerceIn(1, 999),
    resetIsTimer = resetIsTimer,
    resetIndex = resetIndex.coerceIn(0, TimersCount - 1),
    description = description.uppercase(),
)

/**
 * The operand bank: rows of address chips for inputs, outputs, flags,
 * timer done bits and counter done bits, formatted with the active brand profile.
 */
@Composable
private fun OperandRack(
    brand: BrandProfile,
    allowInput: Boolean,
    allowOutput: Boolean,
    allowTimers: Boolean,
    allowCounters: Boolean,
    allowMemory: Boolean,
    selKind: OperandKind,
    selLocation: MemoryLocation,
    selBitIndex: Int,
    onSelect: (OperandKind, MemoryLocation, Int) -> Unit,
) {
    Column {
        if (allowInput) {
            BankRow("INPUTS", (0 until MaxBits).toList(), { brand.input(it) }, selKind == OperandKind.BIT && selLocation == MemoryLocation.I, selBitIndex) { onSelect(OperandKind.BIT, MemoryLocation.I, it) }
        }
        if (allowOutput) {
            BankRow("OUTPUTS", (0 until MaxBits).toList(), { brand.output(it) }, selKind == OperandKind.BIT && selLocation == MemoryLocation.Q, selBitIndex) { onSelect(OperandKind.BIT, MemoryLocation.Q, it) }
        }
        if (allowMemory) {
            BankRow("INTERNAL M", (0 until MaxFlags).toList(), { brand.memory(it) }, selKind == OperandKind.BIT && selLocation == MemoryLocation.M, selBitIndex) { onSelect(OperandKind.BIT, MemoryLocation.M, it) }
        }
        if (allowTimers) {
            BankRow("TIMERS DN", (0 until TimersCount).toList(), { idx -> "${brand.timer(idx)} DN" }, selKind == OperandKind.TIMER_DONE, selBitIndex) { onSelect(OperandKind.TIMER_DONE, MemoryLocation.M, it) }
        }
        if (allowCounters) {
            BankRow("COUNTERS DN", (0 until CounterCount).toList(), { idx -> "${brand.counter(idx)} DN" }, selKind == OperandKind.COUNTER_DONE, selBitIndex) { onSelect(OperandKind.COUNTER_DONE, MemoryLocation.M, it) }
        }
    }
}

@Composable
private fun BankRow(
    title: String,
    indices: List<Int>,
    labeler: (Int) -> String,
    active: Boolean,
    selBitIndex: Int,
    onSelect: (Int) -> Unit,
) {
    Text(
        title,
        fontSize = 9.sp,
        color = TextFaint,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
    )
    Row(
        modifier = Modifier
            .padding(horizontal = 10.dp)
            .horizontalScroll(rememberScrollState()),
    ) {
        indices.forEach { idx ->
            FilterChip(
                selected = active && selBitIndex == idx,
                onClick = { onSelect(idx) },
                label = { Text(labeler(idx), fontSize = 10.sp) },
                colors = chipColors(),
                modifier = Modifier.padding(2.dp),
            )
        }
    }
}

@Composable
private fun BaseIndexChips(
    title: String,
    options: List<Int>,
    selected: Int,
    label: (Int) -> String,
    onSelect: (Int) -> Unit,
) {
    val colors = chipColors()
    Text(
        title,
        fontSize = 9.sp,
        color = TextFaint,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
    )
    Row(
        modifier = Modifier
            .padding(horizontal = 10.dp)
            .horizontalScroll(rememberScrollState()),
    ) {
        options.forEach { idx ->
            FilterChip(
                selected = selected == idx,
                onClick = { onSelect(idx) },
                label = { Text(label(idx), fontSize = 10.sp) },
                colors = colors,
                modifier = Modifier.padding(2.dp),
            )
        }
    }
}

@Composable
private fun TimerPresetSlider(presetMs: Float, onChange: (Float) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        Text(
            "PRESET  ${presetMs.toInt()} ms",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = TimerGold,
        )
        Slider(
            value = presetMs,
            onValueChange = {
                val snapped = (it / 500f).toInt() * 500f
                onChange(snapped.coerceIn(500f, 60000f))
            },
            valueRange = 500f..60000f,
            steps = (60000 - 500) / 500 - 1,
            colors = SliderDefaults.colors(
                thumbColor = TimerGold,
                activeTrackColor = TimerGold.copy(alpha = 0.7f),
                inactiveTrackColor = WireGrayDim,
            ),
        )
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: Int,
    step: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
    ) {
        Text(
            label,
            fontSize = 10.sp,
            color = TextFaint,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = { onChange((value - step).coerceIn(range.first, range.last)) },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp),
        ) { Text("−", fontSize = 14.sp) }
        Text(
            "$value",
            fontSize = 13.sp,
            fontWeight = FontWeight.Black,
            color = NeonGreen,
            modifier = Modifier
                .width(64.dp)
                .padding(horizontal = 6.dp),
        )
        OutlinedButton(
            onClick = { onChange((value + step).coerceIn(range.first, range.last)) },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp),
        ) { Text("+", fontSize = 14.sp) }
    }
}

@Composable
private fun DescriptionField(value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text("LABEL (shown on ladder)") },
        singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, color = TextPale, fontWeight = FontWeight.Bold),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@Composable
private fun ActionRow(
    onApply: () -> Unit,
    onCancel: () -> Unit,
    onClear: (() -> Unit)?,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
    ) {
        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier
                .weight(1f)
                .padding(3.dp),
        ) { Text("CANCEL", fontSize = 11.sp) }
        Button(
            onClick = onApply,
            modifier = Modifier
                .weight(1.4f)
                .padding(3.dp),
        ) { Text("APPLY", fontSize = 12.sp, fontWeight = FontWeight.Black) }
        if (onClear != null) {
            OutlinedButton(
                onClick = onClear,
                modifier = Modifier
                    .weight(1f)
                    .padding(3.dp),
            ) { Text("CLEAR", fontSize = 11.sp, color = DestructiveRed) }
        }
    }
}
