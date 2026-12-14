package com.sal7one.hearth.desktop.features.workspace

import com.sal7one.hearth.desktop.*

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.workspace.WorkspaceTask
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind
import com.sal7one.hearth.core.workspace.WorkspaceOperationKey
import com.sal7one.hearth.core.workspace.WorkspaceOperationOptions
import com.sal7one.hearth.core.workspace.WorkspacePassage
import com.sal7one.hearth.core.workspace.WorkspaceSubject
import com.sal7one.hearth.core.workspace.WorkspaceTicket
import com.sal7one.hearth.core.workspace.LanguageWorkspace
import com.sal7one.hearth.core.tasks.LanguageContent
import com.sal7one.hearth.core.tasks.DocumentTranslationOptions
import com.sal7one.hearth.core.workspace.WorkspacePorts
import com.sal7one.hearth.core.workspace.WorkspaceResourcePlan
import com.sal7one.hearth.core.workspace.WorkspaceOperationPolicy
import com.sal7one.hearth.core.workspace.WorkspaceAvailability
import com.sal7one.hearth.core.workspace.WorkspacePhase
import com.sal7one.hearth.desktop.runtime.AudioCaptureDevice
import com.sal7one.hearth.desktop.runtime.DesktopAudioCapture
import com.sal7one.hearth.desktop.runtime.DesktopAudioPlayback
import com.sal7one.hearth.desktop.runtime.DesktopPcmCapture
import com.sal7one.hearth.desktop.runtime.DesktopSystemAudioCapture
import com.sal7one.hearth.integration.DesktopIntegrationServer
import com.sal7one.hearth.integration.IntegrationReadingService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.nio.file.Files
import java.nio.file.Path

internal data class IntegrationView(val baseUrl: String, val overlayUrl: String)
private data class WorkspaceRequest(val input: WorkspaceInput, val text: String, val audioPath: String, val deviceId: String?, val includeVoice: Boolean = true,val overrideConfig:PipelineConfig?=null,val task:WorkspaceTask?=null,val content:com.sal7one.hearth.core.tasks.LanguageContent?=null,val documentOptions:DocumentTranslationOptions?=null)
internal data class DesktopUiState(
    val snapshot: PipelineSnapshot? = null,
    val starting: Boolean = false,
    val finishing: Boolean = false,
    val cancelling: Boolean = false,
    val playingAudio: Boolean = false,
    val microphone: Boolean = false,
    val systemAudio: Boolean = false,
    val input: WorkspaceInput? = null,
    val sessionConfig: PipelineConfig? = null,
    val workspaceTask: WorkspaceTask? = null,
    val error: String? = null,
    val notice: String? = null,
    val devices: List<AudioCaptureDevice> = emptyList(),
    val integration: IntegrationView? = null,
    val integrationBusy: Boolean = false,
    val importingSetup: Boolean = false,
) {
    val active: Boolean get() = starting || finishing || cancelling || snapshot?.terminal == false
}

