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
import com.sal7one.hearth.desktop.platform.files.chooseFile
import com.sal7one.hearth.desktop.platform.files.chooseSaveFile
import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineExtensionsDialog(
    nativeProviders:suspend ()->List<OfflineProviderBinding<Path>> = {emptyList()},
    initialLanguage:String?=null,
    initialFile:Path?=null,initialKind:String?=null,initialProvider:String?=null,
    onUseText:((String,String?)->Unit)?=null,
    onClose:()->Unit,
) {
    DialogWindow(onCloseRequest=onClose,title="Offline tasks & extensions",
        state=rememberDialogState(width=780.dp,height=740.dp)){
        val scope=rememberCoroutineScope()
        val registry=remember{DesktopExtensionRegistry()}
        val registered by registry.paths.collectAsState()
        val session=remember(scope){OfflineTaskSession<Path>(scope)}
        val state by session.state.collectAsState()
        DisposableEffect(session){onDispose{session.close()}}
        LaunchedEffect(Unit){session.loadNative(nativeProviders)}
        var attachmentApplied by remember(initialFile){mutableStateOf(false)}
        LaunchedEffect(state.busy,state.providers,initialFile,initialKind,initialProvider){
            if(initialFile!=null && !state.busy && !attachmentApplied && state.providers.isNotEmpty()){
                val match=state.providers.asSequence().filter{it.builtIn && (initialProvider==null || it.key==initialProvider)}.flatMap{binding->
                    binding.descriptor.operations.asSequence().map{binding to it}
                }.firstOrNull{(_,op)->op.input=="file" && (initialKind==null || initialKind==op.kind) &&
                    (op.sources.isEmpty() || initialLanguage in op.sources)}
                if(match!=null){
                    session.selectProvider(match.first.key);session.select(match.second)
                    initialLanguage?.takeIf{it in match.second.sources}?.let(session::setSource)
                    session.setInput(initialFile);attachmentApplied=true
                }
            }
        }
        val busy=state.busy
        fun open(path:Path,register:Boolean)=session.open{
            val provider=registry.open(path,register)
            OfflineProviderBinding<Path>("exe:${provider.root}",provider.descriptor,false){op,request->
                DesktopExtensionHost.execute(provider,op,request.source,request.target,request.text,request.input)
            }
        }
        Surface(Modifier.fillMaxSize()){
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Offline tasks & extensions",style=MaterialTheme.typography.titleLarge)
                Text("Installed native models and trusted extensions share one task interface. File recognition can feed translation and speech automatically. External executables run with your account permissions.")
                if(onUseText!=null)OutlinedButton(enabled=!busy,onClick={
                    chooseFile(null,"Choose UTF-8 text file",listOf("txt"))?.let{path->scope.launch{
                        try{onUseText(com.sal7one.hearth.desktop.data.DesktopWorkspaceInputs.text(path,12000),initialLanguage)}
                        catch(e:CancellationException){throw e}catch(e:Exception){session.error(e.message ?: e.toString())}
                    }}
                }){Text("Import text file")}
                OutlinedButton(enabled=!busy,onClick={session.loadNative(nativeProviders)}){Text("Refresh installed engines")}
                state.providers.forEach{binding->
                    OutlinedButton(enabled=!busy,onClick={session.selectProvider(binding.key);initialLanguage?.let{code->if(code in session.state.value.operation?.sources.orEmpty())session.setSource(code)}
                        if(initialFile!=null && session.state.value.operation?.input=="file")session.setInput(initialFile)}){
                        Text(binding.descriptor.label + if(state.isTrusted(binding)) " · ready" else " · not trusted")
                    }
                }
                Text("Registered extensions",style=MaterialTheme.typography.titleMedium)
                registered.forEach{path->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        OutlinedButton(enabled=!busy,onClick={open(Path.of(path),false)},modifier=Modifier.weight(1f)){Text(path,maxLines=2)}
                        TextButton(enabled=!busy,onClick={
                            try{registry.forget(path);session.forget("exe:$path")}catch(e:Exception){session.error(e.message ?: e.toString())}
                        }){Text("Forget")}
                    }
                }
                OutlinedButton(enabled=!busy,onClick={chooseFile(null,"Choose offline provider folder",directoriesOnly=true)?.let{open(it,true)}}){Text("Register provider folder")}
                state.binding?.let{binding->
                    Text(binding.descriptor.label,style=MaterialTheme.typography.titleMedium)
                    if(!binding.builtIn)Row{Checkbox(state.trusted,session::trust,enabled=!busy);Text("Trust this provider for this session.")}
                    binding.descriptor.operations.forEach{op->FilterChip(selected=state.operation==op,enabled=!busy,onClick={session.select(op);if(initialFile!=null&&op.input=="file")session.setInput(initialFile)},label={Text(op.label)})}
                }
                state.operation?.let{op->
                    if(op.sources.isNotEmpty()){
                        Text("Input language")
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){op.sources.forEach{code->FilterChip(state.source==code,{session.setSource(code)},enabled=!busy,label={Text(code)})}}
                    }else if(op.taskKind()!=OfflineTaskKind.SPEECH)OutlinedTextField(state.source,session::setSource,enabled=!busy,label={Text("Source language (optional)")})
                    if(op.targets.isNotEmpty()){
                        Text("Output language")
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){state.primaryTargets.forEach{code->FilterChip(state.target==code,{session.setTarget(code)},enabled=!busy,label={Text(code)})}}
                    }else if(op.taskKind()!=OfflineTaskKind.RECOGNITION)OutlinedTextField(state.target,session::setTarget,enabled=!busy,label={Text("Target language (optional)")})
                    if(op.input=="text")OutlinedTextField(state.text,session::setText,enabled=!busy,label={Text("Input text")},modifier=Modifier.fillMaxWidth(),minLines=3)
                    else{
                        OutlinedButton(enabled=!busy,onClick={chooseFile(null,"Choose task input file")?.let(session::setInput)}){Text("Choose input file")}
                        Text(state.input?.fileName?.toString() ?: "No input file chosen")
                    }
                    if(state.translators.isNotEmpty()){
                        Text("Translate recognized text (optional)")
                        FilterChip(state.translation==null,{session.setTranslation(null)},enabled=!busy,label={Text("Original only")})
                        state.translators.forEach{choice->FilterChip(state.translation==choice,{session.setTranslation(choice)},enabled=!busy,label={Text(state.label(choice))})}
                        state.translation?.let{choice->
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                state.targets(choice).forEach{code->FilterChip(state.translationTarget==code,{session.setTranslationTarget(code)},enabled=!busy,label={Text(code)})}
                            }
                        }
                    }
                    if(state.voices.isNotEmpty()){
                        Text("Generate spoken audio (optional)")
                        FilterChip(state.voice==null,{session.setVoice(null)},enabled=!busy,label={Text("Text only")})
                        state.voices.forEach{choice->FilterChip(state.voice==choice,{session.setVoice(choice)},enabled=!busy,label={Text(state.label(choice))})}
                    }
                    Button(enabled=state.canRun,onClick=session::run){Text("Run offline task")}
                }
                if(busy)OutlinedButton(onClick=session::cancel){Text("Cancel")}
                state.output?.let{out->
                    out.stages.forEach{stage->Text(stage.label,style=MaterialTheme.typography.titleMedium);SelectionContainer{Text(stage.text)}}
                    out.artifact?.let{file->OutlinedButton(enabled=!busy,onClick={
                        chooseSaveFile(null,"Save task output",file.name)?.let{dest->
                            session.save{result->withContext(Dispatchers.IO){Files.copy(requireNotNull(result.artifact).toPath(),dest,StandardCopyOption.REPLACE_EXISTING)}}
                        }
                    }){Text("Save output file")}}
                    if(out.text.isNotBlank()){
                        if(onUseText!=null)OutlinedButton(enabled=!busy,onClick={onUseText(out.text,state.finalLanguage)}){Text("Use text in translation workspace")}
                        OutlinedButton(enabled=!busy,onClick={session.setText(out.text)}){Text("Use output as next text input")}
                    }
                }
                state.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                OutlinedButton(onClick=onClose){Text("Close")}
            }
        }
    }
}
