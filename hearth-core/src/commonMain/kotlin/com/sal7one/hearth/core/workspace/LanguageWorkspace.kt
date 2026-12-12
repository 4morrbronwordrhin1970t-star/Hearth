package com.sal7one.hearth.core.workspace

import com.sal7one.hearth.core.tasks.*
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
            WorkspaceTaskKind.TEXT_ANALYSIS->subject.kind in setOf(LanguageInputKind.PHRASE,LanguageInputKind.SENTENCE) ||
                subject.kind==LanguageInputKind.WORD && subject.original.language=="zh" && subject.original.text.length>1
            WorkspaceTaskKind.LANGUAGE_UNDERSTANDING->subject.kind!=LanguageInputKind.LONG_TEXT
            else->false
        }
    }
    fun automatic(subject:WorkspaceSubject)=setOf(WorkspaceTaskKind.LEXICAL_LOOKUP).filter{allowed(subject,it)}.toSet()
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
    val operations:Map<WorkspaceTaskKind,WorkspaceOperationState> = emptyMap(),
    val resources:WorkspaceResourcePlan?=null,
    internal val serial:Long=0
) {
    operator fun get(kind:WorkspaceTaskKind)=operations[kind]
    val translation get()=get(WorkspaceTaskKind.TRANSLATION)?.result?.translation
}
class WorkspaceTicket internal constructor(internal val owner:LanguageWorkspace,val subject:WorkspaceSubject,val kind:WorkspaceTaskKind,val attempt:Long)

/** The platform resolves ports using the existing inventory/router and owns native leases.
 * This is a boundary, not another registry or a separate per-capability pipeline. */
data class WorkspacePorts(
    val translate:(suspend (LanguageContent,String)->LanguageContent)?=null,
    val openLexicon:(suspend (String)->LexiconReader?)?=null,
    val syntax:(suspend (LanguageContent)->SyntaxAnalysis?)?=null,
    val explain:(suspend (LanguageLookup)->LanguageExplanation)?=null,
    val resources:WorkspaceResourcePlan?=null
)

/** One subject and one result ledger per workspace. Tickets reject stale completions,
 * including repeated attempts on identical text. All mutations are atomic. */
class LanguageWorkspace {
    private val mutable=MutableStateFlow(LanguageWorkspaceState())
    val state=mutable.asStateFlow()

