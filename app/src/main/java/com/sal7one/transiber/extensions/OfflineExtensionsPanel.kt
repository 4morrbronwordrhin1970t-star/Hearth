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

/** One batch workbench for installed native models and independent extensions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineExtensionsPanel(initialFile:Uri?=null,initialSource:String="",onUseText:((String,String)->Unit)?=null) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val session=remember(context,scope){OfflineTaskSession<Uri>(scope)}
    val state by session.state.collectAsState()
    var discovered by remember {mutableStateOf(emptyList<AndroidExtensionHost.Provider>())}
    DisposableEffect(session){onDispose{session.close()}}
    fun refresh(){
        try{discovered=AndroidExtensionHost.discover(context);session.loadNative{AndroidOfflineProviders.installed(context)}}
        catch(e:Exception){session.error(e.message ?: e.toString())}
    }
    LaunchedEffect(Unit){refresh()}
    var appliedAttachment by remember{mutableStateOf(false)}
    LaunchedEffect(state.busy,state.providers,initialFile){
        if(initialFile!=null && !appliedAttachment && !state.busy && state.providers.isNotEmpty()){
            val match=state.providers.firstOrNull{binding->binding.builtIn && binding.descriptor.operations.any{it.kind=="asr" && (initialSource in it.sources || it.sources.isEmpty())}}
            if(match!=null){
                session.selectProvider(match.key);session.setSource(initialSource);session.setInput(initialFile);appliedAttachment=true
            }
        }
    }
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)session.setInput(uri)}
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null)session.save{result->
            withContext(Dispatchers.IO){
                val output=context.contentResolver.openOutputStream(uri) ?: error("Cannot open destination")
                output.use{dst->requireNotNull(result.artifact).inputStream().use{it.copyTo(dst)}}
            }
        }
    }
    val busy=state.busy
    if(onUseText==null)Text("Offline tasks & extensions",style=MaterialTheme.typography.titleLarge)
    if(initialFile!=null && !appliedAttachment && !busy)Text("Choose an installed recognizer compatible with the file and language.")
    OutlinedButton(onClick=::refresh,enabled=!busy){Text("Refresh installed engines")}
    if(state.providers.isEmpty() && !busy)Text("Install compatible models in Models, or load an extension below.")
    state.providers.forEach{binding->
        OutlinedButton(enabled=!busy,onClick={session.selectProvider(binding.key);if(initialFile!=null && binding.descriptor.operations.first().input=="file"){session.setInput(initialFile);if(initialSource in binding.descriptor.operations.first().sources)session.setSource(initialSource)}}){
            Text(binding.descriptor.label + if(state.isTrusted(binding)) " · ready" else " · not trusted")
        }
    }
    if(discovered.isNotEmpty())Text("Available extension APKs",style=MaterialTheme.typography.titleMedium)
    discovered.forEach{candidate->
        OutlinedButton(enabled=!busy,onClick={
            session.open{
                val descriptor=AndroidExtensionHost.describe(context,candidate)
                OfflineProviderBinding<Uri>("apk:${candidate.component.flattenToString()}",descriptor,false){op,request->
                    AndroidExtensionHost.execute(context,candidate,descriptor,op,request.source,request.target,request.text,request.input)
                }
            }
        }){Text("Load ${candidate.label}")}
    }
    state.binding?.let{binding->
        Text(binding.descriptor.label,style=MaterialTheme.typography.titleMedium)
        if(!binding.builtIn)Row{Checkbox(state.trusted,session::trust,enabled=!busy);Text("Trust this provider for this session.")}
        binding.descriptor.operations.forEach{op->
            FilterChip(selected=state.operation==op,enabled=!busy,onClick={session.select(op)},label={Text(op.label)})
        }
    }
    state.operation?.let{op->
        if(op.sources.isNotEmpty()) {
            Text("Input language")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                op.sources.forEach{code->FilterChip(state.source==code,{session.setSource(code)},enabled=!busy,label={Text(code)})}
            }
        }else if(op.taskKind()!=OfflineTaskKind.SPEECH)OutlinedTextField(state.source,session::setSource,enabled=!busy,label={Text("Source language (optional)")})
        if(op.targets.isNotEmpty()){
            Text("Output language")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)){
                state.primaryTargets.forEach{code->FilterChip(state.target==code,{session.setTarget(code)},enabled=!busy,label={Text(code)})}
            }
        }else if(op.taskKind()!=OfflineTaskKind.RECOGNITION)OutlinedTextField(state.target,session::setTarget,enabled=!busy,label={Text("Target language (optional)")})
        if(op.input=="text")OutlinedTextField(state.text,session::setText,enabled=!busy,label={Text("Input text")},modifier=Modifier.fillMaxWidth(),minLines=3)
        else{
            OutlinedButton(enabled=!busy,onClick={pick.launch(arrayOf(op.inputMime))}){Text("Choose input file")}
            Text(state.input?.lastPathSegment ?: "No input file chosen")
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
        out.artifact?.let{file->OutlinedButton(enabled=!busy,onClick={save.launch(file.name)}){Text("Save output file")}}
        if(out.text.isNotBlank())OutlinedButton(enabled=!busy,onClick={
            if(onUseText!=null){
                val language=if(state.translation!=null)state.translationTarget else state.operation?.let{outputLanguage(it,state.source,state.target)}.orEmpty()
                onUseText(out.text,language)
            }else session.setText(out.text)
        }){Text(if(onUseText!=null)"Use text in translation" else "Use output as next text input")}
    }
    state.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
}
