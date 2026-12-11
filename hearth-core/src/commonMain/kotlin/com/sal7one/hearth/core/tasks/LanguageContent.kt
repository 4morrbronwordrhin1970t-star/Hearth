package com.sal7one.hearth.core.tasks

import com.sal7one.hearth.core.vision.OcrRect

enum class ContentOrigin { TYPED, MICROPHONE, AUDIO_FILE, CAMERA, IMAGE, SCREEN, FILE, PROVIDER }

/** A language result is data, not a model handle. Recognition, translation and output share it. */
data class LanguageContent(
    val id: String,
    val text: String,
    val language: String,
    val origin: ContentOrigin,
    val final: Boolean = true,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val region: OcrRect? = null,
) {
    init {
        require(id.isNotBlank() && id.length <= 256)
        require(language.isNotBlank() && language.length <= 32)
        require(startMs == null || startMs >= 0)
        require(endMs == null || endMs >= 0 && (startMs == null || endMs >= startMs))
    }
    fun translated(value: String, target: String) = copy(text = value, language = target)
}

/** A final belongs to its input identity, independent of a UI's partial-text rendering. */
class FinalContentLedger(private val limit: Int = 2000) {
    private val finals = mutableMapOf<String, LanguageContent>()
    init { require(limit > 0) }
    fun accept(content: LanguageContent): Boolean {
        val previous = finals[content.id]
        if (previous != null) {
            require(!content.final || previous.text == content.text && previous.language == content.language) {
                "Recognition changed finalized content: ${content.id}"
            }
            return false
        }
        if (content.final) {
            check(finals.size < limit) { "Final content limit reached" }
            finals[content.id] = content
        }
        return true
    }
}
