package com.sal7one.transiber.translation

import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.transiber.features.workspace.TypedTranslationController
import com.sal7one.transiber.platform.android.tasks.translation.ConversationTranslatorSnapshot
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SelectionTranslationTest {
    private val input=LanguageContent("source","bank by the river bank","en",ContentOrigin.TYPED)
    private val subject=WorkspaceSubject(input,"ar")
    private val first=WorkspacePassage(0,4)
    private val last=WorkspacePassage(18,22)
    private val ready=WorkspaceAvailability(WorkspaceResourceStatus.READY)
    private val missing=WorkspaceAvailability(WorkspaceResourceStatus.NEEDS_RESOURCES,setOf("test"))
    private val options=WorkspaceOperationOptions(modelId="test")
    private class Fixture(dispatcher:CoroutineDispatcher){
        var held=0
        var closed=0
        val work=mutableListOf<CompletableDeferred<String>>()
        val controller=TypedTranslationController({
            object:CancellableTextTranslator{
                override val id="test"
                override val directions=setOf(TranslationDirection("en","ar"))
                override suspend fun translate(text:String,direction:TranslationDirection):String{
                    check(text=="bank")
                    return CompletableDeferred<String>().also{work+=it}.await()
                }
                override fun cancel(){}
                override fun close(){closed++}
            }
        },{held++;AutoCloseable{held--}},dispatcher,dispatcher,resolveSelection={content,target,opt->
            check(content.text=="bank" && target=="ar")
            ConversationTranslatorSnapshot(checkNotNull(opt.modelId))
        })
    }
    private fun Fixture.stage(range:WorkspacePassage)=controller.workspaceState.value.run{
        operation(key(WorkspaceTaskKind.TRANSLATION,range).copy(options=options))
    }
    @Test fun resumeRetainsOriginalOccurrenceAndFullTranslation()=runTest{
        with(Fixture(StandardTestDispatcher(testScheduler))){
            controller.bindWorkspace(input,"ar","full")
            controller.selectPassage(first)
            controller.requestSelectionTranslation(options,missing)
            controller.suspendPresentation()
            controller.refreshSelectionTranslations(subject,options,ready)
            runCurrent();assertTrue(work.isEmpty())
            controller.setEnrichmentActive(true);controller.selectPassage(last)
            controller.refreshSelectionTranslations(subject,options,ready)
            runCurrent();work.single().complete("first");runCurrent()
            assertEquals("first",stage(first)?.result?.translation?.text)
            assertNull(stage(last));assertEquals(0,held)
            controller.requestSelectionTranslation(options,ready);runCurrent()
            work.last().complete("last");runCurrent()
            assertEquals("last",stage(last)?.result?.translation?.text)
            assertEquals("first",stage(first)?.result?.translation?.text)
            assertEquals("full",controller.workspaceState.value.translation?.text)
            assertEquals(2,closed);assertEquals(0,held)
            controller.close();runCurrent()
        }
    }
    @Test fun cancellationRetryAndEditingInvalidateOldWork()=runTest{
        with(Fixture(StandardTestDispatcher(testScheduler))){
            controller.bindWorkspace(input,"ar");controller.selectPassage(first)
            controller.requestSelectionTranslation(options,ready);runCurrent()
            controller.cancelSelectionTranslation(options);runCurrent()
            assertEquals(WorkspacePhase.CANCELLED,stage(first)?.phase)
            assertEquals(0,held)
            controller.requestSelectionTranslation(options,ready);runCurrent()
            work.first().complete("late");runCurrent()
            assertEquals(WorkspacePhase.RUNNING,stage(first)?.phase)
            controller.bindWorkspace(input.copy(text="different"),"ar");runCurrent()
            work.last().complete("obsolete");runCurrent()
            assertNull(stage(first));assertEquals(0,held)
            controller.close();runCurrent()
        }
    }
    @Test fun modelChangeDoesNotSendAnOldWaiterToAnotherProvider()=runTest{
        with(Fixture(StandardTestDispatcher(testScheduler))){
            controller.bindWorkspace(input,"ar");controller.selectPassage(first)
            controller.requestSelectionTranslation(options,missing)
            controller.refreshSelectionTranslations(subject,options.copy(providerId="other"),ready)
            controller.refreshSelectionTranslations(subject,options,ready);runCurrent()
            assertTrue(work.isEmpty());assertEquals(WorkspacePhase.CANCELLED,stage(first)?.phase)
            controller.close();runCurrent()
        }
    }
}
