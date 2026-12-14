package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import org.junit.Test
import org.junit.Assert.*
import kotlinx.coroutines.runBlocking

class OccurrenceEvidenceTest {
    private val source=LexiconSource("fixture","1","test","zh")
    private fun input(s:String)=LanguageContent("document",s,"en",ContentOrigin.TYPED)
    private fun entry(pos:String,ipa:String="",word:String="lead",lang:String="en")=
        LexicalHit(LexicalEntry(pos,word,lang,pos,"",source.copy(source=pos),pronunciations=listOf(ipa).filter{it.isNotEmpty()}),LexicalMatch.EXACT,word)
    private fun read(vararg hits:LexicalHit)=LanguageLookup(input("lead"),LanguageInputKind.WORD,hits.toList()).dictionaryReading(hits.first())
    @Test fun missingClassUsesOnlyUnambiguousAttestedReadings(){
        val missing=entry("unknown")
        val noun=entry("noun","/lɛd/")
        assertEquals(listOf(noun.entry.source),read(missing,noun).sources)
        assertEquals("unknown",missing.entry.pos)
        assertTrue(read(missing,noun,entry("verb")).reading.lines.isEmpty())
        assertEquals(listOf("/lɛd/"),read(noun,entry("verb","/liːd/"),entry("unknown","/x/")).reading.lines)
        assertTrue(read(entry("verb"),noun).sources.isEmpty())
        assertTrue(read(missing,entry("noun","/x/","Lead"),entry("noun","/y/","lead","es")).sources.isEmpty())
    }
    @Test fun compactDictionaryShowsRealDefinitionsBeforeReadingOnlyEntries(){
        val sound1=entry("noun","/lɛd/")
        val sound2=entry("verb","/liːd/")
        val definition=entry("noun",word="lead").let{it.copy(entry=it.entry.copy(id="definition",
            senses=listOf(LexicalSense(emptyList(),translations=listOf(LexicalTranslation("zh","鉛"))))))}
        val r=LanguageLookup(input("lead"),LanguageInputKind.WORD,listOf(sound1,sound2,definition))
        assertEquals("definition",r.dictionaryEntries("zh").first().entry.id)
        assertEquals("鉛",definition.previewDefinition("zh"))
        assertEquals(listOf("/lɛd/"),r.dictionaryReading(definition).reading.lines)
    }
    @Test fun noHeadwordLeak(){
        val base=entry("noun","/lɛd/").copy(match=LexicalMatch.INFLECTED,surface="leads")
        val value=LanguageLookup(input("leads"),LanguageInputKind.WORD,listOf(base,entry("unknown",word="leads")))
        assertTrue(value.dictionaryReading(base).reading.headwordOnly)
        assertTrue(value.dictionaryReading(value.hits.last()).sources.isEmpty())
    }
    @Test fun exactBoundariesOnly(){
        val text="📘 saw saw"
        val parent=WorkspacePassage(3,10)
        assertEquals(WorkspacePassage(7,10),WorkspaceSelection.occurrence(text,parent,4,7,"saw"))
        assertNull(WorkspaceSelection.occurrence(text,parent,3,6,"saw"))
        assertNull(WorkspaceSelection.occurrence(text,parent,0,9,"saw"))
        assertNull(WorkspaceSelection.occurrence(text,null,0,1,text.substring(0,1)))
        assertEquals(WorkspacePassage(3,6),WorkspaceSelection.range(text,6,3))
    }
    @Test fun parentSyntaxDrivesLookupWithoutInventingAStandaloneParse()=runBlocking{
        val workspace=LanguageWorkspace()
        val original=input("📘 They saw the saw. Next.")
        workspace.bind(original,"zh")
        workspace.restoreTranslation(original,"zh","全文")
        val parent=WorkspacePassage(3,20)
        workspace.selectPassage(parent)
        val parse=ConlluReader.parse(listOf(
            "1 They they PRON _ _ 2 nsubj _ _",
            "2 saw see VERB VBD Tense=Past 0 root _ _",
            "3 the the DET _ _ 4 det _ _",
            "4 saw saw NOUN NN Number=Sing 2 obj _ _",
            "5 . . PUNCT _ _ 2 punct _ _").joinToString("\n"){it.replace(' ','\t')},source)
        val calls=mutableListOf<String>()
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String):List<LexicalHit>{
                calls+=word
                return listOf(entry(if(word=="see")"verb" else "noun",word=word))
            }
            override suspend fun candidates(language:String,word:String)=error("not requested")
            override fun close(){}
        }
        val ports=WorkspacePorts(independentSyntax={parse},openIndependent={_,_->reader},explain={
            assertNull(it.syntax)
            assertNull(it.translation)
            assertTrue("saw/see/VERB" in UnderstandingPrompt.create(it,"zh"))
            LanguageExplanation("past",source="fixture")
        })
        workspace.execute(workspace.begin(WorkspaceTaskKind.SYNTAX),ports)
        val first=WorkspacePassage(8,11)
        val last=WorkspacePassage(16,19)
        workspace.selectPassage(first)
        val ticket=workspace.begin(WorkspaceTaskKind.DICTIONARY)
        workspace.selectPassage(last)
        assertEquals(listOf("saw","see"),workspace.execute(ticket,ports).hits.map{it.entry.word})
        assertEquals(listOf("saw"),workspace.execute(workspace.begin(WorkspaceTaskKind.DICTIONARY),ports).hits.map{it.entry.word})
        assertEquals(listOf("saw","see","saw"),calls)
        assertEquals("obj",WorkspaceSelection.evidence(workspace.state.value,last).syntax?.word?.relation)
        assertNull(WorkspaceSelection.evidence(workspace.state.value,WorkspacePassage(8,10)).syntax)
        workspace.selectPassage(first)
        workspace.execute(workspace.begin(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING),ports)
        assertEquals("全文",workspace.state.value.translation?.text)
        assertTrue(WorkspaceSelection.recent(workspace.state.value).containsAll(listOf(first,last,parent)))
        workspace.bind(input("changed"),"zh")
        workspace.bind(original,"zh")
        assertNull(WorkspaceSelection.evidence(workspace.state.value,first).syntax)
    }
    @Test fun selectingFromOriginalEditorUsesSameContextLemmaAsSyntaxWordClick()=runBlocking{
        val w=LanguageWorkspace()
        val original=input("They saw the saw.")
        w.bind(original,"zh")
        w.restoreTranslation(original,"zh","全文")
        val parse=ConlluReader.parse(listOf(
            "1 They they PRON _ _ 2 nsubj _ _",
            "2 saw see VERB VBD Tense=Past 0 root _ _",
            "3 the the DET _ _ 4 det _ _",
            "4 saw saw NOUN NN Number=Sing 2 obj _ _",
            "5 . . PUNCT _ _ 2 punct _ _").joinToString("\n"){it.replace(' ','\t')},source)
        val reader=object:LexiconReader{
            override suspend fun lookup(language:String,word:String)=if(word=="see")listOf(entry("verb","/siː/","see"))else emptyList()
            override suspend fun contains(language:String,word:String)=false
            override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
            override fun close()=Unit
        }
        w.execute(w.begin(WorkspaceTaskKind.SYNTAX),WorkspacePorts(independentSyntax={parse}))
        w.selectPassage(WorkspacePassage(5,8))
        assertEquals("see",WorkspaceSelection.evidence(w.state.value,WorkspacePassage(5,8)).syntax?.word?.lemma)
        val kind=checkNotNull(WorkspaceSelection.recommended("saw"))
        val result=w.execute(w.begin(kind),WorkspacePorts(openLexicon={reader}))
        assertEquals("see",result.hits.single().entry.word)
        assertNotNull(result.hits.single().contextualLemma)
        assertTrue(result.hits.single().pronunciationFor("saw").headwordOnly)
        assertEquals(com.sal7one.hearth.core.tasks.spelling.SpellingStatus.NOT_ATTESTED,result.spelling?.status)
        w.selectPassage(WorkspacePassage(13,16))
        assertTrue(w.execute(w.begin(kind),WorkspacePorts(openLexicon={reader})).hits.isEmpty())
        assertEquals("全文",w.state.value.translation?.text)
    }
    @Test fun parentTokenIsRebasedButOtherOccurrencesAreExcluded()=runBlocking{
        val w=LanguageWorkspace()
        val original=input("📘 birds birds")
        w.bind(original,"zh")
        val ticket=w.begin(WorkspaceTaskKind.TEXT_ANALYSIS)
        val tokens=listOf(3,9).map{start->AnalyzedToken("birds",start,start+5,
            listOf(MorphologyHit("birds","bird",listOf("plural"),source)),listOf(entry("noun",word="birds")))}
        assertTrue(w.complete(ticket,LanguageLookup(original,LanguageInputKind.PHRASE,tokens=tokens)))
        w.selectPassage(WorkspacePassage(9,14))
        w.execute(w.begin(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING),WorkspacePorts(explain={
            assertEquals(tokens.last().copy(start=0,end=5),it.tokens.single())
            assertEquals("bird",it.morphology.single().lemma)
            assertEquals("birds",it.hits.single().entry.word)
            LanguageExplanation("plural",source="fixture")
        }))
        assertNull(WorkspaceSelection.evidence(w.state.value,WorkspacePassage(3,14)).token)
    }
}
