package com.sal7one.hearth.core.workspace

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.dictionary.DictionaryTask
import com.sal7one.hearth.core.tasks.spelling.SpellingTask
import com.sal7one.hearth.core.tasks.morphology.MorphologyTask
import com.sal7one.hearth.core.tasks.syntax.SyntaxPort
import com.sal7one.hearth.core.tasks.syntax.SyntaxTask
import com.sal7one.hearth.core.tasks.translation.TranslationPort
import com.sal7one.hearth.core.tasks.translation.TranslationTask
import com.sal7one.hearth.core.tasks.understanding.UnderstandingPort
import com.sal7one.hearth.core.tasks.understanding.UnderstandingTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Logical subject, independent of presentation and native handles. */
data class WorkspaceSubject(val original:LanguageContent,val target:String) {
    init { require(original.final && target.isNotBlank()) }
    val kind get()=LanguageInputPolicy.classify(original.text)
}
/** Classification affects suggested actions, never a mandatory engine sequence. */
object WorkspaceOperationPolicy {
    fun allowed(subject:WorkspaceSubject,kind:WorkspaceTaskKind):Boolean {
        if(subject.original.text.isBlank())return false
        return when(kind){
            WorkspaceTaskKind.TRANSLATION->true
            WorkspaceTaskKind.LEXICAL_LOOKUP->subject.kind in setOf(LanguageInputKind.WORD,LanguageInputKind.PHRASE)
            WorkspaceTaskKind.TEXT_ANALYSIS->subject.kind in setOf(LanguageInputKind.PHRASE,LanguageInputKind.SENTENCE,LanguageInputKind.LONG_TEXT) ||
                subject.kind==LanguageInputKind.WORD && subject.original.language=="zh" && subject.original.text.length>1
            WorkspaceTaskKind.LANGUAGE_UNDERSTANDING,WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.SPELLING,
            WorkspaceTaskKind.MORPHOLOGY,WorkspaceTaskKind.SYNTAX->true
            else->false
        }
    }
    /** Execution constraints of the current adapters, not range identity or
     * ticket creation constraints. Both platform views use this projection. */
    fun withinCurrentLimits(subject:WorkspaceSubject,kind:WorkspaceTaskKind):Boolean {
        if(!allowed(subject,kind))return false
        val length=subject.original.text.length
        return when(kind){
            WorkspaceTaskKind.LEXICAL_LOOKUP,WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.MORPHOLOGY->length<=160
            WorkspaceTaskKind.SPELLING->length<=80 && subject.kind==LanguageInputKind.WORD
            WorkspaceTaskKind.TEXT_ANALYSIS,WorkspaceTaskKind.LANGUAGE_UNDERSTANDING,WorkspaceTaskKind.SYNTAX->length<=UnderstandingPrompt.MAX_INPUT
            else->true
        }
    }
    fun automatic(subject:WorkspaceSubject)=setOf(WorkspaceTaskKind.LEXICAL_LOOKUP).filter{withinCurrentLimits(subject,it)}.toSet()
}
enum class WorkspacePhase { RUNNING, NEEDS_RESOURCES, UNAVAILABLE, COMPLETE, FAILED, CANCELLED }
enum class WorkspaceResourceStatus { READY, NEEDS_RESOURCES, UNAVAILABLE }
data class WorkspaceAvailability(val status:WorkspaceResourceStatus,val resourceIds:Set<String> = emptySet(),val assetIds:Set<String> = emptySet()){
    init{require(status!=WorkspaceResourceStatus.NEEDS_RESOURCES || resourceIds.isNotEmpty())}
    val ready get()=status==WorkspaceResourceStatus.READY
}
class WorkspaceResourceException(val availability:WorkspaceAvailability):IllegalStateException(
    if(availability.status==WorkspaceResourceStatus.NEEDS_RESOURCES)"Prepare compatible resources" else "No compatible runtime for this operation"
){init{require(!availability.ready)}}
data class WorkspaceOperationState(
    val attempt:Long,val phase:WorkspacePhase,val result:LanguageLookup?=null,val error:String?=null,
    val preparation:WorkspaceAvailability?=null
)
data class LanguageWorkspaceState(
    val subject:WorkspaceSubject?=null,
    val scopedOperations:Map<WorkspaceOperationKey,WorkspaceOperationState> = emptyMap(),
    val resources:WorkspaceResourcePlan?=null,
    val passage:WorkspacePassage?=null,
    internal val serial:Long=0,
    val contentVersion:Long=0,
    val translationOptions:WorkspaceOperationOptions=WorkspaceOperationOptions(),
    internal val selectionParents:Map<WorkspacePassage,WorkspacePassage?> = emptyMap()
) {
    fun key(kind:WorkspaceTaskKind,range:WorkspacePassage?=if(kind==WorkspaceTaskKind.TRANSLATION)null else passage)=
        WorkspaceOperationKey(contentVersion,range,kind,
            if(kind==WorkspaceTaskKind.TRANSLATION && range==null)translationOptions else WorkspaceOperationOptions())
    fun operation(key:WorkspaceOperationKey)=scopedOperations[key]
    // Compatibility projection for the existing panels. The scoped map is the only result owner.
    val operations:Map<WorkspaceTaskKind,WorkspaceOperationState>
        get()=WorkspaceTaskKind.entries.mapNotNull{kind->get(kind)?.let{kind to it}}.toMap()
    operator fun get(kind:WorkspaceTaskKind)=operation(key(kind))
    val translation get()=get(WorkspaceTaskKind.TRANSLATION)?.result?.translation
    /** A combined operation is not proof every component was executed.
     * Prefer the independent completed result; otherwise use only an actual
     * completed sub-stage of a combined lookup. Shared by both presentations. */
    fun lexicalResult(kind:WorkspaceTaskKind):LanguageLookup?{
        val stageName=when(kind){
            WorkspaceTaskKind.DICTIONARY->"dictionary"
            WorkspaceTaskKind.MORPHOLOGY->"morphology"
            WorkspaceTaskKind.SPELLING->"spelling"
            else->return null
        }
        get(kind)?.takeIf{it.phase==WorkspacePhase.COMPLETE}?.result?.let{return it}
        return get(WorkspaceTaskKind.LEXICAL_LOOKUP)?.result?.takeIf{stageName in it.completedStages}
    }
}
internal fun LanguageWorkspaceState.completedEvidence(range:WorkspacePassage?):LanguageLookup{
        val snapshot=this
        val subject=checkNotNull(snapshot.subject)
        fun result(kind:WorkspaceTaskKind)=snapshot.scopedOperations.entries.asSequence().filter{(key,value)->
            key.contentVersion==snapshot.contentVersion && key.range==range && key.kind==kind &&
                key.options.inflectionLemma==null && value.phase==WorkspacePhase.COMPLETE
        }.maxByOrNull{it.value.attempt}?.value?.result
        val parent=WorkspaceSelection.evidence(snapshot,range)
        val lookup=result(WorkspaceTaskKind.LEXICAL_LOOKUP)
        val analysis=result(WorkspaceTaskKind.TEXT_ANALYSIS)
        val dictionary=result(WorkspaceTaskKind.DICTIONARY)
        val morphology=result(WorkspaceTaskKind.MORPHOLOGY)
        val spelling=result(WorkspaceTaskKind.SPELLING)
        val syntax=result(WorkspaceTaskKind.SYNTAX)
        val original=subject.scoped(range).original
        return LanguageLookup(original,LanguageInputPolicy.classify(original.text),
            hits=(dictionary?.hits.orEmpty()+lookup?.hits.orEmpty()+analysis?.hits.orEmpty()+parent.token?.entries.orEmpty())
                .sortedBy{!it.attestedForm}.distinctBy{it.entry.id to it.entry.source},
            morphology=(morphology?.morphology.orEmpty()+lookup?.morphology.orEmpty()+analysis?.morphology.orEmpty()+parent.token?.morphology.orEmpty()).distinct(),
            spelling=spelling?.spelling?:lookup?.spelling,
            suggestions=(spelling?.suggestions.orEmpty()+lookup?.suggestions.orEmpty()).distinctBy{it.word},
            tokens=analysis?.tokens.orEmpty().ifEmpty{listOfNotNull(parent.token)},syntax=syntax?.syntax?:analysis?.syntax,
            contextWord=parent.syntax,
            precedingText=range?.let{range->
                val text=subject.original.text
                val start=maxOf(0,range.start-240)
                text.substring(if(text[start].isLowSurrogate()) start+1 else start,range.start)
            }.orEmpty(),
            followingText=range?.let{range->
                val text=subject.original.text
                val end=minOf(text.length,range.end+240)
                text.substring(range.end,if(text[end-1].isHighSurrogate()) end-1 else end)
            }.orEmpty(),
            translation=if(range!=null) result(WorkspaceTaskKind.TRANSLATION)?.translation
                else snapshot[WorkspaceTaskKind.TRANSLATION]?.takeIf{it.phase==WorkspacePhase.COMPLETE}?.result?.translation)
    }
