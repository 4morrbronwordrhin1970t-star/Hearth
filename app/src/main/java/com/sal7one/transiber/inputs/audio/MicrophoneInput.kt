package com.sal7one.transiber.inputs.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.sal7one.hearth.core.tasks.*
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import com.sal7one.transiber.platform.android.storage.captions.*
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.UUID

/** Microphone transport is independent of conversation history, caption presentation and translation. */
internal class MicrophoneInput(private val context:Context) {
    @SuppressLint("MissingPermission")
    suspend fun capture(config:CaptionOverlayConfig,language:String,finish:Deferred<Unit>,
                        listening:(Boolean)->Unit,observe:(String,String)->Unit):LanguageContent = coroutineScope {
        val recognition=SpeechInputSession(context,
            config.copy(mode=CaptionMode.CAPTIONS,source=CaptionSource.MIC,streamLanguage=language,
                speakCaptions=false,paused=false,localTranslationEnabled=false),
            CloudConfigStore.sttMode(context),language)
        val id=UUID.randomUUID().toString()
        val finals=linkedMapOf<String,String>()
        var chars=0
        var partial=""
        var legacyPartial=""
        var legacyAt=System.currentTimeMillis()
        var emptySince:Long?=null
        var sequence=0L
        var lastLegacy=""
        var lastActivity=legacyAt
        var record:AudioRecord?=null
        var reader:Job?=null
        val error=java.util.concurrent.atomic.AtomicReference<String?>(null)
        val ledger=FinalContentLedger(1024)
        fun text()=finals.values.joinToString(" ")
        fun append(key:String,value:String) {
            val trimmed=value.trim()
            if(trimmed.isEmpty()||finals[key]==trimmed)return
            val size=chars-(finals[key]?.length ?: 0)+trimmed.length
            val count=finals.size+(if(key in finals)0 else 1)
            check(count<=1024 && size+count-1<=32000){"Recognition limit reached; captured text is retained"}
            finals[key]=trimmed;chars=size;lastActivity=System.currentTimeMillis()
        }
        fun commitLegacy(value:String){
            if(value.isNotBlank() && value!=lastLegacy){append("legacy-${++sequence}",value);lastLegacy=value}
        }
        suspend fun poll(){
            val update=recognition.poll()
            update.finals.forEach{content->TaskService.recognize(ledger,content){append(it.id,it.text)}}
            update.cloudCaptions.filter{!it.translated && it.complete}.forEach{append("cloud-${it.id}",it.text)}
            if(update.error!=null)throw IllegalStateException(update.error)
            val now=System.currentTimeMillis()
            val raw=update.partial
            if(raw.isNotBlank())lastActivity=now
            if(update.settled){partial=raw;legacyPartial=""}
            else{
                if(raw.isEmpty()){if(legacyPartial.isNotEmpty()&&emptySince==null)emptySince=now}
                else emptySince=null
                when(val decision=decidePromotion(raw,legacyPartial,legacyAt,emptySince,now,config.effectiveEngine==CaptionEngineChoice.WHISPER)){
                    is PromotionDecision.Promote->{commitLegacy(decision.text);legacyPartial="";partial="";emptySince=null}
                    is PromotionDecision.PromoteAndTrack->{commitLegacy(decision.promote);legacyPartial=decision.track;partial=decision.track;legacyAt=now}
                    is PromotionDecision.Track->{legacyPartial=decision.text;legacyAt=now;partial=stableLiveText(decision.text,partial)}
                    is PromotionDecision.TrackStable->{legacyPartial=decision.text;legacyAt=now}
                    PromotionDecision.Hold->Unit
                }
            }
            observe(text(),partial)
        }
        suspend fun stopRecording(){
            reader?.cancel()
            runCatching{record?.stop()}
            reader?.join();reader=null
            record?.release();record=null
        }
        try{
            recognition.prepare()
            if(!finish.isCompleted){
                val minimum=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
                check(minimum>0){"AudioRecord buffer size unavailable"}
                val active=AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(maxOf(minimum,6400)).build()
                record=active
                check(active.state==AudioRecord.STATE_INITIALIZED){"Microphone initialization failed"}
                recognition.startInput(this,{isActive}){error.set(it)}
                active.startRecording()
                check(active.recordingState==AudioRecord.RECORDSTATE_RECORDING){"Microphone did not start recording"}
                reader=launch(Dispatchers.IO){
                    val buffer=ShortArray(320)
                    while(isActive){
                        val count=active.read(buffer,0,buffer.size,AudioRecord.READ_BLOCKING)
                        if(!isActive)break
                        check(count>=0){"Microphone AudioRecord.read returned $count"}
                        if(count>0)check(recognition.offer(buffer,count)){recognition.error ?: "Recognition input stopped"}
                    }
                }
                listening(true)
                while(!finish.isCompleted){error.get()?.let{throw IllegalStateException(it)};poll()}
                listening(false)
                stopRecording()
                withTimeout(15000){recognition.finishInput()}
                val started=System.currentTimeMillis()
                while(System.currentTimeMillis()-started<15000 && (recognition.pending || System.currentTimeMillis()-maxOf(started,lastActivity)<3000)){
                    error.get()?.let{throw IllegalStateException(it)}
                    poll()
                }
                check(!recognition.pending){"Recognition did not finish draining accepted audio"}
                commitLegacy(legacyPartial)
                observe(text(),"")
            }
            check(text().isNotBlank()){"No speech was recognized"}
            LanguageContent(id,text(),language,ContentOrigin.MICROPHONE)
        }finally{
            withContext(NonCancellable){try{stopRecording()}finally{recognition.release()}}
        }
    }
}

/** The workspace owns just admission, presentation state and the captured result. */
internal class MicrophoneController(context:Context):AutoCloseable {
    enum class Status { READY, PREPARING, LISTENING, FINISHING }
    data class State(val status:Status=Status.READY,val activeSpeaker:Int?=null,val partial:String="",
                     val result:LanguageContent?=null,val error:String?=null){
        val busy get()=status!=Status.READY
        val listening get()=status==Status.LISTENING
    }
    private val input=MicrophoneInput(context.applicationContext)
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val mutable=MutableStateFlow(State())
    val state=mutable.asStateFlow()
    private var operation:Job?=null
    private var finish=CompletableDeferred<Unit>()
    fun recognize(side:Int,language:String,config:CaptionOverlayConfig){
        if(mutable.value.busy)return
        if(com.sal7one.transiber.platform.android.runtime.CaptionSessionPort.running.value){
            mutable.value=State(error="Stop live captions before starting microphone input.");return
        }
        mutable.value=State(Status.PREPARING,side);finish=CompletableDeferred()
        operation=scope.launch{
            try{
                val lease=LocalWorkGate.acquire("Microphone")
                try{
                    val result=TaskService.execute<Unit>(recognition=true,acquire={
                        input.capture(config,language,finish,{listening->
                            mutable.update{it.copy(status=if(listening)Status.LISTENING else Status.FINISHING)}
                        },{original,partial->mutable.update{it.copy(partial=listOf(original,partial).filter(String::isNotBlank).joinToString(" "))}})
                    })
                    mutable.value=State(activeSpeaker=side,result=result.original)
                }finally{lease.close()}
            }catch(e:CancellationException){mutable.value=State();throw e}
            catch(e:Exception){mutable.value=State(error=e.message ?: e.toString())}
            catch(e:LinkageError){mutable.value=State(error=e.message ?: e.toString())}
        }
    }
    fun finish(){finish.complete(Unit);mutable.update{it.copy(status=Status.FINISHING)}}
    fun cancel(){operation?.cancel()}
    override fun close(){scope.cancel()}
}
