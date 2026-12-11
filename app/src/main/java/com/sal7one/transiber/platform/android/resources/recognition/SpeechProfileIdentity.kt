package com.sal7one.transiber.platform.android.resources.recognition

import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.common_jni.speech.*

internal val SpeechProfile.captionEngine: CaptionEngineChoice get() = when (backend) {
    SpeechBackend.MOONSHINE -> CaptionEngineChoice.MOONSHINE
    SpeechBackend.QWEN3_ASR -> CaptionEngineChoice.QWEN
    SpeechBackend.OMNILINGUAL_CTC -> CaptionEngineChoice.OMNILINGUAL
    SpeechBackend.PHONON -> CaptionEngineChoice.PHONON
    SpeechBackend.NEMOTRON_3_5 -> CaptionEngineChoice.NEMOTRON
    SpeechBackend.TRANSCRIBEPSY -> CaptionEngineChoice.TRANSCRIBEPSY
    SpeechBackend.COHERE -> CaptionEngineChoice.COHERE
    SpeechBackend.FUNASR_MLT -> CaptionEngineChoice.FUNASR_MLT
    SpeechBackend.VOXTRAL_REALTIME -> CaptionEngineChoice.VOXTRAL
    SpeechBackend.AUDAR -> CaptionEngineChoice.AUDAR
    SpeechBackend.OWSM -> CaptionEngineChoice.OWSM
}
internal val SpeechProfile.label: String get() = when (this) {
    SpeechProfile.COHERE_ARABIC_07_2026 -> "Cohere Transcribe Arabic · Q4_K_M"
    SpeechProfile.AUDAR_ASR_V1_FLASH -> "Audar-ASR V1 Flash"
    SpeechProfile.OWSM_V4_BASE_102M -> "OWSM v4 Base 102M"
    SpeechProfile.FUNASR_MLT_NANO_2512 -> "Fun-ASR MLT Nano · Q8_0"
    SpeechProfile.VOXTRAL_MINI_REALTIME_2602 -> "Voxtral Mini Realtime · Q4_K_M"
    SpeechProfile.MOONSHINE_TINY_EN -> "Moonshine Tiny · English"
    SpeechProfile.MOONSHINE_BASE_EN -> "Moonshine Base · English"
    SpeechProfile.MOONSHINE_BASE_AR -> "Moonshine Base · Arabic"
    SpeechProfile.MOONSHINE_BASE_ES -> "Moonshine Base · Spanish"
    SpeechProfile.MOONSHINE_TINY_JA -> "Moonshine Tiny · Japanese"
    SpeechProfile.MOONSHINE_TINY_KO -> "Moonshine Tiny · Korean"
    SpeechProfile.MOONSHINE_BASE_JA -> "Moonshine Base · Japanese"
    SpeechProfile.MOONSHINE_BASE_UK -> "Moonshine Base · Ukrainian"
    SpeechProfile.MOONSHINE_BASE_VI -> "Moonshine Base · Vietnamese"
    SpeechProfile.MOONSHINE_BASE_ZH -> "Moonshine Base · Chinese"
    SpeechProfile.QWEN3_ASR_0_6B -> "Qwen3-ASR 0.6B"
    SpeechProfile.QWEN3_ASR_1_7B -> "Qwen3-ASR 1.7B (larger; phone performance unverified)"
    SpeechProfile.OMNILINGUAL_CTC_300M_V2 -> "Omnilingual CTC 300M v2 · experimental"
    SpeechProfile.PHONON_2 -> "Phonon 2 · English"
    SpeechProfile.PHONON_2_5 -> "Phonon 2.5 · 25 European languages"
    SpeechProfile.NEMOTRON_3_5_ASR_0_6B -> "Nemotron 3.5 ASR 0.6B"
    SpeechProfile.TRANSCRIBEPSY_250M_EU_SUB -> "TranscribePsy 250M · European languages"
}
