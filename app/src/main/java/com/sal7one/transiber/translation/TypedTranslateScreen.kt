package com.sal7one.transiber.translation

import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.i18n.rememberUiText
import com.sal7one.transiber.i18n.languageName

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
import com.sal7one.transiber.ui.components.FeatureAction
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
    val source = preferences.source
    val target = preferences.target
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
    var picker by remember {mutableStateOf<String?>(null)};var options by rememberSaveable {mutableStateOf(false)}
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
    var flipped by rememberSaveable { mutableStateOf(false) }
    var reversePanel by rememberSaveable {mutableStateOf(false)}
    var voiceSetupLanguage by rememberSaveable {mutableStateOf<String?>(null)}
    var addMenu by remember { mutableStateOf(false) }
    var modeMenu by remember { mutableStateOf(false) }
    var camera by rememberSaveable { mutableStateOf(false) }
    var files by rememberSaveable { mutableStateOf(false) }
    var attachedImage by remember {mutableStateOf<android.net.Uri?>(null)}
    var attachedFile by remember {mutableStateOf<android.net.Uri?>(null)}
    var speechSetup by rememberSaveable { mutableStateOf(false) }
    var pendingSide by rememberSaveable { mutableIntStateOf(0) }
    var capturePending by remember { mutableStateOf(false) }
    var handledTurn by rememberSaveable { mutableStateOf("") }
    val microphone=remember { ConversationController(context.applicationContext,source to target,transient=true) }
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
        if(!speechReady || (if(side==0)source else target) !in speechCodes) {speechSetup=true;return}
        if(micState.busy || capturePending)return
        capturePending=true
        scope.launch {
            try {
                voice.stop();controller.releaseForCapture()
                microphone.languages(source,target)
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
                        text=imported;inputOrigin=TypedInputOrigin.SHARED_IMMEDIATE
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
            if(flipped && turn.speaker==1)reversePanel=!reversePanel
            TypedTranslationSettings.pair(context,turn.source,turn.target)
            text=turn.original.take(3000);inputOrigin=TypedInputOrigin.SHARED_IMMEDIATE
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
    val sourceOnTop=!flipped || !reversePanel
    fun flip(){flipped=!flipped;if(!flipped)reversePanel=false}
    val originalPanel: @Composable ()->Unit = {
        Column(Modifier.fillMaxWidth().glassPanel().then(if(flipped && sourceOnTop)Modifier.rotate(180f) else Modifier).padding(6.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick={picker="source"},enabled=enabled,modifier=Modifier.testTag("source-language")){Text(uiText.languageName(source));Icon(Icons.Default.KeyboardArrowDown,null,Modifier.size(18.dp))}
            Spacer(Modifier.weight(1f))
            if(sourceOnTop)IconButton(onClick={flip()},modifier=Modifier.testTag("flip-translation")){Icon(Icons.Default.ScreenRotation,t("翻轉畫面","Rotate panel"))}
        }

        TextField(text,{ value -> text=value.take(3000);inputOrigin=inputOrigin.edited(text)},enabled=!micState.busy && !capturePending,label={Text(uiText(UiR.string.ui_enter_text_9c05f))},minLines=4,maxLines=10,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth(),
            colors=TextFieldDefaults.colors(focusedContainerColor=Color.Transparent,unfocusedContainerColor=Color.Transparent,
                focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent),
            trailingIcon={if(text.isNotBlank())IconButton(onClick={text="";inputOrigin=TypedInputOrigin.TYPED;controller.clear();voice.stop()}){Icon(Icons.Default.Clear,uiText(UiR.string.ui_clear_text_19135))}},
            supportingText={if(text.length>2700)Text("${text.length}/3000")})
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick={mic(0)},enabled=!capturePending && (!micState.busy || micState.listening),modifier=Modifier.testTag("voice-translate")){
                Icon(if(micState.listening)Icons.Default.Stop else Icons.Default.Mic,t("語音輸入","Voice input"))
            }
            IconButton(enabled=!micState.busy && !capturePending,onClick={scope.launch {
                try { controller.releaseForCapture();camera=true }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}
            }}){Icon(Icons.Default.CameraAlt,t("相機與圖片","Camera and images"))}
            Box {
                IconButton(onClick={addMenu=true},enabled=!micState.busy){Icon(Icons.Default.Add,t("匯入","Import"))}
                DropdownMenu(addMenu,{addMenu=false}){
                    DropdownMenuItem(text={Text(t("相機與圖片","Camera and images"))},onClick={addMenu=false;scope.launch{try{controller.releaseForCapture();camera=true}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}}})
                    DropdownMenuItem(text={Text(t("選擇檔案","Choose file"))},onClick={addMenu=false;attachmentPicker.launch(arrayOf("text/*","image/*","audio/wav","audio/x-wav","audio/wave"))})
                    DropdownMenuItem(text={Text(uiText(UiR.string.v12_file_tasks))},onClick={addMenu=false;scope.launch{try{controller.releaseForCapture();attachedFile=null;files=true}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}}})
                }
            }
            IconButton(enabled=text.isNotBlank() && !micState.busy,onClick={voice.speak(text,source)}){Icon(Icons.Default.VolumeUp,t("朗讀原文","Read original"))}
            IconButton(onClick={voiceSetupLanguage=source}){Icon(Icons.Default.KeyboardArrowDown,t("朗讀語音","Voice options"))}
            Spacer(Modifier.weight(1f))
        }
        if(!automatic)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
            FilledTonalButton(onClick={update(true)},enabled=pairReady && text.isNotBlank() && enabled,modifier=Modifier.testTag("translate-or-prepare")){Text(uiText(UiR.string.ui_translate_2be17))}
        }
        }
    }
    val captureStatus: @Composable ()->Unit = {
        if(micState.busy || capturePending){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(if(micState.listening)t("正在聆聽","Listening") else t("準備語音辨識","Preparing speech recognition"),Modifier.weight(1f))
                TextButton(enabled=micState.busy,onClick={microphone.cancel()}){Text(uiText(UiR.string.ui_cancel_77dfd))}
            }
            if(micState.partial.isNotBlank())Text(micState.partial)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        micState.error?.let {Text(it,color=MaterialTheme.colorScheme.error)}
        if (isLocal && localAllowed && !pairReady && source != target)
            PrepareLanguages(inventory,listOf(source to target),onDownloads,onQueued={queuedPair=pairKey})
    }
    val resultPanel: @Composable ()->Unit = {
        Card(Modifier.fillMaxWidth().glassPanel().then(if(flipped && !sourceOnTop)Modifier.rotate(180f) else Modifier), colors=CardDefaults.cardColors(containerColor=Color.Transparent,contentColor=MaterialTheme.colorScheme.onSurface)) {Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={picker="target"},enabled=enabled,modifier=Modifier.testTag("target-language")){Text(uiText.languageName(target));Icon(Icons.Default.KeyboardArrowDown,null,Modifier.size(18.dp))}
                Spacer(Modifier.weight(1f))
                if(!sourceOnTop)IconButton(onClick={flip()},modifier=Modifier.testTag("flip-translation")){Icon(Icons.Default.ScreenRotation,t("翻轉畫面","Rotate panel"))}
                IconButton(onClick={mic(1)},enabled=!capturePending && (!micState.busy || micState.listening)){Icon(if(micState.listening)Icons.Default.Stop else Icons.Default.Mic,t("回覆語音","Reply by voice"))}
            }
            if(!pairReady && isLocal)Text(when {
                !checked -> t("正在檢查已安裝語言","Checking installed languages")
                source==target -> t("請選擇不同的目標語言","Choose a different target language")
                queuedPair==pairKey -> t("已加入下載佇列，安裝後可直接翻譯。","Queued. Translation becomes available after installation.")
                plan.canDownload(source,target) -> t("此語言尚未下載，選擇上方下載即可。","This language is not downloaded yet. Download above.")
                else -> t("目前沒有可下載的翻譯路線。","No downloadable route is available.")
            },style=MaterialTheme.typography.bodyMedium)
            if(state.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if (advanced) state.executionInfo?.let { Text(it, style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant) }
            SelectionContainer {Text(state.output.ifBlank {if(state.busy)uiText(UiR.string.ui_translating_ae47b) else uiText(UiR.string.ui_your_translation_appears_here_aa064)},style=MaterialTheme.typography.headlineSmall)}
            if(state.output.isNotBlank())FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                IconButton(onClick={voice.speak(state.output,target)}){Icon(Icons.Default.VolumeUp,t("朗讀譯文","Read translation"))}
                IconButton(onClick={voiceSetupLanguage=target}){Icon(Icons.Default.KeyboardArrowDown,t("朗讀語音","Voice options"))}
                IconButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(uiText(UiR.string.ui_translation_ac26a),state.output))}){Icon(Icons.Default.ContentCopy,uiText(UiR.string.ui_copy_af74f))}
            }
        }}
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=12.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(!isLocal)Text(label,style=MaterialTheme.typography.labelSmall)
        if(sourceOnTop)originalPanel() else resultPanel()
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
            IconButton(enabled=enabled,onClick={TypedTranslationSettings.swap(context);text=state.output.takeIf(String::isNotBlank) ?: text}){Icon(Icons.AutoMirrored.Filled.CompareArrows,uiText(UiR.string.ui_swap_languages_efa6c))}
        }
        captureStatus()
        if(sourceOnTop)resultPanel() else originalPanel()
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(if(pairReady)t("可離線翻譯","Ready to translate") else t("選擇語言資源","Choose language resources"),Modifier.weight(1f),style=MaterialTheme.typography.labelSmall)
            IconButton(onClick={options=true}){Icon(Icons.Default.Tune,t("翻譯偏好","Translation preferences"))}
            Box {
                IconButton(onClick={modeMenu=true}){Icon(Icons.Default.MoreVert,t("其他工作模式","Other modes"))}
                DropdownMenu(modeMenu,{modeMenu=false}){
                    DropdownMenuItem(text={Text(t("螢幕翻譯 · 懸浮控制","Screen translation · overlay"))},onClick={modeMenu=false;scope.launch{try{controller.releaseForCapture();onReading()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}}})
                    DropdownMenuItem(text={Text(t("即時字幕","Live captions"))},onClick={modeMenu=false;scope.launch{try{controller.releaseForCapture();onLive()}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}}})
                    DropdownMenuItem(text={Text(t("完整對話記錄","Conversation workspace"))},onClick={modeMenu=false;onFace(source,target)})
                }
            }
        }
        if(speaking)OutlinedButton(onClick=voice::stop){Text(uiText(UiR.string.ui_stop_speech_3f0d2))}
        (voiceError ?: state.error)?.let {Text(it,color=MaterialTheme.colorScheme.error,modifier=Modifier.semantics {liveRegion=LiveRegionMode.Polite})}
        if(state.canRetryOnCpu)OutlinedButton(onClick={
            try {
                ConversationTranslationSettings.setAcceleration(context,com.sal7one.common_jni.translation.TranslationAcceleration.CPU)
                requestPolicy.requestImmediateAfter(ConversationTranslationSettings.revision.value)
                retryRequest++
            }
            catch(e: Exception){controller.error(e)}
        }){Text(uiText(UiR.string.translation_acceleration_retry_cpu))}
    }
    voiceSetupLanguage?.let{language->FeatureOptionsSheet(t("朗讀語音","Voice"),{voiceSetupLanguage=null}){CompactVoiceResources(language)}}
    if(camera) {
        Dialog(onDismissRequest={camera=false},properties=DialogProperties(usePlatformDefaultWidth=false)) {
            Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Column {
                    Row(verticalAlignment=Alignment.CenterVertically){Text(t("相機與圖片","Camera and images"),Modifier.weight(1f).padding(16.dp));IconButton(onClick={camera=false}){Icon(Icons.Default.Clear,t("關閉","Close"))}}
                    Box(Modifier.weight(1f)){
                        com.sal7one.transiber.ocr.CameraTranslateScreen(onModels=onModels,onConnections=onConnections,onDownloads=onDownloads,onVoices=onVoices,onReading=onReading,inputLanguage=source,sharedImage=attachedImage,onShareConsumed={attachedImage=null},
                            onUseText={value,lang->capturePending=true;camera=false;scope.launch{try{com.sal7one.transiber.runtime.LocalWorkGate.awaitIdle();TypedTranslationSettings.source(context,lang);text=value.take(3000);inputOrigin=TypedInputOrigin.SHARED_IMMEDIATE}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){voiceError=e.message}finally{capturePending=false}}})
                    }
                }
            }
        }
    }
    if(files)FeatureOptionsSheet(uiText(UiR.string.v12_file_tasks),{files=false}){
        com.sal7one.transiber.extensions.OfflineExtensionsPanel(initialFile=attachedFile,initialSource=source,onUseText={value,lang->if(lang.isNotBlank())TypedTranslationSettings.source(context,lang);text=value.take(3000);inputOrigin=TypedInputOrigin.SHARED_IMMEDIATE;files=false;attachedFile=null})
    }
    if(speechSetup)FeatureOptionsSheet(t("語音辨識資源","Speech recognition resources"),{speechSetup=false}){
        CompactSpeechResources(if(pendingSide==0)source else target,config,onDownloads)
    }
    picker?.let {which->Dialog(onDismissRequest={picker=null},properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {Column { Box(Modifier.weight(1f)) { LanguagePickerContent(
            title=if(which=="source")uiText(UiR.string.ui_source_language_c951f) else uiText(UiR.string.ui_translate_to_a1ba6),selected=if(which=="source")source else target,
            choices=CaptionLanguageChoices(if(which=="source")selectableSources else selectableTargets,t("先選語言，需要時再下載。","Choose a language first; download only when needed.")),
            status={code ->
                val from=if(which=="source")code else source
                val to=if(which=="target")code else target
                when {
                    from==to -> t("相同語言","Same language")
                    isLocal && plan.canTranslate(from,to) -> t("已下載","Downloaded")
                    isLocal && plan.canDownload(from,to) -> t("可下載","Available to download")
                    !isLocal && ConversationTranslationSettings.supports(context,localModelId,from,to) -> t("可用","Available")
                    else -> t("此方向暫不支援","Direction unavailable")
                }
            },
            onSelect={if(which=="source")TypedTranslationSettings.source(context,it) else TypedTranslationSettings.target(context,it)},onDismiss={picker=null}) }
        if(isLocal && localAllowed) CompactTranslationChoice(inventory,source,target,localModelId,onDownloads,onQueued={queuedPair=pairKey})
        TextButton(onClick={picker=null},modifier=Modifier.align(Alignment.End).padding(end=12.dp)){Text(t("完成","Done"))}
        }}
    }}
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
