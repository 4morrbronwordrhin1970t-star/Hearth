package com.sal7one.transiber.features.workspace

import com.sal7one.transiber.platform.android.tasks.translation.*


import android.content.Context
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.resources.ResourceInventory
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.common_jni.translation.TranslationTaskOwner
import com.sal7one.common_jni.translation.TranslationAcceleration
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class TypedTranslationState(val output: String="",val busy: Boolean=false,val error: String?=null,
    val executionInfo: String?=null, val canRetryOnCpu: Boolean=false,val progress:Pair<Int,Int>?=null)
/** One resident translator, one latest pending request, and immediate stale-result invalidation. */
internal class TypedTranslationController(
    private val open: (ConversationTranslatorSnapshot) -> CancellableTextTranslator,
    private val acquire: () -> AutoCloseable,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val resolve: (suspend (LanguageContent,String,String,String?)->ConversationTranslatorSnapshot?)?=null,
    private val inventoryUpdates:Flow<ResourceInventory>?=null,
    private val resolveSelection:(suspend (LanguageContent,String,WorkspaceOperationOptions)->ConversationTranslatorSnapshot?)?=null,
    private val prepareEnrichment:(suspend (WorkspaceSubject)->WorkspacePorts)?=null,
    private val releaseUnderstanding:suspend ()->Unit={},
) : AutoCloseable {
    constructor(context: Context,languageWorkspace:Boolean=false) : this(context,languageWorkspace,
        if(languageWorkspace)AndroidUnderstandingTasks.Owner(context.applicationContext)else null)
    private constructor(context:Context,languageWorkspace:Boolean,understanding:AndroidUnderstandingTasks.Owner?) : this({it.open(context.applicationContext,true)}, {LocalWorkGate.acquire("Typed translation")},resolve={content,target,preferred,explicit->
        withContext(Dispatchers.IO){com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks.resolveTask(
            context.applicationContext,content.language,target,preferred,explicit=explicit)}
    },inventoryUpdates=if(languageWorkspace)AndroidWorkspaceAdapters.inventories(context.applicationContext)else null,
        resolveSelection={content,target,options->
            withContext(Dispatchers.IO){
                val model=checkNotNull(options.modelId)
                AndroidTranslationTasks.resolveTask(context.applicationContext,content.language,target,model,
                    providerId=options.providerId.orEmpty(),explicit=model.takeIf{options.providerId==null})
            }
        },
        prepareEnrichment=understanding?.let{owner->{subject->AndroidWorkspaceAdapters.ports(context.applicationContext,subject,owner)}},
        releaseUnderstanding={understanding?.release()})
    private val scope=CoroutineScope(SupervisorJob()+dispatcher)
    private data class Request(val text: String,val source: String,val target: String,val route: ConversationTranslatorSnapshot?,val revision: Long,val content:LanguageContent?=null,val preferred:String?=null,val explicit:String?=null,val documentOptions:DocumentTranslationOptions=DocumentTranslationOptions(),val ticket:WorkspaceTicket?=null)
    private val queue=TaskInbox.latest<Request>()
    private val workspace=LanguageWorkspace()
    val workspaceState=workspace.state
    private var translationTicket:WorkspaceTicket?=null
    private var lastAutomaticLexical:Pair<WorkspaceSubject,Set<String>>?=null
    private val lastEvidenceResources=mutableMapOf<WorkspaceOperationKey,Set<String>>()
    private val enrichmentActive=MutableStateFlow(true)
    private val enrichmentJobs=mutableMapOf<WorkspaceOperationKey,Job>()
    private val enrichmentTickets=mutableMapOf<WorkspaceOperationKey,WorkspaceTicket>()
    private val nativeAdmission=kotlinx.coroutines.sync.Mutex()
    private val mutable=MutableStateFlow(TypedTranslationState())
    val state=mutable.asStateFlow()
    private var revision=0L
    private var debounce: Job?=null
    @Volatile private var translator: TranslationTaskOwner?=null
    private var route: ConversationTranslatorSnapshot?=null
    private var lease: AutoCloseable?=null
    private var reset=false
    private var fullRequestActive=false
    init {
        inventoryUpdates?.let{updates->
            scope.launch{
                combine(workspaceState.map{it.subject}.distinctUntilChanged(),updates.distinctUntilChanged(),enrichmentActive){subject,inventory,active->
                    if(subject!=null && active)WorkspaceResourcePlan(inventory,subject)else null
                }.collect{plan->if(plan!=null)refreshAutomaticOperations(plan)}
            }
        }
        scope.launch {
        try {
            for(request in queue) {
                if(request.revision!=revision){request.ticket?.let(workspace::cancel);continue}
                nativeAdmission.lock()
                fullRequestActive=true
                var effectiveRoute=request.route
                try {
                    if(request.revision!=revision){request.ticket?.let(workspace::cancel);continue}
                    if(reset){release();reset=false}
                    // A pause enqueues a release-only sentinel; it is not a task.
                    if(request.ticket==null)continue
                    if(!workspace.active(request.ticket))continue
                    if(request.source==request.target && request.text.isNotBlank()){
                        release()
                        val result=workspace.execute(checkNotNull(request.ticket),WorkspacePorts())
                        if(request.revision==revision)mutable.value=TypedTranslationState(checkNotNull(result.translation).text)
                        continue
                    }
                    val requestedRoute=(if(request.preferred!=null)
                        checkNotNull(resolve)(checkNotNull(request.content),request.target,request.preferred,request.explicit)
                        else request.route)?.copy(documentOptions=request.documentOptions)
                    effectiveRoute=requestedRoute
                    if(requestedRoute==null){
                        request.ticket?.let{workspace.fail(it,"Translation unavailable")}
                        if(request.revision==revision)mutable.value=TypedTranslationState(error="Translation unavailable")
                        release();continue
                    }
                    if(request.revision!=revision)continue
                    if(route!=requestedRoute) {
                        release()
                        if(requestedRoute.cloud==null){
                            LocalWorkGate.awaitIdle()
                            if(request.revision!=revision || !workspace.active(request.ticket))continue
                            lease=acquire()
                        }
                        translator=TranslationTaskOwner({open(requestedRoute)},io)
                        route=requestedRoute
                        if(request.revision!=revision)continue
                    }
                    val engine=checkNotNull(translator)
                    val result=workspace.execute(checkNotNull(request.ticket),WorkspacePorts(
                        translate={content,target->engine.translateContent(content,target,if(requestedRoute.cloud==null)320 else 4000){done,total->
                            scope.launch{
                                if(request.revision==revision && workspace.active(request.ticket))
                                    mutable.update{it.copy(progress=done to total)}
                            }
                        }}))
                    if(request.revision==revision)mutable.value=TypedTranslationState(checkNotNull(result.translation).text, executionInfo=engine.executionInfo)
                }catch(e: CancellationException){request.ticket?.let(workspace::cancel);if(!scope.isActive)throw e;if(reset || request.revision==revision)release()}
                catch(e: WorkspaceResourceException){
                    request.ticket?.let{workspace.admit(it,e.availability)}
                    if(request.revision==revision)mutable.value=TypedTranslationState()
                    release()
                }
                catch(e: Exception){request.ticket?.let{workspace.fail(it,e.message?:e.toString())};logFailure("Translation failed for ${request.source} → ${request.target}",e);if(request.revision==revision)mutable.value=TypedTranslationState(error=e.message ?: e.toString(),
                    canRetryOnCpu=effectiveRoute?.acceleration.let { it != null && it != TranslationAcceleration.CPU });release()}
                catch(e: LinkageError){request.ticket?.let{workspace.fail(it,e.message?:e.toString())};logFailure("Native translation failed",e);if(request.revision==revision)mutable.value=TypedTranslationState(error=e.message ?: e.toString(),
                    canRetryOnCpu=effectiveRoute?.acceleration.let { it != null && it != TranslationAcceleration.CPU });release()}
                finally{fullRequestActive=false;nativeAdmission.unlock()}
            }
        }finally {withContext(NonCancellable){nativeAdmission.lock();try{release()}finally{nativeAdmission.unlock()}}}
    }}
    // Reporting must never interrupt failure publication or native lease cleanup.
    private fun logFailure(message:String,failure:Throwable){
        try{android.util.Log.e("HearthTranslation",message,failure)}
        catch(logging:RuntimeException){failure.addSuppressed(logging)}
    }

    fun requestSelectionTranslation(options:WorkspaceOperationOptions,availability:WorkspaceAvailability){
        val snapshot=workspaceState.value
        val range=snapshot.passage?:return
        translateRange(snapshot.key(WorkspaceTaskKind.TRANSLATION,range).copy(options=options.frozen()),availability)
    }
    fun cancelSelectionTranslation(options:WorkspaceOperationOptions){
        val snapshot=workspaceState.value
        val range=snapshot.passage?:return
        cancelOperation(snapshot.key(WorkspaceTaskKind.TRANSLATION,range).copy(options=options))
    }
    fun refreshSelectionTranslations(subject:WorkspaceSubject,options:WorkspaceOperationOptions,availability:WorkspaceAvailability){
        val snapshot=workspaceState.value
        if(!enrichmentActive.value || snapshot.subject!=subject)return
        for((key,stage) in snapshot.scopedOperations){
            if(key.kind!=WorkspaceTaskKind.TRANSLATION || key.range==null)continue
            if(key.options!=options){
                if(stage.phase==WorkspacePhase.NEEDS_RESOURCES || stage.phase==WorkspacePhase.RUNNING)cancelOperation(key)
            }else if(stage.phase==WorkspacePhase.NEEDS_RESOURCES && availability.ready)translateRange(key,availability)
        }
    }
    private fun translateRange(key:WorkspaceOperationKey,availability:WorkspaceAvailability){
        if(!enrichmentActive.value || key.contentVersion!=workspaceState.value.contentVersion)return
        cancelOperation(key)
        val ticket=workspace.begin(key)
        if(!workspace.admit(ticket,availability))return
        enrichmentTickets[key]=ticket
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{
                val input=ticket.operationOriginal
                val target=ticket.subject.target
                if(input.language==target){
                    workspace.execute(ticket,WorkspacePorts())
                    return@launch
                }
                val snapshot=checkNotNull(resolveSelection)(input,target,key.options)
                    ?.copy(documentOptions=key.options.document)?:error("Translation unavailable")
                nativeAdmission.lock()
                try{
                    if(!workspace.active(ticket))return@launch
                    release()
                    if(snapshot.cloud==null){LocalWorkGate.awaitIdle();currentCoroutineContext().ensureActive();lease=acquire()}
                    val engine=TranslationTaskOwner({open(snapshot)},io)
                    translator=engine
                    route=snapshot
                    try{
                        coroutineScope{
                            val work=async(io){
                                workspace.execute(ticket,WorkspacePorts(translate={content,to->
                                    engine.translateContent(content,to,if(snapshot.cloud==null)320 else 4000)
                                }))
                            }
                            try{work.await()}finally{if(!work.isCompleted)engine.cancel()}
                        }
                    }finally{release()}
                }finally{nativeAdmission.unlock()}
            }catch(e:CancellationException){workspace.cancel(ticket);throw e}
            catch(e:WorkspaceResourceException){workspace.admit(ticket,e.availability)}
            catch(e:Exception){workspace.fail(ticket,e.message?:e.toString())}
            catch(e:LinkageError){workspace.fail(ticket,e.message?:e.toString())}
            finally{if(enrichmentTickets[key]===ticket){enrichmentTickets.remove(key);enrichmentJobs.remove(key)}}
        }
        enrichmentJobs[key]=job
        job.start()
    }
    fun update(text: String,source: String,target: String,snapshot: ConversationTranslatorSnapshot?,immediate: Boolean=false) {
        update(LanguageContent("typed-${revision+1}",text,source,ContentOrigin.TYPED),target,snapshot,immediate)
    }
    fun update(content:LanguageContent,target:String,snapshot:ConversationTranslatorSnapshot?,immediate:Boolean=false){
        val text=content.text;val source=content.language
        revision++;debounce?.cancel();val current=revision
        mutable.value=TypedTranslationState(busy=text.isNotBlank() && (snapshot!=null || source==target))
        if(text.isBlank() || (snapshot==null && source!=target)){pause();return}
        if(text.length>com.sal7one.hearth.core.workspace.WorkspaceInput.MAX_LIMIT){error(IllegalArgumentException("Text exceeds the workspace maximum"));return}
        bindWorkspace(content,target)
        val ticket=beginTranslation(WorkspaceOperationOptions(
            providerId=snapshot?.cloud?.provider?.id,modelId=snapshot?.localId?.takeIf{it.isNotBlank()}))
        debounce=scope.launch {if(!immediate)delay(500);queue.offer(Request(text,source,target,snapshot,current,content,ticket=ticket))}
    }
    fun submit(content:LanguageContent,target:String,preferred:String,explicit:String?,immediate:Boolean=false,documentOptions:DocumentTranslationOptions=DocumentTranslationOptions()){
        revision++;debounce?.cancel();val current=revision
        mutable.value=TypedTranslationState(busy=content.text.isNotBlank())
        if(content.text.isBlank()){pause();return}
        if(content.text.length>com.sal7one.hearth.core.workspace.WorkspaceInput.MAX_LIMIT){error(IllegalArgumentException("Text exceeds the workspace maximum"));return}
        bindWorkspace(content,target)
        val options=documentOptions.copy(terminology=documentOptions.terminology.toMap())
        val ticket=beginTranslation(WorkspaceOperationOptions(options,preferred,explicit))
        debounce=scope.launch{if(!immediate)delay(500)
            queue.offer(Request(content.text,content.language,target,null,current,content,preferred,explicit,options,ticket))
        }
    }
    fun awaitTranslationResources(content:LanguageContent,target:String,availability:WorkspaceAvailability){
        if(content.text.isBlank() || availability.ready)return
        bindWorkspace(content,target)
        if(workspaceState.value[WorkspaceTaskKind.TRANSLATION]?.preparation==availability)return
        pauseTranslation()
        workspace.admit(beginTranslation(),availability)
    }
    fun cancelPendingTranslation(){workspace.cancelPending(WorkspaceTaskKind.TRANSLATION)}
    /** Stop the full translation only; original content, selection and independent results remain. */
    fun cancelTranslation(){workspace.cancelPending(WorkspaceTaskKind.TRANSLATION);pauseTranslation(cancelAnyResident=false)}
    private fun beginTranslation(options:WorkspaceOperationOptions=WorkspaceOperationOptions()):WorkspaceTicket {
        translationTicket?.let(workspace::cancel)
        return workspace.beginTranslation(options).also{translationTicket=it}
    }
    /** The screen synchronizes editor input and identity-checked restored drafts;
     * all content-operation state belongs to the shared workspace. */
    fun bindWorkspace(content:LanguageContent,target:String,restored:String=""){
        if(workspaceState.value.subject!=WorkspaceSubject(content,target)){
            cancelEnrichment()
            lastEvidenceResources.clear()
            translationTicket?.let(workspace::cancel)
            workspace.bind(content,target)
        }
        workspace.restoreTranslation(content,target,restored)
    }
    private fun cancelEnrichment(preservePending:Boolean=false){
        enrichmentTickets.values.forEach(workspace::cancel)
        enrichmentJobs.values.forEach{it.cancel()}
        enrichmentTickets.clear();enrichmentJobs.clear();lastAutomaticLexical=null
        if(!preservePending)workspace.cancelPendingEnrichment()
    }
    fun cancelOperation(kind:WorkspaceTaskKind)=cancelOperation(workspaceState.value.key(kind))
    private fun cancelOperation(key:WorkspaceOperationKey){
        enrichmentTickets.remove(key)?.let(workspace::cancel)
        enrichmentJobs.remove(key)?.cancel()
        workspace.cancelPending(key)
    }
    fun setEnrichmentActive(active:Boolean){
        if(!active)cancelEnrichment(preservePending=true)
        enrichmentActive.value=active
    }
    private fun refreshAutomaticOperations(plan:WorkspaceResourcePlan){
        if(plan.subject!=workspaceState.value.subject || !enrichmentActive.value)return
        val content=plan.subject.original
        val target=plan.subject.target
        workspace.updateResources(plan.subject,plan)
        val snapshot=workspaceState.value
        val resume=workspace.pendingReadyKeys{plan.availability(it.kind,it.range)}.filter{it.kind!=WorkspaceTaskKind.TRANSLATION}
        val lexicalKey=plan.subject to plan.installedLexical
        val automatic=if(lastAutomaticLexical!=lexicalKey){
            lastAutomaticLexical=lexicalKey
            WorkspaceOperationPolicy.automatic(plan.subject).filter{plan.availability(it).ready}.map{snapshot.key(it,null)}
        }else emptyList()
        lastEvidenceResources.keys.retainAll(snapshot.scopedOperations.keys)
        val refreshEvidence=plan.changedEvidenceKeys(snapshot,lastEvidenceResources)
        for(key in (resume+automatic+refreshEvidence).distinct())
            requestOperation(content,target,key)
    }
    fun selectPassage(passage:WorkspacePassage){
        if(workspaceState.value.passage==passage)return
        workspace.selectPassage(passage)
    }
    fun clearPassage(){workspace.clearSelection()}
    fun cancelParadigm(lemma:String,page:Int=0){
        val key=workspaceState.value.key(WorkspaceTaskKind.MORPHOLOGY)
        cancelOperation(key.copy(options=key.options.copy(inflectionLemma=lemma,inflectionPage=page)))
    }
    fun requestParadigm(content:LanguageContent,target:String,lemma:String,page:Int=0){
        if(!enrichmentActive.value)return
        bindWorkspace(content,target)
        val key=workspaceState.value.key(WorkspaceTaskKind.MORPHOLOGY)
        requestOperation(content,target,key.copy(options=key.options.copy(inflectionLemma=lemma,inflectionPage=page)))
    }
    fun requestOperation(content:LanguageContent,target:String,kind:WorkspaceTaskKind){
        if(!enrichmentActive.value)return
        bindWorkspace(content,target)
        requestOperation(content,target,workspaceState.value.key(kind))
    }
    private fun requestOperation(content:LanguageContent,target:String,key:WorkspaceOperationKey){
        val kind=key.kind
        require(kind in LanguageWorkspace.contentOperations && kind!=WorkspaceTaskKind.TRANSLATION)
        val prepare=checkNotNull(prepareEnrichment){"Language operation adapter unavailable"}
        if(!enrichmentActive.value || workspaceState.value.subject!=WorkspaceSubject(content,target) ||
            key.contentVersion!=workspaceState.value.contentVersion)return
        if(!WorkspaceOperationPolicy.allowed(WorkspaceSubject(content.copy(text=key.range?.text(content.text)?:content.text),target),kind))return
        if(LanguageInputPolicy.classify(content.text)==LanguageInputKind.LONG_TEXT && key.range==null)return
        cancelOperation(key)
        val ticket=workspace.begin(key)
        enrichmentTickets[key]=ticket
        val job=scope.launch(start=CoroutineStart.LAZY){
            try{
                if(kind==WorkspaceTaskKind.LEXICAL_LOOKUP)delay(200)
                val ports=withContext(io){prepare(ticket.subject)}
                val plan=checkNotNull(ports.resources){"Resource plan missing from language adapter"}
                if(!workspace.active(ticket))return@launch
                workspace.updateResources(ticket.subject,plan)
                plan.evidenceResources(kind)?.let{lastEvidenceResources[key]=it}
                if(!workspace.admit(ticket,plan.availability(kind,key.range)))return@launch
                val syntaxReady=kind==WorkspaceTaskKind.TEXT_ANALYSIS && ports.syntax!=null
                suspend fun execute(){withContext(io){workspace.execute(ticket,ports)}}
                // A database lookup is independent. Native tasks wait for the current
                // inference, release its resident weights, then use the existing gate.
                if(kind==WorkspaceTaskKind.LANGUAGE_UNDERSTANDING || kind==WorkspaceTaskKind.SYNTAX || syntaxReady){
                    nativeAdmission.lock()
                    try{
                        if(!workspace.active(ticket))throw CancellationException("Workspace task superseded")
                        if(kind==WorkspaceTaskKind.LANGUAGE_UNDERSTANDING){
                            releaseTranslation()
                            execute()
                        }else{
                            release()
                            LocalWorkGate.awaitIdle()
                            execute()
                        }
                    }finally{nativeAdmission.unlock()}
                }else execute()
            }catch(e:CancellationException){workspace.cancel(ticket);throw e}
            catch(e:WorkspaceResourceException){workspace.admit(ticket,e.availability)}
            catch(e:Exception){workspace.fail(ticket,e.message?:e.toString())}
            catch(e:LinkageError){workspace.fail(ticket,e.message?:e.toString())}
            finally{if(enrichmentTickets[key]===ticket){enrichmentTickets.remove(key);enrichmentJobs.remove(key)}}
        }
        enrichmentJobs[key]=job;job.start()
    }
    /** Explicit handoff to capture work: cancel inference and wait for its native lease. */
    suspend fun releaseForCapture() {
        val previous=mutable.value
        val jobs=enrichmentJobs.values.toList()
        pause()
        mutable.value=previous.copy(busy=false)
        try{
            withTimeout(30_000){
                jobs.joinAll()
                nativeAdmission.lock()
                try{release()}finally{nativeAdmission.unlock()}
                LocalWorkGate.awaitIdle()
            }
        }catch(e:TimeoutCancellationException){throw IllegalStateException("Translation resources are still releasing; try again.",e)}
    }
    fun error(error: Throwable){pauseTranslation();workspace.clear(WorkspaceTaskKind.TRANSLATION);mutable.value=TypedTranslationState(error=error.message ?: error.toString())}
    fun clear(){pauseTranslation();workspace.clear(WorkspaceTaskKind.TRANSLATION)}
    fun invalidateInput(){revision++;debounce?.cancel();translationTicket?.let(workspace::cancel);cancelEnrichment();lastEvidenceResources.clear();workspace.invalidate();mutable.value=TypedTranslationState()}

    fun pause(){cancelEnrichment();workspace.cancelPending(WorkspaceTaskKind.TRANSLATION);pauseTranslation()}
    /** Navigation/downloads and backgrounding release live engines but do not
     * erase completed results or an explicit request awaiting its resources. */
    fun suspendPresentation(){
        setEnrichmentActive(false)
        pauseTranslation()
    }
    private fun pauseTranslation(cancelAnyResident:Boolean=true){
        revision++;debounce?.cancel();translationTicket?.let(workspace::cancel);reset=true
        if(cancelAnyResident || fullRequestActive)translator?.cancel()
        mutable.value=TypedTranslationState()
        queue.offer(Request("","","",null,revision))
    }
    private suspend fun release()=withContext(io+NonCancellable) {
        try{releaseTranslation()}finally{
            try{releaseUnderstanding()}
            catch(e:Exception){logFailure("Understanding model close failed",e)}
            catch(e:LinkageError){logFailure("Understanding native close failed",e)}
        }
    }
    private suspend fun releaseTranslation()=withContext(io+NonCancellable) {
        try {translator?.release()}
        catch(e:Exception){logFailure("Model close failed",e)}
        catch(e:LinkageError){logFailure("Native model close failed",e)}
        finally {translator=null;route=null;try{lease?.close()}finally{lease=null}}
    }
    override fun close(){cancelEnrichment();lastEvidenceResources.clear();workspace.invalidate();debounce?.cancel();translator?.cancel();queue.cancel();scope.cancel()}
}
