package com.sal7one.transiber.features.captions

/** Provenance of the engine's primary text, independent of the selected display mode. */
enum class CaptionTextRole { SOURCE, TARGET, INTERMEDIATE }

internal fun captionPrimaryRole(route: CaptionTranslationRoute, engineTranslatesToTarget: Boolean): CaptionTextRole = when {
    engineTranslatesToTarget || route == CaptionTranslationRoute.ENGLISH_TASK -> CaptionTextRole.TARGET
    route == CaptionTranslationRoute.ENGLISH_PIVOT -> CaptionTextRole.INTERMEDIATE
    else -> CaptionTextRole.SOURCE
}

/**
 * One finalized caption utterance: what was heard, and (when a translation
 * target is active and served) its translation.
 */
data class CaptionLine(
    val original: String,
    val translation: String? = null,
    /** Stable identity so a queued translation attaches to the exact line. */
    val id: Long = 0L,
    /** What the speech engine's primary text represents; the raw text stays intact. */
    val primaryRole: CaptionTextRole = CaptionTextRole.SOURCE,
)

