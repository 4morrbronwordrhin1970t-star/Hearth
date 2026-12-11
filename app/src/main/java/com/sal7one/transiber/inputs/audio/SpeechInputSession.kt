package com.sal7one.transiber.inputs.audio

import android.content.Context
import com.sal7one.common_jni.engine.SttPcmInput
import com.sal7one.common_jni.speech.SpeechProcessorSnapshot
import com.sal7one.common_jni.speech.SpeechProcessorState
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.hearth.core.tasks.ContentOrigin
import com.sal7one.hearth.core.tasks.LanguageContent
import com.sal7one.transiber.platform.android.engines.cloud.CloudCaptionUpdate
import com.sal7one.transiber.platform.android.engines.cloud.RemoteWhisperEngine
import com.sal7one.transiber.platform.android.engines.cloud.StreamingCloudEngine
import com.sal7one.transiber.platform.android.engines.recognition.CaptionSpeechAdapter
import com.sal7one.transiber.platform.android.engines.recognition.LoadedCaptionEngine
import com.sal7one.transiber.platform.android.storage.diagnostics.CaptionDiagnostics
import com.sal7one.transiber.platform.android.storage.recognition.SpeechTuningStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import kotlinx.coroutines.*

/**
 * A single platform ASR input session used by microphone, conversation and continuous captions.
 * Owns the engine, PCM admission, ordered input and polling. No overlay, history, translation,
 * playback or UI state lives here. Callers own a session until its release has completed.
 */
internal class SpeechInputSession(
    context: Context,
    private val config: CaptionOverlayConfig,
    private val cloudMode: CloudConfigStore.SttMode,
    private val language: String,
    translateToEnglish: Boolean = false,
    integratedTarget: Boolean = false,
) {
    private val owner=EngineLifecycle<Unit,LoadedCaptionEngine>({
        if(config.effectiveEngine!=CaptionEngineChoice.CLOUD)
            com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.requireAllowed(context,"speech recognition")
        CaptionSpeechAdapter.open(context,config,cloudMode,language,translateToEnglish,integratedTarget,
            {id->SpeechTuningStore.current(context,id).let{it.maxUtteranceMs to it.silenceMs}},
            {message->CaptionDiagnostics.record(context,message)})
    },LoadedCaptionEngine::cancel,{it.release()})
    @Volatile private var queue=CaptionAudioQueue()
    private var consumer:Job?=null
    private var revision=-1L
    private var finalSequence=0L
    private val legacy get()=owner.inspect{it?.legacy}
    private val speech get()=owner.inspect{it?.speech}
    val loaded get()=owner.inspect{it}
    val local get()=speech!=null
    val remote get()=legacy is StreamingCloudEngine || legacy is RemoteWhisperEngine
    val pending get()=speech?.state?.value==SpeechProcessorState.Running ||
        (legacy as? StreamingCloudEngine)?.awaitingEndOfAudio==true ||
        (legacy as? RemoteWhisperEngine)?.awaitingEndOfAudio==true

    suspend fun prepare(){owner.prepare(Unit)}
    fun startInput(scope:CoroutineScope,active:()->Boolean,onError:(String)->Unit){
        val engine=legacy ?: return
        check(consumer?.isActive!=true)
        val input=SttPcmInput(engine,16000)
        val current=queue
        consumer=scope.launch(Dispatchers.Default.limitedParallelism(1)){
            try{current.consume{samples->
                if(!active())throw CancellationException("Speech input ended")
                input.push(samples).getOrThrow()
            }}catch(e:CancellationException){throw e}
            catch(e:Exception){if(active())onError(e.message ?: e.toString())}
            catch(e:LinkageError){if(active())onError(e.message ?: e.toString())}
        }
    }
    fun offer(samples:ShortArray,count:Int):Boolean {
        if(count !in 1..samples.size)return false
        val local=speech
        return if(local!=null)local.tryAccept(if(count==samples.size)samples else samples.copyOf(count))
        else if(legacy!=null)queue.tryAccept(samples,count) else false
    }
    val error get()=queue.failure?.message

    data class Update(
        val partial:String,
        val finals:List<LanguageContent>,
        val local:SpeechProcessorSnapshot?=null,
        val settled:Boolean=false,
        val cloudCaptions:List<CloudCaptionUpdate> = emptyList(),
        val translatedPartial:String?=null,
        val error:String?=null,
        val notice:String?=null,
        val fatal:Boolean=false,
    )
    suspend fun poll(origin:ContentOrigin=ContentOrigin.MICROPHONE):Update {
        val local=speech
        if(local!=null){
            withTimeoutOrNull(100){local.awaitChange(revision)}
            val snap=local.snapshot()
            revision=snap.revision
            val failure=(snap.state as? SpeechProcessorState.Failed)?.error
            return Update(snap.partial?.text.orEmpty(),snap.finals.map{
                LanguageContent("asr-${it.utteranceId}",it.text,it.sourceLanguage?.takeIf(String::isNotBlank) ?: language.ifBlank{"und"},origin,
                    endMs=it.audioEndSamples*1000L/16000L)
            },snap,true,error=failure?.let{it.message ?: it.toString()},fatal=failure!=null)
        }
        delay(if(config.effectiveEngine==CaptionEngineChoice.VOSK)500 else 100)
        val engine=checkNotNull(legacy){"Speech session closed"}
        val streaming=engine as? StreamingCloudEngine
        val batch=engine as? RemoteWhisperEngine
        val snapshot=streaming?.takeSnapshot()
        val raw=snapshot?.partial ?: engine.getPartialTranscript()?.text?.trim().orEmpty()
        val texts=snapshot?.finals.orEmpty()+batch?.takeFinals().orEmpty()
        return Update(raw,texts.map{LanguageContent("asr-${++finalSequence}",it,language.ifBlank{"und"},origin)},
            settled=streaming!=null || batch!=null,cloudCaptions=snapshot?.captions.orEmpty(),
            translatedPartial=snapshot?.translation,error=snapshot?.error ?: batch?.takeLastErrorForUi(),
            notice=batch?.takeLastNoticeForUi(),fatal=snapshot?.error!=null)
    }
    suspend fun finishInput(){
        queue.finish()
        consumer?.join()
        queue.failure?.let{throw it}
        speech?.finish()
        (legacy as? StreamingCloudEngine)?.onCaptureEnded()
        (legacy as? RemoteWhisperEngine)?.onCaptureEnded()
    }
    fun stopInput(){queue.cancel();consumer?.cancel()}
    suspend fun reset(){
        stopInput();consumer?.join();consumer=null
        speech?.reset() ?: legacy?.reset()?.getOrThrow()
        queue=CaptionAudioQueue();revision=-1
    }
    fun cancel(){stopInput();owner.cancel()}
    suspend fun release(){
        try{cancel()}finally{withContext(NonCancellable){consumer?.join();owner.release()}}
    }
}
