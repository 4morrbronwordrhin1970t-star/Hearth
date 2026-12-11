package com.sal7one.transiber.outputs.speech

import com.sal7one.transiber.platform.android.storage.captions.SpeakerGender
import com.sal7one.transiber.platform.android.storage.voice.VoiceGender

interface CaptionSpeaker {
    fun speak(text: String, languageTag: String): Boolean
    /** Preferences from the caption settings; engines apply what they support. */
    fun speak(text: String, languageTag: String, gender: SpeakerGender, volumePercent: Int): Boolean =
        speak(text, languageTag)
    fun stop()
    fun release()
}
/** Maps the caption-level preference onto the shared voice-engine type. */
internal fun SpeakerGender.toVoiceGender(): VoiceGender = when (this) {
    SpeakerGender.ANY -> VoiceGender.ANY
    SpeakerGender.FEMALE -> VoiceGender.FEMALE
    SpeakerGender.MALE -> VoiceGender.MALE
}
