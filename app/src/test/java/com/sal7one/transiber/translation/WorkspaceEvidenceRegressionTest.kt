package com.sal7one.transiber.translation

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WorkspaceEvidenceRegressionTest {
    private val a=LexiconSource("fixture-a","1","test","zh")
    private val b=LexiconSource("fixture-b","2","test","en")
    private val c=LexiconSource("fixture-c","3","test","de")
    private fun hit(id:String,pos:String,source:LexiconSource,lines:List<String>,
        word:String="read",language:String="en",match:LexicalMatch=LexicalMatch.EXACT)=
        LexicalHit(LexicalEntry(id,word,language,pos,"{}",source,pronunciations=lines),match,"read")
    private fun lookup(hits:List<LexicalHit>)=LanguageLookup(LanguageContent("doc","read","en",ContentOrigin.TYPED),LanguageInputKind.WORD,hits=hits)

    @Test fun unknownPosUsesOnlyUnambiguousSpellingAndKeepsSource(){
        val unknown=hit("1","unknown",a,emptyList())
        val verb=hit("2","verb",b,listOf("IPA (US): /riːd/","IPA (UK): /riːd/"))
        val otherLanguage=hit("3","noun",c,listOf("IPA: unrelated"),language="de")
        val anotherSpelling=hit("4","noun",c,listOf("IPA: unrelated"),word="ready")
        val r=lookup(listOf(unknown,verb,otherLanguage,anotherSpelling)).dictionaryReading(unknown)
        assertEquals(verb.entry.pronunciations,r.reading.lines)
        assertEquals(listOf(b),r.sources)
        assertFalse(r.reading.headwordOnly)
        assertEquals("unknown",unknown.entry.pos)
    }
    @Test fun silentCompetingPosBlocksCrossHomographFallback(){
        val unknown=hit("1","unknown",a,emptyList())
        val verb=hit("2","verb",b,listOf("IPA: /riːd/"))
        val noun=hit("3","noun",c,emptyList())
        val r=lookup(listOf(unknown,verb,noun))
        assertTrue(r.dictionaryReading(unknown).reading.lines.isEmpty())
        assertTrue(r.dictionaryReading(noun).reading.lines.isEmpty())
        assertEquals(verb.entry.pronunciations,r.dictionaryReading(verb).reading.lines)
    }
    @Test fun inflectedReadingCannotBecomeSurfaceReading(){
        val surface=hit("1","unknown",a,listOf("IPA: /rɛd/"),word="read")
        val lemma=hit("2","verb",b,listOf("IPA: /riːd/"),word="read",match=LexicalMatch.INFLECTED)
        val original=LanguageContent("doc","reading","en",ContentOrigin.TYPED)
        val actual=surface.copy(entry=surface.entry.copy(word="reading"),surface="reading")
        val r=LanguageLookup(original,LanguageInputKind.WORD,hits=listOf(actual,lemma))
        assertEquals(actual.entry.pronunciations,r.dictionaryReading(actual).reading.lines)
        assertTrue(r.dictionaryReading(lemma).reading.headwordOnly)
    }
    @Test fun parentEvidenceIsExactAndKeepsOccurrenceAndTranslation()=runBlocking{
        val original=LanguageContent("doc","I saw a saw","en",ContentOrigin.TYPED)
        val w=LanguageWorkspace()
        w.bind(original,"zh")
        w.restoreTranslation(original,"zh","全文譯文")
        val parent=w.begin(SYNTAX)
        val v=SyntaxWord(2,"saw","see","VERB","VBD",mapOf("Tense" to "Past"),0,"root",SyntaxTextRange(2,5))
        val n=SyntaxWord(4,"saw","saw","NOUN","NN",emptyMap(),2,"obj",SyntaxTextRange(8,11))
        val parsed=SyntaxAnalysis(listOf(SyntaxSentence(original.text,listOf(v,n))),b)
        assertTrue(w.complete(parent,LanguageLookup(parent.operationOriginal,LanguageInputPolicy.classify(original.text),syntax=parsed,completedStages=setOf("syntax"))))
        val one=WorkspacePassage(2,5)
        val two=WorkspacePassage(8,11)
        w.selectPassage(one)
        assertEquals("see",WorkspaceSelection.evidence(w.state.value,one).syntax?.word?.lemma)
        val reader=object:LexiconReader {
            override suspend fun lookup(language:String,word:String)=if(word=="see")listOf(hit("see","verb",a,listOf("IPA: /siː/"),word="see")) else emptyList()
            override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
            override fun close()=Unit
        }
        val result=w.execute(w.begin(DICTIONARY),WorkspacePorts(openIndependent={_,_->reader}))
        assertEquals("see",result.hits.single().entry.word)
        assertTrue(result.hits.single().pronunciationFor("saw").headwordOnly)
        w.selectPassage(two)
        val ctx=WorkspaceSelection.evidence(w.state.value,two).syntax
        assertEquals("saw",ctx?.word?.lemma)
        assertEquals("saw",ctx?.headForm)
        assertEquals(b,ctx?.source)
        assertTrue(w.execute(w.begin(DICTIONARY),WorkspacePorts(openIndependent={_,_->reader})).hits.isEmpty())
        assertEquals("全文譯文",w.state.value.translation?.text)
        assertNull(WorkspaceSelection.evidence(w.state.value,WorkspacePassage(2,4)).syntax)
        assertNull(WorkspaceSelection.occurrence(original.text,null,2,5,"see"))
        w.bind(original.copy(text="different"),"zh")
        assertNull(WorkspaceSelection.evidence(w.state.value,one).syntax)
    }
}
