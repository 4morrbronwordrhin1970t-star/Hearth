package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.*

val desktopWhisperLanguageCodes = ("en zh de es ru ko fr ja pt tr pl ca nl ar sv it id hi fi vi he uk el ms cs ro da hu ta no th ur hr bg lt la mi ml cy sk te fa lv bn sr az sl kn et mk br eu is hy ne mn bs kk sq sw gl mr pa si km sn yo so af oc ka be tg sd gu am yi lo uz fo ht ps tk nn mt sa lb my bo tl mg as tt haw ln ha ba jw su yue").split(' ').toSet()

fun desktopModelLanguages(card:DesktopModelCard?,engine:EngineDescriptor):Set<String> {
    if(engine.id=="whisper-local")return if(card?.languages==setOf("en"))setOf("en")else desktopWhisperLanguageCodes
    return card?.languages.orEmpty().filter{it !in setOf("auto","multilingual","und","mul","")}.toSet()
        .ifEmpty{engine.languages}
}

/** Preserve explicit cloud credentials only for the selected stage; automatic choices are verified local/system. */
fun desktopLanguageSelection(stage:PipelineStage,language:String,preferred:EngineSelection?,
    catalog:List<DesktopModelCard>,verified:Map<String,EngineSelection>,capabilities:List<EngineDescriptor>,
    verifiedProviders:Map<String,com.sal7one.hearth.core.modules.OfflineExtensionProtocol.Descriptor> = emptyMap()):EngineSelection? {
    fun accepts(selection:EngineSelection):Boolean {
        val engine=capabilities.firstOrNull{it.id==selection.engineId&&it.stage==stage&&it.available} ?: return false
        if(engine.id=="espeak-bundled")return verifiedProviders["espeak-ng"]?.operations.orEmpty()
            .any{it.kind=="tts" && (language in it.targets || language.substringBefore('-') in it.targets)}
        val card=catalog.firstOrNull{it.id==selection.modelId&&it.engineId==selection.engineId}
        if(engine.requiresModel && (verified[selection.modelId]?.modelPath!=selection.modelPath || card==null))return false
        if(engine.requiresCredential && selection.endpoint.isBlank())return false
        val codes=desktopModelLanguages(card,engine)
        return codes.isEmpty() || language in codes || language.substringBefore('-') in codes
    }
    if(preferred!=null && accepts(preferred))return preferred
    val kind=when(stage){
        PipelineStage.STT->com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION
        PipelineStage.TTS->com.sal7one.hearth.core.registry.ModelCapability.SPEECH_OUTPUT
        PipelineStage.TRANSLATION->com.sal7one.hearth.core.registry.ModelCapability.TRANSLATION
    }
    val inventory=DesktopCapabilityInventory.build(catalog,verified,capabilities,verifiedProviders=verifiedProviders)
    val router=com.sal7one.hearth.core.routing.CapabilityRouter(inventory)
    return router.installed(kind,language,preferred?.modelId){model->catalog.firstOrNull{it.id==model.id}?.bytes ?: Long.MAX_VALUE}
        .mapNotNull{verified[it.id]}.firstOrNull(::accepts)
        ?: capabilities.filter{it.stage==stage&&it.available&&!it.requiresModel&&!it.requiresCredential&&it.kind!=EngineKind.CLOUD}
            .map{EngineSelection(it.id)}.firstOrNull(::accepts)
}
