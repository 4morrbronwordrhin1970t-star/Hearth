package com.sal7one.transiber.features.captions

import com.sal7one.transiber.platform.android.registry.recognition.captionLanguageModel
import com.sal7one.transiber.platform.android.resources.recognition.label
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig

import android.content.Context
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.storage.ModelSourceBindings
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import com.sal7one.transiber.platform.android.engines.translation.PlatformTranslation
import com.sal7one.transiber.platform.android.registry.TranslationOptions
import com.sal7one.transiber.features.translation.checkTranslationSetup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class CaptionTranslationReadiness(
    val ready: Boolean = false,
    val checking: Boolean = false,
    val detail: String,
)

/** These callbacks do not supply a reliable detected source. A verified fixed model still counts as known. */
internal fun captionRequiresKnownTranslationSource(engine: CaptionEngineChoice, cloudMode: CloudConfigStore.SttMode): Boolean =
    engine in setOf(CaptionEngineChoice.WHISPER, CaptionEngineChoice.VOSK, CaptionEngineChoice.TRANSCRIBEPSY,
        CaptionEngineChoice.OMNILINGUAL, CaptionEngineChoice.VOXTRAL, CaptionEngineChoice.PHONON) ||
        engine == CaptionEngineChoice.CLOUD && cloudMode != CloudConfigStore.SttMode.STREAMING_SONIOX

/** Exactly the check used by shortcut/start preflight. No network, model inference or weight hashing. */
internal suspend fun checkCaptionTranslationSetup(
    context: Context,
    config: CaptionOverlayConfig,
    cloudMode: CloudConfigStore.SttMode,
    model: CaptionLanguageModel? = null,
): String = when (captionTranslationRoute(config, cloudMode)) {
    CaptionTranslationRoute.ORIGINAL -> "Original captions · ${config.source.label}"
    CaptionTranslationRoute.UNSUPPORTED -> error("The selected speech path cannot translate with this setup. Choose a text translator or switch to original captions.")
    CaptionTranslationRoute.TEXT_TRANSLATOR -> {
        val spoken = CaptionLanguages.effectiveSource(config, cloudMode, model ?: captionLanguageModel(context, config))
        if (spoken == "auto" && captionRequiresKnownTranslationSource(config.engine, cloudMode)) {
            if (config.engine == CaptionEngineChoice.CLOUD && cloudMode == CloudConfigStore.SttMode.STREAMING_ASSEMBLYAI) {
                error("AssemblyAI's current speech adapter does not report the detected language or accept a spoken-language selection. Choose a speech engine that reports its language, or switch to original captions; changing the translation model will not fix this adapter limitation.")
            }
            error("This speech adapter needs a known spoken language for text translation. Set its supported spoken language or choose a speech engine that reports it.")
        }
        checkTranslationSetup(context, config.localTranslationModelId, config.textTranslationProviderId.ifBlank { "local" }, spoken, config.target.languageTag)
    }
    CaptionTranslationRoute.ENGLISH_PIVOT, CaptionTranslationRoute.ENGLISH_TEXT ->
        checkTranslationSetup(context, TranslationOptions.MARIAN_EN_AR, "local", "en", "ar")
    else -> {
        check(config.target.languageTag in CaptionLanguages.target(config, cloudMode, model = model ?: CaptionLanguageModel(config.modelId)).codes) {
            "Unsupported translation target: ${config.target.languageTag}"
        }
        "Speech engine translation → ${config.target.label}"
    }
}

internal suspend fun readCaptionTranslationReadiness(check: suspend () -> String): CaptionTranslationReadiness = try {
    CaptionTranslationReadiness(ready = true, detail = check())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    CaptionTranslationReadiness(detail = error.message ?: error.toString())
} catch (error: LinkageError) {
    CaptionTranslationReadiness(detail = "Translation runtime unavailable: ${error.message ?: error}")
}
