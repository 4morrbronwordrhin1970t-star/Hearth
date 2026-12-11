package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.workspace.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class DesktopLanguageWorkspaceTest {
    private val engine=EngineDescriptor("marian-local","Marian",PipelineStage.TRANSLATION,EngineKind.LOCAL,requiresModel=true)
    private fun card(id:String,from:String,to:String)=DesktopModelCard(id,id,"marian",PipelineStage.TRANSLATION,
        engine.id,setOf(from,to),"local","test","",mapOf("sources" to from,"targets" to to),
        listOf(DesktopModelArtifact("model.bin","https://example.invalid/model",100,"0".repeat(64))))
    private fun selection(card:DesktopModelCard)=EngineSelection(card.engineId,card.id,"/verified/${card.id}",options=card.options)
    @Test fun discoverBothDirectionsBeforeInstallation() {
        val cards=listOf(card("forward","en","fr"),card("reverse","fr","en"))
        val resources=DesktopLanguageResources(cards,emptyMap(),listOf(engine),null)
        assertEquals(setOf("forward","reverse"),resources.downloadIds(listOf("en" to "fr","fr" to "en")).toSet())
        assertNull(resources.translation(PipelineConfig(sourceLanguage="en",targetLanguage="fr")))
        assertEquals(200L,resources.bytes(listOf("forward","reverse","forward")))
    }
    @Test fun verifiedPivotAndExplicitPreference() {
        val cards=listOf(card("first","fr","en"),card("second","en","zh"),card("not-installed","fr","zh"))
        val installed=cards.take(2).associate{it.id to selection(it)}
        val resources=DesktopLanguageResources(cards,installed,listOf(engine),selection(cards.last()))
        val result=resources.translation(PipelineConfig(sourceLanguage="fr",targetLanguage="zh"))!!
        assertEquals(setOf("first","second"),result.translationCandidates.map{it.modelId}.toSet())
        assertTrue(resources.downloadIds(listOf("fr" to "zh")).isEmpty())
        assertNull(resources.translation(PipelineConfig(sourceLanguage="zh",targetLanguage="fr")))
        assertNull(resources.translation(PipelineConfig(sourceLanguage="zh",targetLanguage="zh"))!!.translation)
    }
    @Test fun automaticLanguageRouteDoesNotSelectCloud() {
        val local=EngineDescriptor("voice-local","Local",PipelineStage.TTS,EngineKind.LOCAL,languages=setOf("en"),requiresModel=true)
        val cloud=EngineDescriptor("voice-cloud","Cloud",PipelineStage.TTS,EngineKind.CLOUD,languages=setOf("fr"))
        val c=card("local-voice","en","en").copy(stage=PipelineStage.TTS,engineId=local.id)
        val remote=c.copy(id="remote-voice",engineId=cloud.id,languages=setOf("fr"))
        val installed=listOf(c,remote).associate{it.id to selection(it)}
        assertEquals("local-voice",desktopLanguageSelection(PipelineStage.TTS,"en",null,listOf(c),installed,listOf(local,cloud))?.modelId)
        assertNull(desktopLanguageSelection(PipelineStage.TTS,"fr",null,listOf(c),installed,listOf(local,cloud)))
        assertNull(desktopLanguageSelection(PipelineStage.TTS,"fr",null,listOf(c,remote),installed,listOf(local,cloud)))
    }
    @Test fun staleTasksNeverChangeTheNewPanel() {
        val input=WorkspaceInput(limit=WorkspaceInput.MAX_LIMIT).edit(1,"x".repeat(10000))
        val job=WorkspaceTask(input.revision,WorkspaceDirection("en","fr",1),WorkspaceTaskKind.TRANSLATION)
        assertEquals(10000,input.text.length)
        assertTrue(job.matches(input,"en","fr"))
        assertFalse(job.matches(input.edit(0,"new"),"en","fr"))
        assertFalse(job.matches(input.swapPanels(),"fr","en"))
        assertFalse(job.matches(input,"de","fr"))
    }
    @Test fun textImportBoundsAndBom()=runBlocking {
        val p=Files.createTempFile("hearth-workspace",".txt")
        try {
            Files.writeString(p,"\uFEFFbonjour")
            assertEquals("bonjour",DesktopWorkspaceInputs.text(p,7))
            assertTrue(runCatching{DesktopWorkspaceInputs.text(p,6)}.isFailure)
            Files.writeString(p,"x".repeat(12001))
            assertTrue(runCatching{DesktopWorkspaceInputs.text(p,12000)}.isFailure)
        } finally {Files.deleteIfExists(p)}
    }

    @Test fun providerArchiveIsNotAnInstalledEngine(){
        val cards=DesktopSetupPackages.catalog()
        val card=cards.single{it.name.startsWith("eSpeak")}
        val proof=EngineSelection(card.engineId,card.id,"/verified/archive.zip")
        val engine=EngineDescriptor("espeak-bundled","eSpeak",PipelineStage.TTS,EngineKind.LOCAL,languages=setOf("en","fr"))
        val inventory=DesktopCapabilityInventory.build(cards,mapOf(card.id to proof),listOf(engine))
        val model=inventory.registry.find(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_OUTPUT,"espeak-ng")!!
        assertFalse(inventory.ready(model))
        assertNull(desktopLanguageSelection(PipelineStage.TTS,"en",null,cards,mapOf(card.id to proof),listOf(engine)))
        val operation=com.sal7one.hearth.core.modules.OfflineNativeOperations.speech(setOf("en"))
        val provider=com.sal7one.hearth.core.modules.OfflineExtensionProtocol.Descriptor("espeak-ng","eSpeak",listOf(operation))
        val providers=mapOf("espeak-ng" to provider)
        val ready=DesktopCapabilityInventory.build(cards,mapOf(card.id to proof),listOf(engine),verifiedProviders=providers)
        val installed=ready.registry.find(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_OUTPUT,"espeak-ng")!!
        assertTrue(ready.ready(installed))
        assertEquals(setOf("en"),installed.languages)
        assertEquals("espeak-bundled",desktopLanguageSelection(PipelineStage.TTS,"en",null,cards,mapOf(card.id to proof),listOf(engine),providers)?.engineId)
        assertNull(desktopLanguageSelection(PipelineStage.TTS,"fr",null,cards,mapOf(card.id to proof),listOf(engine),providers))
    }
}
