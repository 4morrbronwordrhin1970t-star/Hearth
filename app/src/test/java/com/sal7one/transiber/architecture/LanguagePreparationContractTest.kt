package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.OfflineTranslationRoutes
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import org.junit.Assert.*
import org.junit.Test

class LanguagePreparationContractTest {
    private val pack=LanguageResourceCatalog.Pack("fixture-eo","fixture.sqlite.gz","eo","hearth.lexicon","zh",
        "https://example.invalid/source","fixture-1","test-only",1,100,"a".repeat(64),200,"b".repeat(64),
        "https://example.invalid/resources")
    private val dict=pack.descriptors().first{it.capability==ModelCapability.DICTIONARY}
    private val spelling=pack.descriptors().first{it.capability==ModelCapability.SPELLING}
    private val translation=ModelDescriptor("fixture-translation","Fixture translation",ModelCapability.TRANSLATION,
        setOf("eo","zh"),"fixture",setOf("fixture-translation"),
        OfflineTranslationRoutes.Model("fixture-translation",setOf("eo"),setOf("zh")))
    private val unrelated=ModelDescriptor("fixture-voice","Fixture voice",ModelCapability.SPEECH_OUTPUT,setOf("eo"),"fixture",setOf("voice"))
    private fun inventory(installed:Set<Pair<ModelCapability,String>> = emptySet(), assets:Map<String,AssetState> = emptyMap())=
        ResourceInventory(CapabilityRegistry(pack.descriptors()+translation+unrelated),installed,assets)
    private fun transfer(id:String)=when(id){
        pack.id->ResourceTransfer(id,100,200)
        translation.id->ResourceTransfer(id,300,300)
        unrelated.id->ResourceTransfer(id,500,500)
        else->null
    }
    @Test fun newLanguageDeclarationIsDiscoveredAndSharedAcrossRequestedCapabilities(){
        val inventory=inventory()
        val formats=ResourceFormatRegistry(listOf(ResourceFormatAdapter(LanguageResourceFormats.sqlite,listOf(pack.id)){id->
            pack.takeIf{it.id==id}
        }))
        assertEquals(pack,formats.find(pack.id,LanguageResourceFormats.sqlite))
        assertNull(formats.find(pack.id,LanguageResourceFormats.udpipe))
        assertEquals(setOf("eo"),inventory.registry.languages(ModelCapability.SPELLING))
        val plan=ResourceCoordinator.prepareLanguage(inventory,LanguagePreparationRequest("eo","zh",
            setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING)),::transfer)
        assertEquals(setOf(dict.identity,spelling.identity),plan.models.toSet())
        assertEquals(setOf(pack.id),plan.missingAssets)
        assertEquals(100L,plan.batch.remainingBytes)
        assertEquals(200L,plan.batch.installationBytes)
        assertEquals(1,plan.batch.transfers.size)
        assertFalse(unrelated.identity in plan.models)
    }
    @Test fun oneDirectionIsExplicitlyUnavailableWithoutBlockingOtherCapabilities(){
        val plan=ResourceCoordinator.prepareLanguage(inventory(),LanguagePreparationRequest("eo","zh",
            setOf(ModelCapability.TRANSLATION,ModelCapability.DICTIONARY,ModelCapability.SYNTAX)),::transfer)
        val directions=plan.choices.filter{it.capability==ModelCapability.TRANSLATION}.associateBy{it.direction}
        assertEquals(PreparationStatus.NEEDS_RESOURCES,directions["eo" to "zh"]?.status)
        assertEquals(PreparationStatus.UNAVAILABLE,directions["zh" to "eo"]?.status)
        assertEquals(PreparationStatus.UNAVAILABLE,plan.choices.single{it.capability==ModelCapability.SYNTAX}.status)
        assertEquals(setOf(pack.id,translation.id),plan.missingAssets)
        assertEquals(400L,plan.batch.remainingBytes)
    }
    @Test fun readyActiveAndExplicitMissingAreSeparate(){
        val installed=pack.descriptors().map{it.capability to it.id}.toSet()
        val ready=ResourceCoordinator.prepareLanguage(inventory(installed),LanguagePreparationRequest("eo","zh",
            setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING)),::transfer)
        assertTrue(ready.choices.all{it.status==PreparationStatus.READY})
        assertTrue(ready.batch.transfers.isEmpty())
        val active=ResourceCoordinator.prepareLanguage(inventory(assets=mapOf(pack.id to AssetState(pack.id,AssetPhase.TRANSFERRING,40,100))),
            LanguagePreparationRequest("eo","zh",setOf(ModelCapability.DICTIONARY)),::transfer)
        assertEquals(PreparationStatus.NEEDS_RESOURCES,active.choices.single().status)
        assertTrue(active.batch.transfers.isEmpty())
        assertEquals(60L,active.batch.remainingBytes)
        val wrong=ResourceCoordinator.prepareLanguage(inventory(),LanguagePreparationRequest("eo","zh",setOf(ModelCapability.DICTIONARY),
            selectedModels=mapOf(ModelCapability.DICTIONARY to setOf("missing"))),::transfer)
        assertEquals(PreparationStatus.UNAVAILABLE,wrong.choices.single().status)
        assertTrue(wrong.models.isEmpty())
    }
    @Test fun selectingLanguageAloneNeverDownloadsUnrequestedResources(){
        val plan=ResourceCoordinator.prepareLanguage(inventory(),LanguagePreparationRequest("eo","zh",emptySet()),::transfer)
        assertTrue(plan.choices.isEmpty())
        assertTrue(plan.models.isEmpty())
        assertTrue(plan.missingAssets.isEmpty())
        assertEquals(0L,plan.batch.remainingBytes)
    }
    @Test fun duplicateFormatOrIdentityCannotBeRegistered(){
        val a=ResourceFormatAdapter(LanguageResourceFormats.sqlite,listOf(pack.id)){_:String->pack}
        val b=ResourceFormatAdapter(LanguageResourceFormats.udpipe,listOf(pack.id)){_:String->pack}
        assertTrue(runCatching{ResourceFormatRegistry(listOf(a,b))}.isFailure)
        assertTrue(runCatching{ResourceFormatRegistry(listOf(a,a))}.isFailure)
    }

    @Test fun includedDictionaryAndSpellingShareOneInstallAndNoTransfer(){
        val local=pack.copy(id="local",baseUrl="")
        val inv=ResourceInventory(CapabilityRegistry(local.descriptors()+pack.descriptors()),emptySet(),emptyMap())
        val req=LanguagePreparationRequest("eo","zh",setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING))
        val plan=ResourceCoordinator.prepareLanguage(inv,req,setOf(local.id),::transfer)
        assertEquals(listOf(local.id),plan.models.map{it.id}.distinct())
        assertTrue(plan.choices.all{it.status==PreparationStatus.NEEDS_RESOURCES})
        assertTrue(plan.batch.transfers.isEmpty())
        assertTrue(plan.missingAssets.isEmpty())
        assertEquals(0L,plan.batch.remainingBytes)
        assertEquals(setOf(pack.id),ResourceCoordinator.prepareLanguage(inv,req,::transfer).missingAssets)
        val explicit=req.copy(selectedModels=mapOf(ModelCapability.DICTIONARY to setOf(pack.id)))
        assertEquals(setOf(pack.id),ResourceCoordinator.prepareLanguage(inv,explicit,setOf(local.id),::transfer).missingAssets)
    }
    @Test fun includedOnlinePackAndRemoteTranslationKeepSeparateCosts(){
        val req=LanguagePreparationRequest("eo","zh",setOf(ModelCapability.DICTIONARY,ModelCapability.TRANSLATION))
        val plan=ResourceCoordinator.prepareLanguage(inventory(),req,setOf(pack.id),::transfer)
        assertEquals(setOf(translation.id),plan.missingAssets)
        assertEquals(300L,plan.batch.remainingBytes)
        assertTrue(plan.models.any{it.id==pack.id})
        val done=ResourceCoordinator.prepareLanguage(inventory(setOf(dict.capability to pack.id)),req,setOf(pack.id),::transfer)
        assertFalse(done.models.any{it.id==pack.id})
    }

    @Test fun requestedGlossWinsOverIncludedFallbackAndSpellingSharesIt(){
        for(language in listOf("it","la")){
            val packs=LanguageResourceCatalog.packs.filter{it.language==language && !it.morphology}
            val local=packs.first{it.glossLanguage=="es"}
            val inv=ResourceInventory(CapabilityRegistry(packs.flatMap{it.descriptors()}),emptySet(),emptyMap())
            val req=LanguagePreparationRequest(language,"zh",setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING))
            val plan=ResourceCoordinator.prepareLanguage(inv,req,setOf(local.id)){id->
                packs.firstOrNull{it.id==id && it.downloadable}?.let{ResourceTransfer(id,it.bytes,it.installedBytes)}
            }
            val dictionary=plan.choices.single{it.capability==ModelCapability.DICTIONARY}
            val spelling=plan.choices.single{it.capability==ModelCapability.SPELLING}
            val primary=dictionary.models.first().id
            assertEquals("zh",LanguageResourceCatalog.find(primary)?.glossLanguage)
            assertEquals(listOf(primary,local.id),dictionary.models.map{it.id})
            assertEquals(1,spelling.models.size)
            assertTrue(spelling.models.single().id in dictionary.models.map{it.id})
            assertEquals(setOf(primary,local.id),plan.models.map{it.id}.toSet())
            assertEquals(setOf(primary),plan.missingAssets)
            assertEquals(primary,plan.batch.transfers.single().id)
            assertEquals(LanguageResourceCatalog.find(primary)!!.bytes,plan.batch.remainingBytes)
            assertEquals(PreparationStatus.NEEDS_RESOURCES,dictionary.status)
            val localInstalled=local.descriptors().map{it.capability to it.id}.toSet()
            val next=ResourceCoordinator.prepareLanguage(inv.copy(installed=localInstalled),req,setOf(local.id)){id->
                packs.firstOrNull{it.id==id && it.downloadable}?.let{ResourceTransfer(id,it.bytes,it.installedBytes)}
            }
            assertEquals(setOf(primary),next.models.map{it.id}.toSet())
            assertEquals(setOf(primary),next.missingAssets)
            assertEquals(primary,next.batch.transfers.single().id)
        }
    }

    @Test fun morphologyRanksMeasuredLemmaCoverageButRespectsInstalledAndExplicitSelection(){
        val packs=LanguageResourceCatalog.packs.filter{it.language=="fr" && it.morphology}
        val lexique=packs.single{it.filename=="fr-lexique383.sqlite.gz"}
        val uni=packs.single{it.filename=="fr-unimorph-f672f8cc.sqlite.gz"}
        assertTrue(uni.entries>lexique.entries)
        val descriptors=packs.flatMap{it.descriptors()}+UnderstandingResource.descriptor(true)
        val inv=ResourceInventory(CapabilityRegistry(descriptors),emptySet(),emptyMap())
        val req=LanguagePreparationRequest("fr","zh",setOf(ModelCapability.MORPHOLOGY))
        fun plan(i:ResourceInventory,r:LanguagePreparationRequest)=ResourceCoordinator.prepareLanguage(i,r){id->
            packs.find{it.id==id}?.let{ResourceTransfer(id,it.bytes,it.installedBytes)}
                ?: if(id==UnderstandingResource.id)ResourceTransfer(id,UnderstandingResource.bytes,UnderstandingResource.bytes) else null
        }
        assertEquals(lexique.id,plan(inv,req).models.single().id)
        assertEquals(uni.id,plan(inv,req.copy(selectedModels=mapOf(ModelCapability.MORPHOLOGY to setOf(uni.id)))).models.single().id)
        val installed=inv.copy(installed=uni.descriptors().map{it.capability to it.id}.toSet())
        assertEquals(PreparationStatus.READY,plan(installed,req).choices.single().status)
        assertEquals(uni.id,plan(installed,req).choices.single().models.single().id)
        assertFalse(UnderstandingResource.id in plan(inv,req).missingAssets)
    }

    @Test fun explicitIncludedFallbackAndOfflineAutomaticChoiceStillWork(){
        val packs=LanguageResourceCatalog.packs.filter{it.language=="it" && !it.morphology}
        val local=packs.first{it.glossLanguage=="es"}
        val inv=ResourceInventory(CapabilityRegistry(packs.flatMap{it.descriptors()}),emptySet(),emptyMap())
        val req=LanguagePreparationRequest("it","zh",setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING))
        val offline=ResourceCoordinator.prepareLanguage(inv,req,setOf(local.id)){null}
        val manual=ResourceCoordinator.prepareLanguage(inv,req.copy(
            selectedModels=mapOf(ModelCapability.DICTIONARY to setOf(local.id))),setOf(local.id)){id->
                packs.firstOrNull{it.id==id && it.downloadable}?.let{ResourceTransfer(id,it.bytes,it.installedBytes)}
            }
        for(plan in listOf(offline,manual)){
            assertEquals(listOf(local.id),plan.models.map{it.id}.distinct())
            assertEquals(0L,plan.batch.remainingBytes)
        }
    }
}