/** UI owns one session; cancellation joins the actual shared pipeline, never a fake UI timer. */
internal class DesktopWorkspaceController(
    val pipeline: PipelineService,
    val config: StateFlow<PipelineConfig>,
    val dataDirectory: Path,
    scope: CoroutineScope,
    private val persist: suspend (PipelineConfig) -> Unit,
    private val putSecret: suspend (String, String) -> Unit,
    private val removeSecret: suspend (String) -> Unit,
    private val exportSetup: suspend (Path) -> Unit,
    private val importSetup: suspend (Path) -> Unit,
    private val persistUi: suspend (Map<String, String>) -> Unit = {},
    val capabilities: List<EngineDescriptor> = pipeline.capabilities(),
    private val captureFactory: (WorkspaceInput, String?) -> DesktopPcmCapture = { input, device ->
        when (input) {
            WorkspaceInput.MICROPHONE -> DesktopAudioCapture(device)
            WorkspaceInput.SYSTEM_AUDIO -> DesktopSystemAudioCapture(dataDirectory)
            else -> error("This input is not a live audio source")
        }
    },
    private val readingService: IntegrationReadingService? = null,
    private val integrationOrigins: () -> Set<String> = { emptySet() },
    private val resolveConfig: (PipelineConfig) -> PipelineConfig = { it },
) {
    private val owner = SupervisorJob(scope.coroutineContext[Job])
    private val scope = CoroutineScope(scope.coroutineContext + owner)
    private val mutableState = MutableStateFlow(DesktopUiState())
    val state: StateFlow<DesktopUiState> = mutableState.asStateFlow()
    private val languageWorkspace=LanguageWorkspace()
    val languageState=languageWorkspace.state
    private var translationTicket:WorkspaceTicket?=null
    private val contentJobs=mutableMapOf<WorkspaceOperationKey,Job>()
    private val contentTickets=mutableMapOf<WorkspaceOperationKey,WorkspaceTicket>()
    private val lastEvidenceResources=mutableMapOf<WorkspaceOperationKey,Set<String>>()
    private val contentAdmission=Mutex()
    private val enrichmentAccess=Mutex()
    suspend fun exclusiveLanguageResources(block:suspend ()->Unit)=enrichmentAccess.withLock{block()}
    fun bindContent(content:LanguageContent,target:String){
        if(languageState.value.subject!=WorkspaceSubject(content,target)){
            cancelContentOperations()
            lastEvidenceResources.clear()
            languageWorkspace.bind(content,target)
        }
    }
    fun invalidateContent(){cancelContentOperations();lastEvidenceResources.clear();languageWorkspace.invalidate()}
    private fun cancelContentOperations(){
        contentTickets.values.forEach(languageWorkspace::cancel)
        contentJobs.values.forEach{it.cancel()}
        contentTickets.clear();contentJobs.clear()
    }
    fun cancelContentOperation(kind:WorkspaceTaskKind)=cancelContentOperation(languageState.value.key(kind))
    private fun cancelContentOperation(key:WorkspaceOperationKey){
        contentTickets.remove(key)?.let(languageWorkspace::cancel)
        contentJobs.remove(key)?.cancel()
        languageWorkspace.cancelPending(key)
    }
    /** The platform fills these ports from its verified adapters; fixtures exercise this
     * same admission/execution path without claiming real desktop model support. */
    fun selectPassage(passage:WorkspacePassage){
        if(languageState.value.passage==passage)return
        languageWorkspace.selectPassage(passage)
    }
    fun clearPassage(){languageWorkspace.clearSelection()}
    fun cancelParadigm(lemma:String,page:Int=0){
        val key=languageState.value.key(WorkspaceTaskKind.MORPHOLOGY)
        cancelContentOperation(key.copy(options=key.options.copy(inflectionLemma=lemma,inflectionPage=page)))
    }
    fun requestParadigm(lemma:String,availability:WorkspaceAvailability,ports:WorkspacePorts,page:Int=0):Job?{
        val key=languageState.value.key(WorkspaceTaskKind.MORPHOLOGY)
        return requestContentOperation(key.copy(options=key.options.copy(inflectionLemma=lemma,inflectionPage=page)),availability,ports)
    }
    fun cancelSelectionTranslation(options:WorkspaceOperationOptions){
        val snapshot=languageState.value
        val range=snapshot.passage?:return
        cancelContentOperation(snapshot.key(WorkspaceTaskKind.TRANSLATION,range).copy(options=options))
    }
    fun selectionTranslation(subject:WorkspaceSubject,options:WorkspaceOperationOptions,availability:WorkspaceAvailability,
                             request:PipelineConfig?,resume:Boolean=false){
        val snapshot=languageState.value
        if(snapshot.subject!=subject || !owner.isActive)return
        val keys=if(resume){
            snapshot.scopedOperations.filter{(key,stage)->
                if(key.kind!=WorkspaceTaskKind.TRANSLATION || key.range==null)return@filter false
                if(key.options!=options && stage.phase in setOf(WorkspacePhase.NEEDS_RESOURCES,WorkspacePhase.RUNNING))
                    cancelContentOperation(key)
                key.options==options && stage.phase==WorkspacePhase.NEEDS_RESOURCES && availability.ready
            }.keys
        }else setOf(snapshot.key(WorkspaceTaskKind.TRANSLATION,snapshot.passage?:return).copy(options=options.frozen()))
        for(key in keys){
            requestContentOperation(key,availability,WorkspacePorts(translate={input,target->
                val cfg=resolveConfig(checkNotNull(request).copy(voice=null,speech=null))
                check(cfg.sourceLanguage==input.language && cfg.targetLanguage==target)
                val session=pipeline.start(PipelineRequest(PipelineInput.Text(input.text,input,key.options.document),cfg))
                try{
                    val result=session.state.first{it.terminal}
                    when(result.status){
                        PipelineStatus.COMPLETED->input.translated(result.translatedText,target)
                        PipelineStatus.CANCELLED->throw CancellationException("Selection translation cancelled")
                        else->error(result.error?:"Selection translation failed")
                    }
                }finally{
                    if(!session.state.value.terminal)withContext(NonCancellable){session.cancel()}
                }
            }))
        }
    }
    fun requestContentOperation(kind:WorkspaceTaskKind,availability:WorkspaceAvailability,ports:WorkspacePorts):Job?=
        requestContentOperation(languageState.value.key(kind),availability,ports)
    private fun requestContentOperation(key:WorkspaceOperationKey,availability:WorkspaceAvailability,ports:WorkspacePorts):Job?{
        val kind=key.kind
        require(kind in LanguageWorkspace.contentOperations && (kind!=WorkspaceTaskKind.TRANSLATION || key.range!=null))
        if(!owner.isActive)return null
        val snapshot=languageState.value
        val subject=snapshot.subject ?: return null
        if(key.contentVersion!=snapshot.contentVersion)return null
        val scoped=subject.copy(original=subject.original.copy(text=key.range?.text(subject.original.text)?:subject.original.text))
        if(!WorkspaceOperationPolicy.allowed(scoped,kind))return null
        if(subject.kind==com.sal7one.hearth.core.tasks.LanguageInputKind.LONG_TEXT && key.range==null)return null
        cancelContentOperation(key)
        val ticket=languageWorkspace.begin(key)
        ports.resources?.evidenceResources(kind)?.let{lastEvidenceResources[key]=it}
        if(!languageWorkspace.admit(ticket,availability))return null
        contentTickets[key]=ticket
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{
                enrichmentAccess.withLock {
                    if(kind in setOf(WorkspaceTaskKind.LEXICAL_LOOKUP,WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.SPELLING,WorkspaceTaskKind.MORPHOLOGY) || kind==WorkspaceTaskKind.TEXT_ANALYSIS && ports.syntax==null)
                        languageWorkspace.execute(ticket,ports)
                    else contentAdmission.withLock{languageWorkspace.execute(ticket,ports)}
                }
            }catch(e:CancellationException){languageWorkspace.cancel(ticket);throw e}
            catch(e:Exception){languageWorkspace.fail(ticket,e.message?:e.toString())}
            catch(e:LinkageError){languageWorkspace.fail(ticket,e.message?:e.toString())}
            finally{if(contentTickets[key]===ticket){contentTickets.remove(key);contentJobs.remove(key)}}
        }
        contentJobs[key]=job;job.start();return job
    }
    /** A verified inventory update may resume pending work, or run inexpensive
     * lookup once for a new content/resource identity. No view owns these decisions. */
    fun refreshContentResources(ports:WorkspacePorts){
        val plan=checkNotNull(ports.resources)
        val current=languageState.value
        if(current.subject!=plan.subject)return
        val previous=current.resources
        languageWorkspace.updateResources(plan.subject,plan)
        val resume=languageWorkspace.pendingReadyKeys{plan.availability(it.kind,it.range)}.filter{it.kind!=WorkspaceTaskKind.TRANSLATION}
        val automatic=WorkspaceOperationPolicy.automatic(plan.subject).filter{
            plan.availability(it).ready && previous?.installedLexical!=plan.installedLexical
        }.map{current.key(it,null)}
        lastEvidenceResources.keys.retainAll(current.scopedOperations.keys)
        val evidenceChanged=plan.changedEvidenceKeys(current,lastEvidenceResources)
        for(key in (resume+automatic+evidenceChanged).distinct()){
            requestContentOperation(key,plan.availability(key.kind,key.range),ports)
        }
    }
    fun suspendEnrichment(){
        cancelContentOperations()
        // Keep verified-resource waiters attached to the same document until
        // explicit cancellation, invalidation or owner shutdown.
    }
    fun awaitTranslationResources(content:LanguageContent,target:String,availability:WorkspaceAvailability){
        if(content.text.isBlank() || availability.ready)return
        bindContent(content,target)
        if(languageState.value[WorkspaceTaskKind.TRANSLATION]?.preparation==availability)return
        languageWorkspace.admit(languageWorkspace.begin(WorkspaceTaskKind.TRANSLATION),availability)
    }
    fun clearTranslation(){languageWorkspace.clear(WorkspaceTaskKind.TRANSLATION)}
    private var session: PipelineSession? = null
    private var startJob: Job? = null
    private var observation: Job? = null
    private var capture: DesktopPcmCapture? = null
    private val playback = DesktopAudioPlayback()
    private var playbackJob: Job? = null
    private var server: DesktopIntegrationServer? = null
    private var externalObservation: AutoCloseable? = null
    private val configWrites = Mutex()
    private val integrationWrites = Mutex()
    private val playbackWrites = Mutex()
    private var retryRequest: WorkspaceRequest? = null
    private var startFailed = false

    fun refreshDevices() = action {
        val devices = withContext(Dispatchers.IO) { DesktopAudioCapture.devices() }
        mutableState.update { it.copy(devices = devices) }
    }

    fun save(config: PipelineConfig) = action {
        configWrites.withLock { persist(config) }
        mutableState.update { it.copy(notice = "Pipeline settings saved") }
    }

    fun updateConfig(change: (PipelineConfig) -> PipelineConfig) = action {
        configWrites.withLock { persist(change(config.value)) }
    }

    fun saveUi(values: Map<String, String>) = action { persistUi(values) }

    fun saveCredential(id: String, secret: String, onSaved: () -> Unit = {}) = action {
        require(id.isNotBlank()) { "Choose a credential reference before saving a key" }
        require(secret.isNotBlank()) { "Enter the provider key" }
        putSecret(id, secret)
        onSaved()
        mutableState.update { it.copy(notice = "Credential saved separately from pipeline settings") }
    }

    fun forgetCredential(id: String) = action {
        require(id.isNotBlank()) { "No credential reference is configured" }
        removeSecret(id)
        mutableState.update { it.copy(notice = "Credential removed") }
    }

    fun start(input: WorkspaceInput, text: String, audioPath: String, deviceId: String?, includeVoice: Boolean = true, overrideConfig:PipelineConfig?=null, task:WorkspaceTask?=null, content:com.sal7one.hearth.core.tasks.LanguageContent?=null,documentOptions:DocumentTranslationOptions?=null) {
        if (!owner.isActive) return
        if (state.value.importingSetup) { showError("Wait for setup verification to finish"); return }
        if (state.value.active) { showError("Finish or cancel the current session first"); return }
        val document=documentOptions?.let{it.copy(terminology=it.terminology.toMap())}
        retryRequest = WorkspaceRequest(input, text, audioPath, deviceId, includeVoice,overrideConfig,task,content,document)
        val requestConfig = try { val selected=overrideConfig ?: config.value; resolveConfig(if (input == WorkspaceInput.TEXT && !includeVoice) selected.copy(voice = null) else selected) } catch (e: Exception) { showError(e.message ?: e.toString()); return }
        val ticket=if(task?.kind==WorkspaceTaskKind.TRANSLATION && content!=null){
            if(languageState.value.subject!=WorkspaceSubject(content,task.direction.target)){
                showError("Workspace content changed");return
            }
            val selection=requestConfig.translation
            languageWorkspace.beginTranslation(WorkspaceOperationOptions(document?:DocumentTranslationOptions(),
                selection?.engineId,selection?.modelId?.takeIf{it.isNotBlank()})).also{translationTicket=it}
        }else null
        startFailed = false
        val oldObservation=observation
        oldObservation?.cancel(); observation=null
        mutableState.update { it.copy(starting = true, error = null, notice = null, finishing = false, cancelling = false,
            microphone = false, systemAudio = false, input = input, sessionConfig = requestConfig,workspaceTask=task,snapshot=null) }
        startJob = scope.launch {
            try {
                // A terminal collector can still be releasing capture. Join before opening a new input.
                oldObservation?.cancelAndJoin()
                val requestInput = when (input) {
                    WorkspaceInput.TEXT -> {
                        require(text.isNotBlank()) { "Enter some text first" }
                        PipelineInput.Text(text,content,document)
                    }
                    WorkspaceInput.AUDIO_FILE -> {
                        require(audioPath.isNotBlank()) { "Choose an audio or video file first" }
                        val path = Path.of(audioPath)
                        require(withContext(Dispatchers.IO) { Files.isRegularFile(path) }) { "Audio file does not exist: $audioPath" }
                        PipelineInput.AudioFile(path.toAbsolutePath().toString())
                    }
                    WorkspaceInput.MICROPHONE, WorkspaceInput.SYSTEM_AUDIO -> {
                        val opened = captureFactory(input, deviceId)
                        capture = opened
                        PipelineInput.AudioStream(opened.start())
                    }
                }
                suspend fun launchPipeline():PipelineSession {
                    val next = pipeline.start(PipelineRequest(requestInput, requestConfig))
                    observation?.cancel()
                    session = next
                    mutableState.update { it.copy(starting = false, snapshot = next.state.value, microphone = input == WorkspaceInput.MICROPHONE,
                        systemAudio = input == WorkspaceInput.SYSTEM_AUDIO, input = input) }
                    observation = scope.launch {
                        val ownedCapture=capture
                        next.state.collect { snapshot ->
                            if(session!==next)return@collect
                            if (snapshot.terminal) {
                                // Release the specific input, never a later session's capture.
                                ownedCapture?.cancel()
                                if(capture===ownedCapture)capture=null
                            }
                            mutableState.update { it.copy(snapshot=snapshot,
                                finishing=if(snapshot.terminal)false else it.finishing,
                                microphone=if(snapshot.terminal)false else it.microphone,
                                systemAudio=if(snapshot.terminal)false else it.systemAudio) }
                        }
                    }
                    // The real session stays visible/cancellable even if an optional OBS observer fails.
                    try {
                        integrationWrites.withLock {
                            externalObservation?.close(); externalObservation = null
                            externalObservation = server?.observe(next)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { showError("Caption integration: ${e.message ?: e}") }
                    return next
                }
                if(ticket==null)launchPipeline()
                else contentAdmission.withLock{
                    if(!languageWorkspace.active(ticket))throw CancellationException("Workspace task superseded")
                    suspend fun translatedResult(next:PipelineSession):PipelineSnapshot {
                        val terminal=next.state.first{it.terminal}
                        when(terminal.status){
                            PipelineStatus.COMPLETED->return terminal
                            PipelineStatus.CANCELLED->throw CancellationException("Translation cancelled")
                            PipelineStatus.FAILED->error(terminal.error?:"Translation failed")
                            else->error("Non-terminal translation result")
                        }
                    }
                    val original=ticket.subject.original
                    val target=ticket.subject.target
                    if(original.language==target){
                        // Keep the existing identity pipeline for history/OBS status.
                        // TaskService still bypasses all translation engines.
                        translatedResult(launchPipeline())
                        languageWorkspace.execute(ticket,WorkspacePorts())
                    }else languageWorkspace.execute(ticket,WorkspacePorts(
                        translate={value,to->
                            val terminal=translatedResult(launchPipeline())
                            value.translated(terminal.translatedText,to)
                        }
                    ))
                }
            } catch (e: CancellationException) { ticket?.let(languageWorkspace::cancel);throw e }
            catch (e: Exception) {
                ticket?.let{languageWorkspace.fail(it,e.message?:e.toString())}
                startFailed = true
                capture?.cancel(); capture = null
                mutableState.update { it.copy(starting = false, microphone = false, systemAudio = false, error = e.message ?: e.toString()) }
            }
        }
    }

    /** Explicitly resend the original input using the currently repaired configuration. */
    fun retry() {
        if (!owner.isActive) return
        if (state.value.active) { showError("Finish or cancel the current session first"); return }
        val request = retryRequest
        if (request == null || (!startFailed && state.value.snapshot?.status != PipelineStatus.FAILED)) {
            clearNotice()
            return
        }
        // start constructs a fresh capture/flow for microphones; never reuse a consumed stream.
        start(request.input, request.text, request.audioPath, request.deviceId, request.includeVoice,request.overrideConfig,request.task,request.content,request.documentOptions)
    }

    fun finishCapture() = action {
        val capture = capture ?: error("No live audio recording is active")
        mutableState.update { it.copy(finishing = true) }
        try { capture.finish() }
        catch (e: Exception) {
            mutableState.update { it.copy(finishing = false) }
            throw e
        }
    }
    fun finishMicrophone() = finishCapture()

    fun cancel() = action {
        translationTicket?.let(languageWorkspace::cancel)
        mutableState.update { it.copy(cancelling = true) }
        try {
            startJob?.cancelAndJoin()
            capture?.cancel()
            playback.cancel()
            session?.cancel()
        } finally {
            capture = null
            mutableState.update { it.copy(starting = false, cancelling = false, finishing = false, microphone = false, systemAudio = false) }
        }
    }

    fun play(audio: GeneratedAudio) {
        playbackJob?.cancel()
        playback.cancel()
        playbackJob = action {
            // Hold ownership until the previous caller's joined native/audio cleanup has completed.
            playbackWrites.withLock {
                mutableState.update { it.copy(playingAudio = true) }
                try { playback.play(audio.path) }
                finally { mutableState.update { it.copy(playingAudio = false) } }
            }
        }
    }

    fun stopPlayback() { playback.cancel(); playbackJob?.cancel() }

    fun startIntegration() = action {
        integrationWrites.withLock {
            if (server != null) return@withLock
            mutableState.update { it.copy(integrationBusy = true) }
            try {
                // Assign inside IO: cancellation at the dispatcher handoff must not lose a bound server.
                withContext(Dispatchers.IO) {
                    server = DesktopIntegrationServer(pipeline, { config.value }, dataDirectory,
                        reading = readingService, extensionOrigins = integrationOrigins()).start()
                }
                val next = checkNotNull(server)
                externalObservation = session?.let(next::observe)
                mutableState.update { it.copy(integration = IntegrationView(next.baseUrl, next.overlayUrl)) }
            } catch (e: Exception) {
                try { closeIntegration() }
                catch (cleanup: Exception) { e.addSuppressed(cleanup) }
                throw e
            } finally { mutableState.update { it.copy(integrationBusy = false) } }
        }
    }

    fun stopIntegration() = action {
        integrationWrites.withLock {
            mutableState.update { it.copy(integrationBusy = true) }
            try {
                closeIntegration()
            } finally { mutableState.update { it.copy(integrationBusy = false) } }
        }
    }

    fun copyApiToken(copy: (String) -> Unit) = action {
        val running = server ?: error("Start the local integration first")
        copy(running.apiToken)
        mutableState.update { it.copy(notice = "API token copied. Keep it private; it can start and cancel requests.") }
    }

    fun saveBrowserExtensionOrigin(origin: String) = action {
        val value = origin.trim()
        require(value.isEmpty() || DesktopIntegrationServer.validExtensionOrigin(value)) {
            "Enter an exact chrome-extension://ID or moz-extension://UUID origin from the Hearth extension"
        }
        integrationWrites.withLock {
            // A running server has an immutable allowlist. Close it before publishing trust changes.
            closeIntegration()
            persistUi(mapOf("browser-extension-origin" to value))
            mutableState.update { it.copy(notice = "Browser access saved. Start the local integration and reconnect the extension.") }
        }
    }

    private suspend fun closeIntegration() = withContext(NonCancellable) {
        try {
            try { externalObservation?.close() }
            finally { withContext(Dispatchers.IO) { server?.close() } }
        } finally {
            // Publish closure inside NonCancellable too: dispatcher return cancellation
            // must not strand a revoked server as a running UI entry.
            externalObservation = null
            server = null
            mutableState.update { it.copy(integration = null) }
        }
    }

    fun exportSetup(path: Path) = action { exportSetup.invoke(path); mutableState.update { it.copy(notice = "Setup exported without provider keys") } }
    fun importSetup(path: Path) = action {
        check(!state.value.importingSetup) { "A setup import is already in progress" }
        mutableState.update { it.copy(importingSetup = true) }
        try {
            configWrites.withLock { importSetup.invoke(path) }
            mutableState.update { it.copy(notice = "Setup imported. Missing models and provider credentials still need configuration.") }
        } finally { mutableState.update { it.copy(importingSetup = false) } }
    }
    fun exportTranscript(path: Path, translated: Boolean) = action {
        val text = finalTranscript(state.value.snapshot, translated)
        require(text.isNotBlank()) { "There is no completed ${if (translated) "translation" else "transcript"} to export" }
        withContext(Dispatchers.IO) { Files.writeString(path, text) }
        mutableState.update { it.copy(notice = "Saved ${path.fileName}") }
    }

    fun showError(message: String) { mutableState.update { it.copy(error = message) } }
    fun clearNotice() { mutableState.update { it.copy(error = null, notice = null) } }

    suspend fun close() {
        cancelContentOperations()
        languageWorkspace.invalidate()
        owner.cancelAndJoin()
        retryRequest = null
        // Every resource gets its cleanup attempt, including after a transport/native close fails.
        withContext(NonCancellable) {
            var failure: Exception? = null
            suspend fun release(block: suspend () -> Unit) {
                try { block() }
                catch (e: Exception) {
                    if (failure == null) failure = e else failure!!.addSuppressed(e)
                }
            }
            release { capture?.cancel(); capture = null }
            release { playback.cancel() }
            release { session?.cancel() }
            release { closeIntegration() }
            release { playback.close() }
            failure?.let { throw it }
        }
    }

    private fun action(block: suspend () -> Unit): Job = scope.launch {
        try { mutableState.update { it.copy(error = null, notice = null) }; block() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { mutableState.update { it.copy(error = e.message ?: e.toString()) } }
    }
}
