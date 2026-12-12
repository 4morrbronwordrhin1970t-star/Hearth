package com.sal7one.transiber.features.workspace

import com.sal7one.transiber.platform.android.tasks.translation.*


import android.content.Context
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.transiber.platform.android.tasks.translation.AndroidUnderstandingTasks
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.common_jni.translation.TranslationTaskOwner
import com.sal7one.common_jni.translation.TranslationAcceleration
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class TypedTranslationState(val output: String="",val busy: Boolean=false,val error: String?=null,
    val executionInfo: String?=null, val canRetryOnCpu: Boolean=false)
/** One resident translator, one latest pending request, and immediate stale-result invalidation. */
internal class TypedTranslationController(
    private val open: (ConversationTranslatorSnapshot) -> CancellableTextTranslator,
    private val acquire: () -> AutoCloseable,
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val resolve: (suspend (LanguageContent,String,String,String?)->ConversationTranslatorSnapshot?)?=null,
    private val context:Context?=null,
) : AutoCloseable {
    constructor(context: Context) : this({it.open(context.applicationContext,true)}, {LocalWorkGate.acquire("Typed translation")},resolve={content,target,preferred,explicit->
        withContext(Dispatchers.IO){com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks.resolveTask(
            context.applicationContext,content.language,target,preferred,explicit=explicit)}
    },context=context.applicationContext)
    private val scope=CoroutineScope(SupervisorJob()+dispatcher)
    private data class Request(val text: String,val source: String,val target: String,val route: ConversationTranslatorSnapshot?,val revision: Long,val content:LanguageContent?=null,val preferred:String?=null,val explicit:String?=null,val documentOptions:DocumentTranslationOptions=DocumentTranslationOptions(),val ticket:WorkspaceTicket?=null)
    private val queue=TaskInbox.latest<Request>()
    private val workspace=LanguageWorkspace()
    val workspaceState=workspace.state
    private var translationTicket:WorkspaceTicket?=null
    private val enrichmentJobs=mutableMapOf<WorkspaceTaskKind,Job>()
    private val enrichmentTickets=mutableMapOf<WorkspaceTaskKind,WorkspaceTicket>()
    private val nativeAdmission=kotlinx.coroutines.sync.Mutex()
    private val mutable=MutableStateFlow(TypedTranslationState())
    val state=mutable.asStateFlow()
    private var revision=0L
    private var debounce: Job?=null
    @Volatile private var translator: TranslationTaskOwner?=null
    private var route: ConversationTranslatorSnapshot?=null
    private var lease: AutoCloseable?=null
    private var reset=false
    init {scope.launch {
        try {
            for(request in queue) {
                if(request.revision!=revision){request.ticket?.let(workspace::cancel);continue}
                nativeAdmission.lock()
                var effectiveRoute=request.route
                try {
                    if(request.revision!=revision){request.ticket?.let(workspace::cancel);continue}
                    if(reset){release();reset=false}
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
                    if(requestedRoute==null){request.ticket?.let{workspace.fail(it,"Translation unavailable")};release();continue}
                    if(request.revision!=revision)continue
                    if(route!=requestedRoute) {
                        release()
                        if(requestedRoute.cloud==null){LocalWorkGate.awaitIdle();lease=acquire()}
                        translator=TranslationTaskOwner({open(requestedRoute)},io)
                        route=requestedRoute
                        if(request.revision!=revision)continue
                    }
                    val engine=checkNotNull(translator)
                    val result=workspace.execute(checkNotNull(request.ticket),WorkspacePorts(
                        translate={content,target->engine.translateContent(content,target,if(requestedRoute.cloud==null)320 else 4000)}))
                    if(request.revision==revision)mutable.value=TypedTranslationState(checkNotNull(result.translation).text, executionInfo=engine.executionInfo)
                }catch(e: CancellationException){request.ticket?.let(workspace::cancel);if(!scope.isActive)throw e;if(reset || request.revision==revision)release()}
                catch(e: Exception){request.ticket?.let{workspace.fail(it,e.message?:e.toString())};android.util.Log.e("HearthTranslation","Translation failed for ${request.source} → ${request.target}",e);if(request.revision==revision)mutable.value=TypedTranslationState(error=e.message ?: e.toString(),
                    canRetryOnCpu=effectiveRoute?.acceleration.let { it != null && it != TranslationAcceleration.CPU });release()}
                catch(e: LinkageError){request.ticket?.let{workspace.fail(it,e.message?:e.toString())};android.util.Log.e("HearthTranslation","Native translation failed",e);if(request.revision==revision)mutable.value=TypedTranslationState(error=e.message ?: e.toString(),
                    canRetryOnCpu=effectiveRoute?.acceleration.let { it != null && it != TranslationAcceleration.CPU });release()}
                finally{nativeAdmission.unlock()}
            }
        }finally {withContext(NonCancellable){nativeAdmission.lock();try{release()}finally{nativeAdmission.unlock()}}}
    }}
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
        val ticket=beginTranslation()
        debounce=scope.launch {if(!immediate)delay(500);queue.offer(Request(text,source,target,snapshot,current,content,ticket=ticket))}
    }
    fun submit(content:LanguageContent,target:String,preferred:String,explicit:String?,immediate:Boolean=false,documentOptions:DocumentTranslationOptions=DocumentTranslationOptions()){
        revision++;debounce?.cancel();val current=revision
        mutable.value=TypedTranslationState(busy=content.text.isNotBlank())
        if(content.text.isBlank()){pause();return}
        if(content.text.length>com.sal7one.hearth.core.workspace.WorkspaceInput.MAX_LIMIT){error(IllegalArgumentException("Text exceeds the workspace maximum"));return}
        bindWorkspace(content,target)
        val ticket=beginTranslation()
        debounce=scope.launch{if(!immediate)delay(500)
            queue.offer(Request(content.text,content.language,target,null,current,content,preferred,explicit,documentOptions,ticket))
        }
    }
    private fun beginTranslation():WorkspaceTicket {
        translationTicket?.let(workspace::cancel)
        return workspace.begin(WorkspaceTaskKind.TRANSLATION).also{translationTicket=it}
    }
    /** The screen synchronizes editor input and identity-checked restored drafts;
     * all content-operation state belongs to the shared workspace. */
    fun bindWorkspace(content:LanguageContent,target:String,restored:String=""){
        if(workspaceState.value.subject!=WorkspaceSubject(content,target)){
            cancelEnrichment()
            translationTicket?.let(workspace::cancel)
            workspace.bind(content,target)
        }
        workspace.restoreTranslation(content,target,restored)
    }
    private fun cancelEnrichment(){
        enrichmentTickets.values.forEach(workspace::cancel)
        enrichmentJobs.values.forEach{it.cancel()}
        enrichmentTickets.clear();enrichmentJobs.clear()
    }
    fun cancelOperation(kind:WorkspaceTaskKind){
        enrichmentTickets.remove(kind)?.let(workspace::cancel)
        enrichmentJobs.remove(kind)?.cancel()
    }
    fun refreshAutomaticOperations(content:LanguageContent,target:String,lexiconReady:Boolean){
        bindWorkspace(content,target)
        if(lexiconReady && WorkspaceTaskKind.LEXICAL_LOOKUP in WorkspaceOperationPolicy.automatic(WorkspaceSubject(content,target)))
            requestOperation(content,target,WorkspaceTaskKind.LEXICAL_LOOKUP)
    }
    fun requestOperation(content:LanguageContent,target:String,kind:WorkspaceTaskKind){
        require(kind in LanguageWorkspace.contentOperations && kind!=WorkspaceTaskKind.TRANSLATION)
        if(!WorkspaceOperationPolicy.allowed(WorkspaceSubject(content,target),kind))return
        val app=checkNotNull(context){"Language operation adapter unavailable"}
        bindWorkspace(content,target)
        cancelOperation(kind)
        val ticket=workspace.begin(kind)
        enrichmentTickets[kind]=ticket
        enrichmentJobs[kind]=scope.launch{
            try{
                if(kind==WorkspaceTaskKind.LEXICAL_LOOKUP)delay(200)
                val manager=ResourceManager.get(app)
                val syntaxReady=kind==WorkspaceTaskKind.TEXT_ANALYSIS && withContext(io){
                    val router=com.sal7one.hearth.core.routing.CapabilityRouter(manager.read().inventory)
                    router.installed(ModelCapability.TEXT_ANALYSIS,content.language).any{it.adapter=="udpipe-1.4"}
                }
                suspend fun execute(){
                    withContext(io){
                        workspace.execute(ticket,WorkspacePorts(
                            openLexicon={language->manager.openLexicon(language)},
                            syntax=if(syntaxReady){value->manager.analyzeSyntax(value)}else null,
                            explain={evidence->AndroidUnderstandingTasks.explain(app,evidence,target)}
                        ))
                    }
                }
                // A database lookup is independent. Native tasks wait for the current
                // inference, release its resident weights, then use the existing gate.
                if(kind==WorkspaceTaskKind.LANGUAGE_UNDERSTANDING || syntaxReady){
                    nativeAdmission.lock()
                    try{
                        if(!workspace.active(ticket))throw CancellationException("Workspace task superseded")
                        release()
                        LocalWorkGate.awaitIdle()
                        execute()
                    }finally{nativeAdmission.unlock()}
                }else execute()
            }catch(e:CancellationException){workspace.cancel(ticket);throw e}
            catch(e:Exception){workspace.fail(ticket,e.message?:e.toString())}
            catch(e:LinkageError){workspace.fail(ticket,e.message?:e.toString())}
            finally{if(enrichmentTickets[kind]===ticket){enrichmentTickets.remove(kind);enrichmentJobs.remove(kind)}}
        }
    }
    /** Explicit handoff to capture work: cancel inference and wait for its native lease. */
    suspend fun releaseForCapture() {
        val previous=mutable.value
        pause()
        mutable.value=previous.copy(busy=false)
        try{com.sal7one.transiber.platform.android.runtime.LocalWorkGate.awaitIdle()}catch(e:TimeoutCancellationException){throw IllegalStateException("Translation resources are still releasing; try again.",e)}
    }
    fun error(error: Throwable){pauseTranslation();workspace.clear(WorkspaceTaskKind.TRANSLATION);mutable.value=TypedTranslationState(error=error.message ?: error.toString())}
    fun clear(){pauseTranslation();workspace.clear(WorkspaceTaskKind.TRANSLATION)}
    fun invalidateInput(){revision++;debounce?.cancel();translationTicket?.let(workspace::cancel);cancelEnrichment();workspace.invalidate();mutable.value=TypedTranslationState()}

    fun pause(){cancelEnrichment();pauseTranslation()}
    private fun pauseTranslation(){
        revision++;debounce?.cancel();translationTicket?.let(workspace::cancel);reset=true;translator?.cancel()
        mutable.value=TypedTranslationState()
        queue.offer(Request("","","",null,revision))
    }
    private suspend fun release()=withContext(io+NonCancellable) {
        try {translator?.release()}
        catch(e:Exception){android.util.Log.e("HearthTranslation","Model close failed",e)}
        catch(e:LinkageError){android.util.Log.e("HearthTranslation","Native model close failed",e)}
        finally {translator=null;route=null;try{lease?.close()}finally{lease=null}}
    }
    override fun close(){cancelEnrichment();workspace.invalidate();debounce?.cancel();translator?.cancel();queue.cancel();scope.cancel()}
}
