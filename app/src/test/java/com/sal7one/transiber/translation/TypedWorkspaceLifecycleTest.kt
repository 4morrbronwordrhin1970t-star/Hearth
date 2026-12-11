package com.sal7one.transiber.translation

import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.transiber.platform.android.tasks.translation.ConversationTranslatorSnapshot
import com.sal7one.transiber.features.workspace.TypedTranslationController
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Actual workspace controller with a deterministic fake adapter and real coroutine scheduling. */
class TypedWorkspaceLifecycleTest {
    private class Engine : CancellableTextTranslator {
        override val id="fixture"
        override val directions=setOf(TranslationDirection("en","ar"),TranslationDirection("ar","en"))
        data class Call(val text:String,val direction:TranslationDirection,val result:CompletableDeferred<String>)
        val calls=Channel<Call>(Channel.UNLIMITED)
        val closed=AtomicInteger()
        override suspend fun translate(text:String,direction:TranslationDirection):String {
            val result=CompletableDeferred<String>()
            calls.send(Call(text,direction,result))
            return result.await()
        }
        override fun cancel() {}
        override fun close(){closed.incrementAndGet()}
    }

    @Test fun sameLanguageNeedsNeitherCredentialsNorModel()=runBlocking {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            val opened=AtomicInteger()
            val controller=TypedTranslationController({opened.incrementAndGet();error("Unexpected model")},{error("Unexpected lease")},dispatcher,dispatcher)
            try {
                withContext(dispatcher){controller.update("original","en","en",null,true)}
                withTimeout(3000){controller.state.first{it.output=="original" && !it.busy}}
                assertEquals(0,opened.get())
            } finally {withContext(dispatcher){controller.close()}}
        }
    }

    @Test fun submittedTextUsesTheSameMaximumAsTheWorkspace()=runBlocking {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            val controller=TypedTranslationController({error("Unexpected model")},{error("Unexpected lease")},dispatcher,dispatcher)
            val max=com.sal7one.hearth.core.workspace.WorkspaceInput.MAX_LIMIT
            fun content(length:Int)=com.sal7one.hearth.core.tasks.LanguageContent("length-test","a".repeat(length),"en",com.sal7one.hearth.core.tasks.ContentOrigin.TYPED)
            try {
                for(length in listOf(3001,6000,max)){
                    withContext(dispatcher){controller.submit(content(length),"en","fixture",null,true)}
                    val done=withTimeout(3000){controller.state.first{!it.busy && (it.output.isNotBlank() || it.error!=null)}}
                    assertNull(done.error)
                    assertEquals(length,done.output.length)
                }
                withContext(dispatcher){controller.submit(content(max+1),"en","fixture",null,true)}
                assertNotNull(controller.state.value.error)
                assertEquals("",controller.state.value.output)
            } finally {withContext(dispatcher){controller.close()}}
        }
    }

    @Test fun editingEitherPanelInvalidatesOldInferenceAndReversesDirection()=runBlocking {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            val engine=Engine()
            val released=AtomicInteger()
            val controller=TypedTranslationController({engine},{AutoCloseable{released.incrementAndGet()}},dispatcher,dispatcher)
            val route=ConversationTranslatorSnapshot("fixture")
            try {
                withContext(dispatcher){controller.update("first","en","ar",route,true)}
                val old=withTimeout(3000){engine.calls.receive()}
                withContext(dispatcher){
                    controller.invalidateInput()
                    controller.update("second","ar","en",route,true)
                }
                old.result.complete("obsolete")
                val fresh=withTimeout(3000){engine.calls.receive()}
                assertEquals("",controller.state.value.output)
                assertEquals(TranslationDirection("ar","en"),fresh.direction)
                fresh.result.complete("current")
                withTimeout(3000){controller.state.first{it.output=="current"}}
                withContext(dispatcher){controller.pause()}
                withTimeout(3000){while(released.get()==0)delay(5)}
                assertEquals(1,engine.closed.get())
                assertEquals(1,released.get())
            } finally {withContext(dispatcher){controller.close()}}
        }
    }
}
