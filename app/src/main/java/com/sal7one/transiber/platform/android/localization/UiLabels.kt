package com.sal7one.transiber.platform.android.localization

import com.sal7one.transiber.R

// Explicit UI adapters: persisted IDs and engine/provider metadata stay locale-independent.
internal fun UiText.title(value: com.sal7one.transiber.features.home.HomeService): String = this(when (value) {
    com.sal7one.transiber.features.home.HomeService.CAPTIONS -> R.string.label_homeservice_captions_title
    com.sal7one.transiber.features.home.HomeService.CONVERSATION -> R.string.label_homeservice_conversation_title
    com.sal7one.transiber.features.home.HomeService.FACE -> R.string.label_homeservice_face_title
    com.sal7one.transiber.features.home.HomeService.TEXT -> R.string.label_homeservice_text_title
    com.sal7one.transiber.features.home.HomeService.CAMERA -> R.string.label_homeservice_camera_title
    com.sal7one.transiber.features.home.HomeService.SCREEN -> R.string.label_homeservice_screen_title
})

internal fun UiText.description(value: com.sal7one.transiber.features.home.HomeService): String = this(when (value) {
    com.sal7one.transiber.features.home.HomeService.CAPTIONS -> R.string.label_homeservice_captions_description
    com.sal7one.transiber.features.home.HomeService.CONVERSATION -> R.string.label_homeservice_conversation_description
    com.sal7one.transiber.features.home.HomeService.FACE -> R.string.label_homeservice_face_description
    com.sal7one.transiber.features.home.HomeService.TEXT -> R.string.label_homeservice_text_description
    com.sal7one.transiber.features.home.HomeService.CAMERA -> R.string.label_homeservice_camera_description
    com.sal7one.transiber.features.home.HomeService.SCREEN -> R.string.label_homeservice_screen_description
})

internal fun UiText.action(value: com.sal7one.transiber.features.home.HomeService): String = this(when (value) {
    com.sal7one.transiber.features.home.HomeService.CAPTIONS -> R.string.label_homeservice_captions_action
    com.sal7one.transiber.features.home.HomeService.CONVERSATION -> R.string.label_homeservice_conversation_action
    com.sal7one.transiber.features.home.HomeService.FACE -> R.string.label_homeservice_face_action
    com.sal7one.transiber.features.home.HomeService.TEXT -> R.string.label_homeservice_text_action
    com.sal7one.transiber.features.home.HomeService.CAMERA -> R.string.label_homeservice_camera_action
    com.sal7one.transiber.features.home.HomeService.SCREEN -> R.string.label_homeservice_screen_action
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.captions.CaptionMode): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionMode.CAPTIONS -> R.string.label_captionmode_captions_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionMode.TRANSLATE -> R.string.label_captionmode_translate_label
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.captions.CaptionSource): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionSource.PLAYBACK_CAPTURE -> R.string.label_captionsource_playback_capture_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionSource.MIC -> R.string.label_captionsource_mic_label
})

internal fun UiText.explanation(value: com.sal7one.transiber.platform.android.storage.captions.CaptionSource): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionSource.PLAYBACK_CAPTURE -> R.string.label_captionsource_playback_capture_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionSource.MIC -> R.string.label_captionsource_mic_explanation
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.VOSK -> R.string.label_captionenginechoice_vosk_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.WHISPER -> R.string.label_captionenginechoice_whisper_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.MOONSHINE -> R.string.label_captionenginechoice_moonshine_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.QWEN -> R.string.label_captionenginechoice_qwen_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.OMNILINGUAL -> R.string.label_captionenginechoice_omnilingual_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.PHONON -> R.string.label_captionenginechoice_phonon_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.NEMOTRON -> R.string.label_captionenginechoice_nemotron_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.TRANSCRIBEPSY -> R.string.label_captionenginechoice_transcribepsy_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.AUDAR -> R.string.speech_audar_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.OWSM -> R.string.speech_owsm_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.COHERE -> R.string.speech_cohere_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.FUNASR_MLT -> R.string.speech_funasr_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.VOXTRAL -> R.string.speech_voxtral_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.CLOUD -> R.string.label_captionenginechoice_cloud_label
})

