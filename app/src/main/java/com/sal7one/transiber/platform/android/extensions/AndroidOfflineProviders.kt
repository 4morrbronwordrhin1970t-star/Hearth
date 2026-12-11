package com.sal7one.transiber.platform.android.extensions

import com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.engines.EngineLifecycle

import com.sal7one.transiber.platform.android.registry.ModelEngineType
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.registry.recognition.VoskDownloads
import com.sal7one.transiber.platform.android.registry.recognition.WhisperDownloads

import com.sal7one.transiber.platform.android.tasks.translation.ConversationTranslatorSnapshot

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Process
import com.sal7one.common_jni.audio.PcmWave
import com.sal7one.common_jni.engine.SttEngine
import com.sal7one.common_jni.engine.CancellableSttEngine
import com.sal7one.common_jni.engine.vosk.VoskEngine
import com.sal7one.common_jni.engine.whisper.WhisperEngine
import com.sal7one.common_jni.model.LanguageConfig
import com.sal7one.common_jni.model.SttConfig
import com.sal7one.common_jni.speech.*
import com.sal7one.common_jni.translation.TranslationAcceleration
import com.sal7one.common_jni.translation.TranslationTaskOwner
import com.sal7one.hearth.core.SpeechDownsampler
import com.sal7one.hearth.core.modules.*
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModels
import com.sal7one.transiber.platform.android.resources.recognition.SpeechAbiPolicy
import com.sal7one.transiber.platform.android.resources.recognition.VoskAssetModelProvider

import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.ocr.OcrModels
import com.sal7one.transiber.platform.android.resources.ocr.OcrProfile
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import com.sal7one.transiber.platform.android.tasks.translation.InstalledTranslationModels
import com.sal7one.transiber.platform.android.engines.speech.AndroidSystemVoice
import com.sal7one.transiber.platform.android.engines.speech.AndroidLocalVoice
import com.sal7one.transiber.platform.android.registry.speech.LocalVoiceFamilies
import com.sal7one.transiber.platform.android.storage.voice.VoiceChoice
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings
import com.sal7one.hearth.tts.ArticleSpeech
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.*
import java.io.File

/** Composition root for Android's batch task ports. Existing native engines own inference and pins. */
internal object AndroidOfflineProviders {
    private fun native(key: String,label: String,op: OfflineExtensionProtocol.Operation,
                       accepts:(OfflineExtensionProtocol.Operation,String,String)->Boolean={_,_,_->true},
                       run:suspend (OfflineTaskRequest<Uri>)->OfflineTaskOutput) =
        OfflineProviderBinding<Uri>("native:$key",OfflineExtensionProtocol.Descriptor("hearth.native",label,listOf(op)),
            true,accepts) { _,request -> run(request) }

    suspend fun recognizeFile(context:Context,input:Uri,language:String):String? = withContext(Dispatchers.IO){
        val snapshot=com.sal7one.transiber.platform.android.resources.ResourceManager.get(context).read()
        val config=com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore.config(context).first()
        val model=com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.resolveLocalModel(context,language,config,snapshot)
            ?: return@withContext null
        val binding=snapshot.speechBindings[model.id] ?: return@withContext null
        val key=if(binding.engine.speechBackend==null)"native:legacy-asr:${binding.installedId}" else "native:asr:${binding.installedId}"
        OfflineTaskService<Uri>().recognizeFile(input,"asr",language,key,installed(context))
    }

