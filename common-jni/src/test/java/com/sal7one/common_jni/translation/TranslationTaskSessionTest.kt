package com.sal7one.common_jni.translation

import com.sal7one.common_jni.speech.TranslationDirection
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class TranslationTaskSessionTest {
    private val pair=TranslationDirection("en","la")
    private class Engine : CancellableTextTranslator {
        override val id="fixture"
        override val directions=setOf(TranslationDirection("en","la"))
        val calls=mutableListOf<String>()
        var cancels=0
        var closes=0
        var produce:suspend (String)->String={it.uppercase()}
        override suspend fun translate(text:String,direction:TranslationDirection):String {
            calls += text
            return produce(text)
        }
        override fun cancel(){cancels++}
        override fun close(){closes++}
    }
    @Test fun chunksAreOrderedAndProgressCompletes()=runBlocking {
        val engine=Engine()
        val progress=mutableListOf<Pair<Int,Int>>()
        TranslationTaskSession(engine,maximumCharacters=7).use { session ->
            assertEquals("ONE TWO THREE",session.translateWithProgress("one two three",pair){a,b->progress+=a to b})
            assertTrue(engine.calls.size>1)
            assertEquals(progress.last().second to progress.last().second,progress.last())
        }
        assertEquals(1,engine.closes)
    }
    @Test fun documentModePreservesParagraphsForNonGraphProviders()=runBlocking {
        val engine=Engine()
        TranslationTaskSession(engine,maximumCharacters=7,documentMode=true).use { session ->
            val input="  one two three\r\n\r\n  four  "
            assertEquals(input.uppercase(),session.translate(input,pair))
            assertTrue(engine.calls.size>2)
            assertTrue(engine.calls.none{it.contains('\n') || it.contains('\r')})
        }
    }
    @Test fun graphReceivesOneRequest()=runBlocking {
        val engine=Engine()
        TranslationTaskSession(engine,maximumCharacters=7,graphOwnsChunks=true).use { session ->
            assertEquals("ONE TWO THREE",session.translate("one two three",pair))
        }
        assertEquals(listOf("one two three"),engine.calls)
    }
    @Test fun cancelSuppressesLateResultAndStopsFurtherChunks()=runBlocking {
        val engine=Engine()
        val session=TranslationTaskSession(engine,maximumCharacters=7)
        val entered=CompletableDeferred<Unit>()
        val resume=CompletableDeferred<Unit>()
        engine.produce={entered.complete(Unit);resume.await();"late"}
        val result=async {runCatching {session.translate("one two three",pair)}}
        entered.await()
        session.cancel();session.cancel()
        resume.complete(Unit)
        assertTrue(result.await().isFailure)
        assertEquals(1,engine.calls.size)
        assertEquals(1,engine.cancels)
        session.close();session.close();session.cancel()
        assertEquals(1,engine.closes)
    }
    @Test fun requestsDoNotOverlap()=runBlocking {
        val engine=Engine()
        val entered=CompletableDeferred<Unit>()
        val resume=CompletableDeferred<Unit>()
        engine.produce={if(it=="first"){entered.complete(Unit);resume.await()};it}
        TranslationTaskSession(engine).use { session ->
            val first=async {session.translate("first",pair)}
            entered.await()
            val second=async {session.translate("second",pair)}
            yield()
            assertEquals(listOf("first"),engine.calls)
            resume.complete(Unit)
            assertEquals("first",first.await())
            assertEquals("second",second.await())
        }
    }
    @Test fun rejectsUnsupportedAndPartialResults()=runBlocking {
        val engine=Engine()
        TranslationTaskSession(engine,maximumCharacters=7).use { session ->
            assertTrue(runCatching {session.translate("hi",TranslationDirection("la","en"))}.isFailure)
            assertTrue(engine.calls.isEmpty())
            engine.produce={if(engine.calls.size>1)"" else "first"}
            assertTrue(runCatching {session.translate("one two three",pair)}.isFailure)
        }
    }
}
