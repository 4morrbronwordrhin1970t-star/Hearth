package com.sal7one.transiber.platform.android.tasks.benchmark



import com.sal7one.transiber.features.benchmark.BenchmarkAudio
import com.sal7one.transiber.platform.android.runtime.BenchmarkEnvironment

import com.sal7one.common_jni.speech.*
import com.sal7one.common_jni.translation.*
import com.sal7one.transiber.platform.android.resources.recognition.label
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal enum class BenchmarkTask { SPEECH, TRANSLATION, VOICE }

internal data class BenchmarkCandidate(
    val id: String, val label: String, val route: String,
    val sourceCodes: Set<String>, val targetCodes: Set<String> = emptySet(),
    val file: File? = null, val profile: SpeechProfile? = null, val translation: TranslationModelSpec? = null,
    val acceleration: String? = null,
    val voiceFamily: String? = null, val voiceId: String? = null,
    val artifactFingerprint: String? = null, val artifactBytes: Long? = null,
    /** Decoder selection; [sourceCodes] still describes the recording's supported languages. */
    val recognitionLanguage: String? = null,
) {
    val task: BenchmarkTask get() = when {
        voiceFamily != null -> BenchmarkTask.VOICE
        targetCodes.isNotEmpty() -> BenchmarkTask.TRANSLATION
        else -> BenchmarkTask.SPEECH
    }
}
internal data class BenchmarkInput(
    val id: String,
    val text: String = "",
    val reference: String? = null,
    val clip: BenchmarkAudio.Clip? = null,
    val silence: Boolean = false,
)
internal data class BenchmarkSampleResult(
    val id: String, val text: String, val reference: String?, val computeMs: Double,
    val firstTextMs: Double, val audioMs: Long, val silence: Boolean, val sourceText: String? = null,
) {
    fun json() = JSONObject().put("id", id).put("text", text).put("reference", reference ?: JSONObject.NULL)
        .put("computeMs", computeMs).put("firstTextMs", firstTextMs).put("audioMs", audioMs).put("silence", silence)
        .put("sourceText", sourceText ?: JSONObject.NULL)
    companion object {
        fun from(j: JSONObject) = BenchmarkSampleResult(j.getString("id"), j.optString("text"),
            if (j.has("reference") && !j.isNull("reference")) j.getString("reference") else null,
            j.optDouble("computeMs"), j.optDouble("firstTextMs"), j.optLong("audioMs"), j.optBoolean("silence"),
            if (j.has("sourceText") && !j.isNull("sourceText")) j.getString("sourceText") else null)
    }
}
internal data class BenchmarkResult(
    val runId: String, val timestamp: Long, val model: String, val identity: String, val route: String,
    val inputHash: String, val source: String, val target: String, val audioMs: Long,
    val loadMs: Double, val computeMs: List<Double>, val texts: List<String>, val runtime: String,
    val firstTextMs: List<Double>, val device: String, val error: String? = null,
    val referenceText: String? = null, val wordErrorRate: Double? = null, val characterErrorRate: Double? = null,
    val scoringNormalization: String? = null,
    val translationChrf: Double? = null, val samples: List<BenchmarkSampleResult> = emptyList(),
    val protocolVersion: Int = 1,
    val task: String = if (target.isBlank()) "speech" else "translation",
    val requestedAcceleration: String? = null, val actualAcceleration: String? = null,
    val modelBytes: Long? = null, val configurationHash: String? = null,
    val audioMsByPass: List<Long> = emptyList(), val environment: BenchmarkEnvironment? = null,
    /** Recognizer control, independently of [source], which always identifies the sample. */
    val languageControl: String? = null, val recognitionLanguage: String? = null,
    val terminationReason: String? = null,
    val attemptTimeoutSeconds: Int? = null, val attemptElapsedMs: Long? = null,
) {
    fun json() = JSONObject().put("runId", runId).put("timestamp", timestamp).put("model", model)
        .put("identity", identity).put("route", route).put("inputHash", inputHash).put("source", source).put("target", target)
        .put("audioMs", audioMs).put("loadMs", loadMs).put("computeMs", JSONArray(computeMs)).put("texts", JSONArray(texts))
        .put("runtime", runtime).put("firstTextMs", JSONArray(firstTextMs)).put("device", device).put("error", error)
        .put("referenceText", referenceText ?: JSONObject.NULL)
        .put("wordErrorRate", wordErrorRate ?: JSONObject.NULL).put("characterErrorRate", characterErrorRate ?: JSONObject.NULL)
        .put("scoringNormalization", scoringNormalization ?: JSONObject.NULL)
        .put("translationChrf", translationChrf ?: JSONObject.NULL).put("samples", JSONArray(samples.map { it.json() }))
        .put("protocolVersion", protocolVersion).put("task", task)
        .put("requestedAcceleration", requestedAcceleration ?: JSONObject.NULL)
        .put("actualAcceleration", actualAcceleration ?: JSONObject.NULL)
        .put("modelBytes", modelBytes ?: JSONObject.NULL).put("configurationHash", configurationHash ?: JSONObject.NULL)
        .put("audioMsByPass", JSONArray(audioMsByPass)).put("environment", environment?.json() ?: JSONObject.NULL)
        .put("languageControl", languageControl ?: JSONObject.NULL)
        .put("recognitionLanguage", recognitionLanguage ?: JSONObject.NULL)
        .put("terminationReason", terminationReason ?: JSONObject.NULL)
        .put("attemptTimeoutSeconds", attemptTimeoutSeconds ?: JSONObject.NULL)
        .put("attemptElapsedMs", attemptElapsedMs ?: JSONObject.NULL)
    companion object {
        fun from(j: JSONObject) = BenchmarkResult(
            j.getString("runId"), j.getLong("timestamp"), j.getString("model"), j.getString("identity"), j.getString("route"),
            j.getString("inputHash"), j.getString("source"), j.getString("target"), j.getLong("audioMs"), j.getDouble("loadMs"),
            j.getJSONArray("computeMs").let { a -> (0 until a.length()).map(a::getDouble) },
            j.getJSONArray("texts").let { a -> (0 until a.length()).map(a::getString) }, j.getString("runtime"),
            j.getJSONArray("firstTextMs").let { a -> (0 until a.length()).map(a::getDouble) }, j.getString("device"),
            if (j.has("error") && !j.isNull("error")) j.getString("error") else null,
            if (j.has("referenceText") && !j.isNull("referenceText")) j.getString("referenceText") else null,
            j.optDouble("wordErrorRate", Double.NaN).takeIf(Double::isFinite),
            j.optDouble("characterErrorRate", Double.NaN).takeIf(Double::isFinite),
            if (j.has("scoringNormalization") && !j.isNull("scoringNormalization")) j.getString("scoringNormalization") else null,
            j.optDouble("translationChrf", Double.NaN).takeIf(Double::isFinite),
            j.optJSONArray("samples")?.let { a -> (0 until a.length()).map { BenchmarkSampleResult.from(a.getJSONObject(it)) } }.orEmpty(),
            j.optInt("protocolVersion", 1),
            j.optString("task", if (j.getString("target").isBlank()) "speech" else "translation"),
            if (j.has("requestedAcceleration") && !j.isNull("requestedAcceleration")) j.getString("requestedAcceleration") else null,
            if (j.has("actualAcceleration") && !j.isNull("actualAcceleration")) j.getString("actualAcceleration") else null,
            if (j.has("modelBytes") && !j.isNull("modelBytes")) j.getLong("modelBytes") else null,
            if (j.has("configurationHash") && !j.isNull("configurationHash")) j.getString("configurationHash") else null,
            j.optJSONArray("audioMsByPass")?.let { a -> (0 until a.length()).map(a::getLong) }.orEmpty(),
            j.optJSONObject("environment")?.let(BenchmarkEnvironment::from),
            if (j.has("languageControl") && !j.isNull("languageControl")) j.getString("languageControl") else null,
            if (j.has("recognitionLanguage") && !j.isNull("recognitionLanguage")) j.getString("recognitionLanguage") else null,
            if (j.has("terminationReason") && !j.isNull("terminationReason")) j.getString("terminationReason") else null,
            if(j.has("attemptTimeoutSeconds") && !j.isNull("attemptTimeoutSeconds"))j.getInt("attemptTimeoutSeconds") else null,
            if(j.has("attemptElapsedMs") && !j.isNull("attemptElapsedMs"))j.getLong("attemptElapsedMs") else null)
    }
}
