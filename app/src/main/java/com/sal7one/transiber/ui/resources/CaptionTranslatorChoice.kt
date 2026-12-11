package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.features.captions.CaptionLanguageChoices
import com.sal7one.transiber.features.captions.CaptionLanguages
import com.sal7one.transiber.features.captions.CaptionTranslationRoute
import com.sal7one.transiber.features.captions.captionTranslationRoute
import com.sal7one.transiber.features.captions.integratedCaptionProvider
import com.sal7one.transiber.platform.android.protocols.translation.TextTranslationProvider
import com.sal7one.transiber.platform.android.registry.TranslationOptions
import com.sal7one.transiber.ui.continuous.captions.rememberCaptionLanguageModel
import com.sal7one.transiber.platform.android.resources.recognition.label
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionMode
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings

import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.ui.i18n.rememberUiText

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore

/** Capability refreshes update both the app picker and the already-open overlay picker. */
@Composable
internal fun captionTranslationChoices(config: CaptionOverlayConfig, mode: CloudConfigStore.SttMode): CaptionLanguageChoices {
    val context = LocalContext.current
    val revision by ConversationTranslationSettings.revision.collectAsState()
    val model = rememberCaptionLanguageModel(config)
    val local = config.localTranslationEnabled && config.localTranslationModelId != TranslationOptions.ML_KIT &&
        (config.textTranslationProviderId == "local" || (config.textTranslationProviderId.isBlank() &&
            captionTranslationRoute(config.copy(mode=CaptionMode.TRANSLATE),mode) == CaptionTranslationRoute.TEXT_TRANSLATOR))
    val inventory = rememberLanguageInventory(config.localTranslationModelId,local)
    val plan = inventory.plan
    return remember(config, mode, revision, model, local, plan) {
        if(local) {
            val from=CaptionLanguages.effectiveSource(config,mode,model)
            val graph=com.sal7one.hearth.core.OfflineTranslationRoutes.Graph((plan.installed+plan.available).distinctBy{it.id})
            val targets=if(from in setOf("auto","model","und","mul","")) graph.directions().map{it.target}.toSet() else graph.targets(from)
            return@remember CaptionLanguageChoices(targets, "Offline language routes · install required models in Resources")
        }
        val provider = ConversationTranslationSettings.provider(config.textTranslationProviderId)
        CaptionLanguages.target(config, mode, provider?.let {
            if (ByokPolicy.FEATURE_BYOK) ConversationTranslationSettings.capabilities(context,it) else null
        }, model)
    }
}

@Composable
internal fun captionCloudTranslatorReady(config: CaptionOverlayConfig): Boolean {
    val context = LocalContext.current
    val revision by ConversationTranslationSettings.revision.collectAsState()
    return remember(config.textTranslationProviderId, revision) {
        val provider = ConversationTranslationSettings.provider(config.textTranslationProviderId)
        ByokPolicy.FEATURE_BYOK && provider != null &&
            ConversationTranslationSettings.capabilities(context, provider) != null &&
            (provider == TextTranslationProvider.LIBRETRANSLATE || ConversationTranslationSettings.hasKey(context, provider))
    }
}

@Composable
internal fun CaptionTranslatorChooser(config: CaptionOverlayConfig,
    update: ((CaptionOverlayConfig) -> CaptionOverlayConfig) -> Unit,
    onModels: () -> Unit, enabled: Boolean = true) {
    val uiText = rememberUiText()

    val cloudMode = CloudConfigStore.sttMode(LocalContext.current)
    val integrated = integratedCaptionProvider(config.engine, cloudMode)
    val model = rememberCaptionLanguageModel(config)
    val spokenLanguage = CaptionLanguages.effectiveSource(config, cloudMode, model)
    if(config.engine==CaptionEngineChoice.VOSK && model.fixedSourceLanguage == null)
        androidx.compose.material3.Text(uiText(UiR.string.ui_vosk_imports_do_not_provide_source_language_metadata_to_the_trans_168ba))
    TranslatorChooser(config.textTranslationProviderId, config.localTranslationModelId,
        if (integrated != null) uiText(UiR.string.integrated_translation_detail, integrated) else uiText(UiR.string.ui_used_by_live_audio_captions_original_speech_text_is_translated_af_7413f),
        source=spokenLanguage, target=config.target.languageTag, enabled=enabled,
        automaticLabel=if (integrated != null) uiText(UiR.string.integrated_translation_provider, integrated) else if (config.textTranslationProviderId.isBlank() && captionTranslationRoute(config.copy(mode=CaptionMode.TRANSLATE), com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.sttMode(androidx.compose.ui.platform.LocalContext.current)) == CaptionTranslationRoute.TEXT_TRANSLATOR) uiText(UiR.string.ui_1_s_existing_route_97965, TranslationOptions.label(config.localTranslationModelId)) else uiText(UiR.string.ui_speech_provider_existing_route_39ee3), onModels=onModels,
        onSelect={ provider, model -> update { it.copy(textTranslationProviderId=provider,
            localTranslationModelId=model, localTranslationEnabled=provider.isNotBlank() || it.effectiveEngine.speechBackend != null, mode=CaptionMode.TRANSLATE) } })
}
