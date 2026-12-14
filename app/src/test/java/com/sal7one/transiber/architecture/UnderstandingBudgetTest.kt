package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.resources.UnderstandingOutput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class UnderstandingBudgetTest {
    private val input=LanguageContent("id","bank","en",ContentOrigin.TYPED)
    private val lookup=LanguageLookup(input,LanguageInputKind.WORD,precedingText="😀".repeat(99),followingText="abc".repeat(80))
    @Test fun sentenceExplanationUsesActualTokenDefinitionsAndTargetTranslations(){
        val source=LexiconSource("fixture","1","test","en")
        val text="They saw her."
        val verb=LexicalHit(LexicalEntry("see","see","en","verb","{}",source,
            senses=listOf(LexicalSense(listOf("perceive with eyes"),translations=listOf(LexicalTranslation("zh","看見"))))),
            LexicalMatch.INFLECTED,"saw")
        val token=AnalyzedToken("saw",5,8,emptyList(),listOf(verb))
        val sentence=LanguageLookup(input.copy(text=text),LanguageInputKind.SENTENCE,tokens=listOf(token))
        val prompt=UnderstandingPrompt.create(sentence,"zh")
        assertTrue(prompt.contains("saw"))
        assertTrue(prompt.contains("看見"))
        assertTrue(prompt.contains("perceive with eyes"))
        assertTrue(prompt.contains("see"))
        assertTrue(prompt.contains("Token dictionary"))
    }
    @Test fun selectedWordExplanationUsesTargetTranslationEvenWhenGlossesAreEmpty(){
        val source=LexiconSource("fixture","1","test","en")
        val hit=LexicalHit(LexicalEntry("bank","bank","en","noun","{}",source,
            senses=listOf(LexicalSense(emptyList(),translations=listOf(LexicalTranslation("zh","河岸"))))),
            LexicalMatch.EXACT,"bank")
        assertTrue(UnderstandingPrompt.create(lookup.copy(hits=listOf(hit)),"zh").contains("河岸"))
    }
    @Test fun nativeReserveAndSelectionSurviveShrinking(){
        var probes=0
        val prompt=UnderstandingPrompt.fit(lookup,"zh"){
            probes++
            assertFalse(it.contains('�'))
            DocumentPromptBudget(if(probes==1)3329 else 3328,1,4096,768)
        }
        assertEquals(2,probes)
        assertTrue("Input: \"bank\"" in prompt && "Before selection" in prompt)
    }
    @Test fun evenMinimalPromptCannotInvadeOutputReserve(){
        assertThrows(DocumentTokenBudgetExceeded::class.java){
            UnderstandingPrompt.fit(lookup,"zh"){DocumentPromptBudget(401,1,500,100)}
        }
    }
    @Test fun engineErrorsAreNeverRetriedAsBudgetErrors(){
        var probes=0
        val error=assertThrows(IllegalStateException::class.java){
            UnderstandingPrompt.fit(lookup,"fr"){probes++;error("engine unavailable")}
        }
        assertEquals("engine unavailable",error.message);assertEquals(1,probes)
    }
    @Test fun strictObjectOrCompleteJsonFenceOnly(){
        val body="""{"meaning":"test","grammar":"noun"}"""
        assertEquals(UnderstandingOutput.parse(body,"model"),UnderstandingOutput.parse("```json\n$body\n```","model"))
        for(bad in listOf("{}",body.dropLast(1),"[$body]","prefix $body","$body $body",
            """{"meaning":"test","ipa":"fake"}""","""{"meaning":false}""","""{"meaning":" "}""")){
            assertThrows(IllegalArgumentException::class.java){UnderstandingOutput.parse(bad,"model")}
        }
    }
    @Test fun surroundingTextTracksTheSelectedOccurrence()=runBlocking{
        val w=LanguageWorkspace()
        w.bind(input.copy(text="bank, the river bank here"),"zh")
        w.selectPassage(WorkspacePassage(16,20))
        val ticket=w.begin(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
        w.selectPassage(WorkspacePassage(0,4))
        w.execute(ticket,WorkspacePorts(explain={
            assertEquals("bank",it.original.text)
            assertEquals("bank, the river ",it.precedingText)
            assertEquals(" here",it.followingText)
            LanguageExplanation("河岸",source="fixture")
        }))
        Unit
    }
}
