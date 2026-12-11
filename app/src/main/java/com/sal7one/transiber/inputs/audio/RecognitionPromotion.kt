package com.sal7one.transiber.inputs.audio

/** Grace after a Whisper voice-end (partial cleared) before promoting. */
const val VOICE_END_GRACE_MS = 700L

/** Fixed fallback for engines that never clear their partial at voice end. */
const val SILENCE_PROMOTE_MS = 5_000L

/** How long a partial must stay unchanged before opportunistic translation. */
const val STABLE_PARTIAL_MS = 1_200L

/**
 * Character budget for the live partial. Engines that never endpoint under
 * continuous audio (Vosk over music/talk is the classic case) keep extending
 * their partial without bound — the overlay then gained a line of height per
 * new text instead of scrolling. Past this budget the head is promoted into
 * history and only the recent tail stays live.
 */
const val PARTIAL_MAX_CHARS = 200

/** What the poller should do for one observed partial. */
sealed interface PromotionDecision {
    data object Hold : PromotionDecision

    /** Promote [text] — the last partial — because the utterance ended. */
    data class Promote(val text: String) : PromotionDecision

    /** Promote [promote] (non-prefix change), then track [track] as the new partial. */
    data class PromoteAndTrack(val promote: String, val track: String) : PromotionDecision

    /** Track [text] as the live partial. */
    data class Track(val text: String) : PromotionDecision

    /**
     * In-window rewrite (non-extension): promote nothing, publish nothing —
     * the stable-display lock holds the shown line and [text] only updates
     * the internal [lastPartial] so the endpoint promotes the settled text.
     */
    data class TrackStable(val text: String) : PromotionDecision
}

/**
 * Stable-display gate: within one utterance window the visible live line may
 * only be replaced by a STRICT extension of what is already shown. Anything
 * shorter, equal-length-but-different, or a non-prefix rewrite is held —
 * this is what stops whisper's A/B hypothesis oscillation from flickering
 * the overlay.
 */
fun stableLiveText(candidate: String, displayed: String): String =
    if (displayed.isNotEmpty() &&
        !(candidate.length > displayed.length && candidate.startsWith(displayed))
    ) displayed else candidate

/**
 * Pure, side-effect-free promotion decision (unit-testable).
 *
 * When [trustVoiceEnd] is true (Whisper clears its published partial at the
 * utterance boundary), an empty partial after text promotes after
 * [VOICE_END_GRACE_MS]. Otherwise the fixed [SILENCE_PROMOTE_MS] clock from
 * the last non-empty partial is the fallback. An empty [lastPartial] never
 * promotes, so a fresh session/restart cannot flush stale text.
 */
fun decidePromotion(
    partial: String,
    lastPartial: String,
    lastPartialAtMs: Long,
    emptySinceMs: Long?,
    now: Long,
    trustVoiceEnd: Boolean,
): PromotionDecision {
    if (partial.isEmpty()) {
        if (lastPartial.isEmpty()) return PromotionDecision.Hold
        val promoteNow = if (trustVoiceEnd) {
            now - (emptySinceMs ?: now) >= VOICE_END_GRACE_MS
        } else {
            now - lastPartialAtMs >= SILENCE_PROMOTE_MS
        }
        return if (promoteNow) PromotionDecision.Promote(lastPartial) else PromotionDecision.Hold
    }
    if (lastPartial.isNotEmpty() && !partial.startsWith(lastPartial)) {
        // In-window rewrite: do NOT promote (that flooded history with
        // A,B,A,B alternates and flickered the live line). Track the latest
        // hypothesis privately; the stable-display lock holds the shown text.
        return PromotionDecision.TrackStable(partial)
    }
    if (partial.length > PARTIAL_MAX_CHARS) {
        // Length safety net: roll the head of an over-long partial into
        // history so the live text (and the bubble) stays bounded even when
        // the engine never endpoints.
        val cut = partialSplitIndex(partial)
        return PromotionDecision.PromoteAndTrack(
            promote = partial.substring(0, cut).trim(),
            track = partial.substring(cut).trim(),
        )
    }
    return PromotionDecision.Track(partial)
}

/**
 * Index to split an over-long partial at: the last space when there is one,
 * else a few characters from the end (CJK has no spaces), never inside a
 * surrogate pair.
 */
private fun partialSplitIndex(partial: String): Int {
    val space = partial.lastIndexOf(' ')
    if (space > 0) return space
    var cut = partial.length - 2
    if (cut > 0 && Character.isHighSurrogate(partial[cut])) cut--
    return cut.coerceAtLeast(1)
}

/**
 * Strips the already-promoted prefix from a live partial so the UI never
 * repeats finalized text (the whisper tail-window re-decodes the promoted
 * region). Word-boundary aware: only complete words are cut; a partial that
 * merely starts with a suffix of [promoted] mid-word is returned untouched.
 */
fun stripPromotedPrefix(partial: String, promoted: String?): String {
    if (promoted.isNullOrBlank() || partial.isBlank()) return partial
    val rest = partial.removePrefix(promoted)
    if (rest != partial) {
        if (rest.isEmpty()) return ""
        return if (rest.first().isWhitespace() || promoted.last().isWhitespace()) {
            rest.trimStart()
        } else {
            partial
        }
    }
    // Tail-echo case: the partial re-emits the end of the promoted line.
    for (cut in promoted.indices) {
        val suffix = promoted.substring(cut)
        if (partial.startsWith(suffix)) {
            val tail = partial.removePrefix(suffix)
            if (tail.isEmpty()) return ""
            if (tail.first().isWhitespace() || suffix.last().isWhitespace()) return tail.trimStart()
            return partial
        }
    }
    return partial
}

