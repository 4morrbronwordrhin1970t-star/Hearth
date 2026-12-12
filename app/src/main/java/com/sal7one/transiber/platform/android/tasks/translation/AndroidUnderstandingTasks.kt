package com.sal7one.transiber.platform.android.tasks.translation

import android.content.Context
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.workspace.WorkspaceResourcePlan
import com.sal7one.hearth.core.workspace.WorkspaceSubject
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.common_jni.translation.*
import com.sal7one.transiber.platform.android.registry.TranslationModelRegistry
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy
import kotlinx.coroutines.*
import org.json.JSONObject

/** Existing CPU llama.cpp chat adapter supports EuroLLM's instruction-tuned weights.
 * No translation-only engine is allowed to impersonate an understanding model. */
internal object AndroidUnderstandingTasks {
    const val MODEL_ID="eurollm-17b-q4"
    fun descriptor(model:ModelDescriptor):ModelDescriptor? =
        model.takeIf{it.id==MODEL_ID && it.capability==ModelCapability.TRANSLATION}?.copy(
            capability=ModelCapability.LANGUAGE_UNDERSTANDING,translation=null,adapter="llama-instruct-eurollm")
    fun qwenDescriptor(context:Context):ModelDescriptor {
        val spec=UnderstandingModelCatalog.qwen
        return ModelDescriptor(spec.id,spec.label,ModelCapability.LANGUAGE_UNDERSTANDING,UnderstandingModelCatalog.languages,"llama-instruct-qwen3",setOf(spec.id),
            provenance=ModelProvenance(spec.modelCard,spec.license,spec.revision,listOf(ResourcePin(spec.id,spec.url,spec.bytes,spec.sha256,spec.revision)),
                installation=ModelInstallContract("llama-instruct-qwen3",files=listOf(ModelFileRequirement(spec.id+".gguf",spec.bytes,spec.sha256)))),
            runtimeAvailable=LocalModelPolicy.allowed(context) && android.os.Process.is64Bit() && LocalTranslationSession.qwenUnderstandingAvailable())
    }
    fun qwenFile(context:Context)=com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels(java.io.File(context.filesDir,"translation-models")).file(UnderstandingModelCatalog.qwen)
    suspend fun explain(context:Context,lookup:LanguageLookup,target:String,selectedId:String):LanguageExplanation {
        LocalModelPolicy.requireAllowed(context,"language understanding")
        val prompt=UnderstandingPrompt.create(lookup,target)
        val selected=withContext(Dispatchers.IO){
            val inventory=ResourceManager.get(context).read().inventory
            WorkspaceResourcePlan(inventory,WorkspaceSubject(lookup.original,target),UnderstandingModelCatalog.qwen.id)
                .understanding.firstOrNull{it.id==selectedId && inventory.ready(it)}
        }?:error("Prepare an installed understanding model for both languages")
        val qwen=UnderstandingModelCatalog.find(selected.id)
        val registration=if(qwen==null)checkNotNull(TranslationModelRegistry.find(selected.id))else null
        val lease=LocalWorkGate.acquire("Language understanding")
        val owner=EngineLifecycle<Unit,LocalTranslationSession>(
            {if(qwen!=null)LocalTranslationSession.open(qwenFile(context),qwen) else checkNotNull(registration).open(context,TranslationAcceleration.CPU,"ar") as LocalTranslationSession},
            LocalTranslationSession::cancel,{it.close()})
        try{
            val raw=coroutineScope{
                val work=async(Dispatchers.IO){owner.use(Unit){it.generateUnderstanding(prompt)}}
                try{work.await()}finally{if(!work.isCompleted)owner.cancel()}
            }
            val json=JSONObject(raw.trim())
            fun field(key:String):String {
                val value=json.opt(key)?:return ""
                require(value is String && value.length<=1600){"Invalid explanation field: $key"}
                return value
            }
            return LanguageExplanation(field("meaning"),field("grammar"),field("tone"),field("alternative"),selected.label)
        }finally{try{owner.release()}finally{lease.close()}}
    }
}

