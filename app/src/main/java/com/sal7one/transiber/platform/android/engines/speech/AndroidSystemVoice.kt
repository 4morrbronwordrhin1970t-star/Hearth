package com.sal7one.transiber.platform.android.engines.speech

import com.sal7one.transiber.platform.android.runtime.OfflineVoicePolicy
import com.sal7one.transiber.platform.android.storage.voice.VoiceGender
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.sal7one.common_jni.voice.VoiceText
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Locale
import java.util.UUID

/** Main-dispatcher Android speech adapter shared by playback and batch WAV generation. */
internal class AndroidSystemVoice(context: Context) : AutoCloseable {
    private val app=context.applicationContext
    private val ready=CompletableDeferred<Unit>()
    private val gate=Mutex()
    private var engine:TextToSpeech?=null
    private var pending:Pair<String,CompletableDeferred<Unit>>?=null
    private var closed=false
    private val handler=Handler(Looper.getMainLooper())
    private fun finish(id:String?,error:String?) {
        handler.post {
            val deferred=pending?.takeIf {it.first==id}?.second ?: return@post
            if(error==null)deferred.complete(Unit) else deferred.completeExceptionally(IllegalStateException(error))
        }
    }
    private suspend fun open():TextToSpeech {
        check(!closed)
        if(engine==null) engine=TextToSpeech(app){code->
            if(code==TextToSpeech.SUCCESS)ready.complete(Unit)
            else ready.completeExceptionally(IllegalStateException("Android TTS initialization returned $code"))
        }.apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                override fun onStart(id:String?)=Unit
                override fun onDone(id:String?)=finish(id,null)
                @Deprecated("Android callback") override fun onError(id:String?)=finish(id,"Android speech failed")
                override fun onError(id:String?,code:Int)=finish(id,"Android speech error: $code")
                override fun onStop(id:String?,interrupted:Boolean)=finish(id,"Android speech was interrupted")
            })
        }
        withTimeout(15000){ready.await()}
        return checkNotNull(engine)
    }
    suspend fun languages():Set<String> = withContext(Dispatchers.Main.immediate) {
        open().voices.orEmpty().filterNot {it.isNetworkConnectionRequired}
            .map {OfflineVoicePolicy.languageCode(it.locale)}.filter {it.isNotBlank() && it!="und"}.toSet()
    }
    private suspend fun configured(language:String,rate:Float,gender:VoiceGender):TextToSpeech {
        val tts=open()
        val locale=Locale.forLanguageTag(language)
        val candidates=tts.voices.orEmpty().filterNot {it.isNetworkConnectionRequired}
        val saved=VoiceSettings.prefs(app).getString("system-voice-${locale.language}",null)
        val id=OfflineVoicePolicy.selectForReadAloud(candidates.map {
            OfflineVoicePolicy.Candidate(it.name,it.locale,false,it.quality)
        },locale,saved,gender)
        val voice=candidates.firstOrNull {it.name==id}
            ?: error("No installed offline $language voice. Choose one in Android text-to-speech settings")
        check(tts.setVoice(voice)==TextToSpeech.SUCCESS){"Android could not select voice ${voice.name}"}
        check(tts.setSpeechRate(rate)==TextToSpeech.SUCCESS){"Android could not set speech speed"}
        return tts
    }
    private suspend fun utterance(tts:TextToSpeech,submit:(String)->Int) {
        val request=UUID.randomUUID().toString() to CompletableDeferred<Unit>()
        pending=request
        try {
            check(submit(request.first)==TextToSpeech.SUCCESS){"Android rejected the speech request"}
            withTimeout(120000){request.second.await()}
        } catch(e:CancellationException){tts.stop();throw e}
        finally {pending=null}
    }
    suspend fun speak(text:String,language:String,rate:Float,gender:VoiceGender,volume:Float)=withContext(Dispatchers.Main.immediate) {
        gate.withLock {
            val tts=configured(language,rate,gender)
            val params=Bundle().apply {putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME,volume.coerceIn(0f,1f))}
            for(part in VoiceText.chunks(text,300))utterance(tts){id->tts.speak(part,TextToSpeech.QUEUE_FLUSH,params,id)}
        }
    }
    suspend fun synthesize(text:String,language:String,destination:File)=withContext(Dispatchers.Main.immediate) {
        gate.withLock {
            require(text.length<=TextToSpeech.getMaxSpeechInputLength()){"Text exceeds Android voice file limit; use a shorter passage"}
            val tts=configured(language,VoiceSettings.choice(app).rate,VoiceGender.ANY)
            utterance(tts){id->tts.synthesizeToFile(text,Bundle(),destination,id)}
            check(destination.isFile && destination.length()>44){"Android did not generate an audio file"}
        }
    }
    fun stop(){pending?.second?.cancel();engine?.stop()}
    override fun close(){if(closed)return;closed=true;stop();engine?.shutdown();engine=null}
}
