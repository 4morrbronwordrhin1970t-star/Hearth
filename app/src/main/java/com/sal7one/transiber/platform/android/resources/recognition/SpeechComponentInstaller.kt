package com.sal7one.transiber.platform.android.resources.recognition

import android.content.Context
import com.sal7one.common_jni.speech.SpeechProfile
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModel
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModels
import com.sal7one.transiber.platform.android.resources.recognition.SpeechAbiPolicy
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAsset
import com.sal7one.transiber.platform.android.resources.downloads.DownloadSpec
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAccess
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.security.MessageDigest

internal object SpeechComponentInstaller {
    fun enqueue(context: Context, downloads: DownloadAccess, group: SpeechComponentGroup) {
        check(ByokPolicy.MODEL_DOWNLOADS) { "Import models in the offline build" }
        com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.requireAllowed(context, "speech model downloads")
        SpeechAbiPolicy.requireSupported(group.profile)
        val existing = downloads.list()
        val transferred = group.parts.sumOf { part -> existing.filter { it.modelId == part.id }.maxOfOrNull { it.bytes.coerceIn(0, part.bytes) } ?: 0L }
        val budget = com.sal7one.transiber.platform.android.resources.downloads.DownloadBudget.estimate(group.bytes, group.bytes, transferred)
        val required = if (downloads.folderUri != null) budget.privateVolumeRequired else budget.sameVolumeRequired
        val free = com.sal7one.transiber.platform.android.resources.downloads.DownloadStorage.available(context)
        check(free >= required) { "Not enough device storage for both speech components and their atomic installation: ${required / 1_048_576} MiB required, ${free / 1_048_576} MiB available" }
        group.parts.forEach { downloads.enqueue(DownloadSpec.parse(it.url, it.fileName), true, it.id) }
    }

    /** All source bytes are checked again while staging. Late installation never activates a model. */
    suspend fun install(context: Context, downloads: DownloadAccess, group: SpeechComponentGroup): LocalSpeechModel? {
        check(ByokPolicy.MODEL_DOWNLOADS) { "Downloads are unavailable in the offline build" }
        com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.requireAllowed(context, "speech model installation")
        SpeechAbiPolicy.requireSupported(group.profile)
        val originals = group.parts.associateWith { part -> downloads.list().firstOrNull { row ->
            row.modelId == part.id && downloads.record(row.id)?.optBoolean("downloadComplete") == true
        } ?: return null }
        val job = currentCoroutineContext()
        return LocalSpeechModels(File(context.filesDir, "speech-models")).installComponents(group, { part ->
            context.contentResolver.openInputStream(downloads.uri(originals.getValue(part).id))
                ?: error("Cannot open downloaded ${part.fileName}")
        }) { job.ensureActive() }
    }
}
