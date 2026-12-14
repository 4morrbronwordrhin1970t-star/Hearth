package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.spelling.*
import com.sal7one.hearth.core.tasks.morphology.*
import com.sal7one.hearth.core.workspace.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class IndependentLanguageEvidenceTest {
    private val source=LexiconSource("fixture","1","test","en")
    private fun text(value:String)=LanguageContent("fixture",value,"en",ContentOrigin.TYPED)
    private fun hit(word:String)=LexicalHit(LexicalEntry(word,word,"en","noun","",source,
        listOf(LexicalSense(listOf("a building")))),LexicalMatch.EXACT,word)
    @Test fun spellingKnownWordDoesNotGenerateUnnecessaryCorrections()=runBlocking{
        var calls=0
        val reader=object:SpellingReader{
            override suspend fun contains(language:String,word:String)=word=="house"
            override suspend fun candidates(language:String,word:String):List<SpellingCandidate>{calls++;return listOf(SpellingCandidate("house",20))}
        }
        assertEquals(SpellingStatus.ATTESTED,SpellingTask.assess("en","house",reader).status)
        assertEquals(0,calls)
        val typo=SpellingTask.assess("en","hosue",reader)
        assertEquals(SpellingStatus.NOT_ATTESTED,typo.status)
        assertEquals(listOf("house"),typo.suggestions.map{it.word})
        assertEquals(1,calls)
        assertEquals(SpellingStatus.UNKNOWN,SpellingTask.assess("en","xyz",SpellingReader{_,_->emptyList()}).status)
        assertEquals(1,SpellingTask.distance("𠀀","𠀁"))
    }
    @Test fun independentEvidenceReusesExactScopeAndDoesNotStartOtherTasks()=runBlocking{
        val workspace=LanguageWorkspace()
        workspace.bind(text("houses"),"zh")
        val opened=mutableListOf<WorkspaceTaskKind>()
        val lookup=mutableListOf<String>()
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String):List<LexicalHit>{lookup+=word;return if(word=="house")listOf(hit(word))else emptyList()}
            override suspend fun candidates(language:String,word:String)=error("Should not correct attested word")
            override suspend fun analyze(language:String,word:String)=listOf(MorphologyHit(word,"house",listOf("PL"),source))
            override suspend fun forms(language:String,lemma:String,limit:Int)=listOf(MorphologyHit("houses",lemma,listOf("PL"),source))
            override fun close(){}
        }
        val ports=WorkspacePorts(openIndependent={kind,_->opened+=kind;reader},explain={evidence->
            assertEquals("house",evidence.hits.single().entry.word)
            assertEquals("house",evidence.morphology.single().lemma)
            assertEquals(SpellingStatus.ATTESTED,evidence.spelling?.status)
            LanguageExplanation("Plural",source="fixture")
        })
        workspace.execute(workspace.begin(WorkspaceTaskKind.MORPHOLOGY),ports)
        val dict=workspace.execute(workspace.begin(WorkspaceTaskKind.DICTIONARY),ports)
        assertEquals("house",dict.hits.single().entry.word)
        assertEquals(listOf("houses","house"),lookup)
        workspace.execute(workspace.begin(WorkspaceTaskKind.SPELLING),ports)
        workspace.execute(workspace.begin(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING),ports)
        assertEquals(listOf(WorkspaceTaskKind.MORPHOLOGY,WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.SPELLING),opened)
        val key=workspace.state.value.key(WorkspaceTaskKind.MORPHOLOGY).copy(options=WorkspaceOperationOptions(inflectionLemma="house"))
        assertEquals("houses",workspace.execute(workspace.begin(key),ports).paradigm?.forms?.single()?.surface)
        assertNotNull(workspace.state.value[WorkspaceTaskKind.MORPHOLOGY]?.result?.morphology?.singleOrNull())
    }
    @Test fun spellingPreservesSourceOrthographyRatherThanSynthesizingCase(){
        val source=listOf(SpellingCandidate("Haus"),SpellingCandidate("Haas"))
        assertTrue(SpellingTask.rank("Huas",source).any{it.word=="Haus"})
        assertTrue(SpellingTask.rank("huas",source).any{it.word=="Haus"})
        val variants=listOf(SpellingCandidate("house"),SpellingCandidate("House"))
        assertEquals("house",SpellingTask.rank("hosue",variants).single().word)
        assertEquals("House",SpellingTask.rank("Hosue",variants).single().word)
    }
    @Test fun componentAnalysisCachesRepeatedWordsButRetainsOffsets()=runBlocking{
        var queries=0
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String):List<LexicalHit>{queries++;return listOf(hit(word))}
            override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
            override fun close(){}
        }
        val tokens=LexicalTextAnalysis.analyze("en","house house",reader)
        assertEquals(1,queries)
        assertEquals(listOf(0,6),tokens.map{it.start})
        assertEquals(listOf(5,11),tokens.map{it.end})
    }
    @Test fun morphologyParadigmUsesActualRowsAndReportsTruncation()=runBlocking{
        val reader=object:MorphologyReader{
            override suspend fun analyze(language:String,word:String)=emptyList<MorphologyHit>()
            override suspend fun forms(language:String,lemma:String,limit:Int)=(1..limit).map{MorphologyHit("form"+it,lemma,listOf("TAG"+it),source)}
        }
        val value=MorphologyTask.paradigm("en","house",reader,2)
        assertEquals(2,value.forms.size);assertTrue(value.truncated)
    }
    @Test fun syntaxPreservesSurfaceTokensRatherThanInventingOffsets()=runBlocking{
        val conllu=listOf(
            "# text = I can't.",
            "1\tI\tI\tPRON\t_\t_\t2\tnsubj\t_\t_",
            "2-3\tcan't\t_\t_\t_\t_\t_\t_\t_\tSpaceAfter=No",
            "2\tca\tcan\tAUX\t_\t_\t0\troot\t_\t_",
            "3\tn't\tnot\tPART\t_\t_\t2\tadvmod\t_\t_",
            "4\t.\t.\tPUNCT\t_\t_\t2\tpunct\t_\t_"
        ).joinToString("\n")
        val parsed=ConlluReader.parse(conllu,source)
        val aligned=com.sal7one.hearth.core.tasks.syntax.SyntaxTask.execute(text("I can't."),
            com.sal7one.hearth.core.tasks.syntax.SyntaxPort{parsed})
        val sentence=aligned.sentences.single()
        assertEquals(SyntaxTextRange(0,8),sentence.range)
        assertEquals(listOf(2,3),sentence.surfaceTokens[1].wordIds)
        assertEquals(SyntaxTextRange(2,7),sentence.surfaceTokens[1].range)
        assertNull(sentence.words[1].range)
        assertNull(sentence.words[2].range)
        assertEquals(SyntaxTextRange(7,8),sentence.words[3].range)
        val mismatch=com.sal7one.hearth.core.tasks.syntax.SyntaxAlignment.attach("You can't.",parsed)
        assertNull(mismatch.sentences.single().range)
        assertTrue(mismatch.sentences.single().words.all{it.range==null})
    }
}
