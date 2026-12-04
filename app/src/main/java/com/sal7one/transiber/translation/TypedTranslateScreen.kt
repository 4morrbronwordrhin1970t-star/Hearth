package com.sal7one.transiber.translation

import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.i18n.rememberUiText
import com.sal7one.transiber.i18n.*

import com.sal7one.transiber.ui.theme.glassPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.Manifest
import android.content.pm.PackageManager
import com.sal7one.transiber.conversation.ConversationController
import com.sal7one.transiber.conversation.TurnStatus
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ClosedCaption
import com.sal7one.transiber.ui.components.HearthCard
import com.sal7one.transiber.ui.components.ModelStatusLabel
import com.sal7one.transiber.ui.theme.AppDesign
import com.sal7one.transiber.ui.theme.FeatureBackdrop
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.SwapVert
import com.sal7one.transiber.ui.components.FeatureOptionsSheet
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sal7one.common_jni.language.LanguageCatalog
import com.sal7one.transiber.caption.*
import com.sal7one.transiber.voice.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
internal fun TypedTranslateScreen(onModels: ()->Unit,onConnections: ()->Unit,onVoices: ()->Unit,onDownloads: ()->Unit = {},onFiles: ()->Unit = {},sharedText: String?=null,translateSharedTextImmediately: Boolean=false,onShareConsumed: ()->Unit={}, quickWorkspace:Boolean=false, onSpeak:(String,String)->Unit={_,_->}, onFace:(String,String)->Unit={_,_->}, onCamera:()->Unit={}, onLive:()->Unit={},onReading:()->Unit={}) {
    val uiText = rememberUiText()

    val scope=rememberCoroutineScope()
    val advanced = com.sal7one.transiber.preferences.rememberSetupMode() == com.sal7one.transiber.preferences.SetupMode.ADVANCED
    val context=LocalContext.current;val lifecycle=LocalLifecycleOwner.current
    val preferences = rememberTypedTranslationPreferences()
    // The persisted pair belongs to the two physical panels, not to the direction of a request.
    var activeSide by rememberSaveable { mutableIntStateOf(0) }
    val first=preferences.source
    val second=preferences.target
    val direction=WorkspaceDirection(first,second,activeSide)
    val source=direction.source
    val target=direction.target
    var text by rememberSaveable { mutableStateOf("") }
    var inputOrigin by rememberSaveable { mutableStateOf(TypedInputOrigin.TYPED) }
    val automatic = inputOrigin.automatic(preferences.automatic)
    LaunchedEffect(sharedText, translateSharedTextImmediately) {
        sharedText?.let {
            text = it
            inputOrigin = TypedInputOrigin.shared(translateSharedTextImmediately)
            onShareConsumed()
        }
    }
    var picker by rememberSaveable {mutableStateOf<Int?>(null)};var options by rememberSaveable {mutableStateOf(false)}
    val optionsScroll=rememberScrollState()
    var voiceError by remember {mutableStateOf<String?>(null)};var speaking by remember {mutableStateOf(false)}
    val config by remember {CaptionConfigStore.config(context)}.collectAsState(initial=CaptionOverlayConfig())
    val connectionRevision by ConversationTranslationSettings.revision.collectAsState()
    val localModelId = remember(connectionRevision, config.localTranslationModelId) { ConversationTranslationSettings.localModel(context, config.localTranslationModelId) }
    var resumeRevision by remember {mutableIntStateOf(0)}
    val label=remember(connectionRevision,localModelId,resumeRevision){ConversationTranslationSettings.label(context,localModelId)}
    var retryRequest by remember {mutableIntStateOf(0)}
    val requestPolicy=remember {TypedTranslationRequestPolicy()}
    val controller=remember {TypedTranslationController(context)};val state by controller.state.collectAsState()
    val voice=remember {VoicePlayer(context){active,error->speaking=active;if(error!=null)voiceError=error}}
    val isLocal=ConversationTranslationSettings.provider(ConversationTranslationSettings.selected(context))==null
    val localAllowed=com.sal7one.transiber.runtime.LocalModelPolicy.allowed(context)
    val inventory=rememberLanguageInventory(localModelId,isLocal && localAllowed)
    val plan=inventory.plan
    val installedModels=plan.installed
    val checked=inventory.checked
    var queuedPair by rememberSaveable { mutableStateOf("") }
    val cloudLanguages=remember(connectionRevision,localModelId) { ConversationTranslationSettings.languages(context,localModelId) }
    val languages=if(isLocal) plan.languages else cloudLanguages
    val selectableSources=languages+source
    val selectableTargets=languages+target
    val pairReady=source!=target && if(isLocal) localAllowed && checked && plan.canTranslate(source,target)
        else ConversationTranslationSettings.supports(context,localModelId,source,target)
    val pairKey="$source/$target"
    fun language(side:Int)=direction.language(side)
    fun chooseLanguage(side:Int,code:String){if(side==0)TypedTranslationSettings.source(context,code) else TypedTranslationSettings.target(context,code)}
    fun acceptInput(side:Int,value:String,origin:TypedInputOrigin=TypedInputOrigin.TYPED){
        if(activeSide!=side)controller.clear()
        activeSide=side;text=value.take(3000);inputOrigin=origin
    }
    var flipped by rememberSaveable { mutableStateOf(false) }
    var voiceSetupLanguage by rememberSaveable {mutableStateOf<String?>(null)}
    var addMenu by remember { mutableStateOf<Int?>(null) }
    var modeMenu by remember { mutableStateOf(false) }
    var camera by rememberSaveable { mutableStateOf(false) }
    var files by rememberSaveable { mutableStateOf(false) }
    var attachedImage by rememberSaveable {mutableStateOf<android.net.Uri?>(null)}
    var attachedFile by rememberSaveable {mutableStateOf<android.net.Uri?>(null)}
    var inputSide by rememberSaveable {mutableIntStateOf(0)}
    var speechSetup by rememberSaveable { mutableStateOf(false) }
    var pendingSide by rememberSaveable { mutableIntStateOf(0) }
    var capturePending by remember { mutableStateOf(false) }
    var handledTurn by rememberSaveable { mutableStateOf("") }
    val microphone=remember { ConversationController(context.applicationContext,first to second,transient=true) }
    val micState by microphone.state.collectAsState()
    val speechModel=rememberCaptionLanguageModel(config)
    val speechCodes=CaptionLanguages.source(config,com.sal7one.transiber.byok.CloudConfigStore.sttMode(context),speechModel).codes
    val speechRegistry by com.sal7one.transiber.models.ModelRegistry.getInstance(context).registeredModels.collectAsState()
    var speechReady by remember(config.engine,config.modelId){mutableStateOf(false)}
    LaunchedEffect(config.engine,config.modelId,speechRegistry) {
        while(true) {
            speechReady=withContext(Dispatchers.IO) {
                if(config.engine.speechBackend!=null) runCatching { LocalSpeechModels(java.io.File(context.filesDir,"speech-models")).select(config.engine,config.modelId) }.getOrNull()!=null
                else speechRegistry.any { it.isValid && (config.modelId.isBlank() || it.id==config.modelId) &&
                    it.engineType==(if(config.engine==CaptionEngineChoice.VOSK)com.sal7one.transiber.models.ModelEngineType.VOSK else com.sal7one.transiber.models.ModelEngineType.WHISPER) }
            }
            delay(1800)
        }
    }
    fun startMic(side:Int) {
        pendingSide=side
        if(!speechReady || language(side) !in speechCodes) {speechSetup=true;return}
        if(micState.busy || capturePending)return
        capturePending=true
        scope.launch {
            try {
                voice.stop();controller.releaseForCapture()
                microphone.languages(first,second)
                microphone.recognize(side,config)
            } catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){voiceError=e.message ?: e.toString()}
            finally {capturePending=false}
        }
    }
    val micPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)startMic(pendingSide) else voiceError="Microphone permission denied"
    }
    val attachmentPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)scope.launch{
            capturePending=true;voiceError=null
            try{
                controller.releaseForCapture()
                val mime=context.contentResolver.getType(uri).orEmpty()
                when {
                    mime.startsWith("image/")-> {attachedImage=uri;camera=true}
                    mime.startsWith("text/")->{
                        val imported=withContext(Dispatchers.IO){
                            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use{reader->
                                val buffer=CharArray(3001);var count=0
                                while(count<buffer.size){val n=reader.read(buffer,count,buffer.size-count);if(n<0)break;count+=n}
                                require(count<=3000){"Text file exceeds 3000 characters; use file tasks for longer input."}
                                String(buffer,0,count)
                            } ?: error("Cannot read the selected file")
                        }
                        acceptInput(inputSide,imported,TypedInputOrigin.SHARED_IMMEDIATE)
                    }
                    else->{attachedFile=uri;files=true}
                }
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){voiceError=e.message ?: e.toString()}finally{capturePending=false}
        }
    }
    fun mic(side:Int) {
        if(micState.listening){microphone.finish();return}
        if(micState.busy || capturePending)return
        pendingSide=side
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)startMic(side)
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(micState.busy,micState.session.turns.lastOrNull()?.status) {
        val turn=micState.session.turns.lastOrNull()
        if(!micState.busy && turn!=null && turn.id!=handledTurn && turn.status==TurnStatus.COMPLETE){
            handledTurn=turn.id
            acceptInput(turn.speaker,turn.original,TypedInputOrigin.SHARED_IMMEDIATE)
        }
    }
    val chinese=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(chinese)cn else en
    fun update(immediate: Boolean=false) {
        if(!pairReady){controller.clear();return}
        voice.stop();voiceError=null
        try {controller.update(text,source,target,if(text.isBlank())null else if(isLocal) ConversationTranslatorSnapshot(localModelId, installedModels=installedModels, jisrDialect=ConversationTranslationSettings.jisrDialect(context), acceleration=ConversationTranslationSettings.acceleration(context)) else ConversationTranslationSettings.snapshot(context,localModelId),immediate)}catch(e: Exception){controller.clear();controller.error(e)}
    }
    LaunchedEffect(text,source,target,automatic,connectionRevision,localModelId,resumeRevision,retryRequest,sharedText,pairReady,installedModels,micState.busy,capturePending,camera,files) {
        // Consume incoming shared input and its temporary send policy before
        // scheduling any request; an old automatic preference cannot send it.
        if (sharedText != null || micState.busy || capturePending || camera || files) return@LaunchedEffect
        if (!pairReady) { controller.clear(); return@LaunchedEffect }
        if (queuedPair == pairKey) { queuedPair = ""; if (text.isNotBlank()) { update(true); return@LaunchedEffect } }
        when(requestPolicy.takeAction(automatic,connectionRevision)) {
            TypedTranslationRequestPolicy.Action.IMMEDIATE -> update(true)
            TypedTranslationRequestPolicy.Action.DEBOUNCED -> update()
            TypedTranslationRequestPolicy.Action.CLEAR -> controller.clear()
            TypedTranslationRequestPolicy.Action.KEEP -> Unit
        }
    }
    DisposableEffect(lifecycle){val observer=LifecycleEventObserver {_,event->if(event==Lifecycle.Event.ON_STOP){voice.stop();microphone.cancel();controller.pause()};if(event==Lifecycle.Event.ON_START)resumeRevision++};lifecycle.lifecycle.addObserver(observer);onDispose {lifecycle.lifecycle.removeObserver(observer);voice.close();microphone.close();controller.close()}}
    val enabled=!micState.busy && !capturePending
    fun flip(){flipped=!flipped}
    fun openCamera(side:Int) {
        inputSide=side;capturePending=true
        scope.launch {
            try {voice.stop();controller.releaseForCapture();camera=true}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){voiceError=e.message ?: e.toString()}
            finally{capturePending=false}
        }
    }
    fun openFiles(side:Int) {
        inputSide=side;capturePending=true
        scope.launch{
            try{voice.stop();controller.releaseForCapture();attachedFile=null;files=true}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){voiceError=e.message ?: e.toString()}
            finally{capturePending=false}
        }
    }
    val panel: @Composable (Int)->Unit = {side->
        val code=language(side)
        val editing=activeSide==side
        val value=if(editing)text else state.output
        val recording=micState.listening && micState.activeSpeaker==side
        HearthCard(Modifier.fillMaxWidth().then(if(flipped && side==0)Modifier.rotate(180f) else Modifier)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={picker=side},enabled=enabled,modifier=Modifier.weight(1f).testTag(if(side==0)"source-language" else "target-language"),contentPadding=PaddingValues(horizontal=AppDesign.Dimens.SpacingXs)){
                    val lang=LanguageCatalog.option(code)
                    Text(lang.flag,Modifier.padding(end=AppDesign.Dimens.SpacingSm))
                    Text(uiText.languageName(code),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Icon(Icons.Default.ExpandMore,null)
                }
                if(side==0)IconButton(onClick={flip()},modifier=Modifier.testTag("flip-translation")){Icon(Icons.Default.ScreenRotation,t("翻轉畫面","Rotate panel"))}
                if(value.isNotBlank())IconButton(enabled=enabled,onClick={acceptInput(side,"");controller.clear();voice.stop()}){Icon(Icons.Default.Clear,uiText(UiR.string.ui_clear_text_19135))}
            }
            TextField(value,{v->acceptInput(side,v,TypedInputOrigin.TYPED)},enabled=enabled,
                placeholder={Text(if(!editing && state.busy)uiText(UiR.string.ui_translating_ae47b) else uiText(UiR.string.ui_enter_text_9c05f),color=MaterialTheme.colorScheme.onSurfaceVariant)},
                minLines=3,maxLines=8,shape=MaterialTheme.shapes.large,modifier=Modifier.fillMaxWidth().testTag("translation-panel-$side"),
                textStyle=MaterialTheme.typography.titleMedium,
                colors=TextFieldDefaults.colors(focusedContainerColor=Color.Transparent,unfocusedContainerColor=Color.Transparent,disabledContainerColor=Color.Transparent,
                    focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,disabledIndicatorColor=Color.Transparent))
            if(!editing && state.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(recording && micState.partial.isNotBlank())Text(micState.partial,style=MaterialTheme.typography.bodyMedium)
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
                FilledTonalIconButton(onClick={mic(side)},enabled=!capturePending && (!micState.busy || recording),modifier=Modifier.testTag(if(side==0)"voice-translate" else "voice-reply")){
                    Icon(if(recording)Icons.Default.Stop else Icons.Default.Mic,t("語音輸入","Voice input"))
                }
                IconButton(enabled=enabled,onClick={openCamera(side)}){Icon(Icons.Default.CameraAlt,t("相機與圖片","Camera and images"))}
                Box{
                    IconButton(onClick={addMenu=side},enabled=enabled){Icon(Icons.Default.Add,t("匯入","Import"))}
                    DropdownMenu(addMenu==side,{addMenu=null}){
                        DropdownMenuItem(text={Text(t("相機與圖片","Camera and images"))},leadingIcon={Icon(Icons.Default.CameraAlt,null)},onClick={addMenu=null;openCamera(side)})
                        DropdownMenuItem(text={Text(t("選擇檔案","Choose file"))},leadingIcon={Icon(Icons.AutoMirrored.Filled.InsertDriveFile,null)},onClick={addMenu=null;inputSide=side;attachmentPicker.launch(arrayOf("text/*","image/*","audio/wav","audio/x-wav","audio/wave"))})
                        DropdownMenuItem(text={Text(uiText(UiR.string.v12_file_tasks))},onClick={addMenu=null;openFiles(side)})
                    }
                }
                IconButton(enabled=value.isNotBlank() && enabled,onClick={if(speaking)voice.stop() else voice.speak(value,code)}){Icon(if(speaking)Icons.Default.Stop else Icons.Default.VolumeUp,t("朗讀","Read aloud"))}
                IconButton(onClick={voiceSetupLanguage=code}){Icon(Icons.Default.ExpandMore,t("朗讀語音","Voice options"))}
                IconButton(enabled=value.isNotBlank(),onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(uiText.languageName(code),value))}){Icon(Icons.Default.ContentCopy,uiText(UiR.string.ui_copy_af74f))}
            }
            if(editing && !automatic)Button(onClick={update(true)},enabled=pairReady && text.isNotBlank() && enabled,modifier=Modifier.fillMaxWidth().testTag("translate-or-prepare")){Text(uiText(UiR.string.ui_translate_2be17))}
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=AppDesign.Dimens.SpacingMd,vertical=AppDesign.Dimens.SpacingSm),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingSm)) {
        if(!isLocal)Text(label,style=MaterialTheme.typography.labelSmall)
        panel(0)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            IconButton(enabled=enabled,onClick={
                val other=state.output
                acceptInput(1-activeSide,other,TypedInputOrigin.TYPED)
            }){Icon(Icons.Default.SwapVert,uiText(UiR.string.ui_swap_languages_efa6c))}
            Text(if(micState.busy || capturePending)uiText.label(micState.status) else if(state.busy)uiText(UiR.string.ui_translating_ae47b) else if(pairReady)t("可離線翻譯","Ready to translate") else t("選擇語言資源","Choose language resources"),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(micState.busy)IconButton(onClick={microphone.cancel()}){Icon(Icons.Default.Clear,uiText(UiR.string.ui_cancel_77dfd))}
            IconButton(onClick={options=true}){Icon(Icons.Default.Tune,t("翻譯偏好","Translation preferences"))}
            Box{
                IconButton(onClick={modeMenu=true}){Icon(Icons.Default.MoreVert,t("其他工作模式","Other modes"))}
                DropdownMenu(modeMenu,{modeMenu=false}){
                    DropdownMenuItem(text={Text(t("螢幕翻譯","Screen translation"))},leadingIcon={Icon(Icons.Default.AutoStories,null)},onClick={modeMenu=false;scope.launch{try{controller.releaseForCapture();onReading()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}}})
                    DropdownMenuItem(text={Text(t("即時字幕","Live captions"))},leadingIcon={Icon(Icons.Default.ClosedCaption,null)},onClick={modeMenu=false;scope.launch{try{controller.releaseForCapture();onLive()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}}})
                    DropdownMenuItem(text={Text(t("完整對話記錄","Conversation workspace"))},leadingIcon={Icon(Icons.Default.Forum,null)},onClick={modeMenu=false;onFace(first,second)})
                }
            }
        }
        if(isLocal && localAllowed && !pairReady && source!=target)PrepareLanguages(inventory,listOf(source to target),onDownloads,onQueued={queuedPair=pairKey})
        panel(1)
        if(advanced)state.executionInfo?.let{Text(it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        (voiceError ?: micState.error ?: state.error)?.let{failure->
            HearthCard(Modifier.fillMaxWidth()){
                Text(failure,color=MaterialTheme.colorScheme.error,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite},style=MaterialTheme.typography.bodyMedium)
                if(state.error!=null && pairReady && text.isNotBlank())TextButton(onClick={update(true)}){Text(t("重試翻譯","Retry translation"))}
                if(state.canRetryOnCpu)TextButton(onClick={
                    try{ConversationTranslationSettings.setAcceleration(context,com.sal7one.common_jni.translation.TranslationAcceleration.CPU);requestPolicy.requestImmediateAfter(ConversationTranslationSettings.revision.value);retryRequest++}
                    catch(e:Exception){controller.error(e)}
                }){Text(uiText(UiR.string.translation_acceleration_retry_cpu))}
            }
        }
    }
    voiceSetupLanguage?.let{language->FeatureOptionsSheet(t("朗讀語音","Voice"),{voiceSetupLanguage=null}){Column(verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){CompactVoiceResources(language)}}}
    if(camera) {
        Dialog(onDismissRequest={camera=false},properties=DialogProperties(usePlatformDefaultWidth=false)){
            FeatureBackdrop(artwork=UiR.drawable.home_camera,tint=Color(0xFFEDA84C)){
                Scaffold(containerColor=Color.Transparent,topBar={
                    TopAppBar(title={Text(t("相機與圖片","Camera and images"),style=MaterialTheme.typography.titleMedium)},
                        colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.surface.copy(alpha=.55f)),
                        navigationIcon={IconButton(onClick={camera=false}){Icon(Icons.AutoMirrored.Filled.ArrowBack,uiText(UiR.string.ui_back_b52b3))}})
                }){padding->Box(Modifier.fillMaxSize().padding(padding)){
                    com.sal7one.transiber.ocr.CameraTranslateScreen(onModels=onModels,onConnections=onConnections,onDownloads=onDownloads,onVoices=onVoices,onReading=onReading,inputLanguage=language(inputSide),sharedImage=attachedImage,onShareConsumed={attachedImage=null},
                        onUseText={value,lang->capturePending=true;camera=false;scope.launch{
                            try{com.sal7one.transiber.runtime.LocalWorkGate.awaitIdle();chooseLanguage(inputSide,lang);acceptInput(inputSide,value,TypedInputOrigin.SHARED_IMMEDIATE)}
                            catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}finally{capturePending=false}
                        }})
                }}
            }
        }
    }
    if(files)FeatureOptionsSheet(uiText(UiR.string.v12_file_tasks),{files=false}){
        com.sal7one.transiber.extensions.OfflineExtensionsPanel(initialFile=attachedFile,initialSource=language(inputSide),onUseText={value,lang->if(lang.isNotBlank())chooseLanguage(inputSide,lang);acceptInput(inputSide,value,TypedInputOrigin.SHARED_IMMEDIATE);files=false;attachedFile=null})
    }
    if(speechSetup)FeatureOptionsSheet(t("語音辨識資源","Speech recognition resources"),{speechSetup=false}){
        Column(verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){CompactSpeechResources(language(pendingSide),config,onDownloads)}
    }
    picker?.let {side->
        // Original shared language picker, with one contextual footer for resource choices.
        Dialog(onDismissRequest={picker=null},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(),color=MaterialTheme.colorScheme.surface){
                LanguagePickerContent(title=uiText.languageName(language(side)),selected=language(side),
                    choices=CaptionLanguageChoices(languages+first+second,t("選擇語言及所需模型","Choose a language and its resources")),
                    status={code->
                        val other=language(1-side)
                        when{
                            code==other->t("相同語言","Same language")
                            isLocal && plan.canTranslate(code,other) && plan.canTranslate(other,code)->t("雙向可用","Both directions ready")
                            isLocal && (plan.canTranslate(code,other)||plan.canTranslate(other,code))->t("單向可用","One direction ready")
                            isLocal && (plan.canDownload(code,other)||plan.canDownload(other,code))->t("可下載","Available to download")
                            !isLocal && ConversationTranslationSettings.supports(context,localModelId,code,other)->t("可用","Available")
                            else->t("暫不支援","Unavailable")
                        }
                    },onSelect={chooseLanguage(side,it)},onDismiss={picker=null},footer={
                        if(isLocal && localAllowed)CompactTranslationChoice(inventory,language(side),language(1-side),localModelId,onDownloads,onQueued={queuedPair=pairKey},bothDirections=true)
                        TextButton(onClick={picker=null},modifier=Modifier.align(Alignment.End)){Text(t("完成","Done"))}
                    })
            }
        }
    }
    if(options)FeatureOptionsSheet(uiText(UiR.string.ui_translation_settings_2aee9), {options=false}, optionsScroll) {
        if (advanced) TextButton(onClick={options=false;onModels()}){Text(t("管理翻譯模型","Manage translation models"))}
        if (advanced) TranslatorChooser(ConversationTranslationSettings.selected(context),localModelId,
            uiText(UiR.string.ui_used_by_typed_text_conversation_and_face_to_face_a208e),source,target,onModels=onModels,
            onSelect={provider,model->scope.launch {
                try { ConversationTranslationSettings.select(context,provider,model) }
                catch(e: kotlinx.coroutines.CancellationException){throw e}
                catch(e: Exception){controller.error(e)}
            }})
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Text(uiText(UiR.string.ui_translate_as_i_type_e7304),Modifier.weight(1f))
            Switch(automatic,{ enabled -> TypedTranslationSettings.automatic(context,enabled);inputOrigin=TypedInputOrigin.TYPED},modifier=Modifier.semantics {contentDescription=uiText(UiR.string.ui_translate_as_i_type_e7304)})
        }
        if (advanced) OutlinedButton(onClick={options=false;onVoices()},modifier=Modifier.fillMaxWidth()){Text(uiText(UiR.string.ui_voices_read_aloud_64e95))}
        if(com.sal7one.transiber.byok.ByokPolicy.FEATURE_BYOK)TextButton(onClick=onConnections){Text(uiText(UiR.string.ui_manage_cloud_connections_376a5))}
    }
}
