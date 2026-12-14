package com.sal7one.transiber.translation

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind.*
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.transiber.features.workspace.TypedTranslationController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executors

class WorkspaceScopedOperationTest {
    private val original=LanguageContent("document","The horse runs. The horse rests.","en",ContentOrigin.TYPED,startMs=1,endMs=10)
    private val first=WorkspacePassage(4,9)
    private val second=WorkspacePassage(20,25)
    private fun workspace()=LanguageWorkspace().apply{bind(original,"zh")}

    @Test fun sameWordOccurrencesHaveIndependentKeysAndLocalTranslation()=runBlocking {
        val w=workspace()
        w.execute(w.begin(TRANSLATION),WorkspacePorts(translate={c,t->c.translated("全文",t)}))
        w.selectPassage(first)
        val firstKey=w.state.value.key(LANGUAGE_UNDERSTANDING)
        val a=w.begin(firstKey)
        w.selectPassage(second)
        val secondKey=w.state.value.key(LANGUAGE_UNDERSTANDING)
        val b=w.begin(secondKey)
        assertNotEquals(firstKey,secondKey)
        assertEquals("horse",a.operationOriginal.text)
        assertEquals("horse",b.operationOriginal.text)
        assertNull(a.operationOriginal.startMs)
        w.execute(b,WorkspacePorts(explain={LanguageExplanation("rests",source="fixture")}))
        w.execute(a,WorkspacePorts(explain={LanguageExplanation("runs",source="fixture")}))
        assertEquals("rests",w.state.value[LANGUAGE_UNDERSTANDING]?.result?.structuredExplanation?.meaning)
        w.selectPassage(first)
        assertEquals("runs",w.state.value[LANGUAGE_UNDERSTANDING]?.result?.structuredExplanation?.meaning)
        val local=w.state.value.key(TRANSLATION,first)
        w.execute(w.begin(local),WorkspacePorts(translate={c,t->c.translated("馬",t)}))
        assertEquals("馬",w.state.value.operation(local)?.result?.translation?.text)
        assertEquals("全文",w.state.value.translation?.text)
        w.clearSelection()
        assertNull(w.state.value[LANGUAGE_UNDERSTANDING])
    }
    @Test fun pendingKeysRemainBoundToOriginalSelectionAndCancelIndependently() {
        val w=workspace()
        val missing=WorkspaceAvailability(WorkspaceResourceStatus.NEEDS_RESOURCES,setOf("model"),setOf("weights"))
        val ready=WorkspaceAvailability(WorkspaceResourceStatus.READY)
        w.selectPassage(first)
        val a=w.begin(LANGUAGE_UNDERSTANDING)
        w.admit(a,missing)
        w.selectPassage(second)
        val b=w.begin(LANGUAGE_UNDERSTANDING)
        w.admit(b,missing)
        assertEquals(setOf(a.key,b.key),w.pendingReadyKeys{ready})
        w.cancelPending(a.key)
        assertEquals(setOf(b.key),w.pendingReadyKeys{ready})
        w.bind(original.copy(text="edited"),"zh")
        w.bind(original,"zh")
        assertTrue(w.state.value.scopedOperations.isEmpty())
        assertTrue(runCatching{w.begin(b.key)}.isFailure)
    }
    @Test fun rangeIsNotLimitedByModelPromptAndCannotSplitUnicode(){
        val w=LanguageWorkspace()
        val value=LanguageContent("emoji","a😀b"+"x".repeat(700),"en",ContentOrigin.TYPED)
        w.bind(value,"zh")
        assertTrue(runCatching{w.selectPassage(WorkspacePassage(2,4))}.isFailure)
        assertTrue(runCatching{w.selectPassage(WorkspacePassage(0,2))}.isFailure)
        w.selectPassage(WorkspacePassage(1,3))
        assertEquals("😀",w.begin(LANGUAGE_UNDERSTANDING).operationOriginal.text)
        w.selectPassage(WorkspacePassage(4,704))
        assertEquals(700,w.begin(LANGUAGE_UNDERSTANDING).operationOriginal.text.length)
    }
    @Test fun actualAndroidControllerResumesOriginalScopeAfterFocusMoves()=runBlocking{
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use{dispatcher->
            val descriptor=ModelDescriptor("fixture","Fixture",ModelCapability.LANGUAGE_UNDERSTANDING,setOf("en","zh"),"fixture",setOf("file"))
            fun inventory(ready:Boolean)=ResourceInventory(CapabilityRegistry(listOf(descriptor)),if(ready)setOf(descriptor.capability to descriptor.id)else emptySet(),emptyMap())
            val updates=MutableStateFlow(inventory(false))
            val controller=TypedTranslationController({error("unexpected translation")},{error("unexpected lease")},dispatcher,dispatcher,
                inventoryUpdates=updates,prepareEnrichment={subject->
                    WorkspacePorts(resources=WorkspaceResourcePlan(updates.value,subject),explain={e->
                        assertEquals("horse",e.original.text)
                        LanguageExplanation("first selection",source="fixture")
                    })
                })
            try{
                withContext(dispatcher){
                    controller.bindWorkspace(original,"zh")
                    controller.selectPassage(first)
                    controller.requestOperation(original,"zh",LANGUAGE_UNDERSTANDING)
                }
                val waiting=withTimeout(3000){controller.workspaceState.first{it[LANGUAGE_UNDERSTANDING]?.phase==WorkspacePhase.NEEDS_RESOURCES}}
                val key=waiting.key(LANGUAGE_UNDERSTANDING)
                withContext(dispatcher){controller.selectPassage(second);updates.value=inventory(true)}
                val completed=withTimeout(3000){controller.workspaceState.first{it.operation(key)?.phase==WorkspacePhase.COMPLETE}}
                assertEquals(second,completed.passage)
                assertNull(completed[LANGUAGE_UNDERSTANDING])
                assertEquals("first selection",completed.operation(key)?.result?.structuredExplanation?.meaning)
                withContext(dispatcher){controller.selectPassage(first)}
                assertEquals("first selection",controller.workspaceState.value[LANGUAGE_UNDERSTANDING]?.result?.structuredExplanation?.meaning)
            }finally{withContext(dispatcher){controller.close()}}
        }
    }
}
