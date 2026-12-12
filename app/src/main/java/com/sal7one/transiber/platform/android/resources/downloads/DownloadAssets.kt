package com.sal7one.transiber.platform.android.resources.downloads

import com.sal7one.transiber.platform.android.resources.asset

import com.sal7one.common_jni.translation.TranslationCatalog
import com.sal7one.transiber.platform.android.resources.asset
import com.sal7one.transiber.platform.android.registry.recognition.SpeechDownloads
import com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifactCatalog
import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.registry.speech.VoiceCatalog
import com.sal7one.transiber.platform.android.resources.translation.MarianPackage
import com.sal7one.transiber.platform.android.resources.translation.Ct2Package

internal object DownloadAssets {
    const val MAGPIE_TOKENIZER = "voice-magpie-tokenizer"
    fun find(id: String): DownloadAsset? {
        com.sal7one.transiber.platform.android.resources.SyntaxResourceCatalog.find(id)?.let{return it.asset()}
        com.sal7one.transiber.platform.android.resources.LanguageResourceCatalog.find(id)?.let{return it.asset}
        com.sal7one.common_jni.translation.UnderstandingModelCatalog.find(id)?.let{return DownloadAsset(id,it.url,it.bytes,it.sha256,it.bytes)}
        val starter = com.sal7one.hearth.core.modules.StarterModels
        starter.download(id)?.let { return DownloadAsset(id,it.url,it.bytes,it.sha256,it.bytes * 2) }
        if (id == starter.VOICE_APK_ID) return DownloadAsset(id,starter.VOICE_APK_URL,starter.VOICE_APK_BYTES,starter.VOICE_APK_SHA256,starter.VOICE_APK_BYTES)
        if (id == MAGPIE_TOKENIZER) return com.sal7one.hearth.tts.magpie.MagpieCatalog.let { catalog ->
            DownloadAsset(id, "${catalog.source}/resolve/${catalog.revision}/magpie_tts_multilingual_357m.nemo",
                catalog.tokenizerSegmentsBytes, catalog.tokenizerSegmentsSha256, catalog.tokenizer.sumOf { it.bytes }, catalog.ranges, 1470208000L)
        }
        com.sal7one.transiber.platform.android.resources.recognition.SpeechComponents.part(id)?.let { return it.asset() }
        Ct2Package.part(id)?.let { return it.asset() }
        MarianPackage.part(id)?.let { return it.asset() }
        TranslationCatalog.models.firstOrNull { it.id == id && it.localModule == null }?.let {
            return DownloadAsset(id, it.url, it.bytes, it.sha256, it.bytes)
        }
        SpeechDownloads.find(id)?.let {
            return DownloadAsset(id, it.url, it.bytes, it.sha256, it.installationBytes)
        }
        SpeechArtifactCatalog.find(id)?.takeUnless { it.components != null }?.let {
            return DownloadAsset(id, it.url, it.bytes, it.sha256, it.installedBytes)
        }
        OcrCatalog.find(id)?.let { return DownloadAsset(id, it.url, it.bytes, it.sha256, it.bytes) }
        VoiceCatalog.find(id)?.let { return DownloadAsset(id, it.url, it.bytes, it.sha256, it.bytes) }
        return null
    }
}
