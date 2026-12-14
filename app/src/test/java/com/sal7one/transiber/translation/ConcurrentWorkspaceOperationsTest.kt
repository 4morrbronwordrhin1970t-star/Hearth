package com.sal7one.transiber.translation

import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.ResourceInventory
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.transiber.features.workspace.TypedTranslationController
import com.sal7one.transiber.platform.android.tasks.translation.ConversationTranslatorSnapshot
import com.sal7one.transiber.platform.android.tasks.translation.UnderstandingResident
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConcurrentWorkspaceOperationsTest {
    private val original=LanguageContent("doc","first second","en",ContentOrigin.TYPED)
    private val range=WorkspacePassage(6,12)
    private val source=LexiconSource("fixture","1","test","zh")
    private val ready=WorkspaceAvailability(WorkspaceResourceStatus.READY)
    private class Engine:CancellableTextTranslator {
        override val id="fixture"
        override val directions=setOf(TranslationDirection("en","zh"))
        val calls=mutableListOf<String>()
        val outputs=mutableListOf<CompletableDeferred<String>>()
        var cancellations=0
        var closed=0
        override suspend fun translate(text:String,direction:TranslationDirection):String{
            calls+=text
            return CompletableDeferred<String>().also{outputs+=it}.await()
        }
        override fun cancel(){cancellations++}
        override fun close(){closed++}
    }
    @Test fun installedDictionaryChangeRefreshesAlreadyOpenedSelectionAfterLeavingResourcePage()=runTest{
        val dispatcher=StandardTestDispatcher(testScheduler)
        val a=ModelDescriptor("first","First",ModelCapability.DICTIONARY,setOf("en"),"sqlite-lexicon",setOf("first"))
        val b=a.copy(id="second",label="Second",assets=setOf("second"))
        val registry=CapabilityRegistry(listOf(a,b))
        fun inventory(vararg ids:String)=ResourceInventory(registry,ids.map{ModelCapability.DICTIONARY to it}.toSet(),emptyMap())
        val inventories=kotlinx.coroutines.flow.MutableStateFlow(inventory(a.id))
        val document=original.copy(text="The first and second.")
        val selected=WorkspacePassage(14,20)
        var queries=0
        val c=TypedTranslationController({error("No translator should open")},{error("No native lease")},dispatcher,dispatcher,
            inventoryUpdates=inventories,prepareEnrichment={subject->
                val plan=WorkspaceResourcePlan(inventories.value,subject)
                WorkspacePorts(resources=plan,openIndependent={_,_->
                    val ids=plan.installedFor(WorkspaceTaskKind.DICTIONARY)
                    object:LexiconReader{
                        override suspend fun lookup(language:String,word:String):List<LexicalHit>{
                            queries++
                            return ids.sorted().map{id->LexicalHit(LexicalEntry(id,word,language,"noun","{}",source.copy(source=id),
                                senses=listOf(LexicalSense(listOf(id)))),LexicalMatch.EXACT,word)}
                        }
                        override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
                        override fun close()=Unit
                    }
                })
            })
        try{
            c.bindWorkspace(document,"zh","完整譯文")
            runCurrent()
            c.selectPassage(selected)
            c.requestOperation(document,"zh",WorkspaceTaskKind.DICTIONARY)
            runCurrent()
            assertEquals(listOf("first"),c.workspaceState.value[WorkspaceTaskKind.DICTIONARY]?.result?.hits?.map{it.entry.id})
            c.setEnrichmentActive(false)
            inventories.value=inventory(a.id,b.id)
            runCurrent()
            assertEquals(1,queries)
            c.setEnrichmentActive(true)
            runCurrent()
            assertEquals(listOf("first","second"),c.workspaceState.value[WorkspaceTaskKind.DICTIONARY]?.result?.hits?.map{it.entry.id})
            assertEquals(selected,c.workspaceState.value.passage)
            assertEquals("完整譯文",c.workspaceState.value.translation?.text)
            inventories.value=inventory()
            runCurrent()
            val unavailable=c.workspaceState.value[WorkspaceTaskKind.DICTIONARY]
            assertEquals(WorkspacePhase.NEEDS_RESOURCES,unavailable?.phase)
            assertNull(unavailable?.result)
            inventories.value=inventory(b.id)
            runCurrent()
            assertEquals(listOf("second"),c.workspaceState.value[WorkspaceTaskKind.DICTIONARY]?.result?.hits?.map{it.entry.id})
        }finally{c.close();runCurrent()}
    }

    @Test fun dictionaryCanFinishWhileWholeTranslationStillRuns()=runTest{
        val dispatcher=StandardTestDispatcher(testScheduler)
        val model=ModelDescriptor("fixture-dict","Fixture dictionary",ModelCapability.DICTIONARY,
            setOf("en"),"sqlite-lexicon",setOf("fixture"))
        val inventory=ResourceInventory(CapabilityRegistry(listOf(model)),setOf(model.capability to model.id),emptyMap())
        val engine=Engine()
        var opened=0
        var closed=0
        var held=0
        val c=TypedTranslationController({engine},{held++;AutoCloseable{held--}},dispatcher,dispatcher,
            prepareEnrichment={subject->
                WorkspacePorts(resources=WorkspaceResourcePlan(inventory,subject),openIndependent={kind,language->
                    check(kind==WorkspaceTaskKind.DICTIONARY && language=="en")
                    opened++
                    object:LexiconReader{
                        override suspend fun lookup(language:String,word:String)=listOf(
                            LexicalHit(LexicalEntry(word,word,language,"noun","{}",source,
                                senses=listOf(LexicalSense(listOf("第二")))),LexicalMatch.EXACT,word))
                        override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
                        override fun close(){closed++}
                    }
                })
            })
        try{
            c.update(original,"zh",ConversationTranslatorSnapshot("fixture"),true)
            runCurrent()
            assertEquals(listOf(original.text),engine.calls)
            c.selectPassage(range)
            c.requestOperation(original,"zh",WorkspaceTaskKind.DICTIONARY)
            runCurrent()
            assertEquals(WorkspacePhase.COMPLETE,c.workspaceState.value[WorkspaceTaskKind.DICTIONARY]?.phase)
            assertEquals("second",c.workspaceState.value[WorkspaceTaskKind.DICTIONARY]?.result?.hits?.single()?.entry?.word)
            assertEquals(1,opened);assertEquals(1,closed)
            assertEquals(WorkspacePhase.RUNNING,c.workspaceState.value[WorkspaceTaskKind.TRANSLATION]?.phase)
            assertEquals(1,held);assertEquals(0,engine.cancellations)
            engine.outputs.single().complete("第一 第二")
            runCurrent()
            assertEquals("第一 第二",c.workspaceState.value.translation?.text)
            assertEquals(range,c.workspaceState.value.passage)
            assertEquals("second",c.workspaceState.value[WorkspaceTaskKind.DICTIONARY]?.result?.hits?.single()?.entry?.word)
        }finally{c.close();runCurrent()}
        assertEquals(0,held)
    }

    @Test fun understandingSharesNativeAdmissionAndReleasesBeforeTranslationAndCapture()=runTest{
        val dispatcher=StandardTestDispatcher(testScheduler)
        val model=ModelDescriptor("explain","Explanation",ModelCapability.LANGUAGE_UNDERSTANDING,
            setOf("en","zh"),"fixture",setOf("weights"))
        val inventory=ResourceInventory(CapabilityRegistry(listOf(model)),setOf(model.capability to model.id),emptyMap())
        val resident=UnderstandingResident<String,String>(
            {it},{},{}, {LocalWorkGate.acquire("explain")},dispatcher)
        val engine=Engine()
        var explainCalls=0
        val c=TypedTranslationController({engine},{LocalWorkGate.acquire("translate")},dispatcher,dispatcher,
            prepareEnrichment={subject->WorkspacePorts(resources=WorkspaceResourcePlan(inventory,subject),
                explain={resident.use("model"){explainCalls++;LanguageExplanation("fixture",source=it)}})},
            releaseUnderstanding={resident.release()})
        try{
            c.bindWorkspace(original,"zh")
            c.requestOperation(original,"zh",WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
            runCurrent()
            assertEquals(WorkspacePhase.COMPLETE,c.workspaceState.value[WorkspaceTaskKind.LANGUAGE_UNDERSTANDING]?.phase)
            assertEquals("explain",LocalWorkGate.owner.value)
            c.requestOperation(original,"zh",WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
            runCurrent()
            assertEquals(2,explainCalls)
            c.update(original,"zh",ConversationTranslatorSnapshot("fixture"),true)
            runCurrent()
            assertEquals("translate",LocalWorkGate.owner.value)
            assertEquals(listOf(original.text),engine.calls)
            engine.outputs.single().complete("第一 第二")
            runCurrent()
            c.requestOperation(original,"zh",WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
            runCurrent()
            assertEquals("explain",LocalWorkGate.owner.value)
            assertEquals(1,engine.closed)
            val handoff=async{c.releaseForCapture()}
            runCurrent()
            handoff.await()
            assertNull(LocalWorkGate.owner.value)
            c.requestOperation(original,"zh",WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
            runCurrent()
            assertEquals("explain",LocalWorkGate.owner.value)
            c.suspendPresentation()
            runCurrent()
            assertNull(LocalWorkGate.owner.value)
        }finally{c.close();runCurrent();resident.release()}
        assertNull(LocalWorkGate.owner.value)
    }

    @Test fun cancelQueuedWholeTranslationDoesNotCancelActiveSelection()=runTest{
        val dispatcher=StandardTestDispatcher(testScheduler)
        val engine=Engine()
        var held=0
        val options=WorkspaceOperationOptions(modelId="fixture")
        val c=TypedTranslationController({engine},{held++;AutoCloseable{held--}},dispatcher,dispatcher,
            resolveSelection={_,_,_->ConversationTranslatorSnapshot("fixture")})
        try{
            c.bindWorkspace(original,"zh")
            c.selectPassage(range)
            c.requestSelectionTranslation(options,ready)
            runCurrent()
            assertEquals(listOf("second"),engine.calls)
            c.update(original,"zh",ConversationTranslatorSnapshot("fixture"),true)
            runCurrent()
            c.cancelTranslation()
            assertEquals(0,engine.cancellations)
            assertEquals(WorkspacePhase.CANCELLED,c.workspaceState.value[WorkspaceTaskKind.TRANSLATION]?.phase)
            engine.outputs.single().complete("第二")
            runCurrent()
            val s=c.workspaceState.value
            assertEquals("第二",s.operation(s.key(WorkspaceTaskKind.TRANSLATION,range).copy(options=options))?.result?.translation?.text)
            assertNull(s.translation)
            assertEquals(1,engine.calls.size)
        }finally{c.close();runCurrent()}
        assertEquals(0,held)
    }
}
