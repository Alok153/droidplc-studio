package com.droidplc.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.droidplc.studio.engine.PlcRuntimeSnapshot
import com.droidplc.studio.model.LadderProgram
import com.droidplc.studio.st.StGenerator
import com.droidplc.studio.st.StLine
import com.droidplc.studio.st.StLineKind
import com.droidplc.studio.st.StParser

/** label shown on chip -> text inserted at the editor cursor. */
private val stQuickTokens = listOf(
    "IF" to "IF ",
    "THEN" to " THEN ",
    "AND" to " AND ",
    "OR" to " OR ",
    "NOT" to "NOT ",
    ":=" to " := ",
    ";" to ";\n",
    "I0.0" to "I0.0 ",
    "Q0.0" to "Q0.0 ",
    "TON" to "TON_T0(IN := , PT := T#1000ms);",
    "CTU" to "CTU_C0(CU := , PV := 5);",
    "AI0 >" to "AI0 > ",
)

/**
 * Structured Text (ST) workspace: LIVE MONITOR view with runtime value badges
 * and glowing active statements, plus an EDIT ST CODE mode with a quick-insert
 * chip bar and an APPLY parser that pushes the program into Ladder + FBD.
 */
@Composable
fun StWorkspace(
    vm: PlcViewModel,
    program: LadderProgram,
    snapshot: PlcRuntimeSnapshot,
    modifier: Modifier = Modifier,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var editor by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue("")) }
    var applyMsg by remember { mutableStateOf<String?>(null) }
    var applyOk by remember { mutableStateOf(false) }

    LaunchedEffect(editing) {
        if (editing && editor.text.isEmpty()) {
            editor = TextFieldValue(StGenerator.plainText(program))
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Mode switch + APPLY
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SegChip("👁️ LIVE MONITOR", selected = !editing) {
                editing = false
                applyMsg = null
            }
            Spacer(Modifier.width(6.dp))
            SegChip("✏️ EDIT ST CODE", selected = editing) { editing = true }
            Spacer(Modifier.weight(1f))
            if (editing) {
                Button(
                    onClick = {
                        val result = StParser.parse(editor.text)
                        if (result.errors.isEmpty()) {
                            vm.applyStRungs(result.rungs)
                            applyMsg = "APPLIED ${result.rungs.size} RUNGS - LADDER & FBD SYNCED"
                            applyOk = true
                        } else {
                            applyMsg = result.errors.take(4).joinToString("   ·   ")
                            applyOk = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonGreen,
                        contentColor = Color(0xFF06130B),
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text("⚙️ APPLY TO LADDER", fontSize = 10.5.sp, fontWeight = FontWeight.Black)
                }
            }
        }

        if (editing) {
            // Quick-insert token bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            ) {
                stQuickTokens.forEach { (label, insert) ->
                    Surface(
                        color = PanelDarkAlt,
                        shape = RoundedCornerShape(8.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, WireGrayDim),
                        modifier = Modifier.padding(end = 5.dp),
                    ) {
                        Text(
                            label,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = CircuitBlue,
                            modifier = Modifier
                                .clickable {
                                    val from = editor.selection.min
                                    val to = editor.selection.max
                                    val text = editor.text
                                    val newText = text.substring(0, from) + insert + text.substring(to)
                                    editor = editor.copy(
                                        text = newText,
                                        selection = TextRange(from + insert.length),
                                    )
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }

        if (!editing) {
            val lines = remember(program, snapshot) { StGenerator.render(program, snapshot) }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 12.dp),
            ) {
                itemsIndexed(lines) { _, line -> StCodeLine(line) }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                OutlinedTextField(
                    value = editor,
                    onValueChange = { editor = it },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = TextPale,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .heightIn(min = 300.dp),
                    minLines = 14,
                )
                applyMsg?.let { msg ->
                    Text(
                        msg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = if (applyOk) NeonGreen else DestructiveRed,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                Text(
                    "PATTERNS · Q0.0 := expr;   ·   IF expr THEN Q0.0 := TRUE/FALSE; END_IF;   ·   TON_T0(IN := expr, PT := T#3000ms);   ·   CTU_C0(CU := expr, PV := 5);   ·   IF expr THEN RES C0; END_IF;",
                    fontSize = 8.sp,
                    color = TextFaint,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun StCodeLine(line: StLine) {
    val codeColor = when (line.kind) {
        StLineKind.HEADER -> CircuitBlue
        StLineKind.COMMENT -> TextFaint
        StLineKind.STATEMENT -> if (line.glow) NeonGreen else TextPale
    }
    Surface(
        color = if (line.glow) NeonGreen.copy(alpha = 0.10f) else Color.Transparent,
        shape = RoundedCornerShape(6.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) {
            Text(
                line.code,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = if (line.glow) FontWeight.Bold else FontWeight.Normal,
                color = codeColor,
                modifier = Modifier.weight(1f),
            )
            if (line.badge.isNotEmpty()) {
                Text(
                    line.badge,
                    fontSize = 8.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = if (line.glow) NeonGreen else TimerGold,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun SegChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Black,
        color = if (selected) Color(0xFF06130B) else TextFaint,
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) NeonGreen else PanelDarkAlt)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
    )
}
