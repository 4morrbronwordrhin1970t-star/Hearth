package com.sal7one.transiber.translation

import com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks

import com.sal7one.transiber.platform.android.registry.TranslationOptions
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings

import android.app.Application
import com.sal7one.common_jni.translation.TranslationAcceleration
import com.sal7one.common_jni.translation.TranslationCatalog
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class TranslationAccelerationSettingsTest {
    private val context get() = RuntimeEnvironment.getApplication()
    @Before fun reset() { com.sal7one.transiber.platform.android.storage.UserPreferences.store(context, "conversation-translators").edit().clear().commit() }
    @Test fun existingInstallationsStayOnCpuAndPreferencePersistsIndependently() {
        assertEquals(TranslationAcceleration.CPU, ConversationTranslationSettings.acceleration(context))
        val model = TranslationCatalog.models.first().id
        ConversationTranslationSettings.select(context, ConversationTranslationSettings.LOCAL, model)
        val revision = ConversationTranslationSettings.revision.value
        ConversationTranslationSettings.setAcceleration(context, TranslationAcceleration.VULKAN)
        assertEquals("vulkan", com.sal7one.transiber.platform.android.storage.UserPreferences.store(context, "conversation-translators").getString("gguf-acceleration", null))
        assertEquals(model, ConversationTranslationSettings.localModel(context, ""))
        assertEquals(ConversationTranslationSettings.LOCAL, ConversationTranslationSettings.selected(context))
        assertTrue(ConversationTranslationSettings.revision.value > revision)
    }
    @Test fun snapshotFreezesExecutionPolicyAndCompactEnginesStayOnTheirOwnRuntime() {
        val model = TranslationCatalog.models.first().id
        val original = AndroidTranslationTasks.snapshot(context, model, "local")
        ConversationTranslationSettings.setAcceleration(context, TranslationAcceleration.VULKAN)
        val gpu = AndroidTranslationTasks.snapshot(context, model, "local")
        assertEquals(TranslationAcceleration.CPU, original.acceleration)
        assertEquals(TranslationAcceleration.VULKAN, gpu.acceleration)
        assertNotEquals(original, gpu)
        assertEquals(TranslationAcceleration.CPU, AndroidTranslationTasks.snapshot(context, TranslationOptions.MARIAN_EN_AR, "local").acceleration)
        assertEquals(TranslationAcceleration.CPU, AndroidTranslationTasks.snapshot(context, TranslationOptions.ML_KIT, "local").acceleration)
        ConversationTranslationSettings.setAcceleration(context, TranslationAcceleration.CPU)
        assertEquals(TranslationAcceleration.VULKAN, gpu.acceleration)
    }
    @Test fun unknownStoredBackendCannotSilentlyEnableGpu() {
        com.sal7one.transiber.platform.android.storage.UserPreferences.store(context, "conversation-translators").edit().putString("gguf-acceleration", "auto").commit()
        assertEquals(TranslationAcceleration.CPU, ConversationTranslationSettings.acceleration(context))
    }
    @Test fun jisrDialectPersistsAndIsFrozenWithoutChangingModelOrAcceleration() {
        val model = "ct2-jisr-50m-en-ar-int8"
        ConversationTranslationSettings.select(context, ConversationTranslationSettings.LOCAL, model)
        ConversationTranslationSettings.setAcceleration(context, TranslationAcceleration.VULKAN)
        val original = AndroidTranslationTasks.snapshot(context, model)
        val revision = ConversationTranslationSettings.revision.value
        ConversationTranslationSettings.setJisrDialect(context, "ars")
        val saudi = AndroidTranslationTasks.snapshot(context, model)
        assertEquals("ar", original.jisrDialect)
        assertEquals("ars", saudi.jisrDialect)
        assertEquals("ars", com.sal7one.transiber.platform.android.storage.UserPreferences.store(context, "conversation-translators").getString("jisr-dialect", null))
        assertEquals(model, ConversationTranslationSettings.localModel(context, ""))
        assertEquals(TranslationAcceleration.VULKAN, ConversationTranslationSettings.acceleration(context))
        assertTrue(ConversationTranslationSettings.revision.value > revision)
        assertThrows(IllegalArgumentException::class.java) { ConversationTranslationSettings.setJisrDialect(context, "unknown") }
        assertEquals("ars", ConversationTranslationSettings.jisrDialect(context))
    }
}
