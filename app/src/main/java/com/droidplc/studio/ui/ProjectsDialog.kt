package com.droidplc.studio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline project manager: save/load the active program into the private
 * SQLite database, plus copy / export the IEC 61131-3 Structured Text
 * (PROGRAM ... END_PROGRAM) for OpenPLC / Codesys.
 */
@Composable
fun ProjectsDialog(
    vm: PlcViewModel,
    plantScene: Int,
    onDismiss: () -> Unit,
) {
    var saveName by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var msgOk by remember { mutableStateOf(true) }
    var listKey by remember { mutableStateOf(0) }

    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(vm.exportStText().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                msg = "EXPORTED .ST FILE ✓"
                msgOk = true
            }
        }
    }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(vm.buildEngineeringPdf())
                }
            }.onSuccess {
                msg = "ENGINEERING PDF SAVED ✓"
                msgOk = true
            }.onFailure {
                msg = "PDF EXPORT FAILED: ${it.message}"
                msgOk = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("💾 PROJECT MANAGER", fontSize = 14.sp, color = NeonGreen) },
        text = {
            Column {
                // ---------------- save current project ----------------
                OutlinedTextField(
                    value = saveName,
                    onValueChange = { saveName = it },
                    singleLine = true,
                    label = { Text("Project name") },
                    placeholder = { Text("MY WATER TANK CONTROLLER") },
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = {
                            vm.saveProject(saveName, plantScene)
                            val fresh = vm.listProjects().firstOrNull()?.name ?: "?"
                            msg = "SAVED \"$fresh\" TO SQLITE ✓"
                            msgOk = true
                            listKey++
                        },
                    ) { Text("SAVE CURRENT") }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "stores all rungs + brand + plant scene",
                        fontSize = 8.5.sp,
                        color = TextFaint,
                    )
                }

                msg?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        it,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (msgOk) NeonGreen else DestructiveRed,
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text("OFFLINE SAVED PROJECTS", fontSize = 10.sp, fontWeight = FontWeight.Black, color = CircuitBlue)
                Spacer(Modifier.height(4.dp))

                val projects = remember(listKey) { vm.listProjects() }
                LazyColumn(modifier = Modifier.height(180.dp)) {
                    if (projects.isEmpty()) {
                        item {
                            Text(
                                "(empty)",
                                fontSize = 10.sp,
                                color = TextFaint,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                    itemsIndexed(projects, key = { _, p -> p.id }) { _, project ->
                        val fmt = remember(project.createdAt) {
                            SimpleDateFormat("MMM d · HH:mm", Locale.US).format(Date(project.createdAt))
                        }
                        Surface(
                            color = PanelDarkAlt,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    "${project.name}  ·  $fmt",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPale,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    "LOAD",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = NeonGreen,
                                    modifier = Modifier
                                        .clickable {
                                            if (vm.loadProject(project.json)) {
                                                msg = "LOADED \"${project.name}\" ✓"
                                                msgOk = true
                                            } else {
                                                msg = "UNREADABLE PROJECT DATA"
                                                msgOk = false
                                            }
                                        }
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    "DEL",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black,
                                    color = DestructiveRed,
                                    modifier = Modifier
                                        .clickable {
                                            vm.deleteProject(project.id)
                                            listKey++
                                        }
                                        .padding(horizontal = 6.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row {
                    TextButton(onClick = {
                        clipboard?.setText(AnnotatedString(vm.exportStText()))
                        msg = "ST CODE COPIED TO CLIPBOARD ✓"
                        msgOk = true
                    }) {
                        Text("📋 COPY ST CODE", fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = {
                        exportLauncher.launch("droidplc_program.st")
                    }) {
                        Text("⤴ EXPORT .ST FILE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = CircuitBlue)
                    }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = {
                        pdfLauncher.launch("droidplc_schematic.pdf")
                    }) {
                        Text("📄 EXPORT ENGINEERING PDF", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = TimerGold)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("CLOSE") }
        },
        containerColor = PanelDark,
    )
}
private class ExportSpec {
    val suggestedName: String = "droidplc_program.st"
}
