package com.sal7one.transiber.ui.workspace

import com.sal7one.transiber.features.captions.CaptionLanguageChoices
import com.sal7one.transiber.features.captions.CaptionLanguages
import com.sal7one.transiber.outputs.speech.VoicePlayer
import com.sal7one.transiber.platform.android.localization.*
import com.sal7one.transiber.platform.android.localization.languageName
import com.sal7one.transiber.platform.android.localization.message
import com.sal7one.transiber.platform.android.localization.title
import com.sal7one.transiber.ui.i18n.title
import com.sal7one.transiber.platform.android.localization.uiText
import com.sal7one.transiber.ui.continuous.captions.rememberCaptionLanguageModel
import com.sal7one.transiber.platform.android.resources.recognition.*
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModels
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import com.sal7one.transiber.platform.android.storage.translation.TypedInputOrigin
import com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings
import com.sal7one.transiber.ui.continuous.captions.LanguagePickerContent
import com.sal7one.transiber.ui.resources.CompactVoiceResources
import com.sal7one.transiber.ui.resources.TranslatorChooser

import com.sal7one.transiber.platform.android.tasks.translation.ConversationTranslatorSnapshot

import com.sal7one.hearth.core.workspace.TypedTranslationRequestPolicy
import com.sal7one.hearth.core.workspace.WorkspaceDirection
import com.sal7one.transiber.features.workspace.TypedTranslationController
import com.sal7one.transiber.platform.android.storage.history.WorkspaceRecordStore
import com.sal7one.transiber.platform.android.storage.history.WorkspaceRecord
import com.sal7one.transiber.ui.workspace.camera.CameraCaptureState
import com.sal7one.transiber.ui.resources.CompactSpeechResources
import com.sal7one.transiber.ui.resources.CompactTranslationChoice
import com.sal7one.transiber.ui.resources.PrepareLanguages
import com.sal7one.transiber.ui.resources.rememberLanguageInventory


import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.ui.i18n.rememberUiText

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
import com.sal7one.transiber.inputs.audio.MicrophoneController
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
import androidx.compose.runtime.saveable.listSaver
import com.sal7one.hearth.core.workspace.WorkspaceInput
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


