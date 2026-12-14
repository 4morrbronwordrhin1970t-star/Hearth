package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.routing.CapabilityRouter
import com.sal7one.hearth.core.OfflineTranslationRoutes
import org.junit.Assert.*
import org.junit.Test

class LanguageCoverageSelectionTest {
    private val packs=LanguageResourceCatalog.packs
    private val models=packs.flatMap{it.descriptors()}
    private fun inventory(vararg installed:ModelDescriptor)=ResourceInventory(CapabilityRegistry(models),
        installed.map{it.capability to it.id}.toSet(),emptyMap())
    private fun transfer(id:String)=packs.firstOrNull{it.id==id}?.let{ResourceTransfer(id,it.bytes,it.installedBytes)}
    private fun dictionary(language:String,reference:String,inventory:ResourceInventory=inventory())=
        ResourceCoordinator.chooseCapabilityModels(inventory,ModelCapability.DICTIONARY,language,reference,transfer=::transfer).single()
    @Test fun publishedItalianAndRomanianDefaultToBroaderMatchingGloss(){
        for(language in listOf("it","ro","fr")){
            val chosen=checkNotNull(LanguageResourceCatalog.find(dictionary(language,"zh").id))
            assertEquals("zh",chosen.glossLanguage)
            assertEquals(packs.filter{it.language==language && !it.morphology && it.glossLanguage=="zh"}.maxOf{it.entries},chosen.entries)
        }
        assertEquals("zh",LanguageResourceCatalog.find(dictionary("en","zh").id)?.glossLanguage)
        assertEquals("en",LanguageResourceCatalog.find(dictionary("en","en").id)?.glossLanguage)
    }
    @Test fun existingMatchingGlossRemainsUsableAndExplicitSelectionIsHonored(){
        val small=models.filter{it.capability==ModelCapability.DICTIONARY && "it" in it.languages}.minBy{transfer(it.id)!!.bytes}
        assertEquals(small.id,dictionary("it","zh",inventory(small)).id)
        assertEquals(listOf(small),ResourceCoordinator.chooseCapabilityModels(inventory(),ModelCapability.DICTIONARY,"it","zh",
            explicit=setOf(small.id),transfer=::transfer))
    }
    @Test fun spellingSharesSelectedDictionaryAndDoesNotForceExtraPack(){
        val plan=ResourceCoordinator.prepareLanguage(inventory(),LanguagePreparationRequest("it","zh",
            setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING)),::transfer)
        assertEquals(1,plan.missingAssets.size)
        assertEquals(1,plan.batch.transfers.size)
        assertEquals(2,plan.choices.size)
        val selected=checkNotNull(LanguageResourceCatalog.find(plan.missingAssets.single()))
        assertEquals(173685,selected.entries)
    }
    @Test fun localSupplementIsNeverPlannedAsDownloadButCanBeUsedAfterImport(){
        val pack=packs.first{!it.downloadable && it.language=="it" && it.morphology}
        val model=pack.descriptors().single{it.capability==ModelCapability.MORPHOLOGY}
        val absent=inventory()
        val explicit=LanguagePreparationRequest("it","zh",setOf(ModelCapability.MORPHOLOGY),
            selectedModels=mapOf(ModelCapability.MORPHOLOGY to setOf(pack.id)))
        val unavailable=ResourceCoordinator.prepareLanguage(absent,explicit,::transfer)
        assertEquals(PreparationStatus.UNAVAILABLE,unavailable.choices.single().status)
        assertTrue(unavailable.missingAssets.isEmpty())
        val installed=inventory(*pack.descriptors().toTypedArray())
        assertTrue(installed.ready(model))
        val ready=ResourceCoordinator.prepareLanguage(installed,explicit,::transfer)
        assertEquals(PreparationStatus.READY,ready.choices.single().status)
        assertTrue(ready.missingAssets.isEmpty())
    }
    @Test fun actualHymt2VersionRelationshipRetainsExplicitOldRoute(){
        fun model(id:String,revision:String)=ModelDescriptor(id,id,ModelCapability.TRANSLATION,setOf("en","zh"),"gguf",setOf(id),
            OfflineTranslationRoutes.Model(id,setOf("en","zh"),setOf("en","zh")),ModelProvenance(revision=revision))
        val old=model("hy-mt15-q4","old")
        val new=model("hy-mt2-q4","new")
        val models=listOf(old,new)
        val registry=CapabilityRegistry(models,emptyMap(),CatalogResourceVersions.relations(models))
        val before=ResourceInventory(registry,setOf(old.capability to old.id),emptyMap())
        assertEquals(listOf(new),before.updates(old))
        assertEquals(old.id,CapabilityRouter(before).translationRoute("en","zh")!!.single().modelId)
        val both=before.copy(installed=before.installed+(new.capability to new.id))
        assertEquals(new.id,CapabilityRouter(both).translationRoute("en","zh")!!.single().modelId)
        assertEquals(old.id,CapabilityRouter(both).translationRoute("en","zh",selected=old.id)!!.single().modelId)
    }
    @Test fun versionContractWorksForSpeechOcrVoiceAndRejectsLostDirections(){
        for(cap in listOf(ModelCapability.SPEECH_RECOGNITION,ModelCapability.TEXT_RECOGNITION,ModelCapability.SPEECH_OUTPUT)){
            val old=ModelDescriptor("old","Old",cap,setOf("en"),"existing-adapter",setOf("old"),provenance=ModelProvenance(revision="1"))
            val new=old.copy(id="new",assets=setOf("new"),provenance=ModelProvenance(revision="2"))
            val registry=CapabilityRegistry(listOf(old,new),emptyMap(),mapOf(new.identity to setOf(old.identity)))
            val inv=ResourceInventory(registry,setOf(cap to old.id),emptyMap())
            assertEquals(listOf(new),inv.updates(old))
            val plan=ResourceCoordinator.preparationModels(inv,listOf(new.identity))
            assertEquals(listOf(new),plan)
            val both=inv.copy(installed=inv.installed+(cap to new.id))
            assertEquals(new.id,CapabilityRouter(both).resolve(cap,"en")!!.id)
            assertEquals(old.id,CapabilityRouter(both).resolve(cap,"en",selected=old.id)!!.id)
        }
        val old=ModelDescriptor("old","Old",ModelCapability.TRANSLATION,setOf("en","zh"),"gguf",setOf("old"),
            OfflineTranslationRoutes.Model("old",setOf("en","zh"),setOf("en","zh")),ModelProvenance(revision="1"))
        val narrow=old.copy(id="new",assets=setOf("new"),translation=OfflineTranslationRoutes.Model("new",setOf("en"),setOf("zh")),
            provenance=ModelProvenance(revision="2"))
        val r=CapabilityRegistry(listOf(old,narrow),emptyMap(),mapOf(narrow.identity to setOf(old.identity)))
        assertTrue(r.replacements(old).isEmpty())
    }
}