    fun bind(original:LanguageContent,target:String) {
        val subject=WorkspaceSubject(original,target)
        mutable.update { if(it.subject==subject)it else LanguageWorkspaceState(subject,serial=it.serial+1) }
    }
    fun updateResources(subject:WorkspaceSubject,plan:WorkspaceResourcePlan) {
        require(subject==plan.subject)
        mutable.update { if(it.subject==subject)it.copy(resources=plan) else it }
    }
    fun invalidate() { mutable.update { LanguageWorkspaceState(serial=it.serial+1) } }
    fun clear(kind:WorkspaceTaskKind){mutable.update{it.copy(operations=it.operations-kind,serial=it.serial+1)}}
    fun begin(kind:WorkspaceTaskKind):WorkspaceTicket {
        while(true){
            val before=mutable.value
            val subject=checkNotNull(before.subject){"No workspace content"}
            require(WorkspaceOperationPolicy.allowed(subject,kind)){"Operation is not available for this content"}
            val attempt=before.serial+1
            val stage=WorkspaceOperationState(attempt,WorkspacePhase.RUNNING)
            val next=before.copy(operations=before.operations+(kind to stage),serial=attempt)
            if(mutable.compareAndSet(before,next))return WorkspaceTicket(this,subject,kind,attempt)
        }
    }
    fun active(ticket:WorkspaceTicket):Boolean {
        val s=mutable.value
        return ticket.owner===this && s.subject==ticket.subject && s[ticket.kind]?.let{
            it.attempt==ticket.attempt && it.phase==WorkspacePhase.RUNNING
        }==true
    }
    private fun finish(ticket:WorkspaceTicket,phase:WorkspacePhase,result:LanguageLookup?=null,error:String?=null,preparation:WorkspaceAvailability?=null):Boolean {
        if(ticket.owner!==this)return false
        while(true){
            val s=mutable.value
            if(s.subject!=ticket.subject || s[ticket.kind]?.let{it.attempt==ticket.attempt && it.phase==WorkspacePhase.RUNNING}!=true)return false
            val next=s.copy(operations=s.operations+(ticket.kind to WorkspaceOperationState(ticket.attempt,phase,result,error,preparation)))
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
    fun cancelPending(kind:WorkspaceTaskKind){
        mutable.update{s->
            val stage=s[kind]
            if(stage?.phase==WorkspacePhase.NEEDS_RESOURCES)s.copy(operations=s.operations+(kind to stage.copy(phase=WorkspacePhase.CANCELLED,preparation=null)))else s
        }
    }
    fun fail(ticket:WorkspaceTicket,message:String){finish(ticket,WorkspacePhase.FAILED,error=message)}
    fun complete(ticket:WorkspaceTicket,result:LanguageLookup):Boolean {
        if(!active(ticket))return false
        require(result.original==ticket.subject.original && result.kind==ticket.subject.kind)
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
            else s.copy(operations=s.operations+(WorkspaceTaskKind.TRANSLATION to
                WorkspaceOperationState(s.serial+1,WorkspacePhase.COMPLETE,
                    LanguageLookup(original,subject.kind,translation=original.translated(text,target)))),serial=s.serial+1)
        }
    }
    /** Explicit explanation uses available evidence from the same subject, not a
     * mandatory dependency chain. The selected operation never erases other results. */
    suspend fun execute(ticket:WorkspaceTicket,ports:WorkspacePorts):LanguageLookup {
        val original=ticket.subject.original
        val target=ticket.subject.target
        val kind=ticket.subject.kind
        try {
            currentCoroutineContext().ensureActive()
            if(!active(ticket))throw CancellationException("Workspace task superseded")
            ports.resources?.let{plan->
                require(plan.subject==ticket.subject){"Resource plan belongs to different workspace content"}
                if(!active(ticket))throw CancellationException("Workspace task superseded")
                updateResources(ticket.subject,plan)
                if(ticket.kind!=WorkspaceTaskKind.TRANSLATION){
                    val availability=plan.availability(ticket.kind)
                    if(!availability.ready)throw WorkspaceResourceException(availability)
                }
            }
            val result=when(ticket.kind){
                WorkspaceTaskKind.TRANSLATION -> {
                    val adapter=if(original.language==target) null else checkNotNull(ports.translate){"Translation unavailable"}
                    val output=TaskService.execute<Unit>(acquire={original},target=target,
                        translation={content,to->adapter?.invoke(content,to)?:content.translated(content.text,to)}).text
                    LanguageLookup(original,kind,translation=output)
                }
                WorkspaceTaskKind.LEXICAL_LOOKUP,WorkspaceTaskKind.TEXT_ANALYSIS -> {
                    val analyze=ticket.kind==WorkspaceTaskKind.TEXT_ANALYSIS
                    val reader=ports.openLexicon?.invoke(original.language)
                    try {
                        if(reader==null && (!analyze || ports.syntax==null))error("Prepare language analysis resources")
                        val value=LanguageUnderstandingTask.execute(original,target,reader,
                            includeTextAnalysis=analyze,analyzeSyntax=if(analyze)ports.syntax else null)
                        if(analyze && value.tokens.isEmpty() && original.language=="zh" && reader!=null)
                            value.copy(tokens=LexicalTextAnalysis.analyze(original.language,original.text,reader),completedStages=value.completedStages+"text-analysis")
                        else value
                    } finally { reader?.close() }
                }
                WorkspaceTaskKind.LANGUAGE_UNDERSTANDING -> {
                    val explain=checkNotNull(ports.explain){"Understanding unavailable"}
                    val snapshot=mutable.value
                    if(!active(ticket))throw CancellationException("Workspace task superseded")
                    val lookup=snapshot[WorkspaceTaskKind.LEXICAL_LOOKUP]?.result
                    val analysis=snapshot[WorkspaceTaskKind.TEXT_ANALYSIS]?.result
                    val evidence=LanguageLookup(original,kind,
                        hits=lookup?.hits.orEmpty().ifEmpty{analysis?.hits.orEmpty()},
                        morphology=lookup?.morphology.orEmpty().ifEmpty{analysis?.morphology.orEmpty()},
                        tokens=analysis?.tokens.orEmpty(),syntax=analysis?.syntax,translation=snapshot.translation)
                    val explanation=explain(evidence)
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
        val contentOperations=setOf(WorkspaceTaskKind.TRANSLATION,WorkspaceTaskKind.LEXICAL_LOOKUP,
            WorkspaceTaskKind.TEXT_ANALYSIS,WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
    }
}
