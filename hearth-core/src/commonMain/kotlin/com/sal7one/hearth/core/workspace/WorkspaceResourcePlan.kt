package com.sal7one.hearth.core.workspace

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.ResourceInventory
import com.sal7one.hearth.core.routing.CapabilityRouter

/** A read-only projection of the existing inventory, not a registry or installer.
 * Adapter families are classified once here rather than in each platform's UI. */
class WorkspaceResourcePlan(private val inventory:ResourceInventory, val subject:WorkspaceSubject,
    preferredUnderstanding:String?=null) {
    private val router=CapabilityRouter(inventory)
    private val language=subject.original.language
    private val dictionary=router.candidates(ModelCapability.DICTIONARY,language)
    private val textAnalysis=router.candidates(ModelCapability.TEXT_ANALYSIS,language)
    val lexical=(dictionary+textAnalysis.filter{it.adapter=="sqlite-morphology" || it.adapter=="sqlite-lexicon"}).distinctBy{it.id}
    val syntax=textAnalysis.filter{it.adapter=="udpipe-1.4"}
    val understanding=router.candidates(ModelCapability.LANGUAGE_UNDERSTANDING,language,preferredUnderstanding)
        .filter{subject.target in it.languages}
    val installedLexical=lexical.filter(inventory::ready).map{it.id}.toSet()
    val installedSyntax=syntax.filter(inventory::ready).map{it.id}.toSet()
    val installedUnderstanding=understanding.filter(inventory::ready).map{it.id}.toSet()
    fun availability(kind:WorkspaceTaskKind):WorkspaceAvailability {
        if(!WorkspaceOperationPolicy.allowed(subject,kind))return WorkspaceAvailability(WorkspaceResourceStatus.UNAVAILABLE)
        val candidates=when(kind){
            WorkspaceTaskKind.LEXICAL_LOOKUP->lexical
            WorkspaceTaskKind.TEXT_ANALYSIS->lexical+syntax
            WorkspaceTaskKind.LANGUAGE_UNDERSTANDING->understanding
            else->return WorkspaceAvailability(WorkspaceResourceStatus.UNAVAILABLE)
        }
        val ready=candidates.filter(inventory::ready)
        if(ready.isNotEmpty())return WorkspaceAvailability(WorkspaceResourceStatus.READY,ready.map{it.id}.toSet())
        val missing=candidates.filter{it.assets.isNotEmpty()}
        return if(missing.isEmpty())WorkspaceAvailability(WorkspaceResourceStatus.UNAVAILABLE)
            else WorkspaceAvailability(WorkspaceResourceStatus.NEEDS_RESOURCES,missing.map{it.id}.toSet(),
                missing.flatMap{inventory.missing(it)}.toSet())
    }
    companion object {
        fun localTranslationAvailability(inventory:ResourceInventory,source:String,target:String,
            explicit:String?=null,preferred:String?=null):WorkspaceAvailability {
            if(source==target)return WorkspaceAvailability(WorkspaceResourceStatus.READY)
            val router=CapabilityRouter(inventory)
            val ready=router.resolveTranslation(source,target,explicit,preferred)
            if(ready!=null)return WorkspaceAvailability(WorkspaceResourceStatus.READY,ready.models.map{it.id}.toSet())
            val candidates=router.translationModels(false,preferred).filter{explicit==null || it.id==explicit}
            val path=com.sal7one.hearth.core.OfflineTranslationRoutes.Graph(candidates).find(source,target)
            if(path.isNullOrEmpty())return WorkspaceAvailability(WorkspaceResourceStatus.UNAVAILABLE)
            val missing=path.mapNotNull{inventory.registry.find(ModelCapability.TRANSLATION,it.modelId)}
                .filterNot(inventory::ready).distinctBy{it.id}
            return if(missing.isEmpty())WorkspaceAvailability(WorkspaceResourceStatus.UNAVAILABLE)
                else WorkspaceAvailability(WorkspaceResourceStatus.NEEDS_RESOURCES,missing.map{it.id}.toSet(),
                    missing.flatMap{inventory.missing(it)}.toSet())
        }
    }
}
