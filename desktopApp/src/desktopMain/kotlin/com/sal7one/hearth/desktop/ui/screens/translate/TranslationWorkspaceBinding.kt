package com.sal7one.hearth.desktop.ui.screens.translate

import com.sal7one.hearth.desktop.features.files.DesktopOfflineProviders

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.registry.ModelDescriptor
import com.sal7one.hearth.desktop.ui.theme.HearthTheme
import com.sal7one.hearth.desktop.ui.theme.HearthType
import com.sal7one.hearth.desktop.platform.files.chooseFile
import java.nio.file.Path
import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.tasks.DocumentTranslationOptions
import com.sal7one.hearth.core.tasks.TranslationStyle
import com.sal7one.hearth.core.workspace.WorkspaceInput as PanelInput
import com.sal7one.hearth.core.workspace.WorkspaceDirection
import com.sal7one.hearth.core.workspace.WorkspaceTask
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind
import com.sal7one.hearth.core.workspace.WorkspaceOperationOptions
import com.sal7one.hearth.core.workspace.WorkspaceSubject
import com.sal7one.hearth.core.workspace.WorkspaceAvailability
import com.sal7one.hearth.core.workspace.WorkspaceResourceStatus
import com.sal7one.hearth.desktop.resources.DesktopModelController
import com.sal7one.hearth.desktop.features.workspace.DesktopWorkspaceController
import com.sal7one.hearth.desktop.features.workspace.DesktopUiState
import com.sal7one.hearth.desktop.resources.ModelLibraryView
import com.sal7one.hearth.desktop.WorkspaceInput
import com.sal7one.hearth.desktop.platform.files.copyToClipboard
import com.sal7one.hearth.desktop.data.DesktopModelStatus
import com.sal7one.hearth.desktop.ui.language.*
import com.sal7one.hearth.desktop.ui.components.*
import kotlinx.coroutines.*

/** Composition binding for one feature. The application root only routes to this feature. */
internal class TranslationWorkspaceBinding(val content:@Composable ()->Unit,val importDialog:@Composable ()->Unit)

