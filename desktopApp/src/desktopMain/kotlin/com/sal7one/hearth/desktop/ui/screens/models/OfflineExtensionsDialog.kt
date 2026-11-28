package com.sal7one.hearth.desktop.ui.screens.models

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import com.sal7one.hearth.desktop.data.DesktopExtensionHost
import com.sal7one.hearth.desktop.chooseFile
import com.sal7one.hearth.desktop.chooseSaveFile
import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineExtensionsDialog(onClose: () -> Unit) {
    DialogWindow(onCloseRequest = onClose, title = "Offline extensions",
        state = rememberDialogState(width = 720.dp, height = 700.dp)) {
        val scope = rememberCoroutineScope()
        var provider by remember { mutableStateOf<DesktopExtensionHost.Provider?>(null) }
        var operation by remember { mutableStateOf<Protocol.Operation?>(null) }
        var source by remember { mutableStateOf("") }
        var target by remember { mutableStateOf("") }
        var text by remember { mutableStateOf("") }
        var input by remember { mutableStateOf<Path?>(null) }
        var trusted by remember { mutableStateOf(false) }
        var output by remember { mutableStateOf<DesktopExtensionHost.Output?>(null) }
        var job by remember { mutableStateOf<Job?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        val busy = job != null
        val retained = remember { arrayOfNulls<DesktopExtensionHost.Output>(1) }
        fun releaseOutput() { retained[0]?.close(); retained[0] = null; output = null }
        DisposableEffect(Unit) { onDispose { retained[0]?.close(); retained[0] = null } }
        fun select(op: Protocol.Operation) {
            operation = op; source = op.sources.firstOrNull().orEmpty()
            target = op.targets.firstOrNull().orEmpty(); input = null
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Offline extensions", style = MaterialTheme.typography.titleLarge)
                Text("Choose a trusted provider folder containing hearth-plugin.json. Its executable and every resource must match the declared hashes. Providers run with your Windows account permissions, not in a sandbox. Disconnect networking for full offline isolation.")
                OutlinedButton(enabled = !busy, onClick = {
                    chooseFile(null, "Choose offline provider folder", directoriesOnly = true)?.let { path ->
                        job = scope.launch {
                            try {
                                error = null; trusted = false; provider = null; operation = null
                                val p = withContext(Dispatchers.IO) { DesktopExtensionHost.inspect(path) }
                                provider = p; select(p.descriptor.operations.first())
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = e.message ?: e.toString() }
                            finally { job = null }
                        }
                    }
                }) { Text("Choose provider folder") }
                provider?.let { p ->
                    Text(p.descriptor.label, style = MaterialTheme.typography.titleMedium)
                    Text(p.root.toString())
                    Row {
                        Checkbox(trusted, { trusted = it }, enabled = !busy)
                        Text("I trust this provider and permit local code execution.")
                    }
                    p.descriptor.operations.forEach { op ->
                        FilterChip(selected = operation == op, enabled = !busy, onClick = { select(op) }, label = { Text("${op.label} · ${op.kind}") })
                    }
                }
                operation?.let { op ->
                    if (op.sources.isNotEmpty()) {
                        Text("Source language")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            op.sources.forEach { code -> FilterChip(source == code, { source = code }, enabled = !busy, label = { Text(code) }) }
                        }
                    } else OutlinedTextField(source, { source = it }, enabled = !busy, label = { Text("Source language (optional)") }, singleLine = true)
                    if (op.targets.isNotEmpty()) {
                        Text("Target language")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            op.targets.forEach { code -> FilterChip(target == code, { target = code }, enabled = !busy, label = { Text(code) }) }
                        }
                    } else OutlinedTextField(target, { target = it }, enabled = !busy, label = { Text("Target language (optional)") }, singleLine = true)
                    if (op.input == "text") OutlinedTextField(text, { text = it }, enabled = !busy, label = { Text("Input text") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                    else {
                        OutlinedButton(enabled = !busy, onClick = { chooseFile(null, "Choose module input file")?.let { input = it } }) { Text("Choose input file") }
                        Text(input?.fileName?.toString() ?: "No input file chosen")
                    }
                    Button(enabled = trusted && !busy && (op.input == "text" || input != null), onClick = {
                        val selected = provider ?: return@Button
                        job = scope.launch {
                            try {
                                error = null; releaseOutput()
                                val result = DesktopExtensionHost.execute(selected, op, source, target,
                                    if (op.input == "text") text else "", if (op.input == "file") input else null)
                                retained[0] = result; output = result
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { error = e.message ?: e.toString() }
                            finally { job = null }
                        }
                    }) { Text("Run selected extension") }
                }
                if (busy) OutlinedButton(onClick = { job?.cancel() }) { Text("Cancel") }
                output?.let { out ->
                    SelectionContainer { Text(out.text) }
                    val file = out.file
                    if (file != null) OutlinedButton(enabled = !busy, onClick = {
                        chooseSaveFile(null, "Save module output", file.fileName.toString())?.let { dest ->
                            job = scope.launch {
                                try { withContext(Dispatchers.IO) { Files.copy(file, dest, StandardCopyOption.REPLACE_EXISTING) } }
                                catch (e: CancellationException) { throw e }
                                catch (e: Exception) { error = e.message ?: e.toString() }
                                finally { job = null }
                            }
                        }
                    }) { Text("Save output file") }
                    else OutlinedButton(enabled = !busy, onClick = { text = out.text }) { Text("Use output as next text input") }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                OutlinedButton(onClick = onClose) { Text("Close") }
            }
        }
    }
}
