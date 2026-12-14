package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.routing.*
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*

/** Pure, immutable resource view. No UI, filesystem or engine ownership. */
class DesktopLanguageResources(
    catalog:List<DesktopModelCard>, verified:Map<String,EngineSelection>,
    capabilities:List<EngineDescriptor>, private val preferred:EngineSelection?,
    transfers:Map<String,AssetState> = emptyMap(),ocrAvailable:Boolean=true,
    verifiedProviders:Map<String,com.sal7one.hearth.core.modules.OfflineExtensionProtocol.Descriptor> = emptyMap(),
    providerRuntimeAvailable:Boolean=true,syntaxRuntimeAvailable:Boolean=false,understandingRuntimeAvailable:Boolean=false,
) {
    val inventory=DesktopCapabilityInventory.build(catalog,verified,capabilities,transfers,ocrAvailable,verifiedProviders,providerRuntimeAvailable,syntaxRuntimeAvailable,understandingRuntimeAvailable)
    private val router=CapabilityRouter(inventory)
    private val cards=catalog.associateBy{it.id}
    val installed=router.translationModels(true,preferred?.modelId)
    val available=router.translationModels(false,preferred?.modelId)
    val installedSelections=installed.mapNotNull{route->cards[route.id]?.let{card->
        verified[route.id]?.let{DesktopCapabilityInventory.translationSelection(card,it)}
    }}.map{selection->
        if(preferred?.modelId==selection.modelId && preferred.modelPath==selection.modelPath)
            selection.copy(options=selection.options+preferred.options.filterKeys{it in setOf("acceleration","gpuDevice","threads")})
        else selection
    }
    private fun assets(id:String)=inventory.registry.find(ModelCapability.TRANSLATION,id)?.assets.orEmpty()
    val plan=TranslationLanguagePlan.fromInventory(inventory,preferred?.modelId){id->
        assets(id).filter{inventory.assets[it]?.phase!=AssetPhase.PRESENT}.associateWith{cards.getValue(it).bytes}
    }
    val languages=inventory.registry.languages(ModelCapability.TRANSLATION)
    private val graph=router.translationGraph(preferred?.modelId)
    fun downloadIds(pairs:List<Pair<String,String>>,preferences:Map<Pair<String,String>,String> = emptyMap()):List<String> = plan.missing(pairs,preferences).flatMap{assets(it)}.distinct()
    fun prepareLanguage(request:LanguagePreparationRequest):LanguagePreparationPlan =
        ResourceCoordinator.prepareLanguage(inventory,request){id->cards[id]?.let{ResourceTransfer(id,it.bytes,it.installedBytes)}}
    fun bytes(ids:List<String>)=ids.distinct().sumOf{cards.getValue(it).bytes}
    fun batch(ids:List<String>,active:Set<String>,downloaded:Map<String,Long>):ResourceBatch {
        val requested=inventory.registry.models.filter{it.id in ids && it.runtimeAvailable}.map{it.identity}
        val dependencies=ResourceCoordinator.preparationModels(inventory,requested).flatMap{it.assets}
        val items=(ids+dependencies+active).distinct().filter{it in cards}.map{id->cards.getValue(id).let{ResourceTransfer(id,it.bytes,it.installedBytes)}}
        val present=inventory.assets.values.filter{it.phase==AssetPhase.PRESENT}.map{it.id}.toSet()
        return ResourceCoordinator.plan(items,present,active,downloaded)
    }
    fun translation(config:PipelineConfig,selected:String?=null):PipelineConfig? {
        if(config.sourceLanguage==config.targetLanguage)return config.copy(translation=null,translationCandidates=emptyList())
        val path=if(config.sourceLanguage=="auto") installed.flatMap{model->model.sources}.distinct()
            .flatMap{source->router.translationRoute(source,config.targetLanguage,selected,preferred?.modelId).orEmpty()} else
            router.translationRoute(config.sourceLanguage,config.targetLanguage,selected,preferred?.modelId).orEmpty()
        if(path.isEmpty())return null
        val ids=path.map{it.modelId}.toSet()
        val chosen=installedSelections.filter{it.modelId in ids}
        require(chosen.size==ids.size && chosen.size<=128){"Missing verified translation adapter or too many candidates"}
        return config.copy(translation=chosen.first(),translationCandidates=chosen)
    }
}
