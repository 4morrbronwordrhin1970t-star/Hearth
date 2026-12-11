package com.sal7one.transiber.platform.android.tasks.catalog

import android.content.Context
import com.sal7one.transiber.platform.android.engines.translation.TranslationHttpTransport
import com.sal7one.transiber.platform.android.protocols.translation.*
import com.sal7one.transiber.platform.android.engines.cloud.CloudVoiceClient
import com.sal7one.transiber.platform.android.protocols.speech.CloudVoiceProtocol
import com.sal7one.transiber.platform.android.engines.speech.RemoteVoiceClient
import com.sal7one.transiber.platform.android.protocols.speech.RemoteVoiceProtocol
import com.sal7one.transiber.platform.android.protocols.speech.RemoteVoiceCapabilities
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import com.sal7one.transiber.platform.android.storage.cloud.CloudVoiceConfig
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Settings can request capability discovery, never construct an inference transport. */
internal object TranslationConnectionTasks {
    suspend fun checkAndSave(context: Context,provider: TextTranslationProvider,endpoint: String,
                             region: String,replacement: String?): CloudTranslationLanguages =
        withContext(Dispatchers.IO) {
            ConversationTranslationSettings.checkAndSave(context,provider,endpoint,region,replacement) { next ->
                TranslationHttpTransport().use { transport ->
                    CloudTranslationProtocol.parseLanguages(provider,
                        CloudTranslationProtocol.languageRequests(next).map { transport.execute(it,next.key) })
                }
            }
        }
}

/** One cancellable catalogue request. The settings screen owns only this task handle. */
internal class CloudVoiceCatalogueTask {
    private val transport=CloudVoiceClient()
    suspend fun models(config: CloudVoiceConfig,secret: String)=withContext(Dispatchers.IO) {
        CloudVoiceProtocol.models(config.provider,transport.catalog(CloudVoiceProtocol.modelsRequest(config),secret))
    }
    suspend fun voices(page: String?,secret: String)=withContext(Dispatchers.IO) {
        CloudVoiceProtocol.voices(transport.catalog(CloudVoiceProtocol.voicesRequest(page),secret))
    }
    fun cancel()=transport.cancel()
}

internal class RemoteVoiceConnectionTask : AutoCloseable {
    private val transport=RemoteVoiceClient()
    suspend fun checkAndSave(context:Context,endpoint:String,replacement:String?): RemoteVoiceCapabilities {
        val secret=replacement ?: VoiceSettings.readKey(context)
        val raw=transport.execute(RemoteVoiceProtocol.request(endpoint,secret),secret).toString(Charsets.UTF_8)
        val found=RemoteVoiceProtocol.capabilities(raw)
        currentCoroutineContext().ensureActive()
        VoiceSettings.saveRemote(context,endpoint,replacement,raw)
        return found
    }
    override fun close()=transport.close()
}
