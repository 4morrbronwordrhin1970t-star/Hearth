package com.sal7one.transiber.ui.workspace.files

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sal7one.hearth.core.modules.*
import com.sal7one.transiber.features.captions.CaptionLanguageChoices
import com.sal7one.transiber.platform.android.extensions.AndroidExtensionHost
import com.sal7one.transiber.platform.android.localization.languageName
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.history.WorkspaceRecord
import com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings
import com.sal7one.transiber.ui.components.FeatureOptionsSheet
import com.sal7one.transiber.ui.continuous.captions.LanguagePickerContent
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.transiber.ui.resources.*
import com.sal7one.transiber.ui.workspace.WorkspaceFileTaskOwner
import kotlinx.coroutines.*

/** The input, task, output and optional processing method have separate ownership.
 * The native registry remains the authority for actual language and MIME capabilities.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OfflineExtensionsPanel(initialFile:Uri?=null,initialSource:String="",onUseText:((String,String)->Unit)?=null,
    initialText:String?=null,onResources:()->Unit={},ownedTask:WorkspaceFileTaskOwner?=null,
    onDownloads:()->Unit=onResources,onReturnWorkspace:()->Unit={},onUseRecord:((WorkspaceRecord)->Unit)?=null) {
    val context=LocalContext.current
    val uiText=rememberUiText()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val scope=rememberCoroutineScope()
    val owner=ownedTask ?: remember(context){WorkspaceFileTaskOwner(context.applicationContext)}
    if(ownedTask==null)DisposableEffect(owner){onDispose{owner.close()}}
    val session=owner.session
    val state by session.state.collectAsState()
    val config by remember{CaptionConfigStore.config(context)}.collectAsState(initial=CaptionOverlayConfig())
    val preferences=remember{TypedTranslationSettings.current(context)}
    val inventory=rememberLanguageInventory(config.localTranslationModelId,
        com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context))
    val manager=remember(context){com.sal7one.transiber.platform.android.resources.ResourceManager.get(context)}
    val resourceState by manager.state.collectAsState()
    val busy=state.busy || owner.readingFile
    var showMethods by rememberSaveable{mutableStateOf(false)}
    var extensions by rememberSaveable{mutableStateOf(false)}
    var picker by rememberSaveable{mutableStateOf<String?>(null)}
    var prepare by rememberSaveable{mutableStateOf<String?>(null)}
    var trust by rememberSaveable{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    var editPlan by rememberSaveable{mutableStateOf(false)}
    var discovered by remember{mutableStateOf(emptyList<AndroidExtensionHost.Provider>())}
    var textToSave by remember{mutableStateOf("")}
    var usePortion by rememberSaveable{mutableStateOf(false)}
    var portion by rememberSaveable{mutableStateOf("")}
    var playing by remember{mutableStateOf(false)}
    var player by remember{mutableStateOf<MediaPlayer?>(null)}
    fun stopAudio(){player?.release();player=null;playing=false}
    DisposableEffect(Unit){onDispose{stopAudio()}}
    LaunchedEffect(owner){
        if(!owner.configured)owner.begin(initialFile,initialText,initialSource.ifBlank{preferences.source},preferences.target)
    }
    LaunchedEffect(session){owner.refresh(true)}
    LaunchedEffect(extensions){if(extensions)try{discovered=AndroidExtensionHost.discover(context)}catch(e:Exception){error=e.message}}
    fun matches(op:OfflineExtensionProtocol.Operation):Boolean{
        if(op.input!=owner.inputType)return false
        if(op.input=="text")return true
        if(owner.file==null)return false
        val mime=owner.mime
        return op.inputMime=="*/*" || op.inputMime==mime ||
            (op.inputMime.endsWith("/*") && mime.startsWith(op.inputMime.substringBefore('/')+"/")) ||
            (op.inputMime=="audio/wav" && mime in setOf("audio/x-wav","audio/wave","audio/vnd.wave"))
    }
    fun kindLabel(kind:String)=when(kind){
        "asr"->t("語音轉文字","Transcribe audio")
        "ocr"->t("圖片文字辨識","Recognize image text")
        "translation"->t("文字翻譯","Translate text")
        "tts"->t("生成朗讀音訊","Generate speech audio")
        else->t("擴充任務","Extension task")
    }
    fun primarySource(op:OfflineExtensionProtocol.Operation)=if(op.taskKind()==OfflineTaskKind.SPEECH && op.sources.isEmpty())"" else owner.source
    fun primaryTarget(op:OfflineExtensionProtocol.Operation)=when(op.taskKind()){
        OfflineTaskKind.TRANSLATION->owner.target
        OfflineTaskKind.SPEECH->owner.source
        else->if(op.targets.isNotEmpty())owner.target else ""
    }
    fun candidates():List<Pair<OfflineProviderBinding<Uri>,OfflineExtensionProtocol.Operation>> =
        state.providers.flatMap{binding->binding.descriptor.operations.filter{it.kind==owner.kind && matches(it) && binding.supports(it,primarySource(it),primaryTarget(it))}
            .map{binding to it}}
    fun choosePrimary():Pair<OfflineProviderBinding<Uri>,OfflineExtensionProtocol.Operation>?{
        val options=candidates()
        owner.selectedProvider?.let{wanted->return options.firstOrNull{(b,o)->b.key==wanted.providerKey && o.id==wanted.operationId}}
        val selectedSpeech=com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.selected(context,owner.source)
        val selectedOcr=preferences.model("TEXT_RECOGNITION",owner.source)
        val selectedTranslation=preferences.model("TRANSLATION",owner.source,owner.target)
        val selectedVoice=if(owner.kind=="tts")VoiceSettings.choiceForLanguage(context,owner.source)else null
        val pinned=when(owner.kind){
            "translation"->selectedTranslation?.let{"native:translation:"+it}
            "asr"->selectedSpeech?.let{resourceState.snapshot?.speechBindings?.get(it)?.installedId ?: it}?.let{id->options.firstOrNull{it.first.key.endsWith(":"+id)}?.first?.key ?: "missing"}
            "ocr"->selectedOcr?.let{"native:ocr:"+it}
            "tts"->selectedVoice?.let{if(it.backend=="system")"native:system-voice" else "native:tts:"+it.family}
            else->null
        }
        return options.filter{it.first.builtIn && (pinned==null || it.first.key==pinned)}.sortedBy{(b,_)->
            when(owner.kind){
                "translation"->if(b.key=="native:translation:"+ (selectedTranslation ?: "auto"))0 else 1
                "asr"->if(selectedSpeech!=null && b.key.endsWith(":"+selectedSpeech))0 else 1
                "ocr"->if(selectedOcr!=null && b.key=="native:ocr:"+selectedOcr)0 else 1
                "tts"->if(b.key==if(selectedVoice?.backend=="system")"native:system-voice" else "native:tts:"+selectedVoice?.family)0 else 1
                else->1
            }
        }.firstOrNull()
    }
    fun isWav()=owner.mime in setOf("audio/wav","audio/x-wav","audio/wave","audio/vnd.wave")
    fun prepareMissing(kind:String){
        if(kind=="asr" && !isWav() || kind !in setOf("asr","ocr","translation","tts"))extensions=true
        else prepare=kind
    }
    fun configureAndRun(){
        if(busy)return
        error=null
        if(owner.kind=="translation" && owner.source==owner.target){error=t("請選擇不同的目標語言，或直接使用原文。","Choose a different target language, or use the original text directly.");return}
        try{
            val (binding,op)=choosePrimary() ?: run{prepareMissing(owner.kind);return}
            session.selectProvider(binding.key);session.select(op)
            session.setSource(primarySource(op));session.setTarget(primaryTarget(op))
            if(op.input=="file")session.setInput(owner.file)else session.setText(owner.text)
            var selected=session.state.value
            if(!selected.trusted){trust=true;return}
            if(op.taskKind()==OfflineTaskKind.RECOGNITION && owner.translation && owner.source!=owner.target){
                val available=selected.translators.filter{owner.target in selected.targets(it)}
                val preferred=preferences.model("TRANSLATION",owner.source,owner.target)
                val chosen=available.firstOrNull{it.providerKey=="native:translation:"+(preferred ?: "auto")}
                    ?:available.firstOrNull{preferred==null && selected.provider(it)?.builtIn==true}
                if(chosen==null){prepare="translation";return}
                session.setTranslation(chosen);session.setTranslationTarget(owner.target)
                selected=session.state.value
            }
            if(owner.voice && op.taskKind() in setOf(OfflineTaskKind.RECOGNITION,OfflineTaskKind.TRANSLATION)){
                val finalLanguage=selected.finalLanguage.orEmpty()
                val wanted=VoiceSettings.choiceForLanguage(context,finalLanguage)
                val key=if(wanted.backend=="system")"native:system-voice" else "native:tts:"+wanted.family
                val voice=selected.voices.firstOrNull{it.providerKey==key}
                if(voice==null){prepare="tts";return}
                session.setVoice(voice)
            }
            if(!session.state.value.canRun){error=t("目前輸入、語言或輸出不符合所選處理方式。","The selected input, language or output is not supported.");return}
            owner.initialText=owner.text
            editPlan=false;stopAudio();owner.run()
        }catch(e:Exception){error=e.message ?: e.toString()}
    }
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null){stopAudio();owner.begin(uri,null,owner.source,owner.target);editPlan=false}
    }
    val saveArtifact=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null)session.save{result->withContext(Dispatchers.IO){
            context.contentResolver.openOutputStream(uri)?.use{out->requireNotNull(result.artifact).inputStream().use{it.copyTo(out)}} ?: error("Cannot open destination")
        }}
    }
    val saveText=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){uri->
        if(uri!=null)scope.launch{try{withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(textToSave.toByteArray(Charsets.UTF_8))} ?: error("Cannot open destination")}}
        catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}}
    }
    val execution=state.execution
    val resultMode=execution!=null && !editPlan
    fun share(value:String){context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,value),null))}
    fun use(record:WorkspaceRecord){
        val limit=TypedTranslationSettings.current(context).inputLimit
        if(record.original.length>limit){portion="";usePortion=true}
        else if(onUseRecord!=null)onUseRecord(record)else onUseText?.invoke(record.original,record.source)
    }
    if(!resultMode){
        Text(t("輸入內容","Input"),style=MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf("text" to t("文字","Text"),"file" to t("檔案","File")).forEach{(type,label)->
                FilterChip(owner.inputType==type,{owner.inputType=type;owner.kind=if(type=="text")"translation" else when{
                    owner.mime.startsWith("audio/")->"asr";owner.mime.startsWith("image/")->"ocr";else->""
                };owner.selectedProvider=null},label={Text(label)},enabled=!busy)
            }
        }
        if(owner.inputType=="text"){
            OutlinedTextField(owner.text,{owner.text=it},enabled=!busy,label={Text(t("原文","Original text"))},modifier=Modifier.fillMaxWidth(),minLines=3,maxLines=7)
            if(owner.text.toByteArray(Charsets.UTF_8).size>OfflineExtensionProtocol.MAX_TEXT_BYTES)Text(t("文字超過 64 KiB 上限","Text exceeds the 64 KiB task limit"),color=MaterialTheme.colorScheme.error)
        }
        if(owner.file!=null){
            Text(owner.title.ifBlank{owner.file?.lastPathSegment.orEmpty()},style=MaterialTheme.typography.bodyLarge)
            if(owner.mime.isNotBlank())Text(owner.mime,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(enabled=!busy,onClick={pick.launch(arrayOf("*/*"))}){Text(t("選擇檔案","Choose file"))}
        HorizontalDivider()
        Text(t("處理方式","Task"),style=MaterialTheme.typography.titleMedium)
        val kinds=buildList{
            if(owner.inputType=="text")addAll(listOf("translation","tts"))
            else if(owner.mime.startsWith("audio/"))add("asr")
            else if(owner.mime.startsWith("image/"))add("ocr")
            addAll(state.providers.flatMap{b->b.descriptor.operations.filter(::matches).map{it.kind}})
        }.distinct()
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            kinds.forEach{kind->FilterChip(owner.kind==kind,{owner.kind=kind;owner.selectedProvider=null;error=null},label={Text(kindLabel(kind))},enabled=!busy)}
        }
        if(owner.inputType=="file" && owner.kind=="asr" && !isWav()){
            Text(t("內建辨識支援 PCM WAV（最長 120 秒）。其他格式需要相容擴充。","Built-in speech recognition supports PCM WAV up to 120 seconds. Other formats require a compatible extension."),style=MaterialTheme.typography.bodySmall)
        }
        if(owner.kind.isNotBlank()){
            OutlinedButton(onClick={picker="source"},enabled=!busy,modifier=Modifier.fillMaxWidth()){
                Text(t("原文語言","Source language"),Modifier.weight(1f));Text(uiText.languageName(owner.source))
            }
            val recognition=owner.kind in setOf("asr","ocr")
            if(recognition)Row(verticalAlignment=Alignment.CenterVertically){
                Text(t("翻譯文字","Translate text"),Modifier.weight(1f));Switch(owner.translation,{owner.translation=it},enabled=!busy)
            }
            if(owner.kind=="translation" || recognition && owner.translation)OutlinedButton(onClick={picker="target"},enabled=!busy,modifier=Modifier.fillMaxWidth()){
                Text(t("目標語言","Target language"),Modifier.weight(1f));Text(uiText.languageName(owner.target))
            }
            if(recognition || owner.kind=="translation")Row(verticalAlignment=Alignment.CenterVertically){
                Text(t("生成朗讀音訊","Generate speech audio"),Modifier.weight(1f));Switch(owner.voice,{owner.voice=it},enabled=!busy)
            }
            TextButton(onClick={showMethods=!showMethods}){
                Text(t("處理方式：","Method: ")+(owner.selectedProvider?.let{state.provider(it)?.descriptor?.label} ?: t("自動選擇","Automatic"))+"  "+if(showMethods)"−" else "+")
            }
            if(showMethods){
                Row(verticalAlignment=Alignment.CenterVertically){
                    RadioButton(owner.selectedProvider==null,{owner.selectedProvider=null},enabled=!busy);Text(t("自動選擇","Automatic"))
                }
                candidates().forEach{(b,op)->
                    val choice=OfflineTaskChoice(b.key,op.id)
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        RadioButton(owner.selectedProvider==choice,{owner.selectedProvider=choice},enabled=!busy)
                        Column(Modifier.weight(1f)){
                            Text(b.descriptor.label)
                            if(!b.builtIn)Text(t("外部擴充 · 需授權","External extension · permission required"),style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                TextButton(onClick=onResources){Text(t("管理語言資源","Manage language resources"))}
            }
        }
        Button(enabled=!busy && owner.kind.isNotBlank() && (if(owner.inputType=="text")owner.text.isNotBlank() && owner.text.toByteArray(Charsets.UTF_8).size<=OfflineExtensionProtocol.MAX_TEXT_BYTES else owner.file!=null),
            onClick=::configureAndRun,modifier=Modifier.fillMaxWidth()){Text(t("開始處理","Start task"))}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        HorizontalDivider()
        TextButton(onClick={extensions=!extensions}){Text(t("擴充與資源","Extensions and resources")+"  "+if(extensions)"−" else "+")}
        if(extensions){
            Text(t("擴充只會在確認任務與授權後收到檔案或文字。","An extension receives a file or text only after the task and trust are confirmed."),style=MaterialTheme.typography.bodySmall)
            TextButton(onClick={owner.refresh(true)},enabled=!busy){Text(t("重新檢查已安裝資源","Refresh installed resources"))}
            TextButton(onClick=onResources,enabled=!busy){Text(t("語言資源","Language resources"))}
            if(discovered.isEmpty())Text(t("未找到相容的已安裝擴充","No installed extensions found"),style=MaterialTheme.typography.bodySmall)
            discovered.forEach{candidate->
                OutlinedButton(enabled=!busy,onClick={
                    session.open{
                        val descriptor=AndroidExtensionHost.describe(context,candidate)
                        OfflineProviderBinding<Uri>("apk:${candidate.component.flattenToString()}",descriptor,false){op,request->
                            AndroidExtensionHost.execute(context,candidate,descriptor,op,request.source,request.target,request.text,request.input)
                        }
                    }
                    showMethods=true
                }){Text(t("查看 ","Inspect ")+candidate.label)}
            }
        }
    }
    if(resultMode && execution!=null){
        Text(owner.title.ifBlank{t("文字任務","Text task")},style=MaterialTheme.typography.titleLarge)
        Text(uiText.languageName(owner.source)+(if(owner.source!=owner.target)" → "+uiText.languageName(owner.target) else ""),style=MaterialTheme.typography.bodySmall)
        execution.stages.forEachIndexed{i,stage->
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text("${i+1}. "+when(stage.kind){
                    OfflineTaskKind.RECOGNITION->t("辨識","Recognition")
                    OfflineTaskKind.TRANSLATION->t("翻譯","Translation")
                    OfflineTaskKind.SPEECH->t("生成音訊","Generate audio")
                    else->stage.label
                },Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                Text(when(stage.status){
                    OfflineStageStatus.PENDING->t("等待","Waiting")
                    OfflineStageStatus.RUNNING->t("處理中","Running")
                    OfflineStageStatus.COMPLETE->t("完成","Complete")
                    OfflineStageStatus.FAILED->t("失敗","Failed")
                    OfflineStageStatus.CANCELLED->t("已取消","Cancelled")
                },style=MaterialTheme.typography.labelMedium,color=if(stage.status==OfflineStageStatus.FAILED)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(stage.status==OfflineStageStatus.RUNNING)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(stage.text.isNotBlank()){
                SelectionContainer{Text(stage.text)}
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    TextButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Hearth",stage.text))}){Text(t("複製","Copy"))}
                    TextButton(onClick={share(stage.text)}){Text(t("分享","Share"))}
                    TextButton(onClick={textToSave=stage.text;saveText.launch("Hearth-${stage.kind.name.lowercase()}.txt")}){Text(t("儲存","Save"))}
                }
            }
            stage.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            HorizontalDivider()
        }
        if(!execution.finished){
            OutlinedButton(onClick=session::cancel,enabled=state.busy){Text(t("取消任務","Cancel task"))}
            TextButton(onClick=onReturnWorkspace){Text(t("返回工作區（繼續處理）","Return to workspace (keep running)"))}
        }else{
            if(!execution.successful)Button(onClick=session::retryFailed,enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(t("從未完成階段重試","Retry unfinished stage"))}
            state.output?.artifact?.let{artifact->
                val audio=artifact.extension.lowercase() in setOf("wav","mp3","m4a","ogg","aac","flac")
                if(audio)OutlinedButton(onClick={
                    if(playing)stopAudio() else try{
                        stopAudio();val p=MediaPlayer()
                        player=p;playing=true
                        p.setDataSource(artifact.absolutePath)
                        p.setOnPreparedListener{it.start()}
                        p.setOnCompletionListener{stopAudio()}
                        p.setOnErrorListener{_,what,extra->error="Audio playback error: $what / $extra";stopAudio();true}
                        p.prepareAsync()
                    }catch(e:Exception){error=e.message;stopAudio()}
                }){Text(if(playing)t("停止播放","Stop playback")else t("播放生成的音訊","Play generated audio"))}
                OutlinedButton(enabled=!busy,onClick={saveArtifact.launch(artifact.name)}){Text(t("儲存輸出檔案","Save output file"))}
            }
            owner.result()?.let{record->
                if(onUseRecord!=null || onUseText!=null)Button(onClick={use(record)},enabled=!busy,modifier=Modifier.fillMaxWidth()){Text(t("使用文字","Use text"))}
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                TextButton(onClick={editPlan=true;stopAudio()},enabled=!busy){Text(t("調整處理方式","Edit task"))}
                TextButton(onClick={stopAudio();owner.begin(null,null,owner.source,owner.target);editPlan=false},enabled=!busy){Text(t("新任務","New task"))}
            }
        }
    }
    (error ?: owner.inputError ?: state.error)?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    if(trust)AlertDialog(onDismissRequest={trust=false},title={Text(t("允許此擴充處理資料？","Allow this extension to process data?"))},
        text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text(state.binding?.descriptor?.label.orEmpty())
            Text(state.operation?.label.orEmpty())
            Text(if(owner.inputType=="file")owner.title else t("目前輸入的文字","Current input text"))
            Text(t("授權僅限本次擴充工作階段。","Trust applies to this extension session only."),style=MaterialTheme.typography.bodySmall)
        }},confirmButton={TextButton(onClick={session.trust(true);trust=false;configureAndRun()}){Text(t("允許並繼續","Allow and continue"))}},
        dismissButton={TextButton(onClick={trust=false}){Text(t("取消","Cancel"))}})
    prepare?.let{kind->FeatureOptionsSheet(t("準備資源","Prepare resources"),{prepare=null}){
        when(kind){
            "translation"->PrepareLanguages(inventory,listOf(owner.source to owner.target),onDownloads)
            "asr"->CompactSpeechResources(owner.source,config,onDownloads)
            "ocr"->CompactOcrResources(owner.source,preferences.model("TEXT_RECOGNITION",owner.source).orEmpty()){TypedTranslationSettings.model(context,"TEXT_RECOGNITION",owner.source,id=it)}
            "tts"->CompactVoiceResources(if(owner.kind=="tts" || owner.kind in setOf("asr","ocr") && !owner.translation)owner.source else owner.target)
        }
        TextButton(onClick=onDownloads){Text(t("下載管理","Downloads"))}
        Button(onClick={owner.refresh(true);prepare=null},modifier=Modifier.fillMaxWidth()){Text(t("重新檢查資源","Check resources again"))}
    }}
    picker?.let{which->
        val codes=when{
            which=="target"->inventory.plan.languages+state.providers.flatMap{it.descriptor.operations.flatMap{op->op.targets}}+owner.target
            owner.kind=="ocr"->com.sal7one.transiber.features.ocr.OcrSelection.sourceLanguages
            owner.kind=="asr"->resourceState.snapshot?.inventory?.registry?.languages(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION).orEmpty()+state.providers.flatMap{b->b.descriptor.operations.flatMap{it.sources}}+owner.source
            owner.kind=="tts"->resourceState.snapshot?.inventory?.registry?.languages(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_OUTPUT).orEmpty()+state.providers.flatMap{b->b.descriptor.operations.flatMap{it.targets}}+owner.source
            else->inventory.plan.languages+state.providers.flatMap{b->b.descriptor.operations.flatMap{it.sources}}+owner.source
        }
        Dialog(onDismissRequest={picker=null},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize().systemBarsPadding().imePadding()){
                LanguagePickerContent(t("選擇語言","Choose language"),CaptionLanguageChoices(codes.toSet(),""),if(which=="source")owner.source else owner.target,
                    onSelect={code->if(which=="source")owner.source=code else owner.target=code;owner.selectedProvider=null;picker=null},onDismiss={picker=null})
            }
        }
    }
    if(usePortion)AlertDialog(onDismissRequest={usePortion=false},title={Text(t("選擇要放入工作區的文字","Choose text for the workspace"))},
        text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            owner.result()?.let{SelectionContainer{Text(it.original)}}
            OutlinedTextField(portion,{portion=it},label={Text(t("貼上所需片段","Paste the desired portion"))},minLines=3)
        }},confirmButton={TextButton(enabled=portion.isNotBlank() && portion.length<=TypedTranslationSettings.current(context).inputLimit,onClick={
            owner.result()?.let{record->val selected=record.copy(original=portion,translation="");if(onUseRecord!=null)onUseRecord(selected)else onUseText?.invoke(portion,selected.source)}
            usePortion=false
        }){Text(t("使用","Use"))}},dismissButton={TextButton(onClick={usePortion=false}){Text(t("取消","Cancel"))}})
}
