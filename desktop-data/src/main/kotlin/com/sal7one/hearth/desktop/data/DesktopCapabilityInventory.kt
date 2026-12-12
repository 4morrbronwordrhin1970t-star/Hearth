package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.modules.StarterModels
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*

/** One catalogue projection used by language discovery, contextual selection, batch acquisition
 * and execution. A package can be discoverable before a runtime or any weights are ready.
 */
object DesktopCapabilityInventory {
    fun translationSelection(card:DesktopModelCard,selection:EngineSelection?=null):EngineSelection {
        val codes=card.languages.filter{it !in setOf("auto","multilingual","und","mul","")}.sorted().joinToString(",")
        val options=card.options+selection?.options.orEmpty()
        return (selection ?: EngineSelection(card.engineId,card.id)).copy(options=options+mapOf(
            "sources" to (options["sources"] ?: codes),"targets" to (options["targets"] ?: codes),"family" to card.family))
    }
    fun capability(card:DesktopModelCard):ModelCapability? = when(card.stage){
        PipelineStage.TRANSLATION -> ModelCapability.TRANSLATION
        PipelineStage.STT -> ModelCapability.SPEECH_RECOGNITION
        PipelineStage.TTS -> ModelCapability.SPEECH_OUTPUT
        null -> if(card.engineId=="manga-page")ModelCapability.TEXT_RECOGNITION else null
    }
    private fun provenance(card:DesktopModelCard):ModelProvenance {
        val pins=card.artifacts.filter{it.url.startsWith("https://") && it.bytes>0}.map {
            ResourcePin("${card.id}/${it.filename}",it.url,it.bytes,it.sha256,
                it.url.takeIf{url->"/resolve/" in url}?.substringAfter("/resolve/")?.substringBefore('/'))
        }+listOfNotNull(card.rangePackage?.let{
            ResourcePin("${card.id}/range-package",it.sourceUrl,it.bytes,it.sha256,
                sourceBytes=it.sourceBytes,ranges=it.ranges)
        })
        return ModelProvenance(card.source.takeIf{it.isNotBlank()},card.license.takeIf{it.isNotBlank()},
            pins=pins,compatiblePlatforms=card.platforms.orEmpty(),
            installation=ModelInstallContract(card.localModule?.adapter ?: card.engineId,
                manifestName=if(card.localModule!=null)"hearth-translation.json" else if(card.engineId=="setup-package")"hearth-plugin.json" else null,
                files=card.localModule?.files?.map{ModelFileRequirement(it.name,it.bytes,it.sha256)}
                    ?:card.archive?.files?.map{ModelFileRequirement(it.path,it.bytes,it.sha256)}
                    ?:card.rangePackage?.members?.map{ModelFileRequirement(it.path,it.bytes,it.sha256)}
                    ?:card.artifacts.filter{card.engineId!="setup-package"}.map{ModelFileRequirement(it.filename,it.bytes,it.sha256)},
                treeSha256=card.archive?.treeSha256))
    }
    fun build(catalog:List<DesktopModelCard>,verified:Map<String,EngineSelection>,capabilities:List<EngineDescriptor>,
              transfers:Map<String,AssetState> = emptyMap(),ocrAvailable:Boolean=true,
              verifiedProviders:Map<String,com.sal7one.hearth.core.modules.OfflineExtensionProtocol.Descriptor> = emptyMap(),
              providerRuntimeAvailable:Boolean=true,syntaxRuntimeAvailable:Boolean=false,understandingRuntimeAvailable:Boolean=false):ResourceInventory {
        val engines=capabilities.associateBy{it.id}
        val cards=catalog.associateBy{it.id}
        val ready=linkedSetOf<Pair<ModelCapability,String>>()
        val result=linkedMapOf<Pair<ModelCapability,String>,ModelDescriptor>()
        for(card in catalog){
            if(card.id==UnderstandingResource.id){
                val model=UnderstandingResource.descriptor(understandingRuntimeAvailable)
                val key=model.capability to model.id
                if(verified[card.id]?.let{it.engineId==model.adapter && it.modelId==card.id && it.modelPath.isNotBlank()}==true)ready+=key
                result[key]=model
                continue
            }
            if(card.family=="language-syntax"){
                val pack=checkNotNull(SyntaxResourceCatalog.find(card.id))
                val model=pack.descriptor(syntaxRuntimeAvailable)
                val key=model.capability to model.id
                if(verified[card.id]?.let{it.engineId==model.adapter && it.modelId==card.id && it.modelPath.isNotBlank()}==true)ready+=key
                result[key]=model
                continue
            }
            if(card.family=="language-data"){
                val pack=checkNotNull(LanguageResourceCatalog.find(card.id))
                val installed=verified[card.id]?.let{it.engineId==card.engineId && it.modelId==card.id && it.modelPath.isNotBlank()}==true
                for(model in pack.descriptors()){
                    val key=model.capability to model.id
                    if(installed)ready+=key
                    result[key]=model.copy(runtimeAvailable=DesktopLanguageDatabase.available())
                }
                continue
            }
            val kind=capability(card) ?: continue
            val engine=engines[card.engineId]
            if(engine?.kind==EngineKind.CLOUD)continue
            val route=if(kind==ModelCapability.TRANSLATION)OfflineTranslationRoutes.model(translationSelection(card,verified[card.id]))else null
            val languages=route?.let{it.sources+it.targets} ?: engine?.let{desktopModelLanguages(card,it)}
                ?: card.languages.filter{it !in setOf("auto","multilingual","und","mul","")}.toSet()
            if(languages.isEmpty())continue
            val key=kind to card.id
            val installed=verified[card.id]?.let{it.engineId==card.engineId && it.modelId==card.id && it.modelPath.isNotBlank()}==true
            if(installed)ready+=key
            val downloadable=card.localModule==null && card.bytes>0 && card.artifacts.any{it.url.startsWith("https://")}
            result[key]=ModelDescriptor(card.id,card.name,kind,languages,card.engineId,
                if(downloadable)setOf(card.id)else emptySet(),route,provenance(card),
                if(kind==ModelCapability.TEXT_RECOGNITION)ocrAvailable else engine?.available==true)
        }
        // Starter archives advertise their final model identity, never the transport ID as an engine.
        for(part in StarterModels.parts){
            val route=part.route ?: continue
            val card=cards[part.downloadId] ?: continue
            val key=ModelCapability.TRANSLATION to route.id
            val existing=result[key]
            result[key]=existing?.copy(assets=existing.assets+card.id,
                provenance=existing.provenance.copy(pins=existing.provenance.pins+provenance(card).pins))
                ?:ModelDescriptor(route.id,card.name,ModelCapability.TRANSLATION,route.sources+route.targets,
                    "marian-local",setOf(card.id),route,provenance(card),engines["marian-local"]?.available==true)
        }
        // A bundled provider remains an explicit file-task capability, not a fictitious native engine.
        for(part in StarterModels.desktopProviders){
            val card=cards[part.downloadId] ?: continue
            val kind=if(part.id=="tesseract")ModelCapability.TEXT_RECOGNITION else ModelCapability.SPEECH_OUTPUT
            val languages=if(part.id=="tesseract")setOf("en","zh","la","fr","ko")else setOf("la","en","fr","zh","ko")
            val key=kind to part.id
            val operationKind=if(part.id=="tesseract")"ocr" else "tts"
            val operations=verifiedProviders[part.id]?.operations.orEmpty().filter{it.kind==operationKind}
            val verifiedLanguages=operations.flatMap{if(operationKind=="ocr")it.sources else it.targets}.toSet()
            if(verifiedLanguages.isNotEmpty())ready+=key
            result[key]=ModelDescriptor(part.id,card.name,kind,verifiedLanguages.ifEmpty{languages},part.id,setOf(card.id),
                provenance=provenance(card),runtimeAvailable=providerRuntimeAvailable)
        }
        val descriptors=result.values.toList()
        val installedAssets=descriptors.filter{(it.capability to it.id) in ready}.flatMap{it.assets}.toSet()
        val states=descriptors.flatMap{it.assets}.toSet().associateWith{id->
            if(id in installedAssets)AssetState(id,AssetPhase.PRESENT,cards[id]?.bytes?:0,cards[id]?.bytes?:0)
            else transfers[id] ?: AssetState(id,AssetPhase.ABSENT,total=cards[id]?.bytes?:0)
        }
        return ResourceInventory(CapabilityRegistry(descriptors),ready,states)
    }
}
