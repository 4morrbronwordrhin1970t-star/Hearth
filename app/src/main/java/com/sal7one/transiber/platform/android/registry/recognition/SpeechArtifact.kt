package com.sal7one.transiber.platform.android.registry.recognition

import com.sal7one.transiber.platform.android.resources.recognition.SpeechComponentGroup

import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice

/** Runtime compatibility and downloadable identity are separate: a quant is not a new backend. */
internal enum class SpeechArtifactKind { PUBLISHER, COMPONENTS, WHISPER, VOSK }

internal data class SpeechArtifact(
    val id: String,
    val family: String,
    val checkpoint: String,
    val quant: String,
    val label: String,
    val kind: SpeechArtifactKind,
    val url: String,
    val bytes: Long,
    val sha256: String,
    val sourceRevision: String,
    val modelReleaseDate: String?,
    /** Publisher upload/conversion date, never presented as the model's release date. */
    val artifactDate: String?,
    val languages: Set<String>,
    val license: String,
    val publisherUrl: String,
    val installedBytes: Long? = null,
    val advanced: Boolean = false,
    val archiveRoot: String? = null,
    val publisher: SpeechDownload? = null,
    val components: SpeechComponentGroup? = null,
    /** New native runtimes are published only for ARM64 phones. */
    val supportedAbis: Set<String> = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64"),
) {
    val profile get() = publisher?.profile ?: components?.profile
    val fileName: String get() = url.substringAfterLast('/')
    /** Browsable artifact provenance, never a multi-gigabyte raw download. */
    val filesUrl: String get() = when {
        components != null -> "$publisherUrl/tree/$sourceRevision"
        url.startsWith("https://huggingface.co/") -> url.substringBefore("/resolve/") +
            "/tree/" + url.substringAfter("/resolve/").substringBefore('/')
        url.startsWith("https://github.com/") && "/releases/download/" in url ->
            url.substringBefore("/releases/download/") + "/releases/tag/" +
                url.substringAfter("/releases/download/").substringBefore('/')
        else -> publisherUrl
    }
    /** The upstream model card explains the model license, distinct from runtime licenses. */
    val licenseUrl: String get() = when {
        family == "audar" -> "https://www.audarai.com/license/audarai-open-license-v1.0/"
        family == "funasr-mlt" -> url.substringBefore("/resolve/") + "/blob/" + sourceRevision + "/LICENSE"
        publisherUrl == "https://github.com/moonshine-ai/moonshine" -> "$publisherUrl/blob/main/LICENSE"
        publisherUrl.startsWith("https://github.com/") -> "$publisherUrl#license"
        else -> publisherUrl
    }
    val engine: CaptionEngineChoice get() = when (kind) {
        SpeechArtifactKind.WHISPER -> CaptionEngineChoice.WHISPER
        SpeechArtifactKind.VOSK -> CaptionEngineChoice.VOSK
        SpeechArtifactKind.PUBLISHER, SpeechArtifactKind.COMPONENTS -> when (family) {
            "audar" -> CaptionEngineChoice.AUDAR
            "owsm" -> CaptionEngineChoice.OWSM
            "cohere" -> CaptionEngineChoice.COHERE
            "funasr-mlt" -> CaptionEngineChoice.FUNASR_MLT
            "voxtral-realtime" -> CaptionEngineChoice.VOXTRAL
            "moonshine" -> CaptionEngineChoice.MOONSHINE
            "qwen3-asr" -> CaptionEngineChoice.QWEN
            "omnilingual" -> CaptionEngineChoice.OMNILINGUAL
            "phonon" -> CaptionEngineChoice.PHONON
            "nemotron" -> CaptionEngineChoice.NEMOTRON
            "transcribepsy" -> CaptionEngineChoice.TRANSCRIBEPSY
            else -> error("Unknown speech artifact family: $family")
        }
    }
    init {
        require(id.matches(Regex("[a-z0-9][a-z0-9._-]*"))) { "Invalid speech artifact ID" }
        require(url.startsWith("https://") && bytes > 0 && sha256.matches(Regex("[a-f0-9]{64}"))) { "Speech downloads require pinned HTTPS artifacts" }
        require(sourceRevision.isNotBlank() && languages.isNotEmpty()) { "Missing speech artifact provenance/capabilities" }
        require(installedBytes == null || installedBytes > 0)
        require((kind == SpeechArtifactKind.PUBLISHER) == (publisher != null))
        require((kind == SpeechArtifactKind.COMPONENTS) == (components != null))
        require(components == null || (id == components.id && bytes == components.bytes && sha256 == components.componentSetSha256))
        require(kind != SpeechArtifactKind.VOSK || !archiveRoot.isNullOrBlank())
    }
}

