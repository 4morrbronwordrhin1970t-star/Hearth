package com.sal7one.transiber.translation

import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Planning tests inject counts, not generated translations from a real GGUF. */
class MeasuredDocumentTranslationTest {
    private fun input(text:String)=LanguageContent("doc",text,"en",ContentOrigin.TYPED)
    @Test fun actualBudgetControlsSplitsAndFormatIsPreserved()=runBlocking{
        val text="  First museum. Second museum.\r\n\r\nThird museum.  "
        val admitted=mutableListOf<String>()
        val progress=mutableListOf<Pair<Int,Int>>()
        val measurements=mutableListOf<String>()
        val result=DocumentTranslation.translateMeasured(input(text),"zh",terminology=mapOf("museum" to "博物館"),
            progress={a,b->progress+=a to b},
            measure={part,context->
                measurements+=part
                assertEquals("博物館",context.terminology["museum"])
                DocumentPromptBudget(20+part.length+context.previousSource.length,part.length,180,16)
            }){part,hints->
            assertTrue(part.length<=16)
            assertEquals("博物館",hints.terminology["museum"])
            admitted+=part
            part.uppercase()
        }
        assertEquals(text.uppercase(),result.text)
        assertTrue(measurements.any{it.length>16})
        assertEquals(listOf("First museum.","Second museum.","Third museum."),admitted)
        assertEquals(3 to 3,progress.last())
    }
    @Test fun contextShrinksBeforeBreakingSourceAndRetainsRollingEvidence()=runBlocking{
        val paragraphs=listOf("First museum.","Second museum.","Third museum.")
        val attempts=mutableListOf<TranslationContext>()
        val accepted=mutableListOf<TranslationContext>()
        val result=DocumentTranslation.translateMeasured(input(paragraphs.joinToString("\n")),"zh",
            measure={part,context->
                attempts+=context
                DocumentPromptBudget(30+context.previousSource.length,part.length,68,20)
            }){part,hints->accepted+=hints;part}
        assertEquals(paragraphs.joinToString("\n"),result.text)
        assertEquals(3,accepted.size)
        assertEquals("First museum.",accepted[1].previousSource)
        assertTrue(attempts.any{it.previousSource.contains("First museum.\nSecond museum.")})
        assertEquals("",accepted.last().previousSource)
    }
    @Test fun explicitOutputLimitRetriesButEngineFailureDoesNot()=runBlocking{
        val progress=mutableListOf<Pair<Int,Int>>()
        val result=DocumentTranslation.translateMeasured(input("one two three"),"zh",
            progress={a,b->progress+=a to b},
            measure={part,_->DocumentPromptBudget(20,part.length,128,32)}){part,_->
            if(part.length>6)throw DocumentTokenBudgetExceeded("output limit")
            part.uppercase()
        }
        assertEquals("ONE TWO THREE",result.text)
        assertEquals(progress.last().first,progress.last().second)
        var calls=0
        val failure=runCatching{DocumentTranslation.translateMeasured(input("first. second."),"zh",
            measure={_,_->DocumentPromptBudget(20,10,128,32)}){_,_->calls++;error("Model failed")}}
        assertEquals("Document part 1/1: Model failed",failure.exceptionOrNull()?.message)
        assertEquals("Model failed",failure.exceptionOrNull()?.cause?.message)
        assertEquals(1,calls)
    }
    @Test fun nativeBudgetFailureUsesReportedRuntimeWindow(){
        assertTrue(HyMt2DocumentPrompt.budgetFailure(RuntimeException("Caption exceeds the local translation context (3072 tokens)")) is DocumentTokenBudgetExceeded)
        assertFalse(HyMt2DocumentPrompt.budgetFailure(RuntimeException("Native decode failed")) is DocumentTokenBudgetExceeded)
        assertFalse(DocumentPromptBudget.fromNative(intArrayOf(80,10,100,30)).fitsContext)
        assertTrue(DocumentPromptBudget.fromNative(intArrayOf(60,10,100,30)).fitsContext)
    }
}
