package com.sal7one.transiber.translation

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class WorkspaceEditorSelectionTest {
    @Test fun selectionPreservesExactOccurrenceAndUnicode(){
        val text="word 😀 word"
        assertEquals(WorkspacePassage(0,4),WorkspaceSelection.range(text,4,0))
        assertEquals(WorkspacePassage(8,12),WorkspaceSelection.range(text,8,12))
        assertNull(WorkspaceSelection.range(text,5,6))
        assertNull(WorkspaceSelection.range(text,4,5))
        assertNull(WorkspaceSelection.range(text,-1,4))
        assertNull(WorkspaceSelection.range(text,8,13))
        assertEquals("😀",WorkspaceSelection.range(text,5,7)?.text(text))
    }

    @Test fun reopenPriorSelectionWithoutLosingTranslation(){
        val original=LanguageContent("doc","word and word","en",ContentOrigin.TYPED)
        val w=LanguageWorkspace()
        w.bind(original,"zh")
        w.restoreTranslation(original,"zh","詞和詞")
        val first=WorkspacePassage(0,4)
        val second=WorkspacePassage(9,13)
        val kind=WorkspaceTaskKind.LEXICAL_LOOKUP
        w.selectPassage(first)
        assertTrue(WorkspaceSelection.shouldRequest(w.state.value,kind))
        val one=w.begin(kind)
        w.complete(one,LanguageLookup(one.operationOriginal,LanguageInputKind.WORD))
        w.selectPassage(second)
        assertTrue(WorkspaceSelection.shouldRequest(w.state.value,kind))
        val two=w.begin(kind)
        w.admit(two,WorkspaceAvailability(WorkspaceResourceStatus.NEEDS_RESOURCES,setOf("dictionary")))
        assertEquals(listOf(second,first),WorkspaceSelection.recent(w.state.value))
        w.selectPassage(first)
        assertFalse(WorkspaceSelection.shouldRequest(w.state.value,kind))
        assertEquals("詞和詞",w.state.value.translation?.text)
        assertEquals(WorkspacePhase.COMPLETE,w.state.value[kind]?.phase)
        assertEquals(WorkspacePhase.NEEDS_RESOURCES,w.state.value.operation(two.key)?.phase)
        w.clearSelection()
        assertEquals(original,w.state.value.subject?.original)
        w.bind(original.copy(text="edited"),"zh")
        assertTrue(WorkspaceSelection.recent(w.state.value).isEmpty())
    }

    @Test fun longSelectionKeepsIdentityAndOffersBoundedSubranges(){
        val body=("A sentence. ").repeat(100)
        val original="prefix "+body+" suffix"
        val range=WorkspacePassage(7,7+body.length)
        assertEquals(range,WorkspaceSelection.range(original,range.start,range.end))
        assertNull(WorkspaceSelection.recommended(range.text(original)))
        val parts=WorkspaceSelection.subPassages(original,range)
        assertTrue(parts.size>1)
        assertTrue(parts.all{it.start>=range.start && it.end<=range.end && it.text(original).length<=UnderstandingPrompt.MAX_INPUT})
        assertEquals(WorkspaceTaskKind.LEXICAL_LOOKUP,WorkspaceSelection.recommended("word"))
        assertEquals(WorkspaceTaskKind.TEXT_ANALYSIS,WorkspaceSelection.recommended("First sentence. Second sentence."))
    }

    @Test fun actualInputLimitsAreSharedAndDoNotLimitDocumentIdentity()=runBlocking{
        val text="A ".repeat(251)
        val original=LanguageContent("doc",text,"en",ContentOrigin.TYPED)
        val subject=WorkspaceSubject(original,"zh")
        assertTrue(WorkspaceOperationPolicy.withinCurrentLimits(subject,WorkspaceTaskKind.TRANSLATION))
        for(kind in listOf(WorkspaceTaskKind.TEXT_ANALYSIS,WorkspaceTaskKind.SYNTAX,WorkspaceTaskKind.LANGUAGE_UNDERSTANDING,WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.MORPHOLOGY))
            assertFalse(kind.name,WorkspaceOperationPolicy.withinCurrentLimits(subject,kind))
        val w=LanguageWorkspace();w.bind(original,"zh")
        w.selectPassage(WorkspacePassage(0,text.length))
        val ticket=w.begin(WorkspaceTaskKind.TEXT_ANALYSIS)
        assertEquals(text,ticket.operationOriginal.text)
        assertTrue(runCatching{w.execute(ticket,WorkspacePorts(openLexicon={error("Oversized input must not open a reader")}))}.isFailure)
        assertEquals(WorkspacePhase.FAILED,w.state.value[WorkspaceTaskKind.TEXT_ANALYSIS]?.phase)
        assertTrue(w.state.value[WorkspaceTaskKind.TEXT_ANALYSIS]?.error.orEmpty().contains("shorter"))
        val shorter=WorkspaceSelection.subPassages(text,WorkspacePassage(0,text.length)).first()
        w.selectPassage(shorter)
        assertTrue(w.active(w.begin(WorkspaceTaskKind.TEXT_ANALYSIS)))
        assertEquals(original,w.state.value.subject?.original)
    }
    @Test fun presentationUsesOnlyComponentsActuallyExecuted(){
        val original=LanguageContent("doc","horse","en",ContentOrigin.TYPED)
        val w=LanguageWorkspace();w.bind(original,"zh")
        val lookup=w.begin(WorkspaceTaskKind.LEXICAL_LOOKUP)
        val spelling=com.sal7one.hearth.core.tasks.spelling.SpellingAssessment("horse",
            com.sal7one.hearth.core.tasks.spelling.SpellingStatus.ATTESTED,emptyList())
        assertTrue(w.complete(lookup,LanguageLookup(original,LanguageInputKind.WORD,spelling=spelling,
            completedStages=setOf("spelling"),issues=mapOf("morphology" to "failed"))))
        assertNull(w.state.value.lexicalResult(WorkspaceTaskKind.DICTIONARY))
        assertNull(w.state.value.lexicalResult(WorkspaceTaskKind.MORPHOLOGY))
        assertEquals(spelling,w.state.value.lexicalResult(WorkspaceTaskKind.SPELLING)?.spelling)
        val dictionary=w.begin(WorkspaceTaskKind.DICTIONARY)
        assertTrue(w.complete(dictionary,LanguageLookup(original,LanguageInputKind.WORD,completedStages=setOf("dictionary"))))
        assertNotNull(w.state.value.lexicalResult(WorkspaceTaskKind.DICTIONARY))
        assertTrue(w.state.value.lexicalResult(WorkspaceTaskKind.DICTIONARY)!!.hits.isEmpty())
    }

    @Test fun shortMultiSentenceRangeActuallyRunsLexicalAnalysis()=runBlocking{
        val input=LanguageContent("doc","A word. A word.","en",ContentOrigin.TYPED)
        val source=LexiconSource("test","one","test","en")
        val lexicon=object:LexiconReader{
            override suspend fun lookup(language:String,word:String)=listOf(LexicalHit(
                LexicalEntry(word,word,language,"noun","{}",source),LexicalMatch.EXACT,word))
            override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
            override fun close()=Unit
        }
        val result=LanguageUnderstandingTask.execute(input,"zh",lexicon,includeTextAnalysis=true)
        assertEquals(listOf("A","word","A","word"),result.tokens.map{it.text})
        assertTrue("text-analysis" in result.completedStages)
    }
}
