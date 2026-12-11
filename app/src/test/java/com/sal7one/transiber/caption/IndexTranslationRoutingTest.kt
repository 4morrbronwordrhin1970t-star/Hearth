package com.sal7one.transiber.caption

import com.sal7one.transiber.features.captions.CaptionLanguages
import com.sal7one.transiber.features.captions.TranslationTarget
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import com.sal7one.transiber.platform.android.registry.TranslationOptions
import org.junit.Assert.*
import org.junit.Test

class IndexTranslationRoutingTest {
    @Test fun scriptSelectionSurvivesCapabilitiesAndPersistence() {
        for (target in listOf("sr-Latn", "uz-Cyrl", "hi-Latn", "ur-Latn", "ars")) {
            val config = CaptionOverlayConfig(engine = CaptionEngineChoice.NEMOTRON,
                streamLanguage = "en", textTranslationProviderId = "local",
                localTranslationModelId = "index-translate-2b-q4", target = TranslationTarget.of(target))
            val choices = CaptionLanguages.target(config, CloudConfigStore.SttMode.BATCH)
            assertTrue(target, choices.accepts(target))
            assertTrue(TranslationOptions.supports(config.localTranslationModelId, "en", target))
            val preferences = mutablePreferencesOf()
            CaptionConfigStore.writeInto(preferences, config)
            assertEquals(target, CaptionConfigStore.readFrom(preferences).target.languageTag)
            assertEquals(config.target, TranslationTarget.fromStored(config.target.name))
        }
        assertEquals("Serbian (Latin)", com.sal7one.common_jni.language.LanguageCatalog.option("sr-Latn").englishName)
        assertFalse(TranslationOptions.supports("hy-mt2-q4", "en", "sr-Latn"))
        assertEquals(TranslationTarget.ARABIC, TranslationTarget.fromStored("ARABIC"))
        for (invalid in listOf("", "auto", "und", "mul", "zxx", "sr--Latn", "sr-latn", "<ar>")) {
            assertThrows(IllegalArgumentException::class.java) { TranslationTarget.of(invalid) }
        }
    }
}
