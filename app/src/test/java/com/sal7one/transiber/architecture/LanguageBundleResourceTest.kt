package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.transiber.platform.android.resources.formats.AndroidLanguageResourceFormats
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import org.junit.Assert.*
import org.junit.Test

class LanguageBundleResourceTest {
    @Test fun allTenRealLanguageCatalogsCanPlanTheirAvailableIndependentResources(){
        val descriptors=LanguageResourceCatalog.packs.flatMap{it.descriptors()}+
            SyntaxResourceCatalog.packs.flatMap{it.descriptors(true)}+UnderstandingResource.descriptor(true)
        val inventory=ResourceInventory(CapabilityRegistry(descriptors,LanguageResourceCatalog.requirements),emptySet(),emptyMap())
        val langs=setOf("en","zh","es","fr","it","pt","de","ro","ca","la")
        val caps=setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING,ModelCapability.MORPHOLOGY,ModelCapability.SYNTAX,ModelCapability.LANGUAGE_UNDERSTANDING)
        for(language in langs){
            val plan=ResourceCoordinator.prepareLanguage(inventory,LanguagePreparationRequest(language,"zh",caps)){id->
                DownloadAssets.find(id)?.let{ResourceTransfer(id,it.bytes,it.installedBytes?:it.bytes)}
            }
            val choices=plan.choices.associateBy{it.capability}
            assertEquals(PreparationStatus.NEEDS_RESOURCES,choices[ModelCapability.DICTIONARY]?.status)
            assertEquals(PreparationStatus.NEEDS_RESOURCES,choices[ModelCapability.SPELLING]?.status)
            assertEquals(PreparationStatus.NEEDS_RESOURCES,choices[ModelCapability.SYNTAX]?.status)
            assertEquals(PreparationStatus.NEEDS_RESOURCES,choices[ModelCapability.LANGUAGE_UNDERSTANDING]?.status)
            assertEquals(if(language=="zh")PreparationStatus.UNAVAILABLE else PreparationStatus.NEEDS_RESOURCES,choices[ModelCapability.MORPHOLOGY]?.status)
            assertEquals(plan.missingAssets.size,plan.batch.transfers.size)
            assertEquals(plan.missingAssets.sumOf{checkNotNull(DownloadAssets.find(it)).bytes},plan.batch.remainingBytes)
        }
    }
    @Test fun syntaxFormatRequiresExplicitLicenseAndOtherFormatsDoNotInventOne(){
        assertTrue(ByokPolicy.MODEL_DOWNLOADS)
        for(pack in SyntaxResourceCatalog.packs){
            assertNotNull(AndroidLanguageResourceFormats.find(pack.id)?.acceptLicense)
        }
        for(pack in LanguageResourceCatalog.packs){
            assertNull(AndroidLanguageResourceFormats.find(pack.id)?.acceptLicense)
        }
        assertNull(AndroidLanguageResourceFormats.find(UnderstandingResource.id)?.acceptLicense)
        assertEquals(LanguageResourceCatalog.packs.count{it.downloadable}+SyntaxResourceCatalog.packs.size+1,
            AndroidLanguageResourceFormats.all().mapNotNull{it.asset?.id}.distinct().size)
    }
}
