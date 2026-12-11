package com.sal7one.transiber.platform.android.registry.recognition

import com.sal7one.transiber.platform.android.resources.recognition.SpeechComponentGroup
import com.sal7one.transiber.platform.android.resources.recognition.SpeechComponents

import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice

/** Only installable artifacts belong here; research candidates never become fake download buttons. */
internal object SpeechArtifactCatalog {
    private data class ArtifactInfo(
        val quantization: String, val revision: String, val artifactDate: String?,
        val license: String, val publisherUrl: String, val label: String,
    )
    // Publisher archives are pinned before exposing direct installation; arbitrary imports stay separate.
    val all: List<SpeechArtifact> = SpeechDownloads.all.map { it.artifact() } + SpeechComponents.groups.map { group ->
        SpeechArtifact(group.id, "audar", group.profile.id, "Q4_K_M + BF16 encoder", "Audar-ASR V1 Flash · phone test pending",
            SpeechArtifactKind.COMPONENTS, "https://huggingface.co/audarai/Audar-ASR-V1-Flash", group.bytes,
            group.componentSetSha256, group.revision, null, null, setOf("ar", "en"),
            "AudarAI Open License v1.0", "https://huggingface.co/audarai/Audar-ASR-V1-Flash",
            installedBytes = group.bytes, advanced = true, components = group, supportedAbis = setOf("arm64-v8a"))
    } + WhisperDownloads.all + VoskDownloads.all
    fun find(id: String): SpeechArtifact? = all.firstOrNull { it.id == id }
    fun forEngine(engine: CaptionEngineChoice): List<SpeechArtifact> = all.filter { it.engine == engine }

