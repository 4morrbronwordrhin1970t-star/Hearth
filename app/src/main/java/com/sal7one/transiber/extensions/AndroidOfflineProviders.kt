package com.sal7one.transiber.extensions

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Process
import com.sal7one.common_jni.audio.PcmWave
import com.sal7one.common_jni.engine.SttEngine
import com.sal7one.common_jni.engine.vosk.VoskEngine
import com.sal7one.common_jni.engine.whisper.WhisperEngine
import com.sal7one.common_jni.model.LanguageConfig
import com.sal7one.common_jni.model.SttConfig
import com.sal7one.common_jni.speech.*
import com.sal7one.common_jni.translation.TranslationAcceleration
import com.sal7one.hearth.core.SpeechDownsampler
import com.sal7one.hearth.core.modules.*
import com.sal7one.transiber.caption.LocalSpeechModels
import com.sal7one.transiber.caption.SpeechAbiPolicy
import com.sal7one.transiber.model.VoskAssetModelProvider
import com.sal7one.transiber.models.*
import com.sal7one.transiber.ocr.OcrCatalog
import com.sal7one.transiber.ocr.OcrModels
import com.sal7one.transiber.runtime.LocalModelPolicy
import com.sal7one.transiber.runtime.LocalWorkGate
import com.sal7one.transiber.translation.ConversationTranslationSettings
import com.sal7one.transiber.translation.InstalledTranslationModels
import com.sal7one.transiber.voice.AndroidSystemVoice
import com.sal7one.transiber.voice.AndroidLocalVoice
import com.sal7one.transiber.voice.LocalVoiceFamilies
import com.sal7one.transiber.voice.VoiceChoice
import com.sal7one.transiber.voice.VoiceSettings
import com.sal7one.hearth.tts.ArticleSpeech
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.*
import java.io.File

/** Composition root for Android's batch task ports. Existing native engines own inference and pins. */
internal object AndroidOfflineProviders {
    private fun native(key: String,label: String,op: OfflineExtensionProtocol.Operation,
                       accepts:(OfflineExtensionProtocol.Operation,String,String)->Boolean={_,_,_->true},
                       run:suspend (OfflineTaskRequest<Uri>)->OfflineTaskOutput) =
        OfflineProviderBinding<Uri>("native:$key",OfflineExtensionProtocol.Descriptor("hearth.native",label,listOf(op)),
            true,accepts) { _,request -> run(request) }

