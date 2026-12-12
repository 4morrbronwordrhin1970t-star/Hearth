package com.sal7one.transiber.translation

import com.sal7one.hearth.core.OfflineTranslationRoutes
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Stage gates exercise the real common task contract using replaceable ports.
 * The fixtures are not native inference or downloadable model fixtures. */
class WorkspaceResourceAdmissionTest {
    private val dictionary=ModelDescriptor("dictionary","Dictionary",ModelCapability.DICTIONARY,
        setOf("en"),"sqlite-lexicon",setOf("dictionary-file"))
    private val syntax=ModelDescriptor("syntax","Syntax",ModelCapability.TEXT_ANALYSIS,
        setOf("en"),"udpipe-1.4",setOf("syntax-file"))
    private val understanding=ModelDescriptor("explain","Understanding",ModelCapability.LANGUAGE_UNDERSTANDING,
        setOf("en","zh"),"llama-instruct-qwen3",setOf("understanding-file"))
    private val translation=ModelDescriptor("translate","Translation",ModelCapability.TRANSLATION,
        setOf("en","zh"),"translation",setOf("translation-file"),
        OfflineTranslationRoutes.Model("translate",setOf("en"),setOf("zh")))
    private fun inventory(vararg installed:ModelDescriptor,models:List<ModelDescriptor> = listOf(dictionary,syntax,understanding,translation))=
        ResourceInventory(CapabilityRegistry(models),installed.map{it.capability to it.id}.toSet(),emptyMap())
    private fun subject(text:String="a horse",target:String="zh",id:String="subject")=
        WorkspaceSubject(LanguageContent(id,text,"en",ContentOrigin.TYPED),target)
    private fun workspace(subject:WorkspaceSubject)=LanguageWorkspace().apply{bind(subject.original,subject.target)}

    @Test fun missingResourceDefersOnlyTheRequestedOperation()=runBlocking{
        val subject=subject()
        val w=workspace(subject)
        w.execute(w.begin(TRANSLATION),WorkspacePorts(translate={c,t->c.translated("一匹馬",t)}))
        val missing=WorkspaceResourcePlan(inventory(translation),subject)
        val ticket=w.begin(LANGUAGE_UNDERSTANDING)
        val readiness=missing.availability(LANGUAGE_UNDERSTANDING)
        assertFalse(w.admit(ticket,readiness))
        assertEquals(WorkspacePhase.NEEDS_RESOURCES,w.state.value[LANGUAGE_UNDERSTANDING]?.phase)
        assertEquals(setOf("explain"),readiness.resourceIds)
        assertEquals(setOf("understanding-file"),readiness.assetIds)
        assertEquals("一匹馬",w.state.value.translation?.text)
        assertTrue(w.pendingReady(missing::availability).isEmpty())
        val ready=WorkspaceResourcePlan(inventory(translation,understanding),subject)
        assertEquals(setOf(LANGUAGE_UNDERSTANDING),w.pendingReady(ready::availability))
        val retry=w.begin(LANGUAGE_UNDERSTANDING)
        assertTrue(w.admit(retry,ready.availability(LANGUAGE_UNDERSTANDING)))
        w.execute(retry,WorkspacePorts(explain={evidence->
            assertEquals("一匹馬",evidence.translation?.text)
            LanguageExplanation("A noun phrase",source="fixture")
        }))
        assertEquals(WorkspacePhase.COMPLETE,w.state.value[LANGUAGE_UNDERSTANDING]?.phase)
        assertEquals("一匹馬",w.state.value.translation?.text)
        assertTrue(w.pendingReady(ready::availability).isEmpty())
    }

    @Test fun cancelAndEditRetirePendingIntent(){
        val subject=subject()
        val w=workspace(subject)
        val missing=WorkspaceResourcePlan(inventory(),subject)
        w.admit(w.begin(TEXT_ANALYSIS),missing.availability(TEXT_ANALYSIS))
        w.cancelPending(TEXT_ANALYSIS)
        val ready=WorkspaceResourcePlan(inventory(syntax),subject)
        assertTrue(w.pendingReady(ready::availability).isEmpty())
        assertEquals(WorkspacePhase.CANCELLED,w.state.value[TEXT_ANALYSIS]?.phase)
        val old=w.begin(TEXT_ANALYSIS)
        w.admit(old,missing.availability(TEXT_ANALYSIS))
        val newer=subject("another phrase",id="new")
        w.bind(newer.original,newer.target)
        assertTrue(w.pendingReady(ready::availability).isEmpty())
        assertTrue(w.state.value.operations.isEmpty())
        assertFalse(w.active(old))
    }

