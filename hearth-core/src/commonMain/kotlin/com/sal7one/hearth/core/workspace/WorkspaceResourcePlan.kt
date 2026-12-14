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
    val spelling=router.candidates(ModelCapability.SPELLING,language)
    val morphology=router.candidates(ModelCapability.MORPHOLOGY,language)
    val dictionaryOnly get()=dictionary
    val syntaxOnly=router.candidates(ModelCapability.SYNTAX,language)
    private fun installedVersions(models:List<ModelDescriptor>)=models.filter(inventory::ready)
        .filterNot{old->inventory.registry.replacements(old).any(inventory::ready)}
    fun installedFor(kind:WorkspaceTaskKind):Set<String> = installedVersions(independentCandidates(kind)).map{it.id}.toSet()
    private fun independentCandidates(kind:WorkspaceTaskKind)=when(kind){
        WorkspaceTaskKind.DICTIONARY->dictionary
        WorkspaceTaskKind.SPELLING->spelling
        WorkspaceTaskKind.MORPHOLOGY->morphology
        WorkspaceTaskKind.SYNTAX->syntaxOnly
        else->emptyList()
    }
    private val textAnalysis=router.candidates(ModelCapability.TEXT_ANALYSIS,language)
    // Independent capability declarations are authoritative, even for a
    // standalone wordlist with no legacy TEXT_ANALYSIS alias.
    val lexical=(dictionary+spelling+morphology).distinct()
    val syntax=(syntaxOnly+textAnalysis.filter{it.adapter=="udpipe-1.4"}).distinctBy{it.id}
    fun lexicalComponents()=com.sal7one.hearth.core.tasks.LexicalComponents(
        installedFor(WorkspaceTaskKind.DICTIONARY).isNotEmpty(),
        installedFor(WorkspaceTaskKind.MORPHOLOGY).isNotEmpty(),
        installedFor(WorkspaceTaskKind.SPELLING).isNotEmpty())
    val understanding=router.candidates(ModelCapability.LANGUAGE_UNDERSTANDING,language,preferredUnderstanding)
        .filter{subject.target in it.languages}
    val installedLexical=installedVersions(lexical).map{it.id}.toSet()
    val installedSyntax=installedVersions(syntax).map{it.id}.toSet()
    val installedUnderstanding=understanding.filter(inventory::ready).map{it.id}.toSet()
    /** Verified resource identities used by each deterministic evidence operation.
     * Translation and AI explanation are explicit requests, not auto-refreshed. */
    fun evidenceResources(kind:WorkspaceTaskKind):Set<String>?=when(kind){
        WorkspaceTaskKind.LEXICAL_LOOKUP->installedLexical
        WorkspaceTaskKind.TEXT_ANALYSIS->installedLexical+installedSyntax
        WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.SPELLING,WorkspaceTaskKind.MORPHOLOGY,
        WorkspaceTaskKind.SYNTAX->installedFor(kind)
        else->null
    }
    fun changedEvidenceKeys(state:LanguageWorkspaceState,recorded:Map<WorkspaceOperationKey,Set<String>>):Set<WorkspaceOperationKey>{
        if(state.subject!=subject)return emptySet()
        return state.scopedOperations.filter{(key,stage)->
            val before=recorded[key]
            val now=evidenceResources(key.kind)
            before!=null && now!=null && before!=now &&
                (stage.phase in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.RUNNING) ||
                    stage.phase==WorkspacePhase.UNAVAILABLE && availability(key.kind,key.range).ready)
        }.keys
    }
    /** Combined analysis can legitimately finish with one component installed.
     * Keep each component's resource state visible even after partial success. */
    fun analysisComponents(range:WorkspacePassage?):Map<ModelCapability,WorkspaceAvailability> =
        linkedMapOf(ModelCapability.DICTIONARY to availability(WorkspaceTaskKind.DICTIONARY,range),
            ModelCapability.SYNTAX to availability(WorkspaceTaskKind.SYNTAX,range))
    fun lookupComponents(range:WorkspacePassage?):Map<ModelCapability,WorkspaceAvailability> =
        buildMap{
            put(ModelCapability.DICTIONARY,availability(WorkspaceTaskKind.DICTIONARY,range))
            if(subject.scoped(range).kind==com.sal7one.hearth.core.tasks.LanguageInputKind.WORD){
                put(ModelCapability.SPELLING,availability(WorkspaceTaskKind.SPELLING,range))
                put(ModelCapability.MORPHOLOGY,availability(WorkspaceTaskKind.MORPHOLOGY,range))
            }
        }
    fun availability(kind:WorkspaceTaskKind):WorkspaceAvailability=availability(kind,null)
    fun availability(kind:WorkspaceTaskKind,range:WorkspacePassage?):WorkspaceAvailability {
        if(!WorkspaceOperationPolicy.allowed(subject.scoped(range),kind))return WorkspaceAvailability(WorkspaceResourceStatus.UNAVAILABLE)
        val candidates=when(kind){
            WorkspaceTaskKind.LEXICAL_LOOKUP->if(subject.scoped(range).kind==com.sal7one.hearth.core.tasks.LanguageInputKind.WORD)lexical else dictionary
            WorkspaceTaskKind.TEXT_ANALYSIS->dictionary+morphology+syntax
            WorkspaceTaskKind.LANGUAGE_UNDERSTANDING->understanding
            WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.SPELLING,WorkspaceTaskKind.MORPHOLOGY,WorkspaceTaskKind.SYNTAX->independentCandidates(kind)
            else->return WorkspaceAvailability(WorkspaceResourceStatus.UNAVAILABLE)
        }
        val ready=installedVersions(candidates)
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
