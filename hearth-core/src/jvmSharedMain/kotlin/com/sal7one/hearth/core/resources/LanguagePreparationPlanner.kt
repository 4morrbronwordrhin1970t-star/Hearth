package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.OfflineTranslationRoutes
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.routing.CapabilityRouter
import com.sal7one.hearth.core.routing.TranslationLanguagePlan

/** Known-format data metadata is read from the declarations, not language-specific branches.
 * A matching dictionary gloss is preferred. Installed compatible providers avoid gratuitous
 * downloads; uninstalled data providers are ranked by coverage, then marginal transfer cost. */
fun ResourceCoordinator.chooseCapabilityModels(inventory:ResourceInventory,capability:ModelCapability,
    language:String,referenceLanguage:String,explicit:Set<String>?=null,alreadyChosen:Set<String> = emptySet(),
    transfer:(String)->ResourceTransfer?):List<ModelDescriptor> =
    chooseCapabilityModels(inventory,capability,language,referenceLanguage,explicit,alreadyChosen,emptySet(),transfer)

private fun ResourceCoordinator.chooseCapabilityModels(inventory:ResourceInventory,capability:ModelCapability,
    language:String,referenceLanguage:String,explicit:Set<String>?,alreadyChosen:Set<String>,included:Set<String>,
    transfer:(String)->ResourceTransfer?):List<ModelDescriptor>{
    require(capability!=ModelCapability.TRANSLATION && capability!=ModelCapability.TEXT_ANALYSIS)
    val candidates=CapabilityRouter(inventory).candidates(capability,language).filter{
        capability!=ModelCapability.LANGUAGE_UNDERSTANDING || referenceLanguage in it.languages
    }.filter{model->
        inventory.ready(model) || model.id in included || (model.assets.isNotEmpty() && inventory.missing(model).isNotEmpty() &&
            inventory.missing(model).all{id->transfer(id)!=null})
    }
    if(explicit!=null)return candidates.filter{it.id in explicit}.takeIf{it.size==explicit.size}.orEmpty()
    fun pack(model:ModelDescriptor)=LanguageResourceCatalog.find(model.id)
    fun glossRank(model:ModelDescriptor)=if(capability!=ModelCapability.DICTIONARY)0
        else if(pack(model)?.glossLanguage==referenceLanguage)0 else 1
    fun marginal(model:ModelDescriptor)=inventory.missing(model).filterNot{it in alreadyChosen}
        .fold(0L){total,id->
            val bytes=transfer(id)?.bytes?:Long.MAX_VALUE
            val remaining=(bytes-(inventory.assets[id]?.bytes?:0L).coerceIn(0L,bytes))
            if(total>Long.MAX_VALUE-remaining)Long.MAX_VALUE else total+remaining
        }
    val current=candidates.filterNot{old->inventory.registry.replacements(old).any(inventory::ready)}
    // Match the requested definition language before considering the cost of a fallback.
    // For spelling, reuse a selected dictionary before adding another physical file.
    val preferred=current.sortedWith(compareBy<ModelDescriptor>{glossRank(it)}
        .thenBy{capability==ModelCapability.SPELLING && it.id !in alreadyChosen}
        .thenBy{!inventory.ready(it)}
        .thenBy{it.id !in included}
        .thenBy{capability==ModelCapability.SPELLING && inventory.missing(it).any{asset->asset !in alreadyChosen}}
        // A conjugation table with many rows can cover very few headwords.
        // For morphology, prefer measured lemma coverage over raw form counts.
        .thenByDescending{if(capability==ModelCapability.MORPHOLOGY)MorphologyCoverage.lemmaCounts[it.id]?:0 else 0}
        .thenByDescending{if(capability in setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING,ModelCapability.MORPHOLOGY))pack(it)?.entries?:0 else 0}
        .thenBy(::marginal).thenBy{it.id}).take(1)
    if(capability!=ModelCapability.DICTIONARY || preferred.isEmpty())return preferred
    // An included, attributed reading edition can fill gaps in the chosen
    // gloss edition. Explicit choices above never acquire extra files.
    return preferred+current.filter{it.id!=preferred.first().id && it.id in included &&
        it.id in LocalLanguageResourceCatalog.readingEditions && pack(it)?.language==language}

}

/** Portable business planner; platform supplies actual size/group information from its existing assets. */
fun ResourceCoordinator.prepareLanguage(inventory:ResourceInventory,input:LanguagePreparationRequest,
    transfer:(String)->ResourceTransfer?):LanguagePreparationPlan =
    prepareLanguage(inventory,input,emptySet(),transfer)

