package com.sal7one.transiber.translation

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class WorkspaceOperationOptionsTest {
    private val original=LanguageContent("fixture","horse","en",ContentOrigin.TYPED)
    @Test fun optionsAreFrozenAndDifferentResultsDoNotReplaceEachOther()=runBlocking {
        val w=LanguageWorkspace();w.bind(original,"zh")
        val terms=mutableMapOf("horse" to "馬")
        val a=w.beginTranslation(WorkspaceOperationOptions(DocumentTranslationOptions(terminology=terms),"local","a"))
        terms["horse"]="changed"
        assertEquals("馬",a.key.options.document.terminology["horse"])
        val b=w.beginTranslation(WorkspaceOperationOptions(modelId="b"))
        assertNotEquals(a.key,b.key)
        w.execute(b,WorkspacePorts(translate={c,t->c.translated("B",t)}))
        w.execute(a,WorkspacePorts(translate={c,t->c.translated("A",t)}))
        assertEquals("B",w.state.value.translation?.text)
        assertEquals("A",w.state.value.operation(a.key)?.result?.translation?.text)
        assertEquals("B",w.state.value.operation(b.key)?.result?.translation?.text)
    }
    @Test fun resultCapacityNeverEvictsPendingIntent() {
        val w=LanguageWorkspace();w.bind(original,"zh")
        val pending=w.begin(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
        w.admit(pending,WorkspaceAvailability(WorkspaceResourceStatus.NEEDS_RESOURCES,setOf("model"),setOf("asset")))
        for(i in 1..LanguageWorkspace.MAX_OPERATIONS+10){
            val ticket=w.begin(w.state.value.key(WorkspaceTaskKind.DICTIONARY).copy(options=WorkspaceOperationOptions(modelId="model-$i")))
            assertTrue(w.complete(ticket,LanguageLookup(original,LanguageInputKind.WORD)))
        }
        assertEquals(LanguageWorkspace.MAX_OPERATIONS,w.state.value.scopedOperations.size)
        assertEquals(WorkspacePhase.NEEDS_RESOURCES,w.state.value.operation(pending.key)?.phase)
        assertEquals(setOf(pending.key),w.pendingReadyKeys{WorkspaceAvailability(WorkspaceResourceStatus.READY)})
    }
}
