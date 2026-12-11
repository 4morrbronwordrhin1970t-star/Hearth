package com.sal7one.transiber.outputs.speech

import com.sal7one.transiber.platform.android.engines.cloud.CloudTtsSpeaker
import com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice
import com.sal7one.transiber.platform.android.storage.captions.SpeakerGender
import com.sal7one.transiber.platform.android.storage.cloud.CloudVoiceStore
import com.sal7one.transiber.platform.android.storage.voice.VoiceGender
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings

import android.content.Context


object CaptionSpeakerFactory {
    fun isAvailable(context: Context, choice: CaptionSpeakerChoice, gender: SpeakerGender = SpeakerGender.ANY): Boolean = when(choice) {
        CaptionSpeakerChoice.SYSTEM -> true
        CaptionSpeakerChoice.SHARED -> VoiceSettings.choice(context).backend != "supertonic" || VoiceSettings.localReady(context, gender.toVoiceGender())
        CaptionSpeakerChoice.CUSTOM -> VoiceSettings.customBackend(context)?.let {
            it != "supertonic" || VoiceSettings.localReady(context, gender.toVoiceGender())
        } ?: false
        CaptionSpeakerChoice.NATIVE -> VoiceSettings.localReady(context, gender.toVoiceGender())
        CaptionSpeakerChoice.CLOUD -> ByokPolicy.FEATURE_BYOK && runCatching { CloudVoiceStore.hasKey(context, CloudVoiceStore.config(context)) }.getOrDefault(false)
    }
    fun create(context: Context, choice: CaptionSpeakerChoice, onError: (String)->Unit = {}): CaptionSpeaker = when(choice) {
        CaptionSpeakerChoice.CLOUD -> CloudTtsSpeaker({ CloudVoiceStore.config(context) }, { CloudVoiceStore.key(context, it) },onError,context.cacheDir,
            context.applicationContext.getSystemService(android.media.AudioManager::class.java))
        else -> SharedCaptionVoice(context,when(choice){CaptionSpeakerChoice.SYSTEM->"system";CaptionSpeakerChoice.NATIVE->"supertonic";else->null},onError,choice==CaptionSpeakerChoice.CUSTOM)
    }
}
private class SharedCaptionVoice(context: Context,backend: String?,error: (String)->Unit,private val custom: Boolean=false):CaptionSpeaker {
    private val player=VoicePlayer(context,backend){_,message->if(message!=null)error(message)}
    override fun speak(text: String,languageTag: String):Boolean {player.enqueue(text,languageTag,if(custom)VoicePlaybackMode.CUSTOM else VoicePlaybackMode.DEFAULT);return text.isNotBlank()}
    override fun speak(text: String,languageTag: String,gender: SpeakerGender,volumePercent: Int):Boolean {
        player.enqueue(text,languageTag,if(custom)VoicePlaybackMode.CUSTOM else VoicePlaybackMode.DEFAULT,
            gender.toVoiceGender(),volumePercent.coerceIn(0,100)/100f)
        return text.isNotBlank()
    }
    override fun stop()=player.stop()
    override fun release()=player.close()
}

