package com.sal7one.transiber.extensions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import kotlinx.coroutines.*
import android.net.Uri

/** File/text providers are deliberately explicit; selecting a provider never executes a task. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineExtensionsPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var providers by remember { mutableStateOf(emptyList<AndroidExtensionHost.Provider>()) }
    var provider by remember { mutableStateOf<AndroidExtensionHost.Provider?>(null) }
    var descriptor by remember { mutableStateOf<Protocol.Descriptor?>(null) }
    var operation by remember { mutableStateOf<Protocol.Operation?>(null) }
    var source by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var input by remember { mutableStateOf<Uri?>(null) }
    var result by remember { mutableStateOf<AndroidExtensionHost.Output?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val busy = job != null
    // Keep ownership outside captured stale result values.
    val retained = remember { arrayOfNulls<AndroidExtensionHost.Output>(1) }
    fun releaseOutput() { retained[0]?.close(); retained[0] = null; result = null }
    DisposableEffect(Unit) { onDispose { retained[0]?.close(); retained[0] = null } }
    fun refresh() {
        try { providers = AndroidExtensionHost.discover(context); error = null }
        catch (e: Exception) { error = e.message ?: e.toString() }
    }
    LaunchedEffect(Unit) { refresh() }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) input = uri }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val file = result?.file
        if (uri != null && file != null && !busy) {
            job = scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri) ?: error("Cannot open destination")
                        output.use { dst -> file.inputStream().use { it.copyTo(dst) } }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: e.toString() }
                finally { job = null }
            }
        }
    }
    fun select(op: Protocol.Operation) {
        operation = op
        source = op.sources.firstOrNull().orEmpty()
        target = op.targets.firstOrNull().orEmpty()
        input = null
    }
    Text("Offline extensions", style = MaterialTheme.typography.titleLarge)
    Text("Install an extension APK separately. Choose only providers you trust. Providers requesting INTERNET permission are excluded. The module runs in its own app; no model format is imposed by Hearth.")
    OutlinedButton(onClick = ::refresh, enabled = !busy) { Text("Refresh installed extensions") }
    if (providers.isEmpty()) Text("No compatible extension service installed. See the offline extension SDK in the project documentation.")
    providers.forEach { candidate ->
        OutlinedButton(enabled = !busy, onClick = {
            job = scope.launch {
                try {
                    error = null
                    val d = AndroidExtensionHost.describe(context, candidate)
                    provider = candidate; descriptor = d
                    select(d.operations.first())
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: e.toString() }
                finally { job = null }
            }
        }) { Text("${candidate.label} · ${candidate.component.packageName}") }
    }
    descriptor?.let { d ->
        Text(d.label, style = MaterialTheme.typography.titleMedium)
        d.operations.forEach { op ->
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
            OutlinedButton(enabled = !busy, onClick = { pickFile.launch(arrayOf(op.inputMime)) }) { Text("Choose input file") }
            Text(input?.lastPathSegment ?: "No input file chosen")
        }
        Button(enabled = !busy && (op.input == "text" || input != null), onClick = {
            val selected = provider ?: return@Button
            val desc = descriptor ?: return@Button
            job = scope.launch {
                try {
                    error = null; releaseOutput()
                    val output = AndroidExtensionHost.execute(context, selected, desc, op, source, target,
                        if (op.input == "text") text else "", if (op.input == "file") input else null)
                    retained[0] = output; result = output
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: e.toString() }
                finally { job = null }
            }
        }) { Text("Run selected extension") }
    }
    if (busy) OutlinedButton(onClick = { job?.cancel() }) { Text("Cancel") }
    result?.let { out ->
        SelectionContainer { Text(out.text) }
        if (out.file != null) OutlinedButton(enabled = !busy, onClick = { saveFile.launch(out.file.name) }) { Text("Save output file") }
        else OutlinedButton(enabled = !busy, onClick = { text = out.text }) { Text("Use output as next text input") }
    }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}