/** Included files still require installation and licensing. Only network transfers are omitted. */
fun ResourceCoordinator.prepareLanguage(inventory:ResourceInventory,input:LanguagePreparationRequest,
    included:Set<String>,transfer:(String)->ResourceTransfer?):LanguagePreparationPlan{
    val request=input.frozen()
    fun costs(model:ModelDescriptor):Map<String,Long> =
        inventory.missing(model).mapNotNull{id->transfer(id)?.let{id to it.bytes}}.toMap()
    fun result(cap:ModelCapability,selected:List<ModelDescriptor>,direction:Pair<String,String>?=null):CapabilityPreparation{
        val resolved=inventory.registry.resolveResources(selected.map{it.identity})
        if(!resolved.available)return CapabilityPreparation(cap,PreparationStatus.UNAVAILABLE,direction=direction,reason=resolved.error)
        val missing=resolved.models.filterNot(inventory::ready)
        val remote=missing.filterNot{it.id in included}
        val assets=remote.flatMap{inventory.missing(it)}.toSet()
        if(remote.any{!inventory.ready(it) && it.assets.isEmpty()} || assets.any{transfer(it)==null})
            return CapabilityPreparation(cap,PreparationStatus.UNAVAILABLE,direction=direction,reason="No verified download for a required resource")
        if(remote.isNotEmpty() && assets.isEmpty())
            return CapabilityPreparation(cap,PreparationStatus.UNAVAILABLE,direction=direction,reason="Resource installation needs repair")
        return CapabilityPreparation(cap,if(missing.isEmpty())PreparationStatus.READY else PreparationStatus.NEEDS_RESOURCES,
            selected.map{it.identity},assets,direction)
    }
    val choices=mutableListOf<CapabilityPreparation>()
    // Resolve explicit selections first, then dictionary/morphology before spelling so
    // spelling can reuse a selected dictionary or a morphology pack with a spelling index.
    val order=listOf(ModelCapability.DICTIONARY,ModelCapability.MORPHOLOGY,ModelCapability.SPELLING,
        ModelCapability.SYNTAX,ModelCapability.LANGUAGE_UNDERSTANDING,ModelCapability.SPEECH_RECOGNITION,
        ModelCapability.TEXT_RECOGNITION,ModelCapability.SPEECH_OUTPUT)
    val plannedAssets=linkedSetOf<String>()
    for(cap in order.filter{it in request.capabilities}.sortedBy{it !in request.selectedModels}){
        val selected=chooseCapabilityModels(inventory,cap,request.language,request.referenceLanguage,
            request.selectedModels[cap],plannedAssets,included,transfer)
        val choice=if(selected.isEmpty())CapabilityPreparation(cap,PreparationStatus.UNAVAILABLE,
            reason="No compatible provider for the requested language and selection") else result(cap,selected)
        choices+=choice
        plannedAssets+=choice.missingAssets
        plannedAssets+=choice.models.map{it.id}.filter{it in included}
    }
    if(ModelCapability.TRANSLATION in request.capabilities){
        val plan=TranslationLanguagePlan.fromInventory(inventory){id->
            inventory.registry.find(ModelCapability.TRANSLATION,id)?.let(::costs).orEmpty()
        }
        val missing=plan.missing(request.directions,request.translationPreferences).toSet()
        val proposed=(plan.installed+plan.available.filter{it.id in missing}).distinctBy{it.id}
        for(direction in request.directions){
            val (from,to)=direction
            val explicit=request.translationPreferences[direction]
            if(from==to){choices+=CapabilityPreparation(ModelCapability.TRANSLATION,PreparationStatus.READY,direction=direction);continue}
            val routes=proposed.filter{explicit==null || it.id==explicit}
            val path=OfflineTranslationRoutes.Graph(routes).find(from,to)
            val selected=path.orEmpty().mapNotNull{inventory.registry.find(ModelCapability.TRANSLATION,it.modelId)}.distinctBy{it.id}
            choices+=if(path.isNullOrEmpty() || selected.isEmpty())CapabilityPreparation(ModelCapability.TRANSLATION,PreparationStatus.UNAVAILABLE,
                direction=direction,reason="No compatible translation direction") else result(ModelCapability.TRANSLATION,selected,direction)
        }
    }
    val roots=choices.filter{it.status!=PreparationStatus.UNAVAILABLE}.flatMap{it.models}.distinct()
    val models=preparationModels(inventory,roots)
    val assets=models.filterNot{it.id in included}.flatMap{inventory.missing(it)}.toSet()
    val transfers=assets.map{checkNotNull(transfer(it)){"Missing asset transfer: $it"}}
    val present=inventory.assets.values.filter{it.phase==AssetPhase.PRESENT}.map{it.id}.toSet()
    val active=inventory.assets.values.filter{it.active}.map{it.id}.toSet()
    val downloaded=inventory.assets.mapValues{it.value.bytes}
    val batch=plan(transfers,present,active,downloaded)
    return LanguagePreparationPlan(request,choices,models.map{it.identity},assets,batch,
        models.filter{!it.provenance.license.isNullOrBlank()}.map{it.identity})
}
