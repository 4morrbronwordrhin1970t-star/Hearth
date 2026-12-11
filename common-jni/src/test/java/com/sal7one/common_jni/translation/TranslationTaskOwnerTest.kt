package com.sal7one.common_jni.translation

import com.sal7one.common_jni.speech.TranslationDirection
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TranslationTaskOwnerTest {
    private val pair=TranslationDirection("en","la")
    private class Engine: CancellableTextTranslator {
        override val id="fixture"
        override val directions=setOf(TranslationDirection("en","la"))
        val calls=AtomicInteger();val cancels=AtomicInteger();val closes=AtomicInteger()
        var work:suspend (String)->String={it}
        override suspend fun translate(text:String,direction:TranslationDirection):String {
            calls.incrementAndGet();return work(text)
        }
        override fun cancel(){cancels.incrementAndGet()}
        override fun close(){closes.incrementAndGet()}
    }
    @Test fun preparationRetiredBeforeNativeHandleReturns()=runBlocking {
        val engine=Engine();val entered=CompletableDeferred<Unit>();val resume=CompletableDeferred<Unit>()
        val owner=TranslationTaskOwner({entered.complete(Unit);resume.await();engine})
        val request=async {runCatching{owner.translate("hello",pair)}}
        withTimeout(3000){entered.await()}
        owner.cancel()
        resume.complete(Unit)
        assertTrue(request.await().isFailure)
        owner.release();owner.release()
        assertEquals(0,engine.calls.get())
        assertEquals(1,engine.cancels.get())
        assertEquals(1,engine.closes.get())
    }
    @Test fun releaseWaitsForNativeInferenceAndRejectsLateResult()=runBlocking {
        val engine=Engine();val entered=CompletableDeferred<Unit>();val resume=CompletableDeferred<Unit>()
        engine.work={entered.complete(Unit);withContext(NonCancellable){resume.await()};"late"}
        val owner=TranslationTaskOwner({engine})
        val request=async {runCatching{owner.translate("hello",pair)}}
        withTimeout(3000){entered.await()}
        val release=async{owner.release()}
        withTimeout(3000){while(engine.cancels.get()==0)yield()}
        assertEquals(0,engine.closes.get())
        assertFalse(release.isCompleted)
        resume.complete(Unit)
        assertTrue(request.await().isFailure)
        release.await()
        assertEquals(1,engine.closes.get())
    }
    @Test fun oneResidentEngineForMultipleRequests()=runBlocking {
        val engine=Engine();var opens=0
        val owner=TranslationTaskOwner({opens++;engine})
        try{
            owner.prepare()
            assertEquals(setOf(pair),owner.directions)
            assertEquals("first",owner.translate("first",pair))
            assertEquals("second",owner.translate("second",pair))
            assertEquals(1,opens)
            assertEquals(2,engine.calls.get())
        }finally{owner.release()}
        assertEquals(1,engine.closes.get())
    }
}
