package com.sal7one.transiber.features.captions

/** The actual selected model, resolved identically before start and in both settings surfaces. */
data class CaptionLanguageModel(val id: String, val label: String = id, val whisperVocabulary: Int? = null,
    /** Present only for a verified language-specific package. Never inferred from its filename. */
    val fixedSourceLanguage: String? = null)

