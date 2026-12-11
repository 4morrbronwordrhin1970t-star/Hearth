package com.sal7one.transiber.translation

import com.sal7one.transiber.platform.android.registry.TranslationOptions

import com.sal7one.hearth.core.routing.TranslationLanguagePlan
import com.sal7one.transiber.platform.android.registry.TranslationModelRegistry
import com.sal7one.transiber.platform.android.resources.TranslationLanguageSetup

import com.sal7one.hearth.core.modules.StarterModels
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets
import org.junit.Assert.*
import org.junit.Test

class TranslationModelRegistryTest {
    @Test fun allDownloadableModelsHaveUniqueIdsAndPinnedTransfers() {
        val models=TranslationModelRegistry.downloadable
        assertTrue(models.size>3)
        assertEquals(models.size,models.map{it.id}.distinct().size)
        assertEquals(TranslationModelRegistry.Backend.entries.toSet(),models.map{it.backend}.toSet())
        for(model in models) {
            assertTrue(model.transfers.isNotEmpty())
            for(transfer in model.transfers) {
                assertEquals(DownloadAssets.find(transfer.asset.id),transfer.asset)
                assertTrue(transfer.asset.bytes>0)
                assertTrue(transfer.asset.sha256.matches(Regex("[0-9a-f]{64}")))
            }
        }
    }
    @Test fun announcedLanguageRoutesUseTheSameDownloadDescriptor() {
        for(part in StarterModels.parts.filter{it.route!=null}) {
            val model=checkNotNull(TranslationModelRegistry.download(part.id))
            assertEquals(part.route,model.route)
            assertEquals(part.downloadId,model.transfers.single().asset.id)
            assertEquals(part.bytes,model.bytes)
            assertTrue(TranslationOptions.supports(part.id,part.source!!,part.target!!))
            assertFalse(TranslationOptions.supports(part.id,part.target!!,part.source!!))
        }
    }
    @Test fun bothLatinDirectionsCanBePreparedTogetherBeforeInstall() {
        val plan=TranslationLanguagePlan(TranslationLanguageSetup.catalog(),emptyList(),TranslationLanguageSetup::bytes)
        val missing=plan.missing(listOf("en" to "la","la" to "en"))
        assertEquals(StarterModels.parts.filter{it.route!=null}.map{it.id}.toSet(),missing.toSet())
        assertEquals(StarterModels.parts.filter{it.route!=null}.sumOf{it.bytes},TranslationLanguageSetup.bytes(missing))
    }
}