import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
internal fun TypedTranslateScreen(onModels: ()->Unit,onConnections: ()->Unit,onVoices: ()->Unit,onDownloads: ()->Unit = {},onFiles: ()->Unit = {},sharedText: String?=null,translateSharedTextImmediately: Boolean=false,onShareConsumed: ()->Unit={}, quickWorkspace:Boolean=false, onSpeak:(String,String)->Unit={_,_->}, onFace:(String,String)->Unit={_,_->},onConversation:(String,String)->Unit={_,_->}, onCamera:()->Unit={}, onLive:(String,String)->Unit={_,_->},onReading:(String,String)->Unit={_,_->},
    onHistory:()->Unit={},ownedCamera:CameraCaptureState?=null,historyRecord:WorkspaceRecord?=null,onHistoryConsumed:()->Unit={},
    ownedFiles:WorkspaceFileTaskOwner?=null,onHistoryDismiss:()->Unit=onHistoryConsumed,ownedTranslation:TypedTranslationController?=null) {
    val uiText = rememberUiText()

    val scope=rememberCoroutineScope()
    val advanced = com.sal7one.transiber.ui.settings.rememberSetupMode() == com.sal7one.transiber.platform.android.storage.SetupMode.ADVANCED
    val context=LocalContext.current;val lifecycle=LocalLifecycleOwner.current
    val preferences = rememberTypedTranslationPreferences()
    val records=remember(context){WorkspaceRecordStore.get(context)}
    val initialDraft=remember(context){records.readDraft(preferences.inputLimit)}
    val cameraOwner=ownedCamera ?: remember(context){CameraCaptureState(context.applicationContext)}
    if(ownedCamera==null)DisposableEffect(cameraOwner){onDispose{cameraOwner.close()}}
    // The persisted pair belongs to the two physical panels, not to the direction of a request.
    var input by rememberSaveable(stateSaver=listSaver<WorkspaceInput,Any>(
        save={listOf(it.activeSide,it.text,it.revision,it.captured?.origin?.name.orEmpty(),it.captured?.language.orEmpty(),it.captured?.id.orEmpty(),it.limit)},
        restore={saved->WorkspaceInput(saved[0] as Int,saved[1] as String,saved[2] as Long,limit=(saved.getOrNull(6) as? Int ?: preferences.inputLimit).coerceAtLeast((saved[1] as String).length),
            captured=if(saved.size>=6 && (saved[3] as String).isNotBlank())
                com.sal7one.hearth.core.tasks.LanguageContent(saved[5] as String,saved[1] as String,saved[4] as String,
                    com.sal7one.hearth.core.tasks.ContentOrigin.valueOf(saved[3] as String)) else null)}
    )) { mutableStateOf(initialDraft.input) }
    LaunchedEffect(preferences.inputLimit){input=input.copy(limit=preferences.inputLimit.coerceAtLeast(input.text.length))}
    val activeSide=input.activeSide
    val first=preferences.source
    val second=preferences.target
    val direction=WorkspaceDirection(first,second,activeSide)
    val source=direction.source
    val target=direction.target
    val text=input.text
    var inputOrigin by rememberSaveable { mutableStateOf(TypedInputOrigin.TYPED) }
    val automatic = inputOrigin.automatic(preferences.automatic)
    val pendingShare=sharedText
    var sourceAtEntry by rememberSaveable {mutableStateOf(input.captured?.language ?: initialDraft.source.ifBlank{source})}
    var retainedOutput by rememberSaveable {mutableStateOf(initialDraft.resultFor(input,direction))}
    var retainedRevision by rememberSaveable {mutableLongStateOf(input.revision)}
    var retainedSource by rememberSaveable {mutableStateOf(source)}
    var retainedTarget by rememberSaveable {mutableStateOf(target)}
    var retainedOriginal by rememberSaveable {mutableStateOf(input.text)}
    var suppressedKey by rememberSaveable {mutableStateOf("")}
    var documentStyle by rememberSaveable{mutableStateOf("DEFAULT")}
    var documentGlossary by rememberSaveable{mutableStateOf("")}
    var documentRevision by rememberSaveable{mutableIntStateOf(0)}
    val currentKey="${input.revision}:$source:$target:$documentRevision"
    var requestKey by remember {mutableStateOf("")}
    var requestId by remember {mutableStateOf("")}
    var recordedRequest by rememberSaveable {mutableStateOf("")}
    var spokenRequest by rememberSaveable {mutableStateOf("")}
    fun clearResult(){
        retainedOutput="";retainedRevision=-1;retainedOriginal="";requestKey=""
    }
    fun rememberResult(value:String,from:String,to:String){
        retainedOutput=value;retainedRevision=input.revision;retainedSource=from;retainedTarget=to;retainedOriginal=input.text
    }
    val cachedOutput=retainedOutput.takeIf{retainedRevision==input.revision && retainedSource==source && retainedTarget==target && retainedOriginal==text}.orEmpty()
    var picker by rememberSaveable {mutableStateOf<Int?>(null)};var options by rememberSaveable {mutableStateOf(false)}
    val optionsScroll=rememberScrollState()
    var voiceError by remember {mutableStateOf<String?>(null)}
    var captureError by remember {mutableStateOf<String?>(null)}
    var importError by remember {mutableStateOf<String?>(null)}
    var selectionError by remember {mutableStateOf<String?>(null)}
    var voiceFailureLanguage by remember {mutableStateOf<String?>(null)}
    var voiceSetupLanguage by rememberSaveable {mutableStateOf<String?>(null)}
    var speakingSide by remember {mutableStateOf<Int?>(null)}
    val config by remember {CaptionConfigStore.config(context)}.collectAsState(initial=CaptionOverlayConfig())
    val connectionRevision by ConversationTranslationSettings.revision.collectAsState()
    val explicit=preferences.model("TRANSLATION",source,target)
    val directionPreferences=direction.directions.mapNotNull{(a,b)->preferences.model("TRANSLATION",a,b)?.let{(a to b) to it}}.toMap()
    val defaultModelId = remember(connectionRevision, config.localTranslationModelId) { ConversationTranslationSettings.localModel(context, config.localTranslationModelId) }
    val localModelId=explicit ?: defaultModelId
    var resumeRevision by remember {mutableIntStateOf(0)}
    val label=remember(connectionRevision,localModelId,resumeRevision){ConversationTranslationSettings.label(context,localModelId)}
    var retryRequest by remember {mutableIntStateOf(0)}
    var lastRetry by remember {mutableIntStateOf(0)}
    var lastRoute by rememberSaveable {mutableStateOf("")}
    val requestPolicy=remember {TypedTranslationRequestPolicy()}
    val controller=ownedTranslation ?: remember {TypedTranslationController(context,languageWorkspace=true)};val state by controller.state.collectAsState()
    val workspace by controller.workspaceState.collectAsState()
    val original=input.content(source)
    LaunchedEffect(original,target,cachedOutput){
        controller.bindWorkspace(original,target,cachedOutput)
        if(lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))controller.setEnrichmentActive(true)
    }
    val currentWorkspace=workspace.takeIf{it.subject==com.sal7one.hearth.core.workspace.WorkspaceSubject(original,target)}
    val sharedOutput=currentWorkspace?.translation?.text
    val translationStage=currentWorkspace?.get(com.sal7one.hearth.core.workspace.WorkspaceTaskKind.TRANSLATION)
    val translationBusy=translationStage?.phase==com.sal7one.hearth.core.workspace.WorkspacePhase.RUNNING
    val translationError=translationStage?.error ?: state.error
    val output=sharedOutput?.takeIf{it.isNotBlank()} ?: cachedOutput
    LaunchedEffect(input,source,target,output){
        records.writeDraft(input,direction,output)
    }
    val voice=remember {VoicePlayer(context,languageVoices=true){active,error->if(!active)speakingSide=null;if(error!=null)voiceError=error}}
    val isLocal=explicit!=null || ConversationTranslationSettings.provider(ConversationTranslationSettings.selected(context))==null
    val localAllowed=com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context)
    val inventory=rememberLanguageInventory(localModelId,localAllowed)
    val plan=inventory.plan
    val installedModels=plan.installedFor(source,target,explicit)
    val checked=inventory.checked
    var queuedPair by rememberSaveable { mutableStateOf("") }
    var resourceSetup by rememberSaveable {mutableStateOf(false)}
    var languageBundle by remember(source,target){mutableStateOf<Set<com.sal7one.hearth.core.registry.ModelCapability>?>(null)}
    val cloudLanguages=remember(connectionRevision,localModelId) { ConversationTranslationSettings.languages(context,localModelId) }
    val languages=plan.languages+cloudLanguages
    val selectableSources=languages+source
    val selectableTargets=languages+target
    val pairReady=source==target || if(isLocal) localAllowed && checked && plan.canTranslate(source,target,explicit)
        else ConversationTranslationSettings.supports(context,localModelId,source,target)
    val translationAvailability=if(pairReady)
        com.sal7one.hearth.core.workspace.WorkspaceAvailability(com.sal7one.hearth.core.workspace.WorkspaceResourceStatus.READY)
    else if(isLocal && localAllowed && checked)plan.workspaceAvailability(source,target,explicit)
    else com.sal7one.hearth.core.workspace.WorkspaceAvailability(com.sal7one.hearth.core.workspace.WorkspaceResourceStatus.UNAVAILABLE)
    val pairKey="$source/$target"
    val selectionOptions=remember(documentStyle,documentGlossary,localModelId,explicit,connectionRevision){
        com.sal7one.hearth.core.workspace.WorkspaceOperationOptions(
            com.sal7one.hearth.core.tasks.DocumentTranslationOptions.parse(
                com.sal7one.hearth.core.tasks.TranslationStyle.valueOf(documentStyle),documentGlossary),
            if(explicit==null)ConversationTranslationSettings.selected(context) else null,localModelId)
    }
    LaunchedEffect(currentWorkspace?.subject,selectionOptions,translationAvailability,resumeRevision){
        val subject=currentWorkspace?.subject?:return@LaunchedEffect
        if(lifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
            controller.refreshSelectionTranslations(subject,selectionOptions,translationAvailability)
    }

    fun language(side:Int)=direction.language(side)
    fun chooseLanguage(side:Int,code:String){
        if(language(side)==code)return
        selectionError=null
        voice.stop()
        controller.invalidateInput();clearResult()
        input=input.copy(revision=input.revision+1)
        if(side==0)TypedTranslationSettings.source(context,code) else TypedTranslationSettings.target(context,code)
    }
    fun acceptInput(side:Int,value:String,origin:TypedInputOrigin=TypedInputOrigin.TYPED){
        if(value.length>input.limit){importError="Text exceeds ${input.limit} characters; keep the full result in the file task.";return}
        voice.stop()
        controller.invalidateInput();clearResult()
        input=input.edit(side,value)
        sourceAtEntry=language(side)
        inputOrigin=origin
    }
    var flipped by rememberSaveable { mutableStateOf(false) }
    var modeMenu by rememberSaveable { mutableStateOf(false) }
    var camera by rememberSaveable { mutableStateOf(false) }
    var files by rememberSaveable { mutableStateOf(false) }
    var attachedImage by rememberSaveable {mutableStateOf<android.net.Uri?>(null)}
    var attachedFile by rememberSaveable {mutableStateOf<android.net.Uri?>(null)}
    var importedText by rememberSaveable {mutableStateOf<String?>(null)}
    var filePreview by rememberSaveable {mutableStateOf(false)}
    var inputSide by rememberSaveable {mutableIntStateOf(0)}
    var imageSetupLanguage by rememberSaveable {mutableStateOf<String?>(null)}
    var speechSetup by rememberSaveable { mutableStateOf(false) }
    var pendingSide by rememberSaveable { mutableIntStateOf(0) }
    var capturePending by remember { mutableStateOf(false) }
    var handledTurn by rememberSaveable { mutableStateOf("") }
    var captureTask by rememberSaveable(stateSaver=listSaver<com.sal7one.hearth.core.workspace.WorkspaceTask?,Any>(
        save={task->if(task==null)emptyList() else listOf(task.revision,task.direction.first,task.direction.second,task.direction.activeSide)},
        restore={saved->if(saved.size!=4)null else com.sal7one.hearth.core.workspace.WorkspaceTask(saved[0] as Long,WorkspaceDirection(saved[1] as String,saved[2] as String,saved[3] as Int),com.sal7one.hearth.core.workspace.WorkspaceTaskKind.RECOGNITION)}
    )) { mutableStateOf<com.sal7one.hearth.core.workspace.WorkspaceTask?>(null) }
    fun beginInput(side:Int):com.sal7one.hearth.core.workspace.WorkspaceTask =
        com.sal7one.hearth.core.workspace.WorkspaceTask(input.revision,direction.copy(activeSide=side),
            com.sal7one.hearth.core.workspace.WorkspaceTaskKind.RECOGNITION)
    fun acceptCapture(task:com.sal7one.hearth.core.workspace.WorkspaceTask?,value:String,code:String,
                      origin:com.sal7one.hearth.core.tasks.ContentOrigin):Boolean {
        if(task==null)return false
        val content=com.sal7one.hearth.core.tasks.LanguageContent("workspace-${task.revision}",value,code,origin)
        val next=task.acceptInput(input,first,second,content) ?: return false
        voice.stop();controller.invalidateInput();clearResult();input=next
        sourceAtEntry=code
        inputOrigin=TypedInputOrigin.SHARED_IMMEDIATE
        return true
    }
    // A missing automatic translation stays inline. Opening setup is always an explicit action.
    LaunchedEffect(pairKey,pairReady){if(pairReady)resourceSetup=false}

    val microphone=remember { MicrophoneController(context.applicationContext) }
    val micState by microphone.state.collectAsState()
    val resourceManager=remember(context){com.sal7one.transiber.platform.android.resources.ResourceManager.get(context)}
    fun startMic(side:Int) {
        pendingSide=side
        if(micState.busy || capturePending)return
        val code=language(side)
        capturePending=true;captureError=null;selectionError=null
        scope.launch {
            try {
                val selected=withContext(Dispatchers.IO) {
                    com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.resolve(context,code,config,resourceManager.read())
                }
                if(selected==null){selectionError="Prepare speech recognition for $code";speechSetup=true;return@launch}
                voice.stop();controller.releaseForCapture()
                captureTask=beginInput(side)
                microphone.recognize(side,code,selected)
            } catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){captureError=e.message ?: e.toString()}
            finally {capturePending=false}
        }
    }
    var micDenied by rememberSaveable{mutableStateOf(false)}
    val micPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        micDenied=!granted
        if(granted)startMic(pendingSide) else captureError="Microphone permission denied"
    }
    val attachmentPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri==null){captureTask=null}
        if(uri!=null){
            runCatching{context.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)}
            val side=inputSide;val task=beginInput(side);scope.launch{
            capturePending=true;importError=null
            try{
                controller.releaseForCapture()
                val mime=context.contentResolver.getType(uri).orEmpty()
                when {
                    mime.startsWith("image/")-> {
                        cameraOwner.reset()
                        if(language(side) !in com.sal7one.transiber.features.ocr.OcrSelection.sourceLanguages){
                            imageSetupLanguage=language(side);attachedImage=uri;captureTask=task
                        }else{captureTask=task;attachedImage=uri;camera=true}
                    }
                    mime.startsWith("text/")->{
                        val imported=withContext(Dispatchers.IO){
                            context.contentResolver.openInputStream(uri)?.use{stream->
                                val buffer=java.io.ByteArrayOutputStream()
                                val chunk=ByteArray(8192)
                                while(true){val n=stream.read(chunk);if(n<0)break;require(buffer.size()+n<=65536){"Text file exceeds the 64 KiB text task limit."};buffer.write(chunk,0,n)}
                                val bytes=buffer.toByteArray()
                                require(bytes.size<=65536){"Text file exceeds the 64 KiB text task limit."}
                                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                            } ?: error("Cannot read the selected file")
                        }
                        attachedFile=uri;captureTask=task;importedText=imported;filePreview=true
                    }
                    else->{attachedFile=uri;captureTask=task;importedText=null;filePreview=true}
                }
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){importError=e.message ?: e.toString();attachedFile=uri;captureTask=task;importedText=null;filePreview=true}finally{capturePending=false}
        }}
    }
    fun mic(side:Int) {
        if(micState.listening){microphone.finish();return}
        if(micState.busy || capturePending)return
        pendingSide=side
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)startMic(side)
        else micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(micState.busy,micState.result) {
        val result=micState.result
        if(!micState.busy && result!=null && result.id!=handledTurn){
            handledTurn=result.id
            try{
                val next=captureTask?.acceptInput(input,first,second,result)
                if(next!=null){voice.stop();controller.invalidateInput();clearResult();input=next;sourceAtEntry=next.captured?.language ?: language(next.activeSide);inputOrigin=TypedInputOrigin.SHARED_IMMEDIATE}
            }catch(e:Exception){captureError=e.message}
            finally{captureTask=null}
        }
    }
    val chinese=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(chinese)cn else en
    fun update(immediate: Boolean=false) {
        if(!pairReady){controller.awaitTranslationResources(original,target,translationAvailability);resourceSetup=true;return}
        voice.stop();voiceError=null
        requestKey=currentKey;requestId=java.util.UUID.randomUUID().toString();suppressedKey=""
        retainedOutput=""
        try {controller.submit(input.content(source),target,localModelId,explicit,immediate,com.sal7one.hearth.core.tasks.DocumentTranslationOptions.parse(com.sal7one.hearth.core.tasks.TranslationStyle.valueOf(documentStyle),documentGlossary))}catch(e: Exception){controller.clear();controller.error(e)}
    }
    LaunchedEffect(input.revision,source,target,documentRevision,automatic,connectionRevision,localModelId,resumeRevision,retryRequest,sharedText,historyRecord,pairReady,installedModels,micState.busy,capturePending,camera,files,filePreview) {
        // Consume incoming shared input and its temporary send policy before
        // scheduling any request; an old automatic preference cannot send it.
        if (sharedText != null || historyRecord!=null || micState.busy || capturePending || camera || files || filePreview) return@LaunchedEffect
        if (!pairReady) {
            if(suppressedKey!=currentKey && (automatic || translationStage?.phase==com.sal7one.hearth.core.workspace.WorkspacePhase.NEEDS_RESOURCES) &&
                text.isNotBlank() && (!isLocal || checked))controller.awaitTranslationResources(original,target,translationAvailability)
            return@LaunchedEffect
        }
        val routeKey="$localModelId:$explicit:${ConversationTranslationSettings.selected(context)}:$connectionRevision:$documentRevision"
        val routeChanged=lastRoute.isNotBlank() && lastRoute!=routeKey
        lastRoute=routeKey
        val retry=retryRequest!=lastRetry
        lastRetry=retryRequest
        if(cachedOutput.isNotBlank() && !retry && !routeChanged && queuedPair!=pairKey)return@LaunchedEffect
        if(suppressedKey==currentKey && !retry && !routeChanged)return@LaunchedEffect
        if (translationStage?.phase==com.sal7one.hearth.core.workspace.WorkspacePhase.NEEDS_RESOURCES) {
            queuedPair="";resourceSetup=false;update(true);return@LaunchedEffect
        }
        if(queuedPair==pairKey)queuedPair=""
        when(requestPolicy.takeAction(automatic,connectionRevision)) {
            TypedTranslationRequestPolicy.Action.IMMEDIATE -> update(true)
            TypedTranslationRequestPolicy.Action.DEBOUNCED -> update()
            TypedTranslationRequestPolicy.Action.CLEAR -> controller.clear()
            TypedTranslationRequestPolicy.Action.KEEP -> Unit
        }
    }
    LaunchedEffect(sharedOutput,translationBusy,requestKey){
        val completed=sharedOutput?.takeIf{it.isNotBlank()} ?: return@LaunchedEffect
        if(translationBusy || requestKey!=currentKey || requestId.isBlank())return@LaunchedEffect
        rememberResult(completed,source,target)
        val completedId=requestId
        if(preferences.saveHistory && recordedRequest!=completedId){
            val entry=WorkspaceRecord(id=completedId,kind="translation",original=text,translation=completed,source=source,target=target)
            try{withContext(Dispatchers.IO){records.record(entry)};recordedRequest=completedId}
            catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){importError=e.message ?: e.toString()}
        }
        if(preferences.autoRead && spokenRequest!=completedId){
            spokenRequest=completedId
            voiceFailureLanguage=target;voice.speak(completed,target){speakingSide=1-activeSide}
        }
    }
    DisposableEffect(lifecycle,controller){
        val observer=LifecycleEventObserver {_,event->
            if(event==Lifecycle.Event.ON_STOP){voice.stop();microphone.cancel();controller.suspendPresentation()}
            if(event==Lifecycle.Event.ON_START){controller.setEnrichmentActive(true);resumeRevision++}
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose{
            lifecycle.lifecycle.removeObserver(observer);voice.close();microphone.close()
            if(ownedTranslation==null)controller.close() else controller.suspendPresentation()
        }
    }
    val enabled=!micState.busy && !capturePending
    if(pendingShare!=null)AlertDialog(onDismissRequest=onShareConsumed,title={Text(t("匯入外部文字","Import shared text"))},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            SelectionContainer{Text(pendingShare.take(1000))}
            Text(t("匯入至：","Import into: ")+uiText.languageName(language(activeSide)))
            if(text.isNotBlank())Text(t("確認後會取代目前工作區的原文及譯文。","This will replace the current workspace text and translation."),style=MaterialTheme.typography.bodySmall)
            if(pendingShare.length>input.limit)Text(t("文字超過工作區上限，請使用檔案任務。","Text exceeds the workspace limit. Use a file task."),color=MaterialTheme.colorScheme.error)
        }},confirmButton={TextButton(enabled=pendingShare.isNotBlank() && pendingShare.length<=input.limit,onClick={
            acceptInput(activeSide,pendingShare,TypedInputOrigin.shared(translateSharedTextImmediately));onShareConsumed()
        }){Text(t("使用文字","Use text"))}},dismissButton={TextButton(onClick=onShareConsumed){Text(t("取消","Cancel"))}})
    historyRecord?.let{record->AlertDialog(onDismissRequest=onHistoryDismiss,title={Text(t("使用記錄","Use saved translation"))},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(uiText.languageName(record.source)+(if(record.target.isNotBlank())" → "+uiText.languageName(record.target)else ""))
            SelectionContainer{Text(record.original.take(1000))}
            if(text.isNotBlank())Text(t("確認後取代目前工作區內容。","Replace the current workspace content only after confirmation."))
        }},confirmButton={TextButton(enabled=record.original.length<=input.limit && record.source.isNotBlank(),onClick={
            voice.stop();controller.invalidateInput();clearResult()
            val side=record.requestedSide ?: activeSide
            input=input.edit(side,record.original);sourceAtEntry=record.source
            val destination=record.target.ifBlank{language(1-side)}
            val a=if(side==0)record.source else destination
            val b=if(side==0)destination else record.source
            TypedTranslationSettings.pair(context,a,b)
            rememberResult(record.translation,record.source,destination)
            onHistoryConsumed()
        }){Text(t("使用","Use"))}},dismissButton={TextButton(onClick=onHistoryDismiss){Text(t("取消","Cancel"))}})}
    fun flip(){flipped=!flipped}
    fun openCamera(side:Int) {
        if(language(side) !in com.sal7one.transiber.features.ocr.OcrSelection.sourceLanguages){
            inputSide=side
            selectionError="Prepare image recognition for ${language(side)}";imageSetupLanguage=language(side);return
        }
        inputSide=side;captureTask=beginInput(side);attachedImage=null;cameraOwner.reset();capturePending=true;captureError=null
        scope.launch {
            try {voice.stop();controller.releaseForCapture();camera=true}
            catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){captureError=e.message ?: e.toString()}
            finally{capturePending=false}
        }
    }

    fun analyzeSelection(range:com.sal7one.hearth.core.workspace.WorkspacePassage){
        if(!enabled || controller.workspaceState.value.subject!=com.sal7one.hearth.core.workspace.WorkspaceSubject(original,target))return
        val chosen=range.text(original.text)
        controller.selectPassage(range)
        com.sal7one.hearth.core.workspace.WorkspaceSelection.recommended(chosen)?.let{kind->
            if((!translationBusy || kind==com.sal7one.hearth.core.workspace.WorkspaceTaskKind.LEXICAL_LOOKUP) &&
                com.sal7one.hearth.core.workspace.WorkspaceSelection.shouldRequest(controller.workspaceState.value,kind))
                controller.requestOperation(original,target,kind)
        }
    }
    val panel: @Composable (Int)->Unit = {side->
        val code=language(side)
        val value=input.value(side,output)
        TranslationWorkspacePanel(
            side=side,language=code,value=value,enabled=enabled,rotated=flipped && side==0,
            translating=activeSide!=side && translationBusy,
            recording=micState.listening && micState.activeSpeaker==side,
            microphoneEnabled=!capturePending && (!micState.busy || micState.listening && micState.activeSpeaker==side),
            partial=micState.partial.takeIf{micState.activeSpeaker==side}.orEmpty(),
            speaking=speakingSide==side,onLanguage={picker=side},onRotate={flip()},
            onEdit={acceptInput(side,it)},onMic={mic(side)},
            onCamera={openCamera(side)},onImage={inputSide=side;attachmentPicker.launch(arrayOf("image/*"))},
            onFile={inputSide=side;attachmentPicker.launch(arrayOf("*/*"))},
            onVoiceSettings={voiceSetupLanguage=code},
            onClear={if(side==activeSide){acceptInput(side,"")}else{voice.stop();controller.clear();clearResult();suppressedKey=currentKey}},
            onVoice={if(speakingSide==side)voice.stop() else {voiceError=null;voiceFailureLanguage=code;voice.speak(value,code){speakingSide=side}}},
            onCopy={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(uiText.languageName(code),value))},
            activeRange=currentWorkspace?.passage?.takeIf{side==activeSide},
            onAnalyzeSelection=(::analyzeSelection).takeIf{side==activeSide && currentWorkspace!=null}
        )
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=AppDesign.Dimens.SpacingMd,vertical=AppDesign.Dimens.SpacingSm),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingSm)) {
        panel(0)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceEvenly){
            IconButton(enabled=enabled,onClick={options=true}){Icon(Icons.Default.Tune,t("翻譯偏好","Translation preferences"))}
            FilledTonalIconButton(enabled=enabled,onClick={
                voice.stop();controller.clear()
                clearResult();input=input.swapPanels()
                TypedTranslationSettings.swap(context)
            }){Icon(Icons.Default.SwapVert,uiText(UiR.string.ui_swap_languages_efa6c))}
            IconButton(enabled=enabled,onClick={modeMenu=true}){Icon(Icons.Default.MoreVert,t("其他工作模式","Other modes"))}
        }
        if(micState.busy || capturePending || translationBusy)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(if(micState.busy || capturePending)uiText(when(micState.status){MicrophoneController.Status.READY->UiR.string.phase_ready;MicrophoneController.Status.PREPARING->UiR.string.phase_preparing;MicrophoneController.Status.LISTENING->UiR.string.phase_listening;MicrophoneController.Status.FINISHING->UiR.string.phase_finishing}) else state.progress?.let{(done,total)->t("翻譯中 · 當前階段 $done/$total","Translating · current stage $done/$total")} ?: uiText(UiR.string.ui_translating_ae47b),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            if(micState.busy)TextButton(onClick={microphone.cancel()}){Text(uiText(UiR.string.ui_cancel_77dfd))}
            else if(translationBusy && !capturePending)TextButton(onClick={
                suppressedKey=currentKey
                controller.cancelTranslation()
            }){Text(uiText(UiR.string.ui_cancel_77dfd))}
        }
        val lexicalKind=com.sal7one.hearth.core.tasks.LanguageInputPolicy.classify(text)
        val lexicalFirst=lexicalKind in setOf(com.sal7one.hearth.core.tasks.LanguageInputKind.WORD,com.sal7one.hearth.core.tasks.LanguageInputKind.PHRASE)
        @Composable fun enrichment(){
            WorkspaceLexicon(original,target,workspace,enabled && !micState.busy,
                nativeEnabled=enabled && !translationBusy && !micState.busy,
                selectionOptions=selectionOptions,
                onTranslateSelection={
                    voice.stop()
                    controller.requestSelectionTranslation(selectionOptions,translationAvailability)
                },onCancelSelection={controller.cancelSelectionTranslation(selectionOptions)},
                onOperation={kind->
                    if(kind!=com.sal7one.hearth.core.workspace.WorkspaceTaskKind.LEXICAL_LOOKUP)voice.stop()
                    controller.requestOperation(original,target,kind)
                },onCancel=controller::cancelOperation,onCorrection={replacement->
                    val range=workspace.passage
                    acceptInput(activeSide,if(range==null)replacement else original.text.replaceRange(range.start,range.end,replacement))
                },onPassage=controller::selectPassage,onClearPassage=controller::clearPassage,
                onParadigm={lemma,page->controller.requestParadigm(original,target,lemma,page)},onCancelParadigm=controller::cancelParadigm,onRead={value->
                    voice.stop();voiceError=null;voiceFailureLanguage=source
                    voice.speak(value,source){speakingSide=activeSide}
                },onPrepare={languageBundle=it})
        }
        if(lexicalFirst)enrichment()
        panel(1)
        if(!lexicalFirst)enrichment()
        if(micDenied && ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)TextButton(onClick={
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+context.packageName)))
        }){Text(t("麥克風權限設定","Microphone permission settings"))}
        if(text.isNotBlank() && sourceAtEntry.isNotBlank() && sourceAtEntry!=source)
            Text(t("原文位置未變更 · 已重新指定原文語言","Original stays in place · Source language changed"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if((!isLocal || checked) && !pairReady && text.isNotBlank() && automatic)
            OutlinedButton(onClick={resourceSetup=true},modifier=Modifier.fillMaxWidth()){
                Text(t("準備翻譯資源","Prepare translation resources"))
            }
        if(!automatic || suppressedKey==currentKey)Button(onClick={update(true)},enabled=text.isNotBlank() && enabled && !translationBusy,modifier=Modifier.fillMaxWidth().testTag("translate-or-prepare")){Text(uiText(UiR.string.ui_translate_2be17))}
        if(advanced)state.executionInfo?.let{Text(it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        listOf(
            t("語言與資源","Language and resources") to selectionError,
            t("擷取","Capture") to (captureError ?: micState.error),
            t("匯入","Import") to importError,
            t("朗讀","Read aloud") to voiceError,
            t("翻譯","Translation") to translationError
        ).forEach{(stage,failure)->
            if(failure!=null)
            HearthCard(Modifier.fillMaxWidth()){
                Text("$stage · $failure",color=MaterialTheme.colorScheme.error,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite},style=MaterialTheme.typography.bodyMedium)
                if(stage==t("朗讀","Read aloud"))voiceFailureLanguage?.let{code->
                    TextButton(onClick={voiceSetupLanguage=code}){Text(t("選擇朗讀語音","Choose read-aloud voice"))}
                }
                if(stage==t("翻譯","Translation") && translationError!=null && pairReady && text.isNotBlank())TextButton(onClick={update(true)}){Text(t("重試翻譯","Retry translation"))}
                if(stage==t("翻譯","Translation") && state.canRetryOnCpu)TextButton(onClick={
                    try{ConversationTranslationSettings.setAcceleration(context,com.sal7one.common_jni.translation.TranslationAcceleration.CPU);requestPolicy.requestImmediateAfter(ConversationTranslationSettings.revision.value);retryRequest++}
                    catch(e:Exception){controller.error(e)}
                }){Text(uiText(UiR.string.translation_acceleration_retry_cpu))}
            }
        }
    }
    if(modeMenu)FeatureOptionsSheet(t("其他工作模式","Other modes"),{modeMenu=false}){
        fun openMode(action:()->Unit){
            modeMenu=false
            scope.launch{
                try{voice.stop();controller.releaseForCapture();action()}
                catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(e:Exception){captureError=e.message ?: e.toString()}
            }
        }
        com.sal7one.transiber.ui.components.FeatureAction(t("面對面對話","Face to face"),Icons.Default.Forum,{openMode{onFace(first,second)}})
        com.sal7one.transiber.ui.components.FeatureAction(t("完整對話","Conversation"),Icons.Default.Forum,{openMode{onConversation(first,second)}})
        com.sal7one.transiber.ui.components.FeatureAction(t("即時字幕","Live captions"),Icons.Default.ClosedCaption,{openMode{onLive(source,target)}})
        com.sal7one.transiber.ui.components.FeatureAction(t("螢幕翻譯","Screen translation"),Icons.Default.AutoStories,{openMode{onReading(source,target)}})
    }
    languageBundle?.let{requested->
        com.sal7one.transiber.ui.resources.LanguageBundlePreparation(source,target,directionPreferences,
            onDismiss={languageBundle=null},onDownloads=onDownloads,initialCapabilities=requested,stayInWorkspace=true)
    }
    if(resourceSetup)FeatureOptionsSheet(t("準備翻譯資源","Prepare translation resources"),{resourceSetup=false}){
        Text(uiText.languageName(source)+" → "+uiText.languageName(target),style=MaterialTheme.typography.titleMedium)
        if(translationStage?.phase==com.sal7one.hearth.core.workspace.WorkspacePhase.NEEDS_RESOURCES)
            TextButton(onClick={controller.cancelPendingTranslation();suppressedKey=currentKey;resourceSetup=false}){Text(t("取消待執行翻譯","Cancel pending translation"))}
        if(pairReady)Button(onClick={resourceSetup=false;update(true)},modifier=Modifier.fillMaxWidth()){Text(t("繼續翻譯","Continue translating"))}
        else if(isLocal && localAllowed){
            PrepareLanguages(inventory,listOf(source to target),onDownloads,onQueued={queuedPair=pairKey;controller.awaitTranslationResources(original,target,translationAvailability)},preferences=directionPreferences)
            TextButton(onClick={resourceSetup=false;languageBundle=setOf(com.sal7one.hearth.core.registry.ModelCapability.TRANSLATION)}){Text(t("準備其他語言能力","Prepare other language abilities"))}
            TextButton(onClick=onModels){Text(t("其他可用方式與匯入","Other options and import"))}
        } else {
            Text(t("目前的翻譯方式不支援這個語言組合","The current translation route does not support this pair"))
            TextButton(onClick=onConnections){Text(t("管理翻譯服務","Manage translation services"))}
        }
    }
    voiceSetupLanguage?.let{language->FeatureOptionsSheet(t("朗讀語音","Voice")+" · "+uiText.languageName(language),{voice.stop();voiceSetupLanguage=null}){
        val sample=if(language==first)input.value(0,output) else input.value(1,output)
        com.sal7one.transiber.ui.resources.WorkspaceVoiceControls(language,sample)
        CompactVoiceResources(language)
    }}
    if(camera) {
        Dialog(onDismissRequest={camera=false;attachedImage=null;captureTask=null;cameraOwner.reset()},properties=DialogProperties(usePlatformDefaultWidth=false)){
            FeatureBackdrop(artwork=UiR.drawable.home_camera,tint=Color(0xFFEDA84C)){
                Scaffold(containerColor=Color.Transparent,topBar={
                    TopAppBar(title={Text(t("相機與圖片","Camera and images"),style=MaterialTheme.typography.titleMedium)},
                        colors=TopAppBarDefaults.topAppBarColors(containerColor=MaterialTheme.colorScheme.surface.copy(alpha=.55f)),
                        navigationIcon={IconButton(onClick={camera=false;attachedImage=null;captureTask=null;cameraOwner.reset()}){Icon(Icons.AutoMirrored.Filled.ArrowBack,uiText(UiR.string.ui_back_b52b3))}})
                }){padding->Column(Modifier.fillMaxSize().padding(padding)){
                    captureError?.let{Text(it,color=MaterialTheme.colorScheme.error,modifier=Modifier.padding(horizontal=16.dp))}
                    com.sal7one.transiber.ui.workspace.camera.CameraTranslateScreen(onModels=onModels,onConnections=onConnections,onDownloads=onDownloads,onVoices=onVoices,onReading={onReading(source,target)},inputLanguage=language(inputSide),inputTarget=language(1-inputSide),inputProfileId=preferences.model("TEXT_RECOGNITION",language(inputSide)),ownedCapture=cameraOwner,sharedImage=attachedImage,onShareConsumed={attachedImage=null},
                        onUseText={value,lang,origin->
                            if(value.length>input.limit || runCatching{captureTask?.acceptInput(input,first,second,com.sal7one.hearth.core.tasks.LanguageContent("preview",value,lang,origin))}.getOrNull()==null){
                                captureError=t("工作區已變更或辨識文字超過上限，請先複製需要的內容。","Workspace changed or the text is too long. Copy the needed text first.")
                            }else{
                                capturePending=true;scope.launch{
                                    try{
                                        cameraOwner.controller.awaitStopped()
                                        if(acceptCapture(captureTask,value,lang,origin)){captureTask=null;camera=false;attachedImage=null;cameraOwner.reset()}
                                        else captureError=t("原工作區已變更，結果仍保留。","The original workspace changed. The result is retained.")
                                    }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){captureError=e.message}finally{capturePending=false}
                                }
                            }
                        })
                }}
            }
        }
    }
    if(filePreview)FeatureOptionsSheet(t("檔案預覽","File preview"),{filePreview=false;attachedFile=null;importedText=null;captureTask=null}){
        val uri=attachedFile
        val metadata=remember(uri){uri?.let{runCatching{context.contentResolver.query(it,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME,android.provider.OpenableColumns.SIZE),null,null,null)?.use{c->
            if(c.moveToFirst())c.getString(0) to (if(c.isNull(1))null else c.getLong(1)) else null
        }}.getOrNull()}}
        Text(metadata?.first ?: uri?.lastPathSegment.orEmpty(),style=MaterialTheme.typography.titleMedium)
        Text(listOfNotNull(uri?.let{context.contentResolver.getType(it)},metadata?.second?.let{"${it/1024} KiB"}).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
        Text(t("匯入至：","Import into: ")+uiText.languageName(language(inputSide)))
        importedText?.let{value->
            androidx.compose.foundation.text.selection.SelectionContainer{Text(value.take(1600),style=MaterialTheme.typography.bodyMedium)}
            if(value.length>1600)Text(t("預覽前 1,600 字 · 共 ${value.length} 字","First 1,600 characters · ${value.length} total"),style=MaterialTheme.typography.bodySmall)
            if(value.length<=input.limit)Button(enabled=value.isNotBlank(),onClick={
                try{if(acceptCapture(captureTask,value,language(inputSide),com.sal7one.hearth.core.tasks.ContentOrigin.FILE)){
                    filePreview=false;attachedFile=null;importedText=null;captureTask=null
                }}catch(e:Exception){importError=e.message}
            },modifier=Modifier.fillMaxWidth()){Text(t("使用文字","Use text"))}
            else Text(t("超過工作區字數上限，請使用檔案任務","This exceeds the workspace text limit. Use a file task."),style=MaterialTheme.typography.bodySmall)
        }
        Button(onClick={
            if(ownedFiles==null){filePreview=false;files=true}
            else if(ownedFiles.begin(attachedFile,importedText,language(inputSide),language(1-inputSide),captureTask)){
                filePreview=false;attachedFile=null;importedText=null;captureTask=null;onFiles()
            }else importError=t("已有檔案任務正在處理，請先完成或取消。","A file task is already running. Finish or cancel it first.")
        },modifier=Modifier.fillMaxWidth()){Text(t("選擇檔案任務","Choose file task"))}
        importError?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    }
    if(files)FeatureOptionsSheet(uiText(UiR.string.v12_file_tasks),{files=false;filePreview=attachedFile!=null}){
        com.sal7one.transiber.ui.workspace.files.OfflineExtensionsPanel(initialFile=attachedFile,initialSource=language(inputSide),initialText=importedText,onResources=onModels,onUseText={value,lang->
            try{if(acceptCapture(captureTask,value,lang.ifBlank{language(inputSide)},com.sal7one.hearth.core.tasks.ContentOrigin.FILE)){files=false;attachedFile=null;importedText=null;captureTask=null}}
            catch(e:Exception){importError=e.message}
        })
    }
    imageSetupLanguage?.let{code->FeatureOptionsSheet(t("圖片辨識","Image recognition"),{imageSetupLanguage=null}){
        Column(verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
            if(code !in com.sal7one.transiber.features.ocr.OcrSelection.sourceLanguages){
                Text(t("此語言尚無相容的圖片辨識模型","No compatible image recognition model for this language"))
                TextButton(onClick={imageSetupLanguage=null;picker=inputSide}){Text(t("更改原文語言","Choose source language"))}
            }
            else com.sal7one.transiber.ui.resources.CompactOcrResources(code,preferences.model("TEXT_RECOGNITION",code).orEmpty()){
                TypedTranslationSettings.model(context,"TEXT_RECOGNITION",code,id=it);selectionError=null
            }
        }
    }}
    if(speechSetup)FeatureOptionsSheet(t("語音辨識資源","Speech recognition resources"),{speechSetup=false}){
        Column(verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){CompactSpeechResources(language(pendingSide),config,onDownloads,onSelected={selectionError=null;speechSetup=false})}
    }
    picker?.let {side->
        // One language row selects immediately; its disclosure opens only that language’s resources.
        Dialog(onDismissRequest={picker=null},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(),color=MaterialTheme.colorScheme.surface){
                LanguagePickerContent(title=uiText.languageName(language(side)),selected=language(side),
                    choices=CaptionLanguageChoices(languages+first+second,t("點選語言直接使用，展開可選模型","Tap to choose a language; expand to configure its models")),
                    onSelect={code->
                        chooseLanguage(side,code);picker=null
                        if(attachedImage!=null && side==inputSide && code in com.sal7one.transiber.features.ocr.OcrSelection.sourceLanguages){
                            val newDirection=if(side==0)WorkspaceDirection(code,second,side)else WorkspaceDirection(first,code,side)
                            captureTask=com.sal7one.hearth.core.workspace.WorkspaceTask(input.revision,newDirection,com.sal7one.hearth.core.workspace.WorkspaceTaskKind.RECOGNITION)
                            imageSetupLanguage=null;camera=true
                        }
                    },onDismiss={picker=null},languageDetails={code->
                        val other=language(1-side)
                        val scopedPreferences=listOf(code to other,other to code).mapNotNull{(a,b)->preferences.model("TRANSLATION",a,b)?.let{(a to b) to it}}.toMap()
                        val scopedInventory=rememberLanguageInventory(defaultModelId,localAllowed)
                        com.sal7one.transiber.ui.resources.LanguageResourceSections(code,other,scopedInventory,defaultModelId,
                            scopedPreferences,preferences.model("TEXT_RECOGNITION",code).orEmpty(),config,localAllowed,onDownloads,
                            onTranslation={a,b,id->
                                if(a==source && b==target){controller.clear();clearResult();retryRequest++}
                                TypedTranslationSettings.model(context,"TRANSLATION",a,b,id)
                            },onOcr={TypedTranslationSettings.model(context,"TEXT_RECOGNITION",code,id=it)})

                    })
            }
        }
    }
    if(options)FeatureOptionsSheet(t("翻譯偏好","Translation preferences"), {options=false}, optionsScroll) {
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(t("自動朗讀譯文","Read translation aloud automatically"),Modifier.weight(1f))
            Switch(preferences.autoRead,{TypedTranslationSettings.autoRead(context,it)})
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(t("儲存翻譯記錄","Save translation history"),Modifier.weight(1f))
            Switch(preferences.saveHistory,{TypedTranslationSettings.saveHistory(context,it)})
        }
        Text(t("長文翻譯偏好（直接 HY-MT2 路徑）","Document preferences (direct HY-MT2 route)"),style=MaterialTheme.typography.titleSmall)
        var draftStyle by remember{mutableStateOf(documentStyle)}
        var draftGlossary by remember{mutableStateOf(documentGlossary)}
        var glossaryError by remember{mutableStateOf<String?>(null)}
        for(style in com.sal7one.hearth.core.tasks.TranslationStyle.entries){
            Row(verticalAlignment=Alignment.CenterVertically){
                RadioButton(selected=draftStyle==style.name,onClick={draftStyle=style.name})
                Text(when(style.name){"NATURAL"->t("自然","Natural");"FORMAL"->t("正式","Formal");"CONVERSATIONAL"->t("口語","Conversational");else->t("預設","Default")})
            }
        }
        OutlinedTextField(value=draftGlossary,onValueChange={if(it.length<=1600)draftGlossary=it},modifier=Modifier.fillMaxWidth(),
            label={Text(t("術語：每行 原文=譯文","Glossary: source=translation per line"))},minLines=2,maxLines=5)
        glossaryError?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        OutlinedButton(onClick={
            try{
                com.sal7one.hearth.core.tasks.DocumentTranslationOptions.parse(com.sal7one.hearth.core.tasks.TranslationStyle.valueOf(draftStyle),draftGlossary)
                documentStyle=draftStyle;documentGlossary=draftGlossary;documentRevision++;clearResult();controller.clear();options=false
            }catch(e:IllegalArgumentException){glossaryError=e.message}
        }){Text(t("套用長文偏好","Apply document preferences"))}
        TextButton(onClick={options=false;onHistory()}){Text(t("歷史記錄","History"))}
        if (advanced) TextButton(onClick={options=false;onModels()}){Text(t("管理翻譯模型","Manage translation models"))}
        TranslatorChooser(ConversationTranslationSettings.selected(context),localModelId,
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
        direction.directions.map{it.first}.distinct().forEach{code ->
            TextButton(onClick={options=false;voiceSetupLanguage=code}){Text(t("朗讀語音","Read aloud voice")+" · "+uiText.languageName(code))}
        }
        if (advanced) OutlinedButton(onClick={options=false;onVoices()},modifier=Modifier.fillMaxWidth()){Text(uiText(UiR.string.ui_voices_read_aloud_64e95))}
        if(com.sal7one.transiber.platform.android.runtime.ByokPolicy.FEATURE_BYOK)TextButton(onClick=onConnections){Text(uiText(UiR.string.ui_manage_cloud_connections_376a5))}
    }
}