internal fun UiText.explanation(value: com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.VOSK -> R.string.label_captionenginechoice_vosk_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.WHISPER -> R.string.label_captionenginechoice_whisper_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.MOONSHINE -> R.string.label_captionenginechoice_moonshine_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.QWEN -> R.string.label_captionenginechoice_qwen_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.OMNILINGUAL -> R.string.label_captionenginechoice_omnilingual_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.PHONON -> R.string.label_captionenginechoice_phonon_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.NEMOTRON -> R.string.label_captionenginechoice_nemotron_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.TRANSCRIBEPSY -> R.string.label_captionenginechoice_transcribepsy_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.AUDAR -> R.string.speech_audar_note
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.OWSM -> R.string.speech_owsm_note
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.COHERE -> R.string.speech_cohere_note
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.FUNASR_MLT -> R.string.speech_funasr_note
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.VOXTRAL -> R.string.speech_voxtral_note
    com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.CLOUD -> R.string.label_captionenginechoice_cloud_explanation
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.captions.SpeakerGender): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.SpeakerGender.ANY -> R.string.label_speakergender_any_label
    com.sal7one.transiber.platform.android.storage.captions.SpeakerGender.FEMALE -> R.string.label_speakergender_female_label
    com.sal7one.transiber.platform.android.storage.captions.SpeakerGender.MALE -> R.string.label_speakergender_male_label
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.captions.CaptionTheme): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionTheme.DARK -> R.string.label_captiontheme_dark_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionTheme.HIGH_CONTRAST -> R.string.label_captiontheme_high_contrast_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionTheme.LIGHT -> R.string.label_captiontheme_light_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionTheme.SUBTLE -> R.string.label_captiontheme_subtle_label
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.SYSTEM -> R.string.label_captionspeakerchoice_system_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.CUSTOM -> R.string.label_captionspeakerchoice_custom_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.NATIVE -> R.string.label_captionspeakerchoice_native_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.SHARED -> R.string.label_captionspeakerchoice_shared_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.CLOUD -> R.string.label_captionspeakerchoice_cloud_label
})

internal fun UiText.explanation(value: com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.SYSTEM -> R.string.label_captionspeakerchoice_system_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.CUSTOM -> R.string.label_captionspeakerchoice_custom_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.NATIVE -> R.string.label_captionspeakerchoice_native_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.SHARED -> R.string.label_captionspeakerchoice_shared_explanation
    com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice.CLOUD -> R.string.label_captionspeakerchoice_cloud_explanation
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.captions.CaptionAnchor): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionAnchor.TOP -> R.string.label_captionanchor_top_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionAnchor.CENTER -> R.string.label_captionanchor_center_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionAnchor.BOTTOM -> R.string.label_captionanchor_bottom_label
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.captions.CaptionFontScale): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.captions.CaptionFontScale.SMALL -> R.string.label_captionfontscale_small_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionFontScale.NORMAL -> R.string.label_captionfontscale_normal_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionFontScale.LARGE -> R.string.label_captionfontscale_large_label
    com.sal7one.transiber.platform.android.storage.captions.CaptionFontScale.HUGE -> R.string.label_captionfontscale_huge_label
})

