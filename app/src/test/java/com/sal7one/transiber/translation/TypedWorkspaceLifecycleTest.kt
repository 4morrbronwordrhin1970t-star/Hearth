package com.sal7one.transiber.translation

import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.transiber.platform.android.tasks.translation.ConversationTranslatorSnapshot
import com.sal7one.transiber.features.workspace.TypedTranslationController
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.ResourceInventory
import com.sal7one.hearth.core.tasks.*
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
    @Test fun actualControllerResumesOnlyCurrentExplicitIntentAfterVerifiedInstallation()=runBlocking{
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use{dispatcher->
            val model=ModelDescriptor("fixture-explain","Fixture",ModelCapability.LANGUAGE_UNDERSTANDING,
                setOf("en"),"llama-instruct-qwen3",setOf("fixture-file"))
            fun inventory(ready:Boolean)=ResourceInventory(CapabilityRegistry(listOf(model)),
                if(ready)setOf(model.capability to model.id)else emptySet(),emptyMap())
            val updates=MutableStateFlow(inventory(false))
            val calls=AtomicInteger()
            val controller=TypedTranslationController({error("Unexpected translation model")},{error("Unexpected lease")},
                dispatcher,dispatcher,inventoryUpdates=updates,prepareEnrichment={subject->
                    val plan=WorkspaceResourcePlan(updates.value,subject)
                    WorkspacePorts(resources=plan,explain={evidence->
                        calls.incrementAndGet()
                        assertEquals("horse",evidence.translation?.text)
                        LanguageExplanation("A noun",source="fixture")
                    })
                })
            try{
                val original=LanguageContent("same-language","horse","en",ContentOrigin.TYPED)
                withContext(dispatcher){controller.update(original,"en",null,true)}
                withTimeout(3000){controller.workspaceState.first{it.translation?.text=="horse"}}
                val kind=WorkspaceTaskKind.LANGUAGE_UNDERSTANDING
                withContext(dispatcher){controller.requestOperation(original,"en",kind)}
                withTimeout(3000){controller.workspaceState.first{it[kind]?.phase==WorkspacePhase.NEEDS_RESOURCES}}
                assertEquals(0,calls.get())
                withContext(dispatcher){controller.cancelOperation(kind);updates.value=inventory(true)}
                withTimeout(3000){controller.workspaceState.first{it.resources?.installedUnderstanding?.contains(model.id)==true}}
                assertEquals(WorkspacePhase.CANCELLED,controller.workspaceState.value[kind]?.phase)
                assertEquals(0,calls.get())
                withContext(dispatcher){updates.value=inventory(false)}
                withTimeout(3000){controller.workspaceState.first{it.resources?.installedUnderstanding?.isEmpty()==true}}
                withContext(dispatcher){controller.requestOperation(original,"en",kind)}
                withTimeout(3000){controller.workspaceState.first{it[kind]?.phase==WorkspacePhase.NEEDS_RESOURCES}}
                withContext(dispatcher){updates.value=inventory(true)}
                withTimeout(3000){controller.workspaceState.first{it[kind]?.phase==WorkspacePhase.COMPLETE}}
                assertEquals("horse",controller.workspaceState.value.translation?.text)
                assertEquals(1,calls.get())
                withContext(dispatcher){controller.invalidateInput()}
                assertTrue(controller.workspaceState.value.operations.isEmpty())
            }finally{withContext(dispatcher){controller.close()}}
        }
    }


    @Test fun pendingSelectedWordSurvivesDownloadsNavigationAndResumesOnlyOnReturn()=runBlocking{
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use{dispatcher->
            val model=ModelDescriptor("fixture-explain","Fixture",ModelCapability.LANGUAGE_UNDERSTANDING,
                setOf("en","zh"),"llama-instruct-qwen3",setOf("fixture-file"))
            fun inventory(ready:Boolean)=ResourceInventory(CapabilityRegistry(listOf(model)),
                if(ready)setOf(model.capability to model.id)else emptySet(),emptyMap())
            val updates=MutableStateFlow(inventory(false))
            val calls=AtomicInteger()
            val controller=TypedTranslationController({error("Unexpected translation model")},{error("Unexpected lease")},
                dispatcher,dispatcher,inventoryUpdates=updates,prepareEnrichment={subject->
                    val plan=WorkspaceResourcePlan(updates.value,subject)
                    WorkspacePorts(resources=plan,explain={evidence->
                        assertEquals("second",evidence.original.text)
                        calls.incrementAndGet()
                        LanguageExplanation("Explanation",source="fixture")
                    })
                })
            try{
                val original=LanguageContent("draft","first second","en",ContentOrigin.TYPED)
                val range=WorkspacePassage(6,12)
                val kind=WorkspaceTaskKind.LANGUAGE_UNDERSTANDING
                withContext(dispatcher){
                    controller.bindWorkspace(original,"zh","第一 第二")
                    controller.selectPassage(range)
                    controller.requestOperation(original,"zh",kind)
                }
                withTimeout(3000){controller.workspaceState.first{it[kind]?.phase==WorkspacePhase.NEEDS_RESOURCES}}
                val key=controller.workspaceState.value.key(kind)
                withContext(dispatcher){
                    controller.suspendPresentation()
                    updates.value=inventory(true)
                }
                // Yield to the actual single-threaded controller's inventory collector.
                withContext(dispatcher){yield()}
                assertEquals(0,calls.get())
                assertEquals(WorkspacePhase.NEEDS_RESOURCES,controller.workspaceState.value.operation(key)?.phase)
                assertEquals("第一 第二",controller.workspaceState.value.translation?.text)
                withContext(dispatcher){
                    controller.bindWorkspace(original,"zh","第一 第二")
                    controller.setEnrichmentActive(true)
                }
                withTimeout(3000){controller.workspaceState.first{it.operation(key)?.phase==WorkspacePhase.COMPLETE}}
                assertEquals(1,calls.get())
                assertEquals(range,controller.workspaceState.value.passage)
                assertEquals("第一 第二",controller.workspaceState.value.translation?.text)
                withContext(dispatcher){
                    controller.suspendPresentation()
                    controller.bindWorkspace(original.copy(text="new"),"zh")
                    controller.setEnrichmentActive(true)
                }
                assertNull(controller.workspaceState.value.operation(key))
            }finally{withContext(dispatcher){controller.close()}}
        }
    }
}