    @Test fun installedButIncompatibleRuntimeIsNotReady(){
        val unavailable=understanding.copy(runtimeAvailable=false)
        val plan=WorkspaceResourcePlan(inventory(unavailable,models=listOf(unavailable)),subject())
        assertEquals(WorkspaceResourceStatus.UNAVAILABLE,plan.availability(LANGUAGE_UNDERSTANDING).status)
        assertTrue(plan.installedUnderstanding.isEmpty())
    }

    @Test fun analysisCanRunOnOneVerifiedCapabilityWithoutForcingOthers()=runBlocking{
        val s=subject("A horse runs.")
        val w=workspace(s)
        val plan=WorkspaceResourcePlan(inventory(syntax),s)
        assertTrue(plan.availability(TEXT_ANALYSIS).ready)
        assertEquals(WorkspaceResourceStatus.UNAVAILABLE,plan.availability(LEXICAL_LOOKUP).status)
        val ticket=w.begin(TEXT_ANALYSIS)
        assertTrue(w.admit(ticket,plan.availability(TEXT_ANALYSIS)))
        var calls=0
        w.execute(ticket,WorkspacePorts(syntax={calls++;error("fixture parser failure")},
            explain={error("unrequested understanding")},translate={_,_->error("unrequested translation")}))
        assertEquals(1,calls)
        assertEquals(WorkspacePhase.FAILED,w.state.value[TEXT_ANALYSIS]?.phase)
        assertEquals("fixture parser failure",w.state.value[TEXT_ANALYSIS]?.result?.issues?.get("syntax"))
        assertNull(w.state.value.translation)
    }

    @Test fun translationPreparationUsesExactDirectionAndExplicitChoice(){
        val missing=WorkspaceResourcePlan.localTranslationAvailability(inventory(),"en","zh")
        assertEquals(WorkspaceResourceStatus.NEEDS_RESOURCES,missing.status)
        assertEquals(setOf("translate"),missing.resourceIds)
        assertEquals(setOf("translation-file"),missing.assetIds)
        val ready=inventory(translation)
        assertTrue(WorkspaceResourcePlan.localTranslationAvailability(ready,"en","zh").ready)
        assertEquals(WorkspaceResourceStatus.UNAVAILABLE,
            WorkspaceResourcePlan.localTranslationAvailability(ready,"zh","en").status)
        assertEquals(WorkspaceResourceStatus.UNAVAILABLE,
            WorkspaceResourcePlan.localTranslationAvailability(ready,"en","zh","other").status)
        assertTrue(WorkspaceResourcePlan.localTranslationAvailability(inventory(),"en","en").ready)
    }

    @Test fun differentInputSourcesUseTheSameContentAndResultIdentity()=runBlocking{
        val direction=WorkspaceDirection("en","zh",0)
        for(origin in listOf(ContentOrigin.TYPED,ContentOrigin.MICROPHONE,ContentOrigin.IMAGE,ContentOrigin.FILE)){
            val input=WorkspaceInput()
            val original=LanguageContent("capture-${origin.name}","horse","en",origin)
            val bound=if(origin==ContentOrigin.TYPED)input.edit(0,original.text).content("en")
                else WorkspaceTask(input.revision,direction,RECOGNITION).acceptInput(input,"en","zh",original)!!.content("en")
            val w=LanguageWorkspace()
            w.bind(bound,"zh")
            val result=w.execute(w.begin(TRANSLATION),WorkspacePorts(translate={c,t->c.translated("馬",t)}))
            assertEquals(bound,result.original)
            assertEquals(bound.translated("馬","zh"),w.state.value.translation)
        }
    }
}