internal fun UiText.label(value: com.sal7one.transiber.features.captions.CaptionDisplay): String = this(when (value) {
    com.sal7one.transiber.features.captions.CaptionDisplay.ORIGINAL -> R.string.label_captiondisplay_original_label
    com.sal7one.transiber.features.captions.CaptionDisplay.TRANSLATED -> R.string.label_captiondisplay_translated_label
    com.sal7one.transiber.features.captions.CaptionDisplay.BOTH -> R.string.label_captiondisplay_both_label
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.BATCH -> R.string.label_sttmode_batch_label
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_SONIOX -> R.string.label_sttmode_streaming_soniox_label
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_ELEVENLABS -> R.string.label_sttmode_streaming_elevenlabs_label
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_DEEPGRAM -> R.string.label_sttmode_streaming_deepgram_label
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_OPENAI -> R.string.label_sttmode_streaming_openai_label
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_ASSEMBLYAI -> R.string.label_sttmode_streaming_assemblyai_label
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.Provider): String = this(when (value) {
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.Provider.OPENAI -> R.string.label_provider_openai_label
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.Provider.OPENROUTER -> R.string.label_provider_openrouter_label
    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.Provider.CUSTOM -> R.string.label_provider_custom_label
})

internal fun UiText.label(value: com.sal7one.transiber.platform.android.registry.recognition.SpeechModelCatalog.Role): String = this(when (value) {
    com.sal7one.transiber.platform.android.registry.recognition.SpeechModelCatalog.Role.TRANSCRIPTION -> R.string.label_role_transcription_label
    com.sal7one.transiber.platform.android.registry.recognition.SpeechModelCatalog.Role.LIVE -> R.string.label_role_live_label
    com.sal7one.transiber.platform.android.registry.recognition.SpeechModelCatalog.Role.TRANSLATION -> R.string.label_role_translation_label
    com.sal7one.transiber.platform.android.registry.recognition.SpeechModelCatalog.Role.DIARIZATION -> R.string.label_role_diarization_label
})

internal fun UiText.modelSection(id: String): String = when (id) {
    "Speech" -> this(R.string.v9_group_speech)
    "Translation" -> this(R.string.v9_group_translation)
    "Camera" -> this(R.string.v9_group_camera)
    "Voices" -> this(R.string.v9_group_voice)
    else -> id
}

internal fun UiText.languageName(code: String): String = when (code) {
    "auto" -> this(R.string.language_auto)
    "model" -> this(R.string.language_model)
    else -> java.util.Locale.forLanguageTag(code).getDisplayName(locale)
}

internal fun UiText.languageLabel(option: com.sal7one.common_jni.language.LanguageOption): String {
    val translated = languageName(option.code)
    return if (option.code in setOf("auto", "model") || translated == option.nativeName) translated
        else "${option.nativeName} · $translated"
}

internal fun UiText.label(profile: com.sal7one.transiber.platform.android.resources.ocr.OcrProfile): String = when(profile.id) {
    "latin" -> this(R.string.ocr_latin)
    "cjk" -> this(R.string.ocr_cjk)
    "arabic" -> this(R.string.ocr_arabic)
    "cyrillic" -> this(R.string.ocr_cyrillic)
    "manga" -> this(R.string.ocr_manga)
    com.sal7one.hearth.core.vision.MangaArtifacts.lineProfileId -> this(R.string.ocr_manga_line_page)
    "manga-page" -> this(R.string.ocr_manga_page)
    "manga-koharu-page" -> this(R.string.ocr_koharu_page)
    "manga-koharu-clean-page" -> this(R.string.ocr_koharu_cleanup_page)
    "meiki" -> this(R.string.ocr_meiki)
    else -> profile.label
}
internal fun UiText.description(profile: com.sal7one.transiber.platform.android.resources.ocr.OcrProfile): String = when(profile.id) {
    "manga" -> this(R.string.ocr_manga_details)
    com.sal7one.hearth.core.vision.MangaArtifacts.lineProfileId -> this(R.string.ocr_manga_line_page_details)
    "manga-page" -> this(R.string.ocr_manga_page_details)
    "manga-koharu-page" -> this(R.string.ocr_koharu_page_details)
    "manga-koharu-clean-page" -> this(R.string.ocr_koharu_cleanup_details)
    "meiki" -> this(R.string.ocr_meiki_details)
    "latin", "cjk", "arabic", "cyrillic" -> this(R.string.ocr_printed)
    else -> profile.description
}
internal fun UiText.installation(source: com.sal7one.transiber.platform.android.registry.ModelSource): String = when(source.id) {
    "nemotron-3.5-asr-0.6b" -> this(R.string.install_nemotron)
    "qwen3-asr-0.6b" -> this(R.string.install_qwen)
    "qwen3-asr-1.7b" -> this(R.string.install_qwen_large)
    "moonshine-tiny-en-v2", "moonshine-base-en-v2" -> this(R.string.install_moonshine)
    "whisper" -> this(R.string.install_whisper)
    "vosk" -> this(R.string.install_vosk)
    "marian-en-ar" -> this(R.string.install_marian)
    else -> source.installation
}
internal fun UiText.label(preset: com.sal7one.transiber.features.captions.CaptionPreset): String = when(preset.id) {
    "bottom_strip" -> this(R.string.preset_bottom)
    "top_ticker" -> this(R.string.preset_top)
    "center_focus" -> this(R.string.preset_center)
    "theater" -> this(R.string.preset_theater)
    "reading" -> this(R.string.preset_reading)
    "subtle_chip" -> this(R.string.preset_subtle)
    else -> preset.label
}

internal fun UiText.label(status: com.sal7one.transiber.features.conversation.ConversationStatus): String = this(when(status) {
    com.sal7one.transiber.features.conversation.ConversationStatus.READY -> R.string.phase_ready
    com.sal7one.transiber.features.conversation.ConversationStatus.PREPARING -> R.string.phase_preparing
    com.sal7one.transiber.features.conversation.ConversationStatus.LISTENING -> R.string.phase_listening
    com.sal7one.transiber.features.conversation.ConversationStatus.FINISHING -> R.string.phase_finishing
    com.sal7one.transiber.features.conversation.ConversationStatus.TRANSLATING -> R.string.phase_translating
    com.sal7one.transiber.features.conversation.ConversationStatus.SPEAKING -> R.string.phase_speaking
})