    suspend fun installed(context: Context): List<OfflineProviderBinding<Uri>> = withContext(Dispatchers.IO) {
        val app=context.applicationContext
        val providers=mutableListOf<OfflineProviderBinding<Uri>>()
        if(LocalModelPolicy.allowed(app)) {
            val resourceManager=com.sal7one.transiber.platform.android.resources.ResourceManager.get(app)
            val inventory=resourceManager.read()
            val preferred=ConversationTranslationSettings.localModel(app,"")
            val models=InstalledTranslationModels.available(app,preferred)
            if(models.isNotEmpty()) {
                val graph=com.sal7one.hearth.core.OfflineTranslationRoutes.Graph(models)
                providers+=native("translation:auto","Offline translation · Auto",
                    OfflineNativeOperations.translation(graph.languages,graph.languages),
                    {_,from,to->from!=to && graph.find(from,to)!=null}) { request ->
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Offline translation").use {
                            val owner=TranslationTaskOwner({ checkNotNull(AndroidTranslationTasks.resolveTask(app,request.source,request.target,preferred,"local")).open(app) })
                            try {
                                OfflineTaskArtifact(owner.translate(request.text,TranslationDirection(request.source,request.target)))
                            } finally { owner.release() }
                        }
                    }
                }
            }
            for(model in models) {
                providers+=native("translation:${model.id}",com.sal7one.transiber.platform.android.registry.TranslationOptions.label(model.id),
                    OfflineNativeOperations.translation(model.sources,model.targets),{_,from,to->from!=to && to in model.outputs(from)}) { request ->
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Offline translation").use {
                            val owner=TranslationTaskOwner({ checkNotNull(AndroidTranslationTasks.resolveTask(app,request.source,request.target,model.id,"local",model.id)).open(app) })
                            try {
                                OfflineTaskArtifact(owner.translate(request.text,TranslationDirection(request.source,request.target)))
                            } finally { owner.release() }
                        }
                    }
                }
            }
            val ocr=OcrModels(File(app.filesDir,"ocr-models"))
            for(profile in OcrCatalog.profiles.filter{profile->inventory.inventory.registry.find(
                com.sal7one.hearth.core.registry.ModelCapability.TEXT_RECOGNITION,profile.id)?.let{inventory.inventory.ready(it)&&it.runtimeAvailable}==true}) {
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
                                val owner=currentCoroutineContext()
                                val lifecycle=com.sal7one.transiber.inputs.camera.ImageRecognitionSession(profile,{ocr.open(app,it)})
                                try {
                                    val progress=object:com.sal7one.hearth.core.vision.PageOcrProgress {
                                        override fun isCurrent():Boolean {owner.ensureActive();return true}
                                    }
                                    OfflineTaskArtifact(lifecycle.recognize(bitmap,960,progress).joinToString("\n"){it.text})
                                }finally{lifecycle.release()}
                            } finally {bitmap.recycle()}
                        }
                    }
                }
            }
            val registry=ModelRegistry.getInstance(app)
            val recognition=inventory.inventory.registry.models(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION)
                .filter{inventory.inventory.ready(it)&&it.runtimeAvailable}
            for(model in registry.registeredModels.value.filter {it.isValid}) {
                val digest=model.digest?.hex ?: continue
                val languages=recognition.filter{inventory.speechBindings[it.id]?.installedId==model.id}
                    .flatMap{it.languages}.toSet()
                if(languages.isEmpty())continue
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
                            val lifecycle=EngineLifecycle<Unit,SttEngine>({
                                val engine:SttEngine=if(whisper)WhisperEngine() else VoskEngine()
                                try{
                                    engine.initialize(path,SttConfig.forBatch().copy(language=LanguageConfig.Specific(request.source),modelSha256=digest,numThreads=2)).getOrThrow()
                                    engine
                                }catch(failure:Throwable){withContext(NonCancellable){engine.release()};throw failure}
                            },{(it as? CancellableSttEngine)?.cancel()},{it.release()})
                            try{
                                OfflineTaskArtifact(lifecycle.use(Unit){it.transcribeBatch(samples,16000,null).getOrThrow().fullText})
                            }finally{lifecycle.release()}
                        }
                    }
                }
            }
            val speech=LocalSpeechModels(File(app.filesDir,"speech-models"))
            val runtime=SpeechRuntime()
            for(model in speech.inspect().models) {
                if(recognition.none{inventory.speechBindings[it.id]?.installedId==model.id})continue
                if(!SpeechAbiPolicy.supports(model.profile,Build.SUPPORTED_ABIS.firstOrNull(),Process.is64Bit()))continue
                if(!runtime.availability(model.profile.backend).available)continue
                providers+=native("asr:${model.id}",model.profile.id,OfflineNativeOperations.recognition("asr",model.profile.capabilities.sourceLanguages,"audio/wav")) { request ->
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Offline speech recognition").use {
                            val samples=readSpeech(app,requireNotNull(request.input))
                            val lifecycle=EngineLifecycle<Unit,SpeechSession>({runtime.open(model.root,SpeechOptions(sourceLanguage=request.source))},{},{it.close()})
                            val final=linkedMapOf<Long,String>()
                            val ledger=FinalContentLedger(20000)
                            suspend fun collect(update:SpeechUpdate){
                                update.transcripts.filter{it.isFinal}.forEach{transcript->
                                    TaskService.recognize(ledger,LanguageContent(transcript.utteranceId.toString(),transcript.text,
                                        request.source,ContentOrigin.AUDIO_FILE)){final[transcript.utteranceId]=it.text}
                                }
                            }
                            try {
                                lifecycle.use(Unit){session->
                                var offset=0
                                while(offset<samples.size) {
                                    currentCoroutineContext().ensureActive()
                                    val end=minOf(offset+16000,samples.size)
                                    collect(session.accept(samples.copyOfRange(offset,end),offset.toLong()))
                                    offset=end
                                }
                                collect(session.finish())
                                OfflineTaskArtifact(final.values.joinToString("\n"))
                                }
                            } finally {lifecycle.release()}
                        }
                    }
                }
            }
            for(family in LocalVoiceFamilies.providers) {
                val choice=VoiceChoice(backend="supertonic",family=family.id,voice=VoiceSettings.familyVoice(app,family.id),rate=1f)
                if(!inventory.voiceReady(family.id,choice.voice))continue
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