    private fun SpeechDownload.artifact(): SpeechArtifact {
        val family = when (profile.backend) {
            com.sal7one.common_jni.speech.SpeechBackend.AUDAR -> "audar"
            com.sal7one.common_jni.speech.SpeechBackend.OWSM -> "owsm"
            com.sal7one.common_jni.speech.SpeechBackend.COHERE -> "cohere"
            com.sal7one.common_jni.speech.SpeechBackend.FUNASR_MLT -> "funasr-mlt"
            com.sal7one.common_jni.speech.SpeechBackend.VOXTRAL_REALTIME -> "voxtral-realtime"
            com.sal7one.common_jni.speech.SpeechBackend.MOONSHINE -> "moonshine"
            com.sal7one.common_jni.speech.SpeechBackend.QWEN3_ASR -> "qwen3-asr"
            com.sal7one.common_jni.speech.SpeechBackend.OMNILINGUAL_CTC -> "omnilingual"
            com.sal7one.common_jni.speech.SpeechBackend.PHONON -> "phonon"
            com.sal7one.common_jni.speech.SpeechBackend.NEMOTRON_3_5 -> "nemotron"
            com.sal7one.common_jni.speech.SpeechBackend.TRANSCRIBEPSY -> "transcribepsy"
        }
        val info = when (profile) {
            com.sal7one.common_jni.speech.SpeechProfile.OWSM_V4_BASE_102M -> ArtifactInfo("Q8_0", "661a224e9d9adbd49c01626f85e426f5f425d771", null, "CC-BY-4.0", "https://huggingface.co/espnet/owsm_v4_base_102M", "OWSM v4 Base 102M · Q8_0 · experimental")
            com.sal7one.common_jni.speech.SpeechProfile.COHERE_ARABIC_07_2026 -> ArtifactInfo("Q4_K_M", "11a54d6895f94cce78d0ece142b8e552e7822539", null, "Apache-2.0", "https://huggingface.co/CohereLabs/cohere-transcribe-arabic-07-2026", "Cohere Transcribe Arabic 07-2026 \u00b7 Q4_K_M \u00b7 phone test pending")
            com.sal7one.common_jni.speech.SpeechProfile.VOXTRAL_MINI_REALTIME_2602 -> ArtifactInfo("Q4_K_M", "7fd3d424fc558edca2c53808578b0541ef52a81a", null, "Apache-2.0", "https://huggingface.co/mistralai/Voxtral-Mini-4B-Realtime-2602", "Voxtral Mini Realtime 2602 \u00b7 Q4_K_M \u00b7 phone test pending")
            com.sal7one.common_jni.speech.SpeechProfile.FUNASR_MLT_NANO_2512 -> ArtifactInfo("Q8_0", "5db7c5bcebbc70d6c372e825399c3019f6089af7", null, "FunASR Model Open Source License Agreement v1.1 (selected GGUF); upstream HF metadata currently says Apache-2.0", "https://huggingface.co/FunAudioLLM/Fun-ASR-MLT-Nano-2512", "Fun-ASR MLT Nano 2512 \u00b7 Q8_0 \u00b7 phone test pending")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_TINY_EN -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "MIT", "https://github.com/moonshine-ai/moonshine", "Moonshine Tiny · English · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_BASE_EN -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "MIT", "https://github.com/moonshine-ai/moonshine", "Moonshine Base · English · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_BASE_AR -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "Moonshine Community License", "https://github.com/moonshine-ai/moonshine-v2", "Moonshine Base · Arabic · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_BASE_ES -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "Moonshine Community License", "https://github.com/moonshine-ai/moonshine-v2", "Moonshine Base · Spanish · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_TINY_JA -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "Moonshine Community License", "https://github.com/moonshine-ai/moonshine-v2", "Moonshine Tiny · Japanese · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_TINY_KO -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "Moonshine Community License", "https://github.com/moonshine-ai/moonshine-v2", "Moonshine Tiny · Korean · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_BASE_JA -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "Moonshine Community License", "https://github.com/moonshine-ai/moonshine-v2", "Moonshine Base · Japanese · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_BASE_UK -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "Moonshine Community License", "https://github.com/moonshine-ai/moonshine-v2", "Moonshine Base · Ukrainian · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_BASE_VI -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "Moonshine Community License", "https://github.com/moonshine-ai/moonshine-v2", "Moonshine Base · Vietnamese · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.MOONSHINE_BASE_ZH -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-27", "2026-02-27", "Moonshine Community License", "https://github.com/moonshine-ai/moonshine-v2", "Moonshine Base · Chinese · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.QWEN3_ASR_0_6B -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-03-25", "2026-03-25", "Apache-2.0", "https://huggingface.co/Qwen/Qwen3-ASR-0.6B", "Qwen3-ASR 0.6B · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.OMNILINGUAL_CTC_300M_V2 -> ArtifactInfo("INT8", "sherpa-onnx/asr-models/2026-02-05", "2026-02-05", "Apache-2.0", "https://huggingface.co/facebook/omniASR-CTC-300M", "Omnilingual CTC 300M v2 · INT8 · experimental")
            com.sal7one.common_jni.speech.SpeechProfile.PHONON_2 -> ArtifactInfo("INT8", "FermionResearch/Phonon-2 bps sha256/98125795b6dda72f5c6eee9ba33d19815df65dcb18b50a357bf9f73c9935309e", "2026-09-25", "CC-BY-4.0", "https://huggingface.co/FermionResearch/Phonon-2", "Phonon 2 · English · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.PHONON_2_5 -> ArtifactInfo("INT8", "96dad4f3b5b784b1aa595213ea7481bf8a7addcd", "2026-10-23", "CC-BY-4.0", "https://huggingface.co/FermionResearch/Phonon-2.5", "Phonon 2.5 · 25 European languages · INT8")
            com.sal7one.common_jni.speech.SpeechProfile.TRANSCRIBEPSY_250M_EU_SUB -> ArtifactInfo("Q8_0", "92460e0a8e7dc20f2fb126198bdd9eebb9ba2dc7", "2026-10-13", "Apache-2.0", "https://huggingface.co/qvac/TranscribePsy-250M-EU-sub-gguf", "TranscribePsy 250M · 8 European languages · Q8_0")
            com.sal7one.common_jni.speech.SpeechProfile.NEMOTRON_3_5_ASR_0_6B -> ArtifactInfo("Q8_0", "1c8deaecc64b91f034d73e08dd8b64625eb3395d", "2026-06-04", "OpenMDW-1.1", "https://huggingface.co/nvidia/nemotron-3.5-asr-streaming-0.6b", "Nemotron 3.5 ASR 0.6B · Q8_0")
            else -> error("No published artifact metadata for ${profile.id}")
        }
        return SpeechArtifact(profile.id, family, profile.id, info.quantization, info.label, SpeechArtifactKind.PUBLISHER,
            url, bytes, sha256, info.revision,
            when (profile) {
                com.sal7one.common_jni.speech.SpeechProfile.TRANSCRIBEPSY_250M_EU_SUB -> "2026-10-14"
                com.sal7one.common_jni.speech.SpeechProfile.NEMOTRON_3_5_ASR_0_6B -> info.artifactDate
                else -> null
            }, info.artifactDate,
            profile.capabilities.sourceLanguages, info.license, info.publisherUrl,
            installedBytes = installationBytes, archiveRoot = archiveRoot, publisher = this,
            advanced = family in setOf("cohere", "funasr-mlt", "voxtral-realtime", "owsm"),
            supportedAbis = if (family in setOf("cohere", "funasr-mlt", "voxtral-realtime", "owsm")) setOf("arm64-v8a") else setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64"))
    }
}
