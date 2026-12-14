package com.sal7one.hearth.core.workspace

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.LanguageInputPolicy
import com.sal7one.hearth.core.tasks.UnderstandingPrompt

/** Editor selection is a source range, never an edit, translation direction change
 * or a new document. The live editor text must match the bound source. */
object WorkspaceSelection {
    fun range(original:String,anchor:Int,focus:Int):WorkspacePassage? {
        val start=minOf(anchor,focus)
        val end=maxOf(anchor,focus)
        if(start<0 || end>original.length || end<=start)return null
        return runCatching{WorkspacePassage(start,end).takeIf{it.text(original).isNotBlank()}}.getOrNull()
    }

    /** Convert one exact local surface interval to document coordinates. */
    fun occurrence(original:String,parent:WorkspacePassage?,start:Int,end:Int,form:String):WorkspacePassage? {
        if(start<0 || end<=start || end>(parent?.let{it.end-it.start}?:original.length))return null
        val offset=parent?.start?:0
        return range(original,offset+start,offset+end)?.takeIf{it.text(original)==form}
    }

    data class Evidence(val token:AnalyzedToken?=null,val syntax:ContextWord?=null)
    fun evidence(state:LanguageWorkspaceState,selection:WorkspacePassage?):Evidence {
        val subject=state.subject?:return Evidence()
        val text=subject.original.text
        val child=selection?:return Evidence()
        val preferred=state.selectionParents[child]
        val candidates=state.scopedOperations.entries.filter{(key,stage)->
            val parent=key.range
            key.contentVersion==state.contentVersion && key.kind in setOf(WorkspaceTaskKind.SYNTAX,WorkspaceTaskKind.TEXT_ANALYSIS) &&
                stage.phase==WorkspacePhase.COMPLETE && stage.result!=null && parent!=child &&
                (parent==null || parent.start<=child.start && child.end<=parent.end)
        }.sortedWith(compareBy<Map.Entry<WorkspaceOperationKey,WorkspaceOperationState>>{
            child in state.selectionParents && it.key.range!=preferred
        }.thenBy{it.key.range?.let{p->p.end-p.start}?:text.length}.thenByDescending{it.value.attempt})
        var token:AnalyzedToken?=null
        var syntax:ContextWord?=null
        for((key,stage) in candidates){
            val result=stage.result?:continue
            if(result.original!=subject.scoped(key.range).original)continue
            val offset=key.range?.start?:0
            val start=child.start-offset
            val end=child.end-offset
            if(token==null)token=result.tokens.singleOrNull{it.start==start && it.end==end &&
                occurrence(text,key.range,start,end,it.text)==child}?.copy(start=0,end=end-start)
            val parse=result.syntax
            if(syntax==null && parse!=null){
                val local=SyntaxTextRange(start,end)
                for(sentence in parse.sentences){
                    val word=sentence.words.singleOrNull{it.range==local && it.upos!="PUNCT" &&
                        occurrence(text,key.range,start,end,it.form)==child}?:continue
                    syntax=ContextWord(word,sentence.words.firstOrNull{it.id==word.head}?.form,parse.source,parse.corrections[local])
                    break
                }
            }
            if(token!=null && syntax!=null)break
        }
        return Evidence(token,syntax)
    }

    /** No model runs just because the cursor moves. This is used only by the
     * explicit Analyze selection command; long selections retain their identity. */
    fun recommended(text:String):WorkspaceTaskKind? {
        if(text.isBlank())return null
        return when(LanguageInputPolicy.classify(text)){
            LanguageInputKind.WORD,LanguageInputKind.PHRASE->
                if(text.length<=160)WorkspaceTaskKind.LEXICAL_LOOKUP
                else if(text.length<=UnderstandingPrompt.MAX_INPUT)WorkspaceTaskKind.TEXT_ANALYSIS else null
            LanguageInputKind.SENTENCE,LanguageInputKind.LONG_TEXT->
                if(text.length<=UnderstandingPrompt.MAX_INPUT)WorkspaceTaskKind.TEXT_ANALYSIS else null
        }
    }

    fun shouldRequest(state:LanguageWorkspaceState,kind:WorkspaceTaskKind):Boolean =
        state[kind]?.phase !in setOf(WorkspacePhase.RUNNING,WorkspacePhase.COMPLETE,WorkspacePhase.NEEDS_RESOURCES)

    /** Reopen actual work on the same revision, including pending work.
     * Do not flatten ranges by their text: repeated words are distinct occurrences. */
    fun recent(state:LanguageWorkspaceState,limit:Int=8):List<WorkspacePassage>{
        require(limit in 1..32)
        return state.scopedOperations.entries.asSequence()
            .filter{it.key.contentVersion==state.contentVersion && it.key.range!=null &&
                it.value.phase in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.RUNNING,WorkspacePhase.NEEDS_RESOURCES,WorkspacePhase.FAILED)}
            .sortedByDescending{it.value.attempt}.mapNotNull{it.key.range}.distinct().take(limit).toList()
    }

    fun subPassages(original:String,range:WorkspacePassage):List<WorkspacePassage> =
        WorkspacePassages.split(range.text(original)).map{WorkspacePassage(range.start+it.start,range.start+it.end)}
}
