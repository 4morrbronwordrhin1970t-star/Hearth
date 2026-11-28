package com.sal7one.transiber.voice

import android.content.Context
import com.sal7one.hearth.tts.ArticleReader
import com.sal7one.hearth.tts.ArticleSpeech
import com.sal7one.hearth.tts.SpeechOptions
import com.sal7one.hearth.tts.VoicePreference
import com.sal7one.transiber.R
import com.sal7one.transiber.i18n.uiText
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/** Native voice resource owner. Playback and file generation consume the same SDK audio stream. */
internal class AndroidLocalVoice(context:Context) {
    private val app=context.applicationContext
    @Volatile private var active:ArticleReader?=null
    suspend fun read(text:String,language:String,choice:VoiceChoice,gender:VoiceGender=VoiceGender.ANY,
                     consume:suspend (Flow<ArticleSpeech>,Float)->Unit) = gate.withLock {
        LocalVoiceFamilies.requireAllowed(app,choice.family,"offline speech")
        val baseLanguage=Locale.forLanguageTag(language).language
        require(baseLanguage in LocalVoiceFamilies.languages(choice.family)){app.uiText()(R.string.local_voice_language_unsupported,LocalVoiceFamilies.label(choice.family),language)}
        require(gender==VoiceGender.ANY || LocalVoiceFamilies.verifiedGender(choice.family)){if(choice.family=="magpie")app.uiText()(R.string.magpie_gender_unverified) else app.uiText()(R.string.local_voice_gender_unverified,LocalVoiceFamilies.label(choice.family))}
        val fixedRate=choice.family!="supertonic"
        val voice=if(fixedRate)choice.voice else VoiceGenderMapping.supertonicVoice(choice.voice,gender)
        val reader=ArticleReader(LocalVoiceFamilies.engine(app,choice.family))
        active=reader
        try {
            consume(reader.read(text,if(fixedRate)language else baseLanguage,VoicePreference(id=voice),
                SpeechOptions(if(fixedRate)1f else choice.rate,choice.steps)),if(fixedRate)choice.rate else 1f)
        } finally {
            withContext(NonCancellable){reader.closeAndJoin()}
            if(active===reader)active=null
        }
    }
    fun stop(){active?.stop()}
    companion object {private val gate=Mutex()}
}
