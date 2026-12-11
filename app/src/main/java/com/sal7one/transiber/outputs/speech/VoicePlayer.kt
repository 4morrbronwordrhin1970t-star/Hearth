package com.sal7one.transiber.outputs.speech

import com.sal7one.transiber.platform.android.engines.speech.AndroidLocalVoice
import com.sal7one.transiber.platform.android.engines.speech.AndroidSystemVoice
import com.sal7one.transiber.platform.android.engines.speech.RemoteVoiceClient
import com.sal7one.transiber.platform.android.protocols.speech.RemoteVoiceProtocol
import com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode
import com.sal7one.transiber.platform.android.registry.speech.VoiceSelection
import com.sal7one.transiber.platform.android.storage.voice.VoiceChoice
import com.sal7one.transiber.platform.android.storage.voice.VoiceGender
import com.sal7one.transiber.platform.android.storage.voice.VoiceGenderMapping
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings

import com.sal7one.hearth.core.tasks.*
import android.content.Context
import android.media.*
import com.sal7one.common_jni.audio.PcmWave
import com.sal7one.hearth.tts.ArticleSpeech
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import com.sal7one.common_jni.voice.VoiceText
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale

/** One bounded utterance queue for Android, native and self-hosted speech, with exact cancellation. */
internal class VoicePlayer(context: Context,private val backendOverride: String?=null,private val languageVoices:Boolean=false, private val changed: (Boolean,String?) -> Unit) : AutoCloseable {
    private val context=context.applicationContext
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private data class Request(val text: String,val language: String,val generation: Long,val requestedBackend: String?=null,
                              val gender: VoiceGender = VoiceGender.ANY,val volume: Float = 1f)
    private val queue=TaskInbox.ordered<Request>(3)
    private var generation=0L
    private var operation: Job?=null
    private val systemVoice=AndroidSystemVoice(context)
    private val localVoice=AndroidLocalVoice(context)
    @Volatile private var track: AudioTrack?=null
    private var network: RemoteVoiceClient?=null
    private val audioManager=context.getSystemService(AudioManager::class.java)
    private val focus=AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(audioAttributes)
        .setOnAudioFocusChangeListener { change -> if(change==AudioManager.AUDIOFOCUS_LOSS || change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)stop() }
        .build()
    init {
        scope.launch {
            for(request in queue) {
                if(request.generation!=generation)continue
                operation=launch {
                    var failure: String? = null
                    try {
                        check(audioManager.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED){"Android could not grant audio focus for read aloud"}
                        changed(true,null)
                        val saved=if(languageVoices && request.requestedBackend==null && backendOverride==null)VoiceSettings.choiceForLanguage(context,request.language) else VoiceSettings.choice(context)
                        val selectedBackend=request.requestedBackend ?: backendOverride
                        val choice=if(selectedBackend==null)saved else saved.copy(backend=selectedBackend)
                        TaskService.execute<Unit>(acquire={LanguageContent("voice-${request.generation}",request.text,request.language,ContentOrigin.PROVIDER)},speech={
                        when(choice.backend) {
                            "system" -> systemSpeak(request.text,request.language,choice.rate,request.gender,request.volume)
                            "supertonic" -> local(request,choice)
                            "remote" -> remote(request,choice)
                            else -> error("Unknown voice backend: ${choice.backend}")
                        }
                        })
                    }catch(e: CancellationException){throw e}
                    catch(e: Exception){failure=e.message ?: e.toString()}
                    catch(e: LinkageError){failure=e.message ?: e.toString()}
                    finally {audioManager.abandonAudioFocusRequest(focus);if(request.generation==generation)changed(false,failure)}
                }
                operation?.join();operation=null
            }
        }
    }
    fun speak(text: String,language: String,mode: VoicePlaybackMode=VoicePlaybackMode.DEFAULT,onQueued: () -> Unit = {}) {
        scope.launch {stopNow();onQueued();queueSpeech(text,language,mode)}
    }
    fun enqueue(text: String,language: String,mode: VoicePlaybackMode=VoicePlaybackMode.DEFAULT) {
        scope.launch {queueSpeech(text,language,mode)}
    }
    fun enqueue(text: String,language: String,mode: VoicePlaybackMode,gender: VoiceGender,volume: Float) {
        scope.launch {queueSpeech(text,language,mode,gender,volume)}
    }
    private fun queueSpeech(text: String,language: String,mode: VoicePlaybackMode,gender: VoiceGender=VoiceGender.ANY,volume: Float=1f) {
        try {
            val override=if(mode==VoicePlaybackMode.DEFAULT)null else VoiceSelection.backend(mode,
                VoiceSettings.choice(context).backend,VoiceSettings.customBackend(context),com.sal7one.transiber.platform.android.runtime.ByokPolicy.FEATURE_BYOK)
            enqueueNow(text,language,override,gender,volume)
        } catch(e: Exception) {changed(false,e.message ?: e.toString())}
    }
    private fun enqueueNow(text: String,language: String,requestedBackend: String?=null,gender: VoiceGender=VoiceGender.ANY,volume: Float=1f) {
        if(text.isBlank())return
        if(text.length>5000){changed(false,"Read aloud accepts at most 5000 characters");return}
        val owner=audibleOwner
        if(owner!==this){owner?.stop();audibleOwner=this}
        if(!queue.offer(Request(text,Locale.forLanguageTag(language).toLanguageTag(),generation,requestedBackend,gender,volume)))
            changed(true,"Speech queue is full. Skipped a new line to avoid falling behind.")
    }
    private suspend fun systemSpeak(text:String,language:String,rate:Float,gender:VoiceGender=VoiceGender.ANY,volume:Float=1f) =
        systemVoice.speak(text,language,rate,gender,volume)
    private suspend fun local(request: Request,choice: VoiceChoice) =
        localVoice.read(request.text,request.language,choice,request.gender) { frames,speed ->
            streamArticle(frames,request.volume,speed)
        }
    /** One AudioTrack stays open across bounded SDK frames and article parts. */
    private suspend fun streamArticle(events: Flow<ArticleSpeech>,volume: Float,speed: Float=1f)=withContext(Dispatchers.IO) {
        var player: AudioTrack?=null
        var sampleRate=0
        var written=0L
        try {
            events.collect { event ->
                if(event is ArticleSpeech.Audio) {
                    val pcm=event.pcm
                    if(player==null) {
                        sampleRate=pcm.sampleRate
                        val minimum=AudioTrack.getMinBufferSize(sampleRate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_FLOAT)
                        check(minimum>0){"Android cannot play $sampleRate Hz voice audio: $minimum"}
                        player=AudioTrack.Builder().setAudioAttributes(audioAttributes)
                            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build())
                            .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(minimum,sampleRate/10*4)).build()
                        check(player!!.state==AudioTrack.STATE_INITIALIZED){"Voice audio output failed to initialize"}
                        track=player;player!!.setVolume(volume.coerceIn(0f,1f));if(speed!=1f)player!!.playbackParams=PlaybackParams().allowDefaults().setSpeed(speed);player!!.play()
                    }
                    check(pcm.sampleRate==sampleRate){"Voice changed sample rate during the article"}
                    var offset=0
                    while(offset<pcm.samples.size) {
                        currentCoroutineContext().ensureActive()
                        val count=player!!.write(pcm.samples,offset,minOf(4096,pcm.samples.size-offset),AudioTrack.WRITE_BLOCKING)
                        check(count>0){"Android voice audio write failed: $count"}
                        offset+=count;written+=count
                    }
                }
            }
            check(written>0){"Voice returned no article audio"}
            withTimeout(120000){while((player!!.playbackHeadPosition.toLong() and 0xffffffffL)<written)delay(20)}
        }finally {track=null;player?.release()}
    }
    private suspend fun remote(request: Request,choice: VoiceChoice) {
        val connection=VoiceSettings.remote(context)
        val language=connection.capabilities.languages.firstOrNull {it.equals(request.language,ignoreCase=true)}
            ?: Locale.forLanguageTag(request.language).language.takeIf {it in connection.capabilities.languages}
            ?: error("The selected voice server does not advertise ${request.language}")
        val voice=VoiceSettings.prefs(context).getString("remote-voice",null)?.takeIf {it in connection.capabilities.voices} ?: connection.capabilities.voices.first()
        val spokenVoice=if(request.gender==VoiceGender.ANY) voice
            else connection.capabilities.voices.firstOrNull {VoiceGenderMapping.systemVoiceMatches(it,request.gender)} ?: voice
        val client=RemoteVoiceClient();network=client
        try {
            for(part in VoiceText.chunks(request.text,300)) {
                val raw=client.execute(RemoteVoiceProtocol.request(connection.endpoint,connection.key,part,language,spokenVoice,connection.capabilities),connection.key,true)
                val pcm=withContext(Dispatchers.Default){PcmWave.decode(raw)}
                play(FloatArray(pcm.samples.size){pcm.samples[it]/32768f},pcm.sampleRate,choice.rate,request.volume)
            }
        }finally {client.close();network=null}
    }
    private suspend fun play(samples: FloatArray,rate: Int,speed: Float=1f,volume: Float=1f)=withContext(Dispatchers.IO) {
        require(samples.isNotEmpty() && samples.all(Float::isFinite)){"Voice returned empty or invalid audio"}
        val minimum=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_FLOAT)
        check(minimum>0){"Android cannot play $rate Hz voice audio: $minimum"}
        val player=AudioTrack.Builder().setAudioAttributes(audioAttributes).setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build()).setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(minimum,rate/10*4)).build()
        try {
            check(player.state==AudioTrack.STATE_INITIALIZED){"Voice audio output failed to initialize"}
            track=player;player.setVolume(volume.coerceIn(0f,1f));if(speed!=1f)player.playbackParams=PlaybackParams().allowDefaults().setSpeed(speed)
            player.play();var offset=0
            while(offset<samples.size){currentCoroutineContext().ensureActive();val count=player.write(samples,offset,minOf(4096,samples.size-offset),AudioTrack.WRITE_BLOCKING);check(count>0){"Android voice audio write failed: $count"};offset+=count}
            withTimeout(120000){while((player.playbackHeadPosition.toLong() and 0xffffffffL)<samples.size){delay(20)}}
        }finally {track=null;player.release()}
    }
    fun stop(){scope.launch {stopNow()}}
    private fun stopNow() {
        generation++;queue.clear()
        localVoice.stop();network?.close();operation?.cancel();systemVoice.stop()
        runCatching {track?.pause();track?.flush()};changed(false,null)
    }
    override fun close(){scope.launch {stopNow();queue.finish();scope.cancel();systemVoice.close();if(audibleOwner===this@VoicePlayer)audibleOwner=null}}
    companion object {
        private var audibleOwner: VoicePlayer?=null
        private val audioAttributes=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}
