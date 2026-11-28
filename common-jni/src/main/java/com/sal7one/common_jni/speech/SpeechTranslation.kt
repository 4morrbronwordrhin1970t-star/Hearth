package com.sal7one.common_jni.speech

import com.sal7one.common_jni.translation.TranslationLanguages
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes

/** A source/target pair is explicit. Supporting Arabic output does not imply every source language. */
data class TranslationDirection(val source: String, val target: String) {
    init {
        require(TranslationLanguages.isExplicitCode(source) && TranslationLanguages.isExplicitCode(target) && source != target)
    }
}
interface SpeechTextTranslator {
    val id: String
    val directions: Set<TranslationDirection>
    /** Return translated text or throw the original provider/native failure. No source-text fallback. */
    suspend fun translate(text: String, direction: TranslationDirection): String
}

data class CaptionText(val source: SpeechTranscript, val translatedText: String?, val targetLanguage: String?)

/** Caption translation uses the same declared language graph as typed text and desktop jobs.
 * An explicit provider list is the only authority; no downloads or cloud fallbacks are implied.
 */
class SpeechCaptionTranslator(private val translators: List<SpeechTextTranslator>) {
    private val graph = Routes.Graph(translators.mapIndexed { index, engine ->
        val pairs = engine.directions.map { Routes.Direction(it.source,it.target) }.toSet()
        Routes.Model(index.toString(), pairs.map { it.source }.toSet(), pairs.map { it.target }.toSet(),pairs)
    })
    suspend fun caption(final: SpeechTranscript, targetLanguage: String? = null): CaptionText {
        require(final.isFinal) { "Translate completed utterances; partial revisions are replaceable" }
        if (targetLanguage == null) return CaptionText(final,null,null)
        val source = final.sourceLanguage?.let(TranslationLanguages::normalize)
            ?: throw IllegalStateException("Speech recognizer did not identify the source language")
        val target = TranslationLanguages.normalize(targetLanguage)
        require(TranslationLanguages.isExplicitCode(source) && TranslationLanguages.isExplicitCode(target)) { "Translation requires explicit supported language codes" }
        if (source == target) return CaptionText(final,null,null)
        require(graph.find(source,target) != null) { "No text translation route for $source -> $target" }
        if (final.text.isBlank()) return CaptionText(final,"",target)
        val text = graph.execute(final.text,source,target) { step,input ->
            translators[step.modelId.toInt()].translate(input,TranslationDirection(step.source,step.target))
        }
        return CaptionText(final,text,target)
    }
    fun canTranslate(source: String, target: String): Boolean {
        val from = TranslationLanguages.normalize(source); val to = TranslationLanguages.normalize(target)
        return TranslationLanguages.isExplicitCode(from) && TranslationLanguages.isExplicitCode(to) && graph.find(from,to) != null
    }
}
