package com.sal7one.transiber.extensions

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.modules.*
import kotlinx.coroutines.*

/** UI owns pickers and provider discovery; the shared session owns task state and execution. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineExtensionsPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session = remember(context,scope) {
        val service = OfflineTaskService<AndroidExtensionHost.Provider,Uri,AndroidExtensionHost.Output> { binding,op,request ->
            AndroidExtensionHost.execute(context,binding.provider,binding.descriptor,op,request.source,
                request.target,request.text,request.input)
        }
        OfflineTaskSession(scope,service)
    }
    val state by session.state.collectAsState()
    var providers by remember { mutableStateOf(emptyList<AndroidExtensionHost.Provider>()) }
    DisposableEffect(session) { onDispose { session.close() } }
    fun refresh() {
        try { providers = AndroidExtensionHost.discover(context) }
        catch (e: Exception) { session.error(e.message ?: e.toString()) }
    }
    LaunchedEffect(Unit) { refresh() }
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) session.setInput(uri)
    }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) session.save { result ->
            val file = requireNotNull(result.file)
            withContext(Dispatchers.IO) {
                val output = context.contentResolver.openOutputStream(uri) ?: error("Cannot open destination")
                output.use { dst -> file.inputStream().use { it.copyTo(dst) } }
            }
        }
    }
    val busy = state.busy
    Text("Offline extensions", style=MaterialTheme.typography.titleLarge)
    Text("Install a trusted extension APK separately. Providers requesting INTERNET permission are excluded. The module runs in its own app.")
    OutlinedButton(onClick=::refresh, enabled=!busy) { Text("Refresh installed extensions") }
    if (providers.isEmpty()) Text("No compatible extension service installed.")
    providers.forEach { candidate ->
        OutlinedButton(enabled=!busy,onClick={
            session.open { OfflineProviderBinding(candidate,AndroidExtensionHost.describe(context,candidate)) }
        }) { Text("${candidate.label} · ${candidate.component.packageName}") }
    }
    state.binding?.let { binding ->
        Text(binding.descriptor.label,style=MaterialTheme.typography.titleMedium)
        Row {
            Checkbox(state.trusted,session::trust,enabled=!busy)
            Text("Trust this installed provider for this session.")
        }
        binding.descriptor.operations.forEach { op ->
            FilterChip(selected=state.operation==op,enabled=!busy,onClick={ session.select(op) },label={ Text("${op.label} · ${op.kind}") })
        }
    }
    state.operation?.let { op ->
        if (op.sources.isNotEmpty()) {
            Text("Source language")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                op.sources.forEach { code -> FilterChip(state.source==code,{session.setSource(code)},enabled=!busy,label={Text(code)}) }
            }
        } else OutlinedTextField(state.source,session::setSource,enabled=!busy,label={Text("Source language (optional)")},singleLine=true)
        if (op.targets.isNotEmpty()) {
            Text("Target language")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                op.targets.forEach { code -> FilterChip(state.target==code,{session.setTarget(code)},enabled=!busy,label={Text(code)}) }
            }
        } else OutlinedTextField(state.target,session::setTarget,enabled=!busy,label={Text("Target language (optional)")},singleLine=true)
        if (op.input=="text") OutlinedTextField(state.text,session::setText,enabled=!busy,label={Text("Input text")},modifier=Modifier.fillMaxWidth(),minLines=3)
        else {
            OutlinedButton(enabled=!busy,onClick={pickFile.launch(arrayOf(op.inputMime))}) {Text("Choose input file")}
            Text(state.input?.lastPathSegment ?: "No input file chosen")
        }
        Button(enabled=state.canRun,onClick=session::run) {Text("Run selected extension")}
    }
    if(busy) OutlinedButton(onClick=session::cancel) {Text("Cancel")}
    state.output?.let { out ->
        SelectionContainer {Text(out.text)}
        val file=out.file
        if(file!=null) OutlinedButton(enabled=!busy,onClick={saveFile.launch(file.name)}) {Text("Save output file")}
        else OutlinedButton(enabled=!busy,onClick={session.setText(out.text)}) {Text("Use output as next text input")}
    }
    state.error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
}
