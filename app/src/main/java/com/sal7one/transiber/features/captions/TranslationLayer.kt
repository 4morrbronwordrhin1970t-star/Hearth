package com.sal7one.transiber.features.captions

/** A language code rather than a closed enum: new model directions need no UI changes. */
@ConsistentCopyVisibility
data class TranslationTarget private constructor(val languageTag: String) {
    val label get() = com.sal7one.common_jni.language.LanguageCatalog.option(languageTag).label
    val rtl get() = com.sal7one.common_jni.language.LanguageCatalog.option(languageTag).rtl
    // Preserve the original three preference values for existing installs.
    val name get() = when (languageTag) { "en" -> "ENGLISH"; "ar" -> "ARABIC"; "zh" -> "CHINESE"; else -> languageTag }
    companion object {
        val ENGLISH = TranslationTarget("en")
        val ARABIC = TranslationTarget("ar")
        val CHINESE = TranslationTarget("zh")
        fun of(code: String): TranslationTarget {
            require(com.sal7one.common_jni.translation.TranslationLanguages.isExplicitCode(code)) { "Invalid translation language: $code" }
            return TranslationTarget(code)
        }
        fun fromStored(value: String): TranslationTarget = when(value) {
            "ENGLISH" -> ENGLISH; "ARABIC" -> ARABIC; "CHINESE" -> CHINESE
            else -> runCatching { of(value) }.getOrDefault(ENGLISH)
        }
    }
}

/** What the overlay shows per utterance. */
enum class CaptionDisplay(val label: String) {
    ORIGINAL("Original only"),
    TRANSLATED("Translation only"),
    BOTH("Original + translation"),
}

sealed interface TranslationResult {
    /** Successfully translated text. */
    data class Translated(val text: String) : TranslationResult

    /**
     * The backend cannot serve this request right now. [reason] is shown to
     * the user. Captured source text remains available in the original or
     * combined display modes, without substituting it for a translation.
     */
    data class Unavailable(val reason: String) : TranslationResult
}

/** Integrated Whisper speech translation has only one target. */
fun whisperHandlesTarget(target:TranslationTarget)=target==TranslationTarget.ENGLISH
