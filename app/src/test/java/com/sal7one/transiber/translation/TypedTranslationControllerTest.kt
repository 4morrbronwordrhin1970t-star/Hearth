package com.sal7one.transiber.translation

import com.sal7one.transiber.platform.android.tasks.translation.ConversationTranslatorSnapshot

import com.sal7one.transiber.features.workspace.TypedTranslationController
import com.sal7one.transiber.features.workspace.TypedTranslationState
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.common_jni.translation.TranslationAcceleration
import com.sal7one.common_jni.speech.TranslationDirection
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
@OptIn(ExperimentalCoroutinesApi::class)
class TypedTranslationControllerTest {
    private class Engine: CancellableTextTranslator {
        override val id="test"
        override val executionInfo="CPU · test runtime"
        override val directions=setOf(TranslationDirection("en","ar"))
        val inputs=mutableListOf<String>();var closed=0;var cancelled=0
        val pending=mutableListOf<CompletableDeferred<String>>()
        override suspend fun translate(text:String,direction:TranslationDirection):String {inputs+=text;return CompletableDeferred<String>().also {pending+=it}.await()}
        override fun cancel(){cancelled++}
        override fun close(){closed++}
    }
    @Test fun debouncesCoalescesAndNeverPublishesAnOldRevision()=runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);val engine=Engine();var released=0
        val c=TypedTranslationController({engine},{AutoCloseable {released++}},dispatcher,dispatcher)
        val route=ConversationTranslatorSnapshot("test")
        c.update("a","en","ar",route);advanceTimeBy(250);c.update("ab","en","ar",route);advanceTimeBy(500);runCurrent()
        assertEquals(listOf("ab"),engine.inputs)
        c.update("abc","en","ar",route,true);runCurrent();c.update("latest","en","ar",route,true);runCurrent()
        engine.pending[0].complete("obsolete");runCurrent()
        assertEquals("",c.state.value.output);assertEquals(listOf("ab","latest"),engine.inputs)
        engine.pending[1].complete("newest");runCurrent();assertEquals("newest",c.state.value.output)
        c.pause();runCurrent();assertEquals(1,engine.closed);assertEquals(1,released);assertEquals("",c.state.value.output)
        c.close();runCurrent()
    }
    @Test fun backgroundInvalidatesInFlightAndClosesBeforeNextLoad()=runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);val engines=mutableListOf<Engine>();var held=0
        val c=TypedTranslationController({Engine().also {engines+=it}},{held++;AutoCloseable {held--}},dispatcher,dispatcher)
        val route=ConversationTranslatorSnapshot("test")
        c.update("old","en","ar",route,true);runCurrent();c.pause();runCurrent()
        c.update("resumed","en","ar",route,true);runCurrent()
        engines[0].pending[0].complete("stale");runCurrent()
        assertEquals(1,engines[0].closed);assertEquals(2,engines.size);assertEquals(1,held);assertEquals("",c.state.value.output)
        engines[1].pending[0].completeExceptionally(IllegalStateException("actual failure"));runCurrent()
        assertEquals("Translation part 1/1: actual failure",c.state.value.error);assertEquals(0,held)
        c.close();runCurrent()
    }
    @Test fun deletingTextReleasesTheModelAndItsWorkloadLease()=runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);val engine=Engine();var held=0
        val c=TypedTranslationController({engine},{held++;AutoCloseable {held--}},dispatcher,dispatcher)
        c.update("old","en","ar",ConversationTranslatorSnapshot("test"),true);runCurrent()
        c.update("","en","ar",null);runCurrent()
        assertEquals(1,engine.cancelled)
        assertEquals(1,held) // Never admit another native workload before this call finishes.
        engine.pending.single().complete("obsolete");runCurrent()
        assertEquals(0,held);assertEquals(1,engine.closed);assertEquals(TypedTranslationState(),c.state.value)
        c.close();runCurrent()
    }
    @Test fun sameLanguageAndInvalidSetupRetirePreviousWork()=runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);val engine=Engine();var held=0
        val c=TypedTranslationController({engine},{held++;AutoCloseable {held--}},dispatcher,dispatcher)
        val route=ConversationTranslatorSnapshot("test")
        c.update("hello","en","ar",route,true);runCurrent()
        c.error(IllegalStateException("Provider unavailable"));runCurrent()
        engine.pending.single().complete("obsolete");runCurrent()
        assertEquals("Provider unavailable",c.state.value.error);assertEquals(0,held)
        c.update("unchanged","en","en",route,true);runCurrent()
        assertEquals("unchanged",c.state.value.output);assertEquals(0,held)
        c.close();runCurrent()
    }
    @Test fun clearingDuringNativeLoadClosesWithoutStartingInference()=runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);val engine=Engine();var held=0
        lateinit var c: TypedTranslationController
        c=TypedTranslationController({c.update("","en","ar",null);engine},
            {held++;AutoCloseable {held--}},dispatcher,dispatcher)
        c.update("cancel during load","en","ar",ConversationTranslatorSnapshot("test"),true);runCurrent()
        assertTrue(engine.inputs.isEmpty());assertEquals(1,engine.closed);assertEquals(0,held)
        assertEquals(TypedTranslationState(),c.state.value);c.close();runCurrent()
    }
    @Test fun changingToSameLanguageReleasesAnIdleResidentModel()=runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);val engine=Engine();var held=0
        val c=TypedTranslationController({engine},{held++;AutoCloseable {held--}},dispatcher,dispatcher)
        val route=ConversationTranslatorSnapshot("test")
        c.update("hello","en","ar",route,true);runCurrent()
        engine.pending.single().complete("translated");runCurrent();assertEquals(1,held)
        c.update("hello","en","en",route,true);runCurrent()
        assertEquals("hello",c.state.value.output);assertEquals(0,held);assertEquals(1,engine.closed)
        c.close();runCurrent()
    }
    @Test fun gpuFailureOffersManualCpuRetryAndRouteChangeReopensTheEngine()=runTest {
        listOf(TranslationAcceleration.VULKAN, TranslationAcceleration.OPENCL).forEach { backend ->
            val dispatcher=StandardTestDispatcher(testScheduler);val requests=mutableListOf<ConversationTranslatorSnapshot>()
            val engine=Engine();var held=0
            val c=TypedTranslationController({route->requests+=route
                if(route.acceleration!=TranslationAcceleration.CPU)throw IllegalStateException("${backend.id} driver allocation failed")
                engine},{held++;AutoCloseable {held--}},dispatcher,dispatcher)
            val route=ConversationTranslatorSnapshot("test",acceleration=backend)
            c.update("hello","en","ar",route,true);runCurrent()
            assertEquals("${backend.id} driver allocation failed",c.state.value.error)
            assertTrue(c.state.value.canRetryOnCpu);assertEquals(0,held)
            assertEquals(listOf(route),requests) // No implicit CPU retry.
            c.update("hello","en","ar",route.copy(acceleration=TranslationAcceleration.CPU),true);runCurrent()
            engine.pending.single().complete("translated");runCurrent()
            assertEquals("translated",c.state.value.output);assertFalse(c.state.value.canRetryOnCpu)
            assertEquals("CPU · test runtime",c.state.value.executionInfo)
            c.close();runCurrent();assertEquals(0,held)
        }
    }

    @Test fun cancelFullTranslationKeepsInputAndSelectionAndRejectsLateOutput()=runTest {
        val dispatcher=StandardTestDispatcher(testScheduler)
        val engine=Engine();var held=0
        val c=TypedTranslationController({engine},{held++;AutoCloseable{held--}},dispatcher,dispatcher)
        val original=com.sal7one.hearth.core.tasks.LanguageContent("cancel-fixture","first second","en",com.sal7one.hearth.core.tasks.ContentOrigin.TYPED)
        val range=com.sal7one.hearth.core.workspace.WorkspacePassage(6,12)
        val route=ConversationTranslatorSnapshot("test")
        try {
            c.bindWorkspace(original,"ar")
            c.selectPassage(range)
            c.update(original,"ar",route,true)
            runCurrent()
            assertEquals(listOf(original.text),engine.inputs)
            c.cancelTranslation()
            assertEquals(com.sal7one.hearth.core.workspace.WorkspacePhase.CANCELLED,c.workspaceState.value[com.sal7one.hearth.core.workspace.WorkspaceTaskKind.TRANSLATION]?.phase)
            assertEquals(original,c.workspaceState.value.subject?.original)
            assertEquals(range,c.workspaceState.value.passage)
            assertFalse(c.state.value.busy)
            assertEquals(1,engine.cancelled)
            engine.pending.single().complete("late result")
            runCurrent()
            assertNull(c.workspaceState.value.translation)
            assertEquals("",c.state.value.output)
            assertEquals(0,held)
            assertEquals(1,engine.closed)
        } finally {c.close();runCurrent()}
    }

}
