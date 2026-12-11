package com.sal7one.transiber.translation

import com.sal7one.hearth.core.routing.TranslationLanguagePlan
import com.sal7one.transiber.platform.android.resources.TranslationLanguageSetup

import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import com.sal7one.hearth.core.modules.StarterModels
import org.junit.Assert.*
import org.junit.Test

class TranslationLanguagePlanTest {
    private val catalog = TranslationLanguageSetup.catalog()
    @Test fun freshInstallShowsLanguagesBeforeWeightsExist() {
        val plan = TranslationLanguagePlan(catalog, emptyList(),TranslationLanguageSetup::bytes)
        assertTrue(plan.languages.containsAll(listOf("en","zh","ja","fr","ar","la")))
        assertFalse(plan.canTranslate("en","la"))
        assertTrue(plan.canDownload("en","la"))
        assertEquals(listOf("ct2-local-opus-en-latin-int8"),plan.missing("en","la"))
        assertEquals(listOf("ct2-local-opus-latin-en-int8"),plan.missing("la","en"))
        assertEquals(listOf("marian-en-zh"),plan.missing("en","zh"))
    }
    @Test fun downloadedModelEnablesPairWithoutChangingLanguageSelection() {
        val id="ct2-local-opus-en-latin-int8"
        val plan=TranslationLanguagePlan(catalog,catalog.filter { it.id==id },TranslationLanguageSetup::bytes)
        assertTrue(plan.canTranslate("en","la"))
        assertTrue(plan.missing("en","la").isEmpty())
        assertFalse(plan.canTranslate("la","en"))
        assertEquals(listOf("ct2-local-opus-latin-en-int8"),plan.missing("la","en"))
    }
    @Test fun onlyMissingPartOfMultiModelRouteIsQueued() {
        val id="ct2-local-opus-latin-en-int8"
        val plan=TranslationLanguagePlan(catalog,catalog.filter { it.id==id },TranslationLanguageSetup::bytes)
        assertTrue(plan.canDownload("la","zh"))
        assertEquals(listOf("marian-en-zh"),plan.missing("la","zh"))
        assertFalse(plan.canDownload("en","en"))
        assertFalse(plan.canDownload("unknown","en"))
    }
    @Test fun downloadEstimateUsesActualPinnedStarterAssets() {
        val id="ct2-local-opus-en-latin-int8"
        assertEquals(StarterModels.parts.single { it.id==id }.bytes,TranslationLanguageSetup.bytes(listOf(id,id)))
    }
}
