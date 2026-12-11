package com.sal7one.transiber.platform.android.engines.speech

import com.sal7one.transiber.platform.android.registry.speech.LocalVoiceFamilies

import com.sal7one.transiber.platform.android.storage.voice.VoiceChoice
import com.sal7one.transiber.platform.android.storage.voice.VoiceGender
import com.sal7one.transiber.platform.android.storage.voice.VoiceGenderMapping

import android.content.Context
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.hearth.tts.ArticleReader
import com.sal7one.hearth.tts.ArticleSpeech
import com.sal7one.hearth.tts.SpeechOptions
import com.sal7one.hearth.tts.VoicePreference
import com.sal7one.transiber.R
import com.sal7one.transiber.platform.android.localization.uiText
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale

/** Native voice resource owner. Playback and file generation consume the same SDK audio stream. */
internal class AndroidLocalVoice(context:Context) {
    private val app=context.applicationContext
    @Volatile private var active:EngineLifecycle<Unit,ArticleReader>?=null
    suspend fun read(text:String,language:String,choice:VoiceChoice,gender:VoiceGender=VoiceGender.ANY,
                     consume:suspend (Flow<ArticleSpeech>,Float)->Unit) = gate.withLock {
        LocalVoiceFamilies.requireAllowed(app,choice.family,"offline speech")
        val baseLanguage=Locale.forLanguageTag(language).language
        require(baseLanguage in LocalVoiceFamilies.languages(choice.family)){app.uiText()(R.string.local_voice_language_unsupported,LocalVoiceFamilies.label(choice.family),language)}
        require(gender==VoiceGender.ANY || LocalVoiceFamilies.verifiedGender(choice.family)){if(choice.family=="magpie")app.uiText()(R.string.magpie_gender_unverified) else app.uiText()(R.string.local_voice_gender_unverified,LocalVoiceFamilies.label(choice.family))}
        val resources=com.sal7one.transiber.platform.android.resources.ResourceManager.get(app)
        check(withContext(Dispatchers.IO){resources.voiceReady(resources.read(),choice.family,choice.voice,language,gender)}){
            "Prepare the selected voice for $language"
        }
        val fixedRate=choice.family!="supertonic"
        val voice=if(fixedRate)choice.voice else VoiceGenderMapping.supertonicVoice(choice.voice,gender)
        val lifecycle=EngineLifecycle<Unit,ArticleReader>({ArticleReader(LocalVoiceEngineFactory.open(app,choice.family))},
            ArticleReader::stop,{it.closeAndJoin()})
        active=lifecycle
        try {
            TaskService.synthesize(LanguageContent("voice",text,language,ContentOrigin.PROVIDER)){value,code->
                lifecycle.use(Unit){reader->
                    consume(reader.read(value,if(fixedRate)code else baseLanguage,VoicePreference(id=voice),
                        SpeechOptions(if(fixedRate)1f else choice.rate,choice.steps)),if(fixedRate)choice.rate else 1f)
                }
            }
        } finally {
            try{lifecycle.release()}finally{if(active===lifecycle)active=null}
        }
    }
    fun stop(){active?.cancel()}
    companion object {private val gate=Mutex()}
}
