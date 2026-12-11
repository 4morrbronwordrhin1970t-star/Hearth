package com.sal7one.transiber.platform.android.registry.recognition

import android.content.Context
import com.sal7one.transiber.platform.android.storage.UserPreferences
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModels
import com.sal7one.transiber.platform.android.resources.recognition.SpeechAbiPolicy
import com.sal7one.transiber.platform.android.resources.recognition.captionEngine
import com.sal7one.transiber.features.captions.CaptionLanguages
import com.sal7one.transiber.platform.android.registry.ModelEngineType
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy
import java.io.File

/** A language-specific preference, then a compatible installed model. Never changes live-caption settings. */
internal object WorkspaceSpeechRoutes {
    private fun key(language:String)=com.sal7one.hearth.core.workspace.workspaceModelKey("SPEECH_RECOGNITION",language)
    fun selected(context:Context,language:String):String? =
        UserPreferences.store(context,"typed-translation").let{prefs->
            if(prefs.contains(key(language)))prefs.getString(key(language),null)?.takeIf{it.isNotBlank()}
            else prefs.getString("workspace-speech-"+java.util.Locale.forLanguageTag(language).toLanguageTag().lowercase(java.util.Locale.ROOT),null)
        }
    fun select(context:Context,language:String,modelId:String?,snapshot:ResourceManager.Snapshot?=null) {
        if(modelId!=null){
            val inventory=(snapshot?:ResourceManager.get(context).read()).inventory
            require(inventory.registry.supporting(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION,language).any{it.id==modelId && it.runtimeAvailable})
        }
        UserPreferences.store(context,"typed-translation").edit().putString(key(language),modelId.orEmpty()).apply()
    }
    fun resolve(context:Context,language:String,base:CaptionOverlayConfig,snapshot:ResourceManager.Snapshot):CaptionOverlayConfig? {
        val selected=selected(context,language)
        val mode=CloudConfigStore.sttMode(context)
        if(selected==null && base.engine==CaptionEngineChoice.CLOUD && ByokPolicy.FEATURE_BYOK &&
            language in CaptionLanguages.source(base,mode,captionLanguageModel(context,base)).codes)
            return base.copy(streamLanguage=language)
        return resolveLocalModel(context,language,base,snapshot)?.let{model->
            snapshot.speechBindings[model.id]?.let{base.copy(engine=it.engine,modelId=it.installedId,streamLanguage=language)}
        }
    }
    /** Continuous capture uses its own saved engine/model, but the same verified model
     * registry as a microphone turn. A blank model permits auto within that engine only. */
    fun resolveContinuous(context:Context,config:CaptionOverlayConfig,snapshot:ResourceManager.Snapshot):CaptionOverlayConfig? {
        if(config.effectiveEngine==CaptionEngineChoice.CLOUD)return config.takeIf{ByokPolicy.FEATURE_BYOK}
        if(!LocalModelPolicy.allowed(context))return null
        val requested=com.sal7one.common_jni.speech.SpeechLanguage.normalize(config.streamLanguage)
        val capability=com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION
        val models=snapshot.inventory.installedModels(capability).filter{model->
            model.runtimeAvailable && snapshot.speechBindings[model.id]?.let{binding->
                binding.engine==config.effectiveEngine &&
                    (config.modelId.isBlank() || config.modelId==binding.installedId || config.modelId==model.id)
            }==true
        }
        // Automatic language evidence is supplied by the recognizer. For a selected
        // concrete language, never admit an incompatible installed package.
        val language=requested.takeUnless{it in setOf("auto","model","und","mul","")}
        val scoped=snapshot.inventory.copy(installed=models.map{it.capability to it.id}.toSet())
        val ranked=compareBy<com.sal7one.hearth.core.registry.ModelDescriptor>{it.id!=config.modelId}
            .thenBy{SpeechArtifactCatalog.find(it.id)?.advanced==true}
            .thenBy{SpeechArtifactCatalog.find(it.id)?.bytes ?: Long.MAX_VALUE}.thenBy{it.id}
        val chosen=if(language==null || models.size==1 && models.single().languages.size==1 && config.modelId.isNotBlank())models.minWithOrNull(ranked) else
            com.sal7one.hearth.core.routing.CapabilityRouter(scoped).resolve(capability,language,rank=ranked)
        val binding=chosen?.let{snapshot.speechBindings[it.id]} ?: return null
        return config.copy(modelId=binding.installedId)
    }
    fun resolveLocalModel(context:Context,language:String,base:CaptionOverlayConfig,snapshot:ResourceManager.Snapshot):com.sal7one.hearth.core.registry.ModelDescriptor? {
        if(!LocalModelPolicy.allowed(context))return null
        val router=com.sal7one.hearth.core.routing.CapabilityRouter(snapshot.inventory)
        val capability=com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION
        val rank=compareBy<com.sal7one.hearth.core.registry.ModelDescriptor>{
            snapshot.speechBindings[it.id]?.installedId!=base.modelId
        }.thenBy{SpeechArtifactCatalog.find(it.id)?.advanced==true}
         .thenBy{snapshot.speechBindings[it.id]?.engine!=base.engine}
         .thenBy{SpeechArtifactCatalog.find(it.id)?.bytes ?: Long.MAX_VALUE}
         .thenBy{it.id}
        return router.resolve(capability,language,selected(context,language),rank)
    }
}