/** The generated text remains a record of its original evidence. A changed
 * dictionary, analysis or translation makes a manual refresh useful; it never
 * implicitly starts another generation. */
fun LanguageWorkspaceState.explanationEvidenceChanged():Boolean{
    val previous=get(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)?.result?:return false
    if(previous.structuredExplanation==null || subject==null)return false
    val current=completedEvidence(passage)
    return previous.hits!=current.hits || previous.morphology!=current.morphology ||
        previous.tokens!=current.tokens || previous.syntax!=current.syntax ||
        previous.contextWord!=current.contextWord || previous.translation!=current.translation
}

class WorkspaceTicket internal constructor(internal val owner:LanguageWorkspace,val subject:WorkspaceSubject,val key:WorkspaceOperationKey,val attempt:Long){
    val kind get()=key.kind
    val passage get()=key.range
    val operationOriginal get()=subject.scoped(passage).original
}

/** The platform resolves ports using the existing inventory/router and owns native leases.
 * This is a boundary, not another registry or a separate per-capability pipeline. */
data class WorkspacePorts(
    val translate:(suspend (LanguageContent,String)->LanguageContent)?=null,
    val openLexicon:(suspend (String)->LexiconReader?)?=null,
    val syntax:(suspend (LanguageContent)->SyntaxAnalysis?)?=null,
    val explain:(suspend (LanguageLookup)->LanguageExplanation)?=null,
    val resources:WorkspaceResourcePlan?=null,
    val openIndependent:(suspend (WorkspaceTaskKind,String)->LexiconReader?)?=null,
    val independentSyntax:(suspend (LanguageContent)->SyntaxAnalysis?)?=null
)

