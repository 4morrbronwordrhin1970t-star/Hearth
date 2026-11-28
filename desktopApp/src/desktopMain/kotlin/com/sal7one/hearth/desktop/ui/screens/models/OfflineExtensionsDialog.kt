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
import com.sal7one.hearth.core.modules.*
import com.sal7one.hearth.desktop.data.DesktopExtensionHost
import com.sal7one.hearth.desktop.data.DesktopExtensionRegistry
import com.sal7one.hearth.desktop.chooseFile
import com.sal7one.hearth.desktop.chooseSaveFile
import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineExtensionsDialog(onClose: () -> Unit) {
    DialogWindow(onCloseRequest=onClose,title="Offline extensions",
        state=rememberDialogState(width=720.dp,height=700.dp)) {
        val scope=rememberCoroutineScope()
        val registry=remember { DesktopExtensionRegistry() }
        val registered by registry.paths.collectAsState()
        val session=remember(scope) {
            val service=OfflineTaskService<DesktopExtensionHost.Provider,Path,DesktopExtensionHost.Output> { binding,op,request ->
                DesktopExtensionHost.execute(binding.provider,op,request.source,request.target,request.text,request.input)
            }
            OfflineTaskSession(scope,service)
        }
        val state by session.state.collectAsState()
        DisposableEffect(session) { onDispose { session.close() } }
        val busy=state.busy
        fun open(path: Path,register: Boolean) = session.open {
            val provider=registry.open(path,register)
            OfflineProviderBinding(provider,provider.descriptor)
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("Offline extensions",style=MaterialTheme.typography.titleLarge)
                Text("Choose a trusted provider folder containing hearth-plugin.json. Files are verified before execution. Providers run with your Windows account permissions, not in a sandbox.")
                Text("Registered extensions",style=MaterialTheme.typography.titleMedium)
                registered.forEach { path ->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled=!busy,onClick={open(Path.of(path),false)},modifier=Modifier.weight(1f)) {Text(path,maxLines=2)}
                        TextButton(enabled=!busy,onClick={
                            try {
                                registry.forget(path)
                                if(state.binding?.provider?.root?.toString()==path)session.forget()
                            } catch(e:Exception){session.error(e.message ?: e.toString())}
                        }) {Text("Forget")}
                    }
                }
                OutlinedButton(enabled=!busy,onClick={
                    chooseFile(null,"Choose offline provider folder",directoriesOnly=true)?.let {open(it,true)}
                }) {Text("Register provider folder")}
                state.binding?.let { binding ->
                    Text(binding.descriptor.label,style=MaterialTheme.typography.titleMedium)
                    Text(binding.provider.root.toString())
                    Row {
                        Checkbox(state.trusted,session::trust,enabled=!busy)
                        Text("I trust this provider and permit local code execution.")
                    }
                    binding.descriptor.operations.forEach { op ->
                        FilterChip(selected=state.operation==op,enabled=!busy,onClick={session.select(op)},label={Text("${op.label} · ${op.kind}")})
                    }
                }
                state.operation?.let { op ->
                    if(op.sources.isNotEmpty()){
                        Text("Source language")
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            op.sources.forEach {code->FilterChip(state.source==code,{session.setSource(code)},enabled=!busy,label={Text(code)})}
                        }
                    }else OutlinedTextField(state.source,session::setSource,enabled=!busy,label={Text("Source language (optional)")},singleLine=true)
                    if(op.targets.isNotEmpty()){
                        Text("Target language")
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            op.targets.forEach {code->FilterChip(state.target==code,{session.setTarget(code)},enabled=!busy,label={Text(code)})}
                        }
                    }else OutlinedTextField(state.target,session::setTarget,enabled=!busy,label={Text("Target language (optional)")},singleLine=true)
                    if(op.input=="text") OutlinedTextField(state.text,session::setText,enabled=!busy,label={Text("Input text")},modifier=Modifier.fillMaxWidth(),minLines=3)
                    else{
                        OutlinedButton(enabled=!busy,onClick={chooseFile(null,"Choose module input file")?.let(session::setInput)}) {Text("Choose input file")}
                        Text(state.input?.fileName?.toString() ?: "No input file chosen")
                    }
                    Button(enabled=state.canRun,onClick=session::run) {Text("Run selected extension")}
                }
                if(busy) OutlinedButton(onClick=session::cancel) {Text("Cancel")}
                state.output?.let {out->
                    SelectionContainer {Text(out.text)}
                    val file=out.file
                    if(file!=null) OutlinedButton(enabled=!busy,onClick={
                        chooseSaveFile(null,"Save module output",file.fileName.toString())?.let {dest->
                            session.save { result -> withContext(Dispatchers.IO) {Files.copy(requireNotNull(result.file),dest,StandardCopyOption.REPLACE_EXISTING)} }
                        }
                    }){Text("Save output file")}
                    else OutlinedButton(enabled=!busy,onClick={session.setText(out.text)}){Text("Use output as next text input")}
                }
                state.error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
                OutlinedButton(onClick=onClose){Text("Close")}
            }
        }
    }
}
