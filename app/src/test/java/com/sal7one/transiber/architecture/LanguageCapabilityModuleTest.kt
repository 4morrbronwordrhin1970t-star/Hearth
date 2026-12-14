package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.ResourceInventory
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.tasks.dictionary.*
import com.sal7one.hearth.core.tasks.spelling.*
import com.sal7one.hearth.core.tasks.morphology.*
import com.sal7one.hearth.core.tasks.syntax.*
import com.sal7one.hearth.core.tasks.translation.*
import com.sal7one.hearth.core.tasks.understanding.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LanguageCapabilityModuleTest {
    private val source=LexiconSource("fixture","1","test","en")
    private fun text(value:String)=LanguageContent("fixture",value,"en",ContentOrigin.TYPED)
    private fun hit(word:String)=LexicalHit(LexicalEntry(word,word,"en","noun","",source),LexicalMatch.EXACT,word)

    @Test fun dictionaryOnlyUsesItsOwnPortAndLooksUpWholePhrase()=runBlocking {
        val calls=mutableListOf<String>()
        val reader=DictionaryReader { lang,word->assertEquals("en",lang);calls+=word;listOf(hit(word)) }
        assertEquals("by the way",DictionaryTask.direct("en","by the way",reader).single().entry.word)
        assertEquals(listOf("by the way"),calls)
    }
    @Test fun dictionaryAcceptsExistingLemmaEvidenceWithoutMorphologyPort()=runBlocking {
        val reader=DictionaryReader { _,word->listOf(hit(word)) }
        val evidence=listOf(MorphologyHit("horses","horse",listOf("PL"),source))
        val result=DictionaryTask.withLemmas("en","horses",reader,emptyList(),evidence)
        assertEquals("horse",result.single().entry.word)
        assertEquals(LexicalMatch.INFLECTED,result.single().match)
    }
    @Test fun spellingOnlyUsesCandidatePort()=runBlocking {
        var calls=0
        val result=SpellingTask.execute("en","recieve",SpellingReader { _,_->calls++;listOf(SpellingCandidate("receive",9),SpellingCandidate("unrelated")) })
        assertEquals(listOf("receive"),result.map{it.word})
        assertEquals(1,calls)
        assertEquals(1,LanguageInputPolicy.distance("recieve","receive"))
    }
    @Test fun morphologyOnlyUsesMorphologyPort()=runBlocking {
        val result=MorphologyTask.execute("en","horses",MorphologyReader { _,word->listOf(MorphologyHit(word,"horse",listOf("PL"),source)) })
        assertEquals("horse",result.single().lemma)
    }
    @Test fun syntaxOnlyUsesSyntaxPortAndRejectsNull()=runBlocking {
        val result=SyntaxAnalysis(listOf(SyntaxSentence("Run.",listOf(SyntaxWord(1,"Run","run","VERB","",emptyMap(),0,"root")))),source)
        val parsed=SyntaxTask.execute(text("Run."),SyntaxPort {result})
        assertEquals("run",parsed.sentences.single().words.single().lemma)
        assertEquals(SyntaxTextRange(0,3),parsed.sentences.single().words.single().range)
        assertTrue(runCatching{SyntaxTask.execute(text("Run."),SyntaxPort {null})}.isFailure)
    }
    @Test fun translationOnlyUsesTranslationPortAndPreservesIdentity()=runBlocking {
        val original=text("horse").copy(startMs=10,endMs=20)
        val result=TranslationTask.execute(original,"zh",TranslationPort { input,target->input.translated("馬",target) })
        assertEquals(original.translated("馬","zh"),result)
        assertEquals(original,TranslationTask.execute(original,"en",null))
        assertTrue(runCatching{TranslationTask.execute(original,"zh",null)}.isFailure)
    }
    @Test fun understandingDoesNotRequireAnyOtherCapability()=runBlocking {
        val evidence=LanguageLookup(text("horse"),LanguageInputKind.WORD)
        val result=UnderstandingTask.execute(evidence,UnderstandingPort { input->assertTrue(input.hits.isEmpty());LanguageExplanation("A noun",source="fixture") })
        assertEquals("A noun",result.meaning)
    }
    @Test fun combinedLookupDoesNotInvokeUnavailableIndependentCapabilities()=runBlocking{
        val model=ModelDescriptor("dict","Dictionary",ModelCapability.DICTIONARY,setOf("en"),"sqlite-lexicon",setOf("dict"))
        val subject=WorkspaceSubject(text("horse"),"zh")
        val plan=WorkspaceResourcePlan(ResourceInventory(CapabilityRegistry(listOf(model)),
            setOf(model.capability to model.id),emptyMap()),subject)
        val calls=mutableListOf<String>()
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String):List<LexicalHit>{calls+="dictionary";return listOf(hit(word))}
            override suspend fun analyze(language:String,word:String):List<MorphologyHit>{calls+="morphology";error("not installed")}
            override suspend fun candidates(language:String,word:String):List<SpellingCandidate>{calls+="spelling";error("not installed")}
            override fun close(){}
        }
        val w=LanguageWorkspace();w.bind(subject.original,subject.target)
        val result=w.execute(w.begin(WorkspaceTaskKind.LEXICAL_LOOKUP),WorkspacePorts(resources=plan,openLexicon={reader}))
        assertEquals(listOf("dictionary"),calls)
        assertEquals(listOf("horse"),result.hits.map{it.entry.word})
        assertEquals(setOf("dictionary"),result.completedStages)
        assertTrue(result.issues.isEmpty())
        assertNull(result.spelling)
    }
    @Test fun failedMorphologyDoesNotEraseSuccessfulDictionaryOrSpelling()=runBlocking{
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String)=listOf(hit(word))
            override suspend fun analyze(language:String,word:String):List<MorphologyHit> = error("morphology failed")
            override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
            override fun close(){}
        }
        val result=LanguageUnderstandingTask.execute(text("horse"),"zh",reader)
        assertEquals(listOf("horse"),result.hits.map{it.entry.word})
        assertEquals(setOf("dictionary","spelling"),result.completedStages)
        assertEquals(mapOf("morphology" to "morphology failed"),result.issues)
        assertEquals(SpellingStatus.ATTESTED,result.spelling?.status)
    }
    @Test fun spellingOnlyCombinedLookupDoesNotPretendDictionaryWasQueried()=runBlocking{
        val model=ModelDescriptor("words","Wordlist",ModelCapability.SPELLING,setOf("en"),"sqlite-lexicon",setOf("words"))
        val subject=WorkspaceSubject(text("horze"),"zh")
        val plan=WorkspaceResourcePlan(ResourceInventory(CapabilityRegistry(listOf(model)),
            setOf(model.capability to model.id),emptyMap()),subject)
        val w=LanguageWorkspace();w.bind(subject.original,subject.target)
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String):List<LexicalHit> = error("no dictionary")
            override suspend fun analyze(language:String,word:String):List<MorphologyHit> = error("no morphology")
            override suspend fun candidates(language:String,word:String)=listOf(SpellingCandidate("horse"))
            override suspend fun contains(language:String,word:String)=false
            override fun close(){}
        }
        val result=w.execute(w.begin(WorkspaceTaskKind.LEXICAL_LOOKUP),WorkspacePorts(resources=plan,openLexicon={reader}))
        assertEquals(setOf("spelling"),result.completedStages)
        assertEquals(listOf("horse"),result.suggestions.map{it.word})
        assertTrue(result.hits.isEmpty())
        assertTrue(result.issues.isEmpty())
        assertFalse(plan.availability(WorkspaceTaskKind.TEXT_ANALYSIS,WorkspacePassage(0,5)).ready)
    }
    @Test fun legacyCombinedReaderRunsRealModulesWithoutAnExtraPipeline()=runBlocking {
        val calls=mutableListOf<String>()
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String):List<LexicalHit>{calls+="dictionary";return emptyList()}
            override suspend fun candidates(language:String,word:String):List<SpellingCandidate>{calls+="spelling";return listOf(SpellingCandidate("horse"))}
            override suspend fun analyze(language:String,word:String):List<MorphologyHit>{calls+="morphology";return emptyList()}
            override fun close(){}
        }
        val result=LanguageUnderstandingTask.execute(text("horze"),"zh",reader)
        assertEquals(listOf("dictionary","morphology","spelling"),calls)
        assertEquals("horse",result.suggestions.single().word)
    }
}