    suspend fun installed(context: Context): List<OfflineProviderBinding<Uri>> = withContext(Dispatchers.IO) {
        val app=context.applicationContext
        val providers=mutableListOf<OfflineProviderBinding<Uri>>()
        if(LocalModelPolicy.allowed(app)) {
            val preferred=ConversationTranslationSettings.localModel(app,"")
            val models=InstalledTranslationModels.available(app,preferred)
            for(model in models) {
                providers+=native("translation:${model.id}",com.sal7one.transiber.translation.TranslationOptions.label(model.id),
                    OfflineNativeOperations.translation(model.sources,model.targets),{_,from,to->from!=to && to in model.outputs(from)}) { request ->
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Offline translation").use {
                            InstalledTranslationModels.open(app,model.id,TranslationAcceleration.CPU,
                                ConversationTranslationSettings.jisrDialect(app)).use {translator->
                                OfflineTaskArtifact(translator.translate(request.text,TranslationDirection(request.source,request.target)))
                            }
                        }
                    }
                }
            }
            val ocr=OcrModels(File(app.filesDir,"ocr-models"))
            for(profile in OcrCatalog.profiles.filter(ocr::ready)) {
                providers+=native("ocr:${profile.id}",profile.label,OfflineNativeOperations.recognition("ocr",profile.languages,"image/*")) { request ->
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Offline image recognition").use {
                            val uri=requireNotNull(request.input)
                            val resolver=app.contentResolver
                            val options=BitmapFactory.Options().apply {inJustDecodeBounds=true}
                            resolver.openInputStream(uri)?.use {BitmapFactory.decodeStream(it,null,options)}
                            require(options.outWidth>0 && options.outHeight>0) {"Cannot decode image"}
                            var sample=1
                            while(maxOf(options.outWidth,options.outHeight)/sample>2048)sample*=2
                            val bitmap=resolver.openInputStream(uri)?.use {BitmapFactory.decodeStream(it,null,
                                BitmapFactory.Options().apply {inSampleSize=sample})} ?: error("Cannot decode image")
                            try {
                                val pixels=IntArray(bitmap.width*bitmap.height)
                                bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                                val owner=currentCoroutineContext()
                                ocr.open(app,profile).use { engine ->
                                    val progress=object:com.sal7one.hearth.core.vision.PageOcrProgress {
                                        override fun isCurrent():Boolean {owner.ensureActive();return true}
                                    }
                                    OfflineTaskArtifact(engine.recognizePage(pixels,bitmap.width,bitmap.height,960,progress).joinToString("\n"){it.text})
                                }
                            } finally {bitmap.recycle()}
                        }
                    }
                }
            }
            val registry=ModelRegistry.getInstance(app)
            for(model in registry.registeredModels.value.filter {it.isValid}) {
                val digest=model.digest?.hex ?: continue
                val languages=when(model.engineType) {
                    ModelEngineType.WHISPER -> WhisperDownloads.all.firstOrNull {it.sha256==digest}?.languages
                    ModelEngineType.VOSK -> VoskDownloads.findByTreeSha256(digest)?.artifact?.languages
                    else -> null
                } ?: continue
                val whisper=model.engineType==ModelEngineType.WHISPER
                if(if(whisper)!WhisperEngine.isAvailable() else !VoskEngine.isAvailable())continue
                providers+=native("legacy-asr:${model.id}",model.name,OfflineNativeOperations.recognition("asr",languages,"audio/wav")) { request ->
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Offline speech recognition").use {
                            val samples=readSpeech(app,requireNotNull(request.input))
                            val provider=registry.getProvider(model.id) ?: error("Speech model is no longer installed")
                            if(provider is VoskAssetModelProvider)check(provider.prepareModel()) {"Cannot prepare speech model"}
                            val path=provider.getModelPath()
                            check(provider.getModelDigest()?.hex==digest) {"Speech model identity changed"}
                            val engine:SttEngine=if(whisper)WhisperEngine() else VoskEngine()
                            try {
                                engine.initialize(path,SttConfig.forBatch().copy(language=LanguageConfig.Specific(request.source),modelSha256=digest,numThreads=2)).getOrThrow()
                                OfflineTaskArtifact(engine.transcribeBatch(samples,16000,null).getOrThrow().fullText)
                            } finally {withContext(NonCancellable){engine.release()}}
                        }
                    }
                }
            }
            val speech=LocalSpeechModels(File(app.filesDir,"speech-models"))
            val runtime=SpeechRuntime()
            for(model in speech.inspect().models) {
                if(!SpeechAbiPolicy.supports(model.profile,Build.SUPPORTED_ABIS.firstOrNull(),Process.is64Bit()))continue
                if(!runtime.availability(model.profile.backend).available)continue
                providers+=native("asr:${model.id}",model.profile.id,OfflineNativeOperations.recognition("asr",model.profile.capabilities.sourceLanguages,"audio/wav")) { request ->
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Offline speech recognition").use {
                            val samples=readSpeech(app,requireNotNull(request.input))
                            val session=runtime.open(model.root,SpeechOptions(sourceLanguage=request.source))
                            val final=linkedMapOf<Long,String>()
                            fun collect(update:SpeechUpdate){update.transcripts.filter {it.isFinal}.forEach {final[it.utteranceId]=it.text}}
                            try {
                                var offset=0
                                while(offset<samples.size) {
                                    currentCoroutineContext().ensureActive()
                                    val end=minOf(offset+16000,samples.size)
                                    collect(session.accept(samples.copyOfRange(offset,end),offset.toLong()))
                                    offset=end
                                }
                                collect(session.finish())
                                OfflineTaskArtifact(final.values.joinToString("\n"))
                            } finally {withContext(NonCancellable){session.close()}}
                        }
                    }
                }
            }
            for(family in LocalVoiceFamilies.providers) {
                val choice=VoiceChoice(backend="supertonic",family=family.id,voice=VoiceSettings.familyVoice(app,family.id),rate=1f)
                if(!LocalVoiceFamilies.ready(app,choice))continue
                providers+=native("tts:${family.id}",family.label,OfflineNativeOperations.speech(family.languages)) {request->
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Offline speech synthesis").use {
                            val file=File.createTempFile("hearth-local-voice-",".wav",app.cacheDir)
                            try {
                                OfflinePcmWaveWriter(file).use {writer->
                                    AndroidLocalVoice(app).read(request.text,request.target,choice) {events,_->
                                        events.collect {event->
                                            currentCoroutineContext().ensureActive()
                                            if(event is ArticleSpeech.Audio)writer.append(event.pcm.samples,event.pcm.sampleRate)
                                        }
                                    }
                                    writer.finish()
                                }
                                OfflineTaskArtifact("",file){file.delete()}
                            }catch(e:Throwable){file.delete();throw e}
                        }
                    }
                }
            }
        }
        // The Android voice adapter is also used by VoicePlayer; only enumerated offline voices are offered.
        val languages=withContext(Dispatchers.Main.immediate) {
            val voice=AndroidSystemVoice(app)
            try {voice.languages()} catch(e:CancellationException){throw e} catch(_:Exception){emptySet()}
            finally {voice.close()}
        }
        if(languages.isNotEmpty())providers+=native("system-voice","Installed Android offline voices",OfflineNativeOperations.speech(languages)) { request ->
            val file=File.createTempFile("hearth-voice-",".wav",app.cacheDir)
            try {
                withContext(Dispatchers.Main.immediate) {
                    val voice=AndroidSystemVoice(app)
                    try {voice.synthesize(request.text,request.target,file)} finally {voice.close()}
                }
                OfflineTaskArtifact("",file){file.delete()}
            } catch(e:Throwable){file.delete();throw e}
        }
        providers
    }

    private fun readSpeech(context:Context,uri:Uri):ShortArray {
        val bytes=context.contentResolver.openInputStream(uri)?.use {input->
            val output=java.io.ByteArrayOutputStream()
            val buffer=ByteArray(65536);var total=0
            while(true){val n=input.read(buffer);if(n<0)break;total+=n;require(total<=24*1024*1024){"Audio file is too large"};output.write(buffer,0,n)}
            output.toByteArray()
        } ?: error("Cannot read audio file")
        val pcm=PcmWave.decode(bytes,maxBytes=24*1024*1024,maxSeconds=120)
        if(pcm.sampleRate==16000)return pcm.samples
        val converter=SpeechDownsampler.forRate(pcm.sampleRate) ?: error("Choose a PCM16 WAV at 16, 44.1 or 48 kHz")
        return converter.push(pcm.samples)+converter.finish()
    }
}
