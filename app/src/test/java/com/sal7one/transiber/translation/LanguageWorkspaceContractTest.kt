package com.sal7one.transiber.translation

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class LanguageWorkspaceContractTest {
    private fun content(text:String="horse",id:String="original")=LanguageContent(id,text,"en",ContentOrigin.TYPED)
    private fun workspace(text:String="horse")=LanguageWorkspace().apply{bind(content(text),"zh")}
    private fun translation(ticket:WorkspaceTicket,value:String)=LanguageLookup(ticket.subject.original,ticket.subject.kind,
        translation=ticket.subject.original.translated(value,ticket.subject.target))

    @Test fun translationDoesNotOpenAnyOptionalAdapter()=runBlocking{
        val w=workspace()
        w.execute(w.begin(TRANSLATION),WorkspacePorts(translate={c,t->c.translated("馬",t)},
            openLexicon={error("unexpected lexicon")},syntax={error("unexpected syntax")},explain={error("unexpected explanation")}))
        assertEquals("馬",w.state.value.translation?.text)
        assertEquals(setOf(TRANSLATION),w.state.value.operations.keys)
    }
    @Test fun lookupAnalysisAndUnderstandingDoNotEraseTranslation()=runBlocking{
        val w=workspace("the horse")
        w.execute(w.begin(TRANSLATION),WorkspacePorts(translate={c,t->c.translated("那匹馬",t)}))
        var closed=false
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String)=emptyList<LexicalHit>()
            override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
            override fun close(){closed=true}
        }
        w.execute(w.begin(LEXICAL_LOOKUP),WorkspacePorts(openLexicon={reader}))
        assertTrue(closed)
        w.execute(w.begin(TEXT_ANALYSIS),WorkspacePorts(syntax={error("syntax fixture failure")}))
        assertEquals("syntax fixture failure",w.state.value[TEXT_ANALYSIS]?.result?.issues?.get("syntax"))
        val result=w.execute(w.begin(LANGUAGE_UNDERSTANDING),WorkspacePorts(
            openLexicon={error("must not repeat lookup")},syntax={error("must not repeat syntax")},
            translate={_,_->error("must not repeat translation")},
            explain={evidence->assertEquals("那匹馬",evidence.translation?.text);LanguageExplanation("A noun phrase",source="fixture")}))
        assertEquals("A noun phrase",result.structuredExplanation?.meaning)
        assertEquals("那匹馬",w.state.value.translation?.text)
        assertEquals(4,w.state.value.operations.size)
    }
    @Test fun analysisFailureAndCancellationAreIndependent()=runBlocking{
        val w=workspace("a horse")
        w.execute(w.begin(TRANSLATION),WorkspacePorts(translate={c,t->c.translated("一匹馬",t)}))
        val explanation=w.begin(LANGUAGE_UNDERSTANDING)
        assertTrue(runCatching{w.execute(explanation,WorkspacePorts(explain={error("not installed")}))}.isFailure)
        assertEquals(WorkspacePhase.FAILED,w.state.value[LANGUAGE_UNDERSTANDING]?.phase)
        val analysis=w.begin(TEXT_ANALYSIS)
        w.cancel(analysis)
        assertEquals(WorkspacePhase.CANCELLED,w.state.value[TEXT_ANALYSIS]?.phase)
        assertEquals("一匹馬",w.state.value.translation?.text)
    }
    @Test fun previousAttemptAndPreviousSubjectCannotPublish(){
        val w=workspace()
        val first=w.begin(TRANSLATION)
        val retry=w.begin(TRANSLATION)
        w.complete(first,translation(first,"old"))
        assertNull(w.state.value.translation)
        w.complete(retry,translation(retry,"new"))
        assertEquals("new",w.state.value.translation?.text)
        val stale=w.begin(LANGUAGE_UNDERSTANDING)
        w.bind(content("different"),"zh")
        w.bind(content(),"zh")
        w.fail(stale,"late")
        assertTrue(w.state.value.operations.isEmpty())
        w.bind(content(),"fr")
        assertNull(w.state.value.translation)
    }
    @Test fun supersededRunningTaskCannotPublishEvenIfAdapterIgnoresCancellation()=runBlocking{
        val w=workspace()
        val ticket=w.begin(TRANSLATION)
        val entered=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>()
        val worker=async{runCatching{
            w.execute(ticket,WorkspacePorts(translate={c,t->entered.complete(Unit);release.await();c.translated("stale",t)}))
        }}
        entered.await()
        w.bind(content("new input"),"zh")
        release.complete(Unit)
        assertTrue(worker.await().exceptionOrNull() is CancellationException)
        assertTrue(w.state.value.operations.isEmpty())
    }
    @Test fun changingTranslationPreferenceClearsOnlyTranslation(){
        val w=workspace()
        val t=w.begin(TRANSLATION);w.complete(t,translation(t,"馬"))
        val lookup=w.begin(LEXICAL_LOOKUP)
        w.complete(lookup,LanguageLookup(lookup.subject.original,lookup.subject.kind))
        w.clear(TRANSLATION)
        assertNull(w.state.value.translation)
        assertEquals(WorkspacePhase.COMPLETE,w.state.value[LEXICAL_LOOKUP]?.phase)
    }
    @Test fun inputPolicySuggestsOnlyInexpensiveLookup(){
        assertEquals(setOf(LEXICAL_LOOKUP),WorkspaceOperationPolicy.automatic(WorkspaceSubject(content(),"zh")))
        assertTrue(WorkspaceOperationPolicy.automatic(WorkspaceSubject(content("A sentence."),"zh")).isEmpty())
        val document=workspace("a".repeat(600))
        assertTrue(runCatching{document.begin(LANGUAGE_UNDERSTANDING)}.isFailure)
        assertTrue(document.active(document.begin(TRANSLATION)))
    }
    @Test fun documentPassageKeepsFullTranslationAndResultsByRange()=runBlocking{
        val original=content("First sentence. Second sentence.")
        val w=LanguageWorkspace();w.bind(original,"zh")
        assertEquals(LanguageInputKind.LONG_TEXT,w.state.value.subject?.kind)
        w.execute(w.begin(TRANSLATION),WorkspacePorts(translate={c,t->c.translated("全文翻譯",t)}))
        val passages=WorkspacePassages.split(original.text)
        assertEquals(listOf("First sentence.","Second sentence."),passages.map{it.text(original.text)})
        assertTrue(runCatching{w.begin(TEXT_ANALYSIS)}.isFailure)
        w.selectPassage(passages[0])
        val old=w.begin(LANGUAGE_UNDERSTANDING)
        w.selectPassage(passages[1])
        assertTrue(w.active(old))
        w.execute(old,WorkspacePorts(explain={LanguageExplanation("First passage",source="fixture")}))
        w.execute(w.begin(LANGUAGE_UNDERSTANDING),WorkspacePorts(explain={e->
            assertEquals("Second sentence.",e.original.text)
            assertNull(e.translation)
            LanguageExplanation("Second passage",source="fixture")
        }))
        assertEquals("全文翻譯",w.state.value.translation?.text)
        assertEquals("Second sentence.",w.state.value[LANGUAGE_UNDERSTANDING]?.result?.original?.text)
        assertEquals(passages[1],w.state.value.passage)
        w.selectPassage(passages[0])
        assertEquals("First passage",w.state.value[LANGUAGE_UNDERSTANDING]?.result?.structuredExplanation?.meaning)
        assertEquals("全文翻譯",w.state.value.translation?.text)
    }
    @Test fun ticketCannotPublishIntoAnotherWorkspace(){
        val first=workspace();val second=workspace()
        val ticket=first.begin(TRANSLATION);val current=second.begin(TRANSLATION)
        assertFalse(second.complete(ticket,translation(ticket,"foreign")))
        assertTrue(second.active(current))
        assertTrue(second.complete(current,translation(current,"correct")))
        assertEquals("correct",second.state.value.translation?.text)
    }
    @Test fun sameLanguageNeedsNoEngineAndPreservesIdentity()=runBlocking{
        val original=content().copy(startMs=2,endMs=8)
        val w=LanguageWorkspace();w.bind(original,"en")
        w.execute(w.begin(TRANSLATION),WorkspacePorts())
        assertEquals(original,w.state.value.translation)
    }
}
