package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class IndependentCapabilityRegistrationTest {
    private val subject=WorkspaceSubject(LanguageContent("fixture","horses","en",ContentOrigin.TYPED),"zh")
    private val source=LexiconSource("fixture","1","test","en")
    private val descriptors=LanguageResourceCatalog.packs.flatMap{it.descriptors()}+
        SyntaxResourceCatalog.packs.flatMap{it.descriptors(true)}
    private fun inventory(vararg models:ModelDescriptor)=ResourceInventory(CapabilityRegistry(descriptors),
        models.map{it.capability to it.id}.toSet(),emptyMap())
    @Test fun actualCatalogSeparatesCapabilitiesAndSharesPins(){
        val registry=CapabilityRegistry(descriptors)
        for(pack in LanguageResourceCatalog.packs){
            val caps=pack.descriptors().map{it.capability}.toSet()
            assertEquals(!pack.morphology,ModelCapability.DICTIONARY in caps)
            assertEquals(pack.morphology,ModelCapability.MORPHOLOGY in caps)
            assertEquals(!pack.morphology || pack.hasSpellingIndex,ModelCapability.SPELLING in caps)
            assertEquals(if(pack.downloadable)setOf(pack.id)else emptySet(),pack.descriptors().flatMap{it.assets}.toSet())
            if(pack.downloadable)assertEquals(pack.sha256,registry.pins.getValue(pack.id).sha256)
            else assertNull(registry.pins[pack.id])
        }
        assertEquals(10,registry.languages(ModelCapability.SYNTAX).size)
        assertEquals(10,registry.languages(ModelCapability.SPELLING).size)
        assertFalse("zh" in registry.languages(ModelCapability.MORPHOLOGY))
    }
    @Test fun installedDictionaryDoesNotAdmitSyntaxOrMorphology(){
        val dict=descriptors.first{it.capability==ModelCapability.DICTIONARY && "en" in it.languages}
        val plan=WorkspaceResourcePlan(inventory(dict),subject)
        assertTrue(plan.availability(WorkspaceTaskKind.DICTIONARY).ready)
        assertEquals(WorkspaceResourceStatus.NEEDS_RESOURCES,plan.availability(WorkspaceTaskKind.SYNTAX).status)
        assertEquals(WorkspaceResourceStatus.NEEDS_RESOURCES,plan.availability(WorkspaceTaskKind.MORPHOLOGY).status)
    }
    @Test fun partialCombinedAnalysisKeepsMissingComponentDistinctFromEmptyDictionary(){
        val sentence=subject.copy(original=subject.original.copy(text="The horses run."))
        val syntax=descriptors.first{it.capability==ModelCapability.SYNTAX && "en" in it.languages}
        val dict=descriptors.first{it.capability==ModelCapability.DICTIONARY && "en" in it.languages}
        val syntaxAliases=descriptors.filter{it.id==syntax.id}
        val dictAliases=descriptors.filter{it.id==dict.id}
        val onlySyntax=WorkspaceResourcePlan(inventory(*syntaxAliases.toTypedArray()),sentence)
        assertTrue(onlySyntax.availability(WorkspaceTaskKind.TEXT_ANALYSIS).ready)
        assertEquals(WorkspaceResourceStatus.NEEDS_RESOURCES,onlySyntax.analysisComponents(null).getValue(ModelCapability.DICTIONARY).status)
        assertTrue(onlySyntax.analysisComponents(null).getValue(ModelCapability.SYNTAX).ready)
        val onlyDict=WorkspaceResourcePlan(inventory(*dictAliases.toTypedArray()),sentence)
        assertTrue(onlyDict.analysisComponents(null).getValue(ModelCapability.DICTIONARY).ready)
        assertEquals(WorkspaceResourceStatus.NEEDS_RESOURCES,onlyDict.analysisComponents(null).getValue(ModelCapability.SYNTAX).status)
        val all=WorkspaceResourcePlan(inventory(*(syntaxAliases+dictAliases).toTypedArray()),sentence)
        assertTrue(all.analysisComponents(null).values.all{it.ready})
        val unavailable=WorkspaceResourcePlan(ResourceInventory(CapabilityRegistry(syntaxAliases),syntaxAliases.map{it.capability to it.id}.toSet(),emptyMap()),sentence)
        assertEquals(WorkspaceResourceStatus.UNAVAILABLE,unavailable.analysisComponents(null).getValue(ModelCapability.DICTIONARY).status)
    }
    @Test fun independentOperationsUseOnlyTheirSelectedReaderMethods()=runBlocking{
        val w=LanguageWorkspace();w.bind(subject.original,subject.target)
        for(kind in listOf(WorkspaceTaskKind.DICTIONARY,WorkspaceTaskKind.SPELLING,WorkspaceTaskKind.MORPHOLOGY)){
            var closed=false
            val calls=mutableListOf<String>()
            val reader=object:LexiconReader{
                override suspend fun lookup(language:String,word:String):List<LexicalHit>{calls+="dictionary";return emptyList()}
                override suspend fun candidates(language:String,word:String):List<SpellingCandidate>{calls+="spelling";return emptyList()}
                override suspend fun analyze(language:String,word:String):List<MorphologyHit>{calls+="morphology";return listOf(MorphologyHit(word,"horse",listOf("PL"),source))}
                override fun close(){closed=true}
            }
            val result=w.execute(w.begin(kind),WorkspacePorts(openIndependent={requested,_->assertEquals(kind,requested);reader},
                openLexicon={error("legacy reader")},syntax={error("legacy syntax")},translate={_,_->error("translation")},explain={error("explanation")}))
            assertEquals(listOf(kind.name.lowercase()),calls)
            assertEquals(calls.toSet(),result.completedStages)
            assertTrue(closed)
        }
        val syntax=SyntaxAnalysis(listOf(SyntaxSentence("horses",listOf(SyntaxWord(1,"horses","horse","NOUN","",emptyMap(),0,"root")))),source)
        w.execute(w.begin(WorkspaceTaskKind.SYNTAX),WorkspacePorts(independentSyntax={syntax},openIndependent={_,_->error("unrequested reader")}))
        val parsed=checkNotNull(w.state.value[WorkspaceTaskKind.SYNTAX]?.result?.syntax)
        assertEquals(syntax.source,parsed.source)
        assertEquals("horse",parsed.sentences.single().words.single().lemma)
        assertEquals(SyntaxTextRange(0,6),parsed.sentences.single().range)
        assertEquals(4,w.state.value.operations.size)
    }
}
