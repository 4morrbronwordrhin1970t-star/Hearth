package com.sal7one.transiber.translation

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.spelling.SpellingStatus
import com.sal7one.hearth.core.workspace.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LexicalInferenceEvidenceTest {
    private val syntaxSource=LexiconSource("syntax-fixture","1","test","und")
    private val lexiconSource=LexiconSource("dictionary-fixture","1","test","zh")
    private fun ports()=WorkspacePorts(
        independentSyntax={SyntaxAnalysis(listOf(SyntaxSentence("He runn.",listOf(
            SyntaxWord(1,"He","he","PRON","",emptyMap(),2,"nsubj",SyntaxTextRange(0,2)),
            SyntaxWord(2,"runn","run","VERB","",emptyMap(),0,"root",SyntaxTextRange(3,7)),
            SyntaxWord(3,".",".","PUNCT","",emptyMap(),2,"punct",SyntaxTextRange(7,8))
        ))),syntaxSource)},
        openIndependent={_,_->object:LexiconReader{
            override suspend fun lookup(language:String,word:String)=
                if(word=="run")listOf(LexicalHit(LexicalEntry("run","run","en","verb","{}",lexiconSource,
                    senses=listOf(LexicalSense(listOf("跑")))),LexicalMatch.EXACT,word))else emptyList()
            override suspend fun contains(language:String,word:String)=word=="run"
            override suspend fun candidates(language:String,word:String)=listOf(SpellingCandidate("run"))
            override fun close()=Unit
        }}
    )
    private suspend fun fixture():Pair<LanguageWorkspace,WorkspacePorts>{
        val w=LanguageWorkspace()
        val p=ports()
        w.bind(LanguageContent("doc","He runn.","en",ContentOrigin.TYPED),"zh")
        w.execute(w.begin(WorkspaceTaskKind.SYNTAX),p)
        w.selectPassage(WorkspacePassage(3,7))
        val result=w.execute(w.begin(WorkspaceTaskKind.DICTIONARY),p)
        assertEquals("run",result.hits.single().entry.word)
        assertTrue(result.hits.single().pronunciationFor("runn").headwordOnly)
        return w to p
    }
    @Test fun attestedMorphologyKeepsItsOwnSourceWhenDictionaryExplainsTheLemma()=runBlocking{
        val formSource=LexiconSource("morphology-fixture","1","test","und")
        val actual=MorphologyHit("running","run",listOf("participle"),formSource)
        val reader=ports().openIndependent!!.invoke(WorkspaceTaskKind.DICTIONARY,"en")!!
        try{
            val hits=com.sal7one.hearth.core.tasks.dictionary.DictionaryTask.withLemmas("en","running",reader,emptyList(),listOf(actual))
            assertEquals(listOf(actual),hits.single().lemmaEvidence)
            assertEquals(lexiconSource,hits.single().entry.source)
            assertTrue(hits.single().attestedForm)
            val forms=com.sal7one.hearth.core.tasks.morphology.MorphologyTask.execute("en","running",reader,hits)
            assertEquals(listOf(actual),forms)
        }finally{reader.close()}
    }
    @Test fun aParserLemmaDoesNotAttestTheCurrentSpelling()=runBlocking{
        val (w,p)=fixture()
        val spelling=w.execute(w.begin(WorkspaceTaskKind.SPELLING),p).spelling!!
        assertEquals(SpellingStatus.NOT_ATTESTED,spelling.status)
        assertEquals(listOf("run"),spelling.suggestions.map{it.word})
    }
    @Test fun morphologyNeverAttributesParserGuessToDictionary()=runBlocking{
        val (w,p)=fixture()
        val forms=w.execute(w.begin(WorkspaceTaskKind.MORPHOLOGY),p).morphology
        assertFalse(forms.any{it.lemma=="run" && it.source==lexiconSource})
    }
}