@Composable
internal fun rememberTranslationWorkspace(controller:DesktopWorkspaceController,models:DesktopModelController,
    config:PipelineConfig,workspace:DesktopUiState,library:ModelLibraryView,
    managedInstallations:Map<String,DesktopModelStatus>,installations:Map<String,DesktopModelStatus>,
    initialUi:Map<String,String>,saveUi:(Map<String,String>)->Unit,active:Boolean,closing:Boolean,deviceId:String?,
    conversation:Boolean=false,onConversation:()->Unit={},
    onModels:()->Unit,onVoices:()->Unit,onSpeechResources:()->Unit,onReading:()->Unit,onLive:()->Unit):TranslationWorkspaceBinding {
    val scope=rememberCoroutineScope()
    val tasks=remember(controller,models){com.sal7one.hearth.desktop.features.workspace.DesktopWorkspaceTasks(controller,models)}
    fun failure(message:String)=controller.showError(message)
    var translationInput by remember { mutableStateOf(PanelInput(limit=PanelInput.MAX_LIMIT)) }
    var typedFirst by remember { mutableStateOf(initialUi["workspace-first"] ?: controller.config.value.sourceLanguage.takeUnless{it=="auto"} ?: "en") }
    var typedSecond by remember { mutableStateOf(initialUi["workspace-second"] ?: controller.config.value.targetLanguage.takeUnless{it=="auto"} ?: "fr") }
    var typedAutomatic by remember {mutableStateOf(initialUi["workspace-automatic"]!="false")}
    var documentStyle by remember{mutableStateOf(runCatching{TranslationStyle.valueOf(initialUi["workspace-document-style"].orEmpty())}.getOrDefault(TranslationStyle.DEFAULT))}
    var documentGlossary by remember{mutableStateOf(initialUi["workspace-document-glossary"].orEmpty())}
    var documentPreferences by remember{mutableStateOf(false)}
    var flipped by remember{mutableStateOf(false)}
    var history by remember{mutableStateOf(emptyList<ConversationEntry>())}
    var resourceSide by remember{mutableStateOf<Int?>(null)}
    var resourceLanguage by remember{mutableStateOf<String?>(null)}
    var resourceCapability by remember{mutableStateOf(ModelCapability.TRANSLATION)}
    var resourceBundle by remember{mutableStateOf(false)}
    var preferredModels by remember{mutableStateOf(initialUi.filter{it.key.startsWith("workspace-model-") && it.value.isNotBlank()})}
    fun modelKey(capability:ModelCapability,language:String,other:String="") =
        com.sal7one.hearth.core.workspace.workspaceModelKey(capability.name,language,other)
    fun prefer(capability:ModelCapability,language:String,other:String,id:String){
        val key=modelKey(capability,language,other)
        preferredModels=if(id.isBlank())preferredModels-key else preferredModels+(key to id)
        saveUi(mapOf(key to id))
    }
    fun resourcesFor(side:Int,capability:ModelCapability,code:String?=null,bundle:Boolean=false){resourceCapability=capability;resourceLanguage=code;resourceBundle=bundle;resourceSide=side}
    val languageState by controller.languageState.collectAsState()
    var submittedTask by remember {mutableStateOf<WorkspaceTask?>(null)}
    var completedJob by remember {mutableStateOf("")}
    var importSide by remember {mutableStateOf(0)}
    fun editPanel(side:Int,value:String){
        require(value.length<=PanelInput.MAX_LIMIT){"Text exceeds the workspace limit; use file tasks for longer input."}
        controller.stopPlayback()
        if(workspace.active && workspace.workspaceTask?.kind==WorkspaceTaskKind.TRANSLATION)controller.cancel()
        controller.invalidateContent();translationInput=translationInput.edit(side,value)
    }
    fun acceptCapture(task:WorkspaceTask,value:String,code:String,origin:com.sal7one.hearth.core.tasks.ContentOrigin):Boolean {
        val next=task.acceptInput(translationInput,typedFirst,typedSecond,
            com.sal7one.hearth.core.tasks.LanguageContent("workspace-${task.revision}",value,code,origin)) ?: return false
        controller.stopPlayback()
        controller.invalidateContent();translationInput=next
        return true
    }
    fun choosePanelLanguage(side:Int,code:String){
        if(code==(if(side==0)typedFirst else typedSecond))return
        controller.stopPlayback()
        if(workspace.active && workspace.workspaceTask?.kind==WorkspaceTaskKind.TRANSLATION)controller.cancel()
        if(side==0)typedFirst=code else typedSecond=code
        translationInput=translationInput.copy(revision=translationInput.revision+1)
        controller.invalidateContent()
        saveUi(mapOf("workspace-first" to typedFirst,"workspace-second" to typedSecond))
    }
    fun swapPanels(){
        controller.stopPlayback()
        if(workspace.active && workspace.workspaceTask?.kind==WorkspaceTaskKind.TRANSLATION)controller.cancel()
        val old=typedFirst;typedFirst=typedSecond;typedSecond=old
        translationInput=translationInput.swapPanels();controller.invalidateContent()
        saveUi(mapOf("workspace-first" to typedFirst,"workspace-second" to typedSecond))
    }
    var quickOfflineTasks by remember { mutableStateOf(false) }
    var attachment by remember {mutableStateOf<Path?>(null)}
    var attachmentKind by remember {mutableStateOf<String?>(null)}
    var cameraPhoto by remember {mutableStateOf<Path?>(null)}
    var attachmentTask by remember {mutableStateOf<WorkspaceTask?>(null)}
    var attachmentWaiting by remember {mutableStateOf(false)}
    var attemptedRecognition by remember {mutableStateOf<Set<String>?>(null)}
    var attachmentJob by remember {mutableStateOf<Job?>(null)}
    var importBusy by remember{mutableStateOf(false)}
    // Text requests use the immutable direction of the last edited panel. Caption settings stay independent.
    val direction=WorkspaceDirection(typedFirst,typedSecond,translationInput.activeSide)
    val original=translationInput.content(direction.source)
    LaunchedEffect(original,direction.target){controller.bindContent(original,direction.target)}
    val translationResult=languageState.takeIf{
        it.subject==com.sal7one.hearth.core.workspace.WorkspaceSubject(original,direction.target)
    }?.translation?.text.orEmpty()
    val directionPreferences=direction.directions.mapNotNull{(a,b)->preferredModels[modelKey(ModelCapability.TRANSLATION,a,b)]?.let{(a to b) to it}}.toMap()
    val explicitTranslation=preferredModels[modelKey(ModelCapability.TRANSLATION,direction.source,direction.target)]
    val explicitSelection=explicitTranslation?.let(models::verifiedSelection)
    val workspaceConfig=if(explicitTranslation!=null)config.copy(translation=explicitSelection)else config
    val resources=remember(workspaceConfig.translation,library.verifiedImports,library.verifyingSelections,library.verifiedCopies,
        library.copyIssues,library.checkingCopies,library.transfers,library.verifiedProviders,library.issues,managedInstallations,models.library.catalog){
        models.languageResources(workspaceConfig,controller.capabilities)
    }
    LaunchedEffect(active,original,direction.target,resources.inventory,closing,conversation){
        if(active && !closing && !conversation)tasks.updateLanguageResources(original,direction.target,resources.inventory)
        else controller.suspendEnrichment()
    }
    fun prepare(ids:List<String>){scope.launch{
        try{withContext(Dispatchers.IO){models.prepareResources(resources,ids)}}
        catch(e:CancellationException){throw e}catch(e:Exception){failure(e.message ?: e.toString())}
    }}
    val cloudTranslation=controller.capabilities.any{it.id==workspaceConfig.translation?.engineId && it.kind==EngineKind.CLOUD && it.stage==PipelineStage.TRANSLATION}
    val textConfig=workspaceConfig.copy(sourceLanguage=direction.source,targetLanguage=direction.target,voice=null,speech=null,translationCandidates=emptyList())
    val typedConfig=remember(resources,textConfig,explicitTranslation){
        tasks.translationRequest(config,direction.source,direction.target,explicitTranslation)
    }
    val languageCodes=if(cloudTranslation)com.sal7one.hearth.desktop.ui.language.pipelineLanguages(textConfig,controller.capabilities,models.library.catalog,true)
        .let{(it.sources+it.targets).map{option->option.code}.toSet()} else resources.languages
    val panelOptions=(languageCodes+typedFirst+typedSecond).filter{it!="auto"}.map{LanguageOption(it,languageLabel(it))}.sortedBy{it.label}
    val setupIssue=when{
        direction.source==direction.target -> null
        explicitTranslation!=null && typedConfig==null -> "Prepare the selected translation model: $explicitTranslation."
        typedConfig==null -> "Install models for ${languageLabel(direction.source)} → ${languageLabel(direction.target)}."
        cloudTranslation -> com.sal7one.hearth.desktop.ui.language.stageSetupIssue(typedConfig,PipelineStage.TRANSLATION,controller.capabilities,installations,models.library.catalog)
            ?: com.sal7one.hearth.desktop.ui.language.pipelineLanguages(typedConfig,controller.capabilities,models.library.catalog,true).issue
        else -> null // all route legs in this snapshot have already passed the installation audit
    }
    val selectionDocument=remember(documentStyle,documentGlossary){
        runCatching{DocumentTranslationOptions.parse(documentStyle,documentGlossary)}.getOrNull()
    }
    val selectionOptions=WorkspaceOperationOptions(selectionDocument?:DocumentTranslationOptions(),
        if(explicitTranslation==null)config.translation?.engineId else null,explicitTranslation?:config.translation?.modelId)
    val selectionAvailability=when{
        setupIssue==null->WorkspaceAvailability(WorkspaceResourceStatus.READY)
        cloudTranslation->WorkspaceAvailability(WorkspaceResourceStatus.UNAVAILABLE)
        else->resources.plan.workspaceAvailability(direction.source,direction.target,explicitTranslation)
    }
    val selectionSubject=WorkspaceSubject(original,direction.target)
    LaunchedEffect(active,closing,conversation,selectionSubject,selectionAvailability,selectionOptions,typedConfig,workspace.active){
        if(active && !closing && !conversation && !workspace.active && selectionDocument!=null)
            controller.selectionTranslation(selectionSubject,selectionOptions,selectionAvailability,typedConfig,resume=true)
    }
    val translate=translateState(typedConfig ?: textConfig,workspace,controller.capabilities,models.library.catalog,installations).copy(
        translationEnabled=true,translated=translationResult,readinessIssue=setupIssue,
        languages=PipelineLanguageState(typedFirst,typedSecond,panelOptions,panelOptions,true),error=workspace.error ?: workspace.snapshot?.error?.takeIf{workspace.workspaceTask?.matches(translationInput,typedFirst,typedSecond)==true})
    var requiredModels by remember(resources,typedFirst,typedSecond,cloudTranslation,preferredModels){mutableStateOf<List<String>?>(null)}
    LaunchedEffect(resources,typedFirst,typedSecond,cloudTranslation,preferredModels){
        requiredModels=null
        requiredModels=if(cloudTranslation)emptyList()else withContext(Dispatchers.Default){
            resources.downloadIds(direction.directions,directionPreferences)
        }
    }
    fun submitTranslation(){
        if(workspace.active || closing || importBusy || attachment!=null || translationInput.text.isBlank())return
        if(setupIssue!=null){
            if(!cloudTranslation)controller.awaitTranslationResources(original,direction.target,
                resources.plan.workspaceAvailability(direction.source,direction.target,explicitTranslation))
            resourcesFor(direction.activeSide,ModelCapability.TRANSLATION)
            return
        }
        val document=try{if(conversation)DocumentTranslationOptions()else DocumentTranslationOptions.parse(documentStyle,documentGlossary)}
            catch(e:IllegalArgumentException){failure(e.message.orEmpty());documentPreferences=true;return}
        val task=WorkspaceTask(translationInput.revision,direction,WorkspaceTaskKind.TRANSLATION)
        submittedTask=task
        controller.clearTranslation()
        if(!tasks.translate(translationInput.content(direction.source),task,explicitTranslation,document)){
            submittedTask=null;resourcesFor(direction.activeSide,ModelCapability.TRANSLATION)
        }
    }
    LaunchedEffect(active,translationInput,direction,typedAutomatic,setupIssue,workspace.active,closing,importBusy,attachment,explicitTranslation,submittedTask){
        val pending=languageState.subject==com.sal7one.hearth.core.workspace.WorkspaceSubject(original,direction.target) &&
            languageState[WorkspaceTaskKind.TRANSLATION]?.phase==com.sal7one.hearth.core.workspace.WorkspacePhase.NEEDS_RESOURCES
        if(!active || (!typedAutomatic && !pending) || workspace.active || closing || importBusy || attachment!=null || setupIssue!=null ||
            translationInput.text.isBlank() || submittedTask?.matches(translationInput,typedFirst,typedSecond)==true)return@LaunchedEffect
        delay(350)
        submitTranslation()
    }
    LaunchedEffect(workspace.snapshot,workspace.workspaceTask){
        val task=workspace.workspaceTask ?: return@LaunchedEffect
        val result=workspace.snapshot ?: return@LaunchedEffect
        if(!result.terminal || result.id==completedJob)return@LaunchedEffect
        completedJob=result.id
        if(result.status!=PipelineStatus.COMPLETED || !task.matches(translationInput,typedFirst,typedSecond))return@LaunchedEffect
        when(task.kind){
            WorkspaceTaskKind.TRANSLATION -> {
                if(conversation){
                    val translated=if(task.direction.source==task.direction.target)result.transcript else result.translatedText
                    history=(history+ConversationEntry(task.direction,result.transcript,translated)).takeLast(200)
                }
            }
            WorkspaceTaskKind.RECOGNITION -> if(result.transcript.isNotBlank()){
                if(result.transcript.length>PanelInput.MAX_LIMIT){
                    history=(history+ConversationEntry(task.direction,result.transcript,"")).takeLast(200)
                    failure("Transcript exceeds the workspace limit. Full text is retained in Conversation.")
                }else acceptCapture(task,result.transcript,task.direction.source,com.sal7one.hearth.core.tasks.ContentOrigin.MICROPHONE)
            }
            WorkspaceTaskKind.VOICE -> result.audio.lastOrNull()?.let(controller::play)
            WorkspaceTaskKind.LEXICAL_LOOKUP,WorkspaceTaskKind.TEXT_ANALYSIS,WorkspaceTaskKind.LANGUAGE_UNDERSTANDING,
            WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.SPELLING,WorkspaceTaskKind.MORPHOLOGY,WorkspaceTaskKind.SYNTAX -> Unit
        }
    }
    fun speakPanel(side:Int){
        if(workspace.active || importBusy || attachment!=null)return
        val code=direction.language(side)
        val task=WorkspaceTask(translationInput.revision,direction.copy(activeSide=side),WorkspaceTaskKind.RECOGNITION)
        if(!tasks.microphone(task,preferredModels[modelKey(ModelCapability.SPEECH_RECOGNITION,code)],deviceId))
            resourcesFor(side,ModelCapability.SPEECH_RECOGNITION)
    }
    fun readPanel(side:Int,text:String){
        if(workspace.playingAudio && workspace.workspaceTask?.kind==WorkspaceTaskKind.VOICE &&
            workspace.workspaceTask.direction.activeSide==side){controller.stopPlayback();return}
        if(workspace.active || importBusy || attachment!=null || text.isBlank())return
        controller.stopPlayback()
        val code=direction.language(side)
        val task=WorkspaceTask(translationInput.revision,direction.copy(activeSide=side),WorkspaceTaskKind.VOICE)
        val content=if(translationInput.activeSide==side && translationInput.text==text)translationInput.content(code)
            else com.sal7one.hearth.core.tasks.LanguageContent("voice-${task.revision}-$side",text,code,com.sal7one.hearth.core.tasks.ContentOrigin.PROVIDER)
        if(!tasks.read(content,task,preferredModels[modelKey(ModelCapability.SPEECH_OUTPUT,code)]))
            resourcesFor(side,ModelCapability.SPEECH_OUTPUT)
    }

    fun clearAttachment(){
        cameraPhoto?.let{java.nio.file.Files.deleteIfExists(it)}
        cameraPhoto=null;attachment=null;attachmentKind=null;attachmentTask=null;attachmentWaiting=false;attemptedRecognition=null
    }
    fun recognizeAttachment(){
        val path=attachment ?: return
        val kind=attachmentKind ?: return
        val task=attachmentTask ?: return
        if(importBusy||workspace.active||closing)return
        val side=task.direction.activeSide
        val capability=if(kind=="ocr")ModelCapability.TEXT_RECOGNITION else ModelCapability.SPEECH_RECOGNITION
        val language=task.direction.source
        val preferred=preferredModels[modelKey(capability,language)]
        if(!task.matches(translationInput,typedFirst,typedSecond)){clearAttachment();return}
        attemptedRecognition=com.sal7one.hearth.core.routing.CapabilityRouter(resources.inventory).installed(capability,language,preferred)
            .filter{preferred==null||it.id==preferred}.map{it.id}.toSet()
        importBusy=true;attachmentWaiting=false
        attachmentJob=scope.launch{
            try{
                val value=com.sal7one.hearth.desktop.features.files.DesktopOfflineProviders.recognizeFile(controller,models,path,kind,language,preferred)
                if(value==null){
                    attachmentWaiting=true;resourcesFor(side,capability)
                }else{
                    if(value.length>PanelInput.MAX_LIMIT){
                        quickOfflineTasks=true
                        failure("Recognized text exceeds the workspace limit; use file tasks to preserve the full text.")
                    }else{
                        acceptCapture(task,value,language,if(kind=="ocr")if(cameraPhoto==path)com.sal7one.hearth.core.tasks.ContentOrigin.CAMERA else com.sal7one.hearth.core.tasks.ContentOrigin.IMAGE else com.sal7one.hearth.core.tasks.ContentOrigin.AUDIO_FILE);clearAttachment()
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){failure(e.message ?: e.toString());clearAttachment()}
            finally{importBusy=false;attachmentJob=null}
        }
    }
    val pendingLanguage=attachmentTask?.direction?.source
    val pendingCapability=if(attachmentKind=="ocr")ModelCapability.TEXT_RECOGNITION else ModelCapability.SPEECH_RECOGNITION
    val pendingPreferred=pendingLanguage?.let{preferredModels[modelKey(pendingCapability,it)]}
    val readyPending=pendingLanguage?.let{language->
        com.sal7one.hearth.core.routing.CapabilityRouter(resources.inventory).installed(pendingCapability,language,pendingPreferred)
            .filter{pendingPreferred==null||it.id==pendingPreferred}.map{it.id}.toSet()
    }.orEmpty()
    LaunchedEffect(attachmentWaiting,readyPending,pendingPreferred,resourceSide){
        if(attachmentWaiting && readyPending.isNotEmpty() && readyPending!=attemptedRecognition && resourceSide==null)recognizeAttachment()
    }
    fun attach(side:Int,path:Path,kind:String?){
        attachment=path;attachmentKind=kind;importSide=side
        attachmentTask=WorkspaceTask(translationInput.revision,direction.copy(activeSide=side),WorkspaceTaskKind.RECOGNITION)
        if(kind==null)quickOfflineTasks=true else recognizeAttachment()
    }
    DisposableEffect(Unit){onDispose{cameraPhoto?.let{runCatching{java.nio.file.Files.deleteIfExists(it)}}}}
    fun capturePanel(side:Int){
        if(workspace.active||importBusy)return
        clearAttachment()
        importBusy=true
        scope.launch{
            try{
                val root=models.library.directory.resolve("capture")
                val photo=com.sal7one.hearth.desktop.media.DesktopMediaDecoder.capturePhoto(root,models.library.directory)
                cameraPhoto=photo;importBusy=false;attach(side,photo,"ocr")
            }catch(e:CancellationException){throw e}catch(e:Exception){failure(e.message ?: e.toString())}
            finally{if(attachmentJob==null)importBusy=false}
        }
    }
    fun importPanel(side:Int){
        if(workspace.active||importBusy)return
        val path=chooseFile(null,"Import text, image or audio") ?: return
        clearAttachment()
        importSide=side
        val extension=path.fileName.toString().substringAfterLast('.',"").lowercase(java.util.Locale.ROOT)
        if(extension in setOf("txt","md","csv","srt","vtt")){
            val task=WorkspaceTask(translationInput.revision,direction.copy(activeSide=side),WorkspaceTaskKind.RECOGNITION)
            importBusy=true
            scope.launch{
                try{
                    val value=com.sal7one.hearth.desktop.data.DesktopWorkspaceInputs.text(path,PanelInput.MAX_LIMIT)
                    acceptCapture(task,value,task.direction.source,com.sal7one.hearth.core.tasks.ContentOrigin.FILE)
                }catch(e:CancellationException){throw e}catch(e:Exception){failure(e.message ?: e.toString())}
                finally{importBusy=false}
            }
        }else{
            val kind=when(extension){in setOf("png","jpg","jpeg","bmp","webp","tif","tiff")->"ocr";in setOf("wav","mp3","m4a","aac","ogg","flac","mp4","mkv","mov","webm")->"asr";else->null}
            attach(side,path,kind)
        }
    }
    return TranslationWorkspaceBinding(content={
        TranslateScreen(
                    state=translate.copy(busy=translate.busy||importBusy),draft=translationInput.text,activeSide=translationInput.activeSide,
                    flipped=flipped,conversation=conversation,
                    history={
                        HearthCard(Modifier.fillMaxWidth(),padding=16.dp){
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Text("Conversation history",style=HearthType.h3,color=HearthTheme.colors.text,modifier=Modifier.weight(1f))
                                HearthButton("Copy",{copyToClipboard(history.joinToString("\n\n"){it.original+"\n"+it.translation})},tone=ButtonTone.Ghost,enabled=history.isNotEmpty())
                                HearthButton("Clear",{history=emptyList()},tone=ButtonTone.Ghost,enabled=history.isNotEmpty())
                            }
                            history.asReversed().forEach{entry->
                                Spacer(Modifier.height(10.dp))
                                Text("${languageLabel(entry.direction.source)} → ${languageLabel(entry.direction.target)}",style=HearthType.small,color=HearthTheme.colors.muted)
                                Text(entry.original,style=HearthType.body,color=HearthTheme.colors.text)
                                if(entry.translation.isNotBlank())Text(entry.translation,style=HearthType.body,color=HearthTheme.colors.textDim)
                            }
                        }
                    },
                    onAnalyzeSelection={range->
                        if(!conversation && !workspace.active && !closing && !importBusy &&
                            controller.languageState.value.subject==com.sal7one.hearth.core.workspace.WorkspaceSubject(original,direction.target)){
                            val chosen=range.text(original.text)
                            controller.selectPassage(range)
                            com.sal7one.hearth.core.workspace.WorkspaceSelection.recommended(chosen)?.let{kind->
                                if(com.sal7one.hearth.core.workspace.WorkspaceSelection.shouldRequest(controller.languageState.value,kind))
                                    tasks.requestLanguageOperation(original,direction.target,kind,resources.inventory)
                            }
                        }
                    },
                    onPanelEdit=::editPanel,automatic=typedAutomatic,
                    speakingSide=workspace.workspaceTask?.takeIf{it.kind==WorkspaceTaskKind.VOICE && workspace.playingAudio}?.direction?.activeSide,
                    recordingSide=workspace.workspaceTask?.takeIf{it.kind==WorkspaceTaskKind.RECOGNITION && workspace.microphone}?.direction?.activeSide,
                    editable=!importBusy && attachment==null && (!workspace.active || workspace.workspaceTask?.kind==WorkspaceTaskKind.TRANSLATION),
                    setup={
                        if(!conversation)HearthButton("Document preferences",{documentPreferences=true},tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=!workspace.active)
                        if(!conversation)WorkspaceLanguageResults(
                            original,direction.target,languageState,
                            enabled=!importBusy && attachment==null && !closing,
                            selectionOptions=selectionOptions,onTranslateSelection={
                                if(selectionDocument==null)documentPreferences=true
                                else{
                                    controller.selectionTranslation(selectionSubject,selectionOptions,selectionAvailability,typedConfig)
                                    if(setupIssue!=null)resourcesFor(direction.activeSide,ModelCapability.TRANSLATION)
                                }
                            },onCancelSelection={controller.cancelSelectionTranslation(selectionOptions)},
                            onOperation={kind->tasks.requestLanguageOperation(original,direction.target,kind,resources.inventory)},
                            onCancel=controller::cancelContentOperation,
                            onResources={capability->resourcesFor(direction.activeSide,capability,bundle=true)},
                            onCorrection={replacement->
                                val range=languageState.passage
                                editPanel(direction.activeSide,if(range==null)replacement else original.text.replaceRange(range.start,range.end,replacement))
                            },onPassage=controller::selectPassage,onClearPassage=controller::clearPassage,
                            onParadigm={lemma,page->tasks.requestParadigm(original,direction.target,lemma,resources.inventory,page)},onCancelParadigm=controller::cancelParadigm,onRead={readPanel(direction.activeSide,it)})
                        if(attachmentWaiting){
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Text("Prepare recognition for ${attachment?.fileName}",modifier=Modifier.weight(1f),style=HearthType.small)
                                HearthButton("Choose model",{resourcesFor(importSide,pendingCapability)},tone=ButtonTone.Ghost)
                                HearthButton("Retry",::recognizeAttachment,tone=ButtonTone.Secondary)
                                HearthButton("Cancel",::clearAttachment,tone=ButtonTone.Ghost)
                            }
                        }
                        val missing=requiredModels
                        if(missing==null)androidx.compose.material3.LinearProgressIndicator()
                        else if(missing.isNotEmpty() && !cloudTranslation){
                            val bytes=resources.bytes(missing)
                            val transfers=missing.mapNotNull{library.transfers[it]}
                            val queued=transfers.count{!it.paused}
                            if(queued>0)Banner("Preparing $queued of ${missing.size} model packages",tone=BannerTone.Neutral)
                            HearthButton("Prepare both languages · ${(bytes+1048575)/1048576} MiB",{
                                scope.launch{
                                    try{withContext(Dispatchers.IO){models.prepareResources(resources,missing)}}
                                    catch(e:kotlinx.coroutines.CancellationException){throw e}
                                    catch(e:Exception){failure(e.message ?: e.toString())}
                                }
                            },tone=ButtonTone.Primary,enabled=!workspace.active&&queued<missing.size)
                        }
                        if(!cloudTranslation){
                            val unsupported=direction.directions.filter{(from,to)->from!=to && !resources.plan.canDownload(from,to,directionPreferences[from to to])}
                            if(unsupported.isNotEmpty())Banner("Unavailable: "+unsupported.joinToString(" · "){(from,to)->"$from → $to"},tone=BannerTone.Warn)
                        }
                    },
                    actions=TranslateActions(
                        onTranslate={submitTranslation()},onSwapLanguages=::swapPanels,
                        onSourceLanguage={choosePanelLanguage(0,it)},onTargetLanguage={choosePanelLanguage(1,it)},
                        onOpenSetup={onModels()},onOpenCaptions={onLive()},
                        onCopy={_,text->runCatching{copyToClipboard(text)}.onFailure{failure(it.message ?: it.toString())}},
                        onSpeak=::speakPanel,onRead=::readPanel,
                        onImport=::importPanel,onCamera=::capturePanel,onLanguageResources={side,code->resourcesFor(side,ModelCapability.TRANSLATION,code)},
                        onFlip={flipped=!flipped},onConversation=onConversation,
                        onReading={onReading()},onOpenVoice={onVoices()},
                        onStop={controller.finishCapture()},onCancel={if(attachmentJob!=null){scope.launch{attachmentJob?.cancelAndJoin();clearAttachment()}}else controller.cancel()},
                        onAutomatic={typedAutomatic=it;saveUi(mapOf("workspace-automatic" to it.toString()))},
                    ),
                )
    },importDialog={
        if(documentPreferences){
            DocumentPreferencesDialog(documentStyle,documentGlossary,onClose={documentPreferences=false},onApply={style,glossary->
                documentStyle=style;documentGlossary=glossary
                saveUi(mapOf("workspace-document-style" to style.name,"workspace-document-glossary" to glossary))
                submittedTask=null;controller.clearTranslation();documentPreferences=false
            })
        }
        resourceSide?.let{side->
            val language=resourceLanguage ?: direction.language(side);val other=direction.language(1-side)
            val scopedPreferences=listOf(language to other,other to language).mapNotNull{(a,b)->preferredModels[modelKey(ModelCapability.TRANSLATION,a,b)]?.let{(a to b) to it}}.toMap()
            WorkspaceLanguageResources(language,other,resources,resourceCapability,preferences=scopedPreferences,onAcceptSyntax=models::acceptSyntaxLicense,
                initialBundle=resourceBundle,acceptedSyntax=models.library.downloads.state.value.acceptedSyntaxLicenses,
                onPrepareBundle={approved,licenses->scope.launch{
                    try{withContext(Dispatchers.IO){
                        licenses.forEach(models::acceptSyntaxLicense)
                        models.prepareLanguage(resources,approved)
                    }}catch(e:CancellationException){throw e}catch(e:Exception){failure(e.message?:e.toString())}
                }},
                onImportResource={model->
                    val extensions=when(model.adapter){"udpipe-1.4"->listOf("udpipe");"llama-instruct-qwen3"->listOf("gguf");else->listOf("gz")}
                    chooseFile(null,"Import "+model.label,extensions)?.let{models.importLanguageResource(model.id,it)}
                },onRemoveResource={id->models.removeLanguageResource(id,controller::exclusiveLanguageResources)},
                onAutomatic={prefer(ModelCapability.TRANSLATION,language,other,"");prefer(ModelCapability.TRANSLATION,other,language,"")
                    submittedTask=null;controller.clearTranslation()},
                onChoose={capability,model->
                    if(capability==ModelCapability.TRANSLATION){
                        val route=requireNotNull(model.translation)
                        if(other in route.outputs(language))prefer(capability,language,other,model.id)
                        if(language in route.outputs(other))prefer(capability,other,language,model.id)
                        submittedTask=null;controller.clearTranslation()
                    }else prefer(capability,language,other,model.id)
                },onPrepare=::prepare,onClose={resourceSide=null;resourceLanguage=null},
                onAdvanced={resourceSide=null;resourceLanguage=null;onVoices()},
                selected={kind->preferredModels[modelKey(kind,language,other)]})
        }
        if (quickOfflineTasks) com.sal7one.hearth.desktop.ui.screens.models.OfflineExtensionsDialog(
            nativeProviders = { com.sal7one.hearth.desktop.features.files.DesktopOfflineProviders.installed(controller,models) },
            initialLanguage=direction.language(importSide),initialFile=attachment,initialKind=attachmentKind,
            initialProvider=attachmentKind?.let{kind->
                val capability=if(kind=="ocr")ModelCapability.TEXT_RECOGNITION else ModelCapability.SPEECH_RECOGNITION
                preferredModels[modelKey(capability,direction.language(importSide))]?.let{if(it=="tesseract")"bundled:tesseract" else "native:$kind:$it"}
            },
            onUseText={text,code->
                if(text.length>PanelInput.MAX_LIMIT)failure("Text exceeds the workspace limit. Save the full result from the file task.")
                else {
                    code?.takeUnless{it.isBlank() || it in setOf("auto","model","und","mul","multilingual")}?.let{choosePanelLanguage(importSide,it)}
                    editPanel(importSide,text);quickOfflineTasks=false;clearAttachment()
                }
            },
        ) { quickOfflineTasks = false;clearAttachment() }

    })
}

private data class ConversationEntry(val direction:WorkspaceDirection,val original:String,val translation:String)
