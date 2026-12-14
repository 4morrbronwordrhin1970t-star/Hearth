package com.sal7one.transiber.platform.android.tasks.translation

import android.content.Context
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.workspace.WorkspaceResourcePlan
import com.sal7one.hearth.core.workspace.WorkspaceSubject
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.common_jni.translation.*
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.transiber.platform.android.registry.UnderstandingModelRegistry
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy
import kotlinx.coroutines.*
import com.sal7one.hearth.core.resources.UnderstandingOutput

/** Existing CPU llama.cpp chat adapter supports EuroLLM's instruction-tuned weights.
 * No translation-only engine is allowed to impersonate an understanding model. */
internal object AndroidUnderstandingTasks {
    /** Scoped to the existing typed workspace, not a global model cache.
     * All calls and release are serialized by its nativeAdmission mutex. */
    class Owner(private val context:Context){
        private data class Key(val spec:TranslationModelSpec,val file:java.io.File,
            val length:Long,val modified:Long)
        private val resident=UnderstandingResident<Key,LocalTranslationSession>(
            open={key->LocalTranslationSession.open(key.file,key.spec,TranslationAcceleration.CPU)},
            cancel=LocalTranslationSession::cancel,close={it.close()},
            acquire={
                LocalWorkGate.awaitIdle()
                currentCoroutineContext().ensureActive()
                LocalWorkGate.acquire("Language understanding")
            })
        suspend fun explain(lookup:LanguageLookup,target:String,selectedId:String):LanguageExplanation = try {
            LocalModelPolicy.requireAllowed(context,"language understanding")
            val selected=withContext(Dispatchers.IO){
                val inventory=ResourceManager.get(context).read().inventory
                WorkspaceResourcePlan(inventory,WorkspaceSubject(lookup.original,target),UnderstandingModelCatalog.qwen.id)
                    .understanding.firstOrNull{it.id==selectedId && inventory.ready(it)}
            }?:error("Prepare an installed understanding model for both languages")
            val key=withContext(Dispatchers.IO){
                val spec=UnderstandingModelCatalog.find(selected.id)?:TranslationCatalog.find(selected.id)
                require(spec.id==UnderstandingModelCatalog.qwen.id || spec.id==UnderstandingModelRegistry.MODEL_ID)
                val file=com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels(
                    java.io.File(context.filesDir,"translation-models")).file(spec)
                check(file.isFile && file.length()==spec.bytes){"Understanding model is missing or changed"}
                Key(spec,file.canonicalFile,file.length(),file.lastModified())
            }
            resident.use(key){session->
                UnderstandingOutput.parse(session.generateUnderstanding(lookup,target),selected.label)
            }
        }catch(failure:Throwable){
            try{resident.release()}catch(cleanup:Throwable){failure.addSuppressed(cleanup)}
            throw failure
        }
        suspend fun release()=resident.release()
    }
}

/** Reuses the same EngineLifecycle abstraction as translation. A single gate
 * lease covers all compatible requests and remains held until native teardown.
 * Its owning controller serializes use/release and releases on other workloads. */
internal class UnderstandingResident<K:Any,E:Any>(
    private val open:suspend (K)->E,
    private val cancel:(E)->Unit,
    private val close:suspend (E)->Unit,
    private val acquire:suspend ()->AutoCloseable,
    private val io:CoroutineDispatcher=Dispatchers.IO,
){
    private var lifecycle:EngineLifecycle<K,E>?=null
    private var lease:AutoCloseable?=null
    suspend fun <R> use(key:K,block:suspend (E)->R):R{
        try{
            val owner=lifecycle?:run{
                lease=acquire()
                EngineLifecycle(open,cancel,close,io).also{lifecycle=it}
            }
            return coroutineScope{
                val work=async(io){owner.use(key,discardOnFailure=false,block=block)}
                try{work.await()}finally{if(!work.isCompleted)owner.cancel()}
            }
        }catch(failure:Throwable){
            try{release()}catch(cleanup:Throwable){failure.addSuppressed(cleanup)}
            throw failure
        }
    }
    suspend fun release()=withContext(io+NonCancellable){
        val owner=lifecycle
        lifecycle=null
        try{owner?.release()}finally{
            val held=lease
            lease=null
            held?.close()
        }
    }
}