/** One subject and one result ledger per workspace. Tickets reject stale completions,
 * including repeated attempts on identical text. All mutations are atomic. */
class LanguageWorkspace {
    private val mutable=MutableStateFlow(LanguageWorkspaceState())
    val state=mutable.asStateFlow()

    fun bind(original:LanguageContent,target:String) {
        val subject=WorkspaceSubject(original,target)
        mutable.update { if(it.subject==subject)it else LanguageWorkspaceState(subject,serial=it.serial+1,contentVersion=it.serial+1) }
    }
    fun updateResources(subject:WorkspaceSubject,plan:WorkspaceResourcePlan) {
        require(subject==plan.subject)
        mutable.update { if(it.subject==subject)it.copy(resources=plan) else it }
    }
    /** Focus is presentation state, not a result invalidation or task cancellation. */
    fun selectPassage(passage:WorkspacePassage) {
        mutable.update { s->
            val subject=checkNotNull(s.subject)
            require(passage.text(subject.original.text).isNotBlank()){"Empty selection"}
            if(s.passage==passage)s else {
                val parent=s.passage
                val fromAnalysis=(parent==null || parent.start<=passage.start && passage.end<=parent.end) &&
                    listOf(WorkspaceTaskKind.SYNTAX,WorkspaceTaskKind.TEXT_ANALYSIS).any{s[it]?.phase==WorkspacePhase.COMPLETE}
                val parents=if(!fromAnalysis)s.selectionParents else {
                    val map=s.selectionParents.toMutableMap()
                    map.remove(passage)
                    map[passage]=parent
                    if(map.size>MAX_OPERATIONS)map.remove(map.keys.first())
                    map.toMap()
                }
                s.copy(passage=passage,selectionParents=parents)
            }
        }
    }
    fun clearSelection(){mutable.update{it.copy(passage=null)}}
    fun invalidate() { mutable.update { LanguageWorkspaceState(serial=it.serial+1,contentVersion=it.serial+1) } }
    fun clear(kind:WorkspaceTaskKind){mutable.update{it.copy(scopedOperations=it.scopedOperations-it.key(kind),serial=it.serial+1)}}
    fun beginTranslation(options:WorkspaceOperationOptions):WorkspaceTicket {
        val snapshot=mutable.value
        return begin(snapshot.key(WorkspaceTaskKind.TRANSLATION,null).copy(options=options.frozen()))
    }
    fun begin(kind:WorkspaceTaskKind):WorkspaceTicket {
        val snapshot=mutable.value
        if(snapshot.subject?.kind==LanguageInputKind.LONG_TEXT && kind!=WorkspaceTaskKind.TRANSLATION)
            checkNotNull(snapshot.passage){"Select a document passage"}
        return begin(snapshot.key(kind))
    }
    fun begin(request:WorkspaceOperationKey):WorkspaceTicket {
        val key=request.copy(options=request.options.frozen())
        while(true){
            val before=mutable.value
            val subject=checkNotNull(before.subject){"No workspace content"}
            require(key.contentVersion==before.contentVersion){"Operation belongs to an old content revision"}
            val scoped=subject.scoped(key.range)
            require(WorkspaceOperationPolicy.allowed(scoped,key.kind)){"Operation is not available for this content"}
            val attempt=before.serial+1
            val stage=WorkspaceOperationState(attempt,WorkspacePhase.RUNNING)
            // Bound completed results while never evicting running or awaiting-resource intent.
            val protected=before.scopedOperations.filterValues{it.phase in setOf(WorkspacePhase.RUNNING,WorkspacePhase.NEEDS_RESOURCES)}.keys
            val activeTranslation=before.key(WorkspaceTaskKind.TRANSLATION,null)
            val operations=before.scopedOperations.toMutableMap()
            if(key !in operations && operations.size>=MAX_OPERATIONS){
                val victim=operations.entries.filter{it.key !in protected && it.key!=activeTranslation}
                    .minByOrNull{it.value.attempt}?.key
                check(victim!=null){"Too many pending language operations; finish or cancel one first"}
                operations.remove(victim)
            }
            operations[key]=stage
            val next=before.copy(scopedOperations=operations.toMap(),serial=attempt,
                translationOptions=if(key.kind==WorkspaceTaskKind.TRANSLATION && key.range==null)key.options else before.translationOptions)
            if(mutable.compareAndSet(before,next))return WorkspaceTicket(this,subject,key,attempt)
        }
    }
    fun active(ticket:WorkspaceTicket):Boolean {
        val s=mutable.value
        return ticket.owner===this && s.subject==ticket.subject && s.operation(ticket.key)?.let{
            it.attempt==ticket.attempt && it.phase==WorkspacePhase.RUNNING
        }==true
    }
    private fun finish(ticket:WorkspaceTicket,phase:WorkspacePhase,result:LanguageLookup?=null,error:String?=null,preparation:WorkspaceAvailability?=null):Boolean {
        if(ticket.owner!==this)return false
        while(true){
            val s=mutable.value
            if(s.subject!=ticket.subject || s.operation(ticket.key)?.let{it.attempt==ticket.attempt && it.phase==WorkspacePhase.RUNNING}!=true)return false
            val next=s.copy(scopedOperations=s.scopedOperations+(ticket.key to WorkspaceOperationState(ticket.attempt,phase,result,error,preparation)))
            if(mutable.compareAndSet(s,next))return true
        }
    }
    fun cancel(ticket:WorkspaceTicket){finish(ticket,WorkspacePhase.CANCELLED)}
    /** No engine is opened for an unready task. The original intent remains bound to
     * its subject and may resume only after a verified inventory change. */
    fun admit(ticket:WorkspaceTicket,availability:WorkspaceAvailability):Boolean {
        if(!active(ticket))return false
        return when(availability.status){
            WorkspaceResourceStatus.READY->true
            WorkspaceResourceStatus.NEEDS_RESOURCES->{finish(ticket,WorkspacePhase.NEEDS_RESOURCES,preparation=availability);false}
            WorkspaceResourceStatus.UNAVAILABLE->{finish(ticket,WorkspacePhase.UNAVAILABLE,error="No compatible runtime for this operation",preparation=availability);false}
        }
    }
    fun pendingReady(availability:(WorkspaceTaskKind)->WorkspaceAvailability):Set<WorkspaceTaskKind> =
        state.value.operations.filter{(kind,stage)->stage.phase==WorkspacePhase.NEEDS_RESOURCES && availability(kind).ready}.keys
    fun pendingReadyKeys(availability:(WorkspaceOperationKey)->WorkspaceAvailability):Set<WorkspaceOperationKey> =
        state.value.scopedOperations.filter{(key,stage)->stage.phase==WorkspacePhase.NEEDS_RESOURCES && availability(key).ready}.keys
    fun cancelPending(kind:WorkspaceTaskKind)=cancelPending(state.value.key(kind))
    fun cancelPending(key:WorkspaceOperationKey){
        mutable.update{s->
            val stage=s.operation(key)
            if(stage?.phase==WorkspacePhase.NEEDS_RESOURCES)s.copy(scopedOperations=s.scopedOperations+(key to stage.copy(phase=WorkspacePhase.CANCELLED,preparation=null)))else s
        }
    }
    fun cancelPendingEnrichment(){
        mutable.update{s->s.copy(scopedOperations=s.scopedOperations.mapValues{(key,stage)->
            if((key.kind!=WorkspaceTaskKind.TRANSLATION || key.range!=null) && stage.phase==WorkspacePhase.NEEDS_RESOURCES)
                stage.copy(phase=WorkspacePhase.CANCELLED,preparation=null) else stage
        })}
    }
    fun fail(ticket:WorkspaceTicket,message:String){finish(ticket,WorkspacePhase.FAILED,error=message)}
    fun complete(ticket:WorkspaceTicket,result:LanguageLookup):Boolean {
        if(!active(ticket))return false
        require(result.original==ticket.operationOriginal && result.kind==LanguageInputPolicy.classify(ticket.operationOriginal.text))
        result.translation?.let { require(it==result.original.translated(it.text,ticket.subject.target) && it.text.isNotBlank()) }
        if(ticket.kind==WorkspaceTaskKind.TRANSLATION)require(result.translation!=null)
        if(ticket.kind==WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)require(result.structuredExplanation!=null)
        // A legitimate empty dictionary result is success. If every attempted
        // sub-stage failed, keep its diagnostic result but do not report success.
        if(result.issues.isNotEmpty() && result.completedStages.isEmpty())
            return finish(ticket,WorkspacePhase.FAILED,result,result.issues.values.joinToString("; "))
        return finish(ticket,WorkspacePhase.COMPLETE,result)
    }
    /** Used only to restore previously persisted, identity-checked draft/history results. */
    fun restoreTranslation(original:LanguageContent,target:String,text:String) {
        if(text.isBlank())return
        val subject=WorkspaceSubject(original,target)
        mutable.update { s->
            if(s.subject!=subject || s[WorkspaceTaskKind.TRANSLATION]!=null)s
            else s.copy(scopedOperations=s.scopedOperations+(s.key(WorkspaceTaskKind.TRANSLATION) to
                WorkspaceOperationState(s.serial+1,WorkspacePhase.COMPLETE,
                    LanguageLookup(original,subject.kind,translation=original.translated(text,target)))),serial=s.serial+1)
        }
    }
    private fun completedEvidence(ticket:WorkspaceTicket):LanguageLookup{
        val snapshot=mutable.value
        if(snapshot.subject!=ticket.subject || snapshot.contentVersion!=ticket.key.contentVersion ||
            snapshot.operation(ticket.key)?.let{it.attempt==ticket.attempt && it.phase==WorkspacePhase.RUNNING}!=true)
            throw CancellationException("Workspace task superseded")
        return snapshot.completedEvidence(ticket.passage)
    }
    /** Explicit explanation uses available evidence from the same subject, not a
     * mandatory dependency chain. The selected operation never erases other results. */
    suspend fun execute(ticket:WorkspaceTicket,ports:WorkspacePorts):LanguageLookup {
        val original=ticket.operationOriginal
        val target=ticket.subject.target
        val kind=LanguageInputPolicy.classify(original.text)
        try {
            currentCoroutineContext().ensureActive()
            if(!active(ticket))throw CancellationException("Workspace task superseded")
            require(WorkspaceOperationPolicy.withinCurrentLimits(WorkspaceSubject(original,target),ticket.kind)){
                "Select a shorter supported passage for this operation"
            }
            ports.resources?.let{plan->
                require(plan.subject==ticket.subject){"Resource plan belongs to different workspace content"}
                if(!active(ticket))throw CancellationException("Workspace task superseded")
                updateResources(ticket.subject,plan)
                if(ticket.kind!=WorkspaceTaskKind.TRANSLATION){
                    val availability=plan.availability(ticket.kind,ticket.passage)
                    if(!availability.ready)throw WorkspaceResourceException(availability)
                }
            }
            val result=when(ticket.kind){
                WorkspaceTaskKind.TRANSLATION -> {
                    val adapter=if(original.language==target) null else checkNotNull(ports.translate){"Translation unavailable"}
                    val output=TranslationTask.execute(original,target,adapter?.let{call->TranslationPort { content,to->call(content,to) }})
                    LanguageLookup(original,kind,translation=output)
                }
                WorkspaceTaskKind.LEXICAL_LOOKUP,WorkspaceTaskKind.TEXT_ANALYSIS -> {
                    val analyze=ticket.kind==WorkspaceTaskKind.TEXT_ANALYSIS
                    val reader=ports.openLexicon?.invoke(original.language)
                    try {
                        if(reader==null && (!analyze || ports.syntax==null))error("Prepare language analysis resources")
                        val components=ports.resources?.lexicalComponents()?:LexicalComponents()
                        val value=LanguageUnderstandingTask.executeAvailable(original,target,reader,
                            includeTextAnalysis=analyze,analyzeSyntax=if(analyze)ports.syntax else null,components=components)
                        // The editor's combined lexical action and the dictionary
                        // button must use the same exact parent-occurrence evidence.
                        // A parser hypothesis is not spelling or morphology attestation.
                        if(!analyze && reader!=null && "dictionary" in value.completedStages){
                            val context=completedEvidence(ticket).contextWord
                            try{
                                value.copy(hits=DictionaryTask.withContextLemma(original.language,original.text,reader,value.hits,context),
                                    contextWord=context)
                            }catch(e:CancellationException){throw e}
                            catch(e:Exception){value.copy(issues=value.issues+("context-dictionary" to (e.message?:"Context lookup failed")),contextWord=context)}
                        }else value
                    } finally { reader?.close() }
                }
                WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.SPELLING,WorkspaceTaskKind.MORPHOLOGY -> {
                    val evidence=completedEvidence(ticket)
                    val reader=checkNotNull(ports.openIndependent?.invoke(ticket.kind,original.language)){"Prepare resources for ${ticket.kind}"}
                    try{
                        when(ticket.kind){
                            WorkspaceTaskKind.DICTIONARY->{
                                val direct=DictionaryTask.direct(original.language,original.text,reader)
                                val context=evidence.contextWord
                                val attested=DictionaryTask.withLemmas(original.language,original.text,reader,direct,evidence.morphology)
                                val hits=DictionaryTask.withContextLemma(original.language,original.text,reader,attested,context)
                                LanguageLookup(original,kind,hits=hits,contextWord=context,completedStages=setOf("dictionary"))
                            }
                            WorkspaceTaskKind.SPELLING->{
                                val assessment=SpellingTask.assess(original.language,original.text,reader,
                                    evidence.hits.any{it.attestedForm} || evidence.morphology.isNotEmpty())
                                LanguageLookup(original,kind,suggestions=assessment.suggestions,spelling=assessment,completedStages=setOf("spelling"))
                            }
                            WorkspaceTaskKind.MORPHOLOGY->{
                                val lemma=ticket.key.options.inflectionLemma
                                if(lemma!=null)LanguageLookup(original,kind,paradigm=MorphologyTask.paradigm(original.language,lemma,reader,page=ticket.key.options.inflectionPage),completedStages=setOf("morphology"))
                                else LanguageLookup(original,kind,morphology=MorphologyTask.execute(original.language,original.text,reader,evidence.hits),completedStages=setOf("morphology"))
                            }
                            else->error("Not a lexical capability")
                        }
                    }finally{reader.close()}
                }
                WorkspaceTaskKind.SYNTAX -> {
                    val adapter=checkNotNull(ports.independentSyntax){"Prepare syntax resources"}
                    LanguageLookup(original,kind,syntax=SyntaxTask.execute(original,SyntaxPort { adapter(it) }),completedStages=setOf("syntax"))
                }
                WorkspaceTaskKind.LANGUAGE_UNDERSTANDING -> {
                    val explain=checkNotNull(ports.explain){"Understanding unavailable"}
                    if(!active(ticket))throw CancellationException("Workspace task superseded")
                    val evidence=completedEvidence(ticket)
                    val explanation=UnderstandingTask.execute(evidence,UnderstandingPort { explain(it) })
                    evidence.copy(explanation=explanation.meaning,explanationSource=explanation.source,structuredExplanation=explanation)
                }
                else -> error("Capture/voice use their existing platform input/output owners")
            }
            currentCoroutineContext().ensureActive()
            if(!complete(ticket,result))throw CancellationException("Workspace task superseded")
            return result
        } catch(e:CancellationException){cancel(ticket);throw e}
        catch(e:WorkspaceResourceException){admit(ticket,e.availability);throw e}
        catch(e:Exception){fail(ticket,e.message?:e.toString());throw e}
        catch(e:LinkageError){fail(ticket,e.message?:e.toString());throw e}
    }
    companion object {
        const val MAX_OPERATIONS=256
        val contentOperations=setOf(WorkspaceTaskKind.TRANSLATION,WorkspaceTaskKind.LEXICAL_LOOKUP,
            WorkspaceTaskKind.TEXT_ANALYSIS,WorkspaceTaskKind.LANGUAGE_UNDERSTANDING,WorkspaceTaskKind.DICTIONARY,
            WorkspaceTaskKind.SPELLING,WorkspaceTaskKind.MORPHOLOGY,WorkspaceTaskKind.SYNTAX)
    }
}
