package com.sal7one.transiber.features.workspace

import com.sal7one.transiber.platform.android.tasks.translation.*


import android.content.Context
import com.sal7one.hearth.core.tasks.*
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
) : AutoCloseable {
    constructor(context: Context) : this({it.open(context.applicationContext,true)}, {LocalWorkGate.acquire("Typed translation")},resolve={content,target,preferred,explicit->
        withContext(Dispatchers.IO){com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks.resolveTask(
            context.applicationContext,content.language,target,preferred,explicit=explicit)}
    })
    private val scope=CoroutineScope(SupervisorJob()+dispatcher)
    private data class Request(val text: String,val source: String,val target: String,val route: ConversationTranslatorSnapshot?,val revision: Long,val content:LanguageContent?=null,val preferred:String?=null,val explicit:String?=null,val documentOptions:DocumentTranslationOptions=DocumentTranslationOptions())
    private val queue=TaskInbox.latest<Request>()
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
                if(request.revision!=revision)continue
                var effectiveRoute=request.route
                try {
                    if(reset){release();reset=false}
                    if(request.source==request.target && request.text.isNotBlank()){
                        release()
                        val result=TaskService.execute<Unit>(acquire={request.content ?: LanguageContent("typed-${request.revision}",request.text,request.source,ContentOrigin.TYPED)})
                        if(request.revision==revision)mutable.value=TypedTranslationState(result.text.text)
                        continue
                    }
                    val requestedRoute=(if(request.preferred!=null)
                        checkNotNull(resolve)(checkNotNull(request.content),request.target,request.preferred,request.explicit)
                        else request.route)?.copy(documentOptions=request.documentOptions)
                    effectiveRoute=requestedRoute
                    if(requestedRoute==null){release();continue}
                    if(request.revision!=revision)continue
                    if(route!=requestedRoute) {
                        release()
                        if(requestedRoute.cloud==null)lease=acquire()
                        translator=TranslationTaskOwner({open(requestedRoute)},io)
                        route=requestedRoute
                        if(request.revision!=revision)continue
                    }
                    val engine=checkNotNull(translator)
                    val result=TaskService.execute<Unit>(
                        acquire={request.content ?: LanguageContent("typed-${request.revision}",request.text,request.source,ContentOrigin.TYPED)},
                        target=request.target,
                        translation={content,target->engine.translateContent(content,target,if(requestedRoute.cloud==null)320 else 4000)})
                    if(request.revision==revision)mutable.value=TypedTranslationState(result.text.text, executionInfo=engine.executionInfo)
                }catch(e: CancellationException){if(!scope.isActive)throw e;release()}
                catch(e: Exception){android.util.Log.e("HearthTranslation","Translation failed for ${request.source} → ${request.target}",e);if(request.revision==revision)mutable.value=TypedTranslationState(error=e.message ?: e.toString(),
                    canRetryOnCpu=effectiveRoute?.acceleration.let { it != null && it != TranslationAcceleration.CPU });release()}
                catch(e: LinkageError){android.util.Log.e("HearthTranslation","Native translation failed",e);if(request.revision==revision)mutable.value=TypedTranslationState(error=e.message ?: e.toString(),
                    canRetryOnCpu=effectiveRoute?.acceleration.let { it != null && it != TranslationAcceleration.CPU });release()}
            }
        }finally {release()}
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
        debounce=scope.launch {if(!immediate)delay(500);queue.offer(Request(text,source,target,snapshot,current,content))}
    }
    fun submit(content:LanguageContent,target:String,preferred:String,explicit:String?,immediate:Boolean=false,documentOptions:DocumentTranslationOptions=DocumentTranslationOptions()){
        revision++;debounce?.cancel();val current=revision
        mutable.value=TypedTranslationState(busy=content.text.isNotBlank())
        if(content.text.isBlank()){pause();return}
        if(content.text.length>com.sal7one.hearth.core.workspace.WorkspaceInput.MAX_LIMIT){error(IllegalArgumentException("Text exceeds the workspace maximum"));return}
        debounce=scope.launch{if(!immediate)delay(500)
            queue.offer(Request(content.text,content.language,target,null,current,content,preferred,explicit,documentOptions))
        }
    }
    /** Explicit handoff to capture work: cancel inference and wait for its native lease. */
    suspend fun releaseForCapture() {
        val previous=mutable.value
        pause()
        mutable.value=previous.copy(busy=false)
        try{com.sal7one.transiber.platform.android.runtime.LocalWorkGate.awaitIdle()}catch(e:TimeoutCancellationException){throw IllegalStateException("Translation resources are still releasing; try again.",e)}
    }
    fun error(error: Throwable){pause();mutable.value=TypedTranslationState(error=error.message ?: error.toString())}
    fun clear(){pause()}
    fun invalidateInput(){revision++;debounce?.cancel();mutable.value=TypedTranslationState()}

    fun pause(){
        revision++;debounce?.cancel();reset=true;translator?.cancel()
        mutable.value=TypedTranslationState()
        queue.offer(Request("","","",null,revision))
    }
    private suspend fun release()=withContext(io+NonCancellable) {
        try {translator?.release()}
        catch(e:Exception){android.util.Log.e("HearthTranslation","Model close failed",e)}
        catch(e:LinkageError){android.util.Log.e("HearthTranslation","Native model close failed",e)}
        finally {translator=null;route=null;try{lease?.close()}finally{lease=null}}
    }
    override fun close(){debounce?.cancel();translator?.cancel();queue.cancel();scope.cancel()}
}
