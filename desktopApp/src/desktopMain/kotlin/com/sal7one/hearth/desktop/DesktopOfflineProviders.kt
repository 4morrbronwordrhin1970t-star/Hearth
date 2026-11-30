package com.sal7one.hearth.desktop

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.modules.*
import com.sal7one.hearth.core.vision.PageOcrProgress
import com.sal7one.hearth.desktop.runtime.DesktopMangaOcr
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO

/** The batch workbench uses the existing pipeline queue and verified model library, not a second runtime. */
internal object DesktopOfflineProviders {
    private fun native(key:String,label:String,op:OfflineExtensionProtocol.Operation,
        accepts:(OfflineExtensionProtocol.Operation,String,String)->Boolean={_,_,_->true},
        run:suspend (OfflineTaskRequest<Path>)->OfflineTaskOutput) =
        OfflineProviderBinding<Path>("native:$key",OfflineExtensionProtocol.Descriptor("hearth.native",label,listOf(op)),
            true,accepts){_,request->run(request)}

    suspend fun installed(controller:DesktopWorkspaceController,models:DesktopModelController):List<OfflineProviderBinding<Path>> =
        withContext(Dispatchers.IO) {
            val result=mutableListOf<OfflineProviderBinding<Path>>()
            val capabilities=controller.capabilities.filter {it.available && it.kind==EngineKind.LOCAL}
            val verified=models.library.catalog.mapNotNull {card->models.verifiedSelection(card.id)?.let {card to it}}
            val preferred=controller.config.value
            val translators=verified.filter { (card,selection)->card.stage==PipelineStage.TRANSLATION &&
                capabilities.any {it.id==selection.engineId && it.stage==PipelineStage.TRANSLATION}}
            val selected=translators.firstOrNull {it.second.modelId==preferred.translation?.modelId} ?: translators.firstOrNull()
            if(selected!=null) {
                val config=models.routingConfig(PipelineConfig(translation=selected.second),capabilities)
                val candidates=config.translationCandidates.ifEmpty {listOf(selected.second)}
                for(candidate in candidates) {
                    val model=OfflineTranslationRoutes.model(candidate)
                    if(model.sources.isEmpty() || model.targets.isEmpty())continue
                    val card=translators.firstOrNull {it.second.modelId==candidate.modelId}?.first ?: continue
                    result+=native("translation:${model.id}",card.name,
                        OfflineNativeOperations.translation(model.sources,model.targets),{_,from,to->from!=to && to in model.outputs(from)}) {request->
                        val snapshot=execute(controller.pipeline,PipelineInput.Text(request.text),PipelineConfig(
                            translation=candidate,translationCandidates=listOf(candidate),sourceLanguage=request.source,targetLanguage=request.target))
                        OfflineTaskArtifact(snapshot.translatedText)
                    }
                }
            }
            for((card,selection) in verified) {
                val descriptor=capabilities.firstOrNull {it.id==selection.engineId && it.stage==card.stage}
                val languages=if(card.engineId=="whisper-local" && "multilingual" in card.languages) com.sal7one.hearth.desktop.ui.language.whisperLanguageCodes else card.languages.filter {it !in setOf("auto","multilingual","und","mul")}.toSet()
                    .ifEmpty {descriptor?.languages.orEmpty().filter {it !in setOf("auto","multilingual","und","mul")}.toSet()}
                if(languages.isEmpty())continue
                when {
                    card.stage==PipelineStage.STT && descriptor!=null -> result+=native("asr:${card.id}",card.name,
                        OfflineNativeOperations.recognition("asr",languages,"audio/*")) {request->
                        val snapshot=execute(controller.pipeline,PipelineInput.AudioFile(requireNotNull(request.input).toString()),
                            PipelineConfig(speech=selection,sourceLanguage=request.source,targetLanguage=request.source))
                        OfflineTaskArtifact(snapshot.transcript)
                    }
                    card.stage==PipelineStage.TTS && descriptor!=null -> result+=native("tts:${card.id}",card.name,
                        OfflineNativeOperations.speech(languages)) {request->
                        val snapshot=execute(controller.pipeline,PipelineInput.Text(request.text),
                            PipelineConfig(voice=selection,sourceLanguage=request.target,targetLanguage=request.target,
                                voiceId=preferred.voiceId.takeIf {preferred.voice?.modelId==selection.modelId}.orEmpty()))
                        val audio=snapshot.audio.single()
                        require(audio.mimeType=="audio/wav"){"The voice engine did not return WAV"}
                        val file=Files.createTempFile("hearth-offline-voice-",".wav").toFile()
                        try {
                            Files.copy(Path.of(audio.path),file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                            OfflineTaskArtifact("",file){file.delete()}
                        } catch(e:Throwable){file.delete();throw e}
                    }
                    card.engineId=="manga-page" && DesktopMangaOcr.runtimeIssue()==null -> result+=native("ocr:${card.id}",card.name,
                        OfflineNativeOperations.recognition("ocr",languages,"image/*")) {request->
                        withContext(Dispatchers.IO) {
                            val file=requireNotNull(request.input).toFile()
                            val image=ImageIO.createImageInputStream(file)?.use {input->
                                val reader=ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: error("Cannot decode image")
                                try {
                                    reader.input=input
                                    val scale=((maxOf(reader.getWidth(0),reader.getHeight(0)).toLong()+2047)/2048).toInt().coerceAtLeast(1)
                                    reader.read(0,reader.defaultReadParam.apply {setSourceSubsampling(scale,scale,0,0)})
                                } finally {reader.dispose()}
                            } ?: error("Cannot open image")
                            try {
                                val owner=currentCoroutineContext()
                                DesktopMangaOcr(Path.of(selection.modelPath),card.id).use {engine->
                                    OfflineTaskArtifact(engine.recognize(image.getRGB(0,0,image.width,image.height,null,0,image.width),
                                        image.width,image.height,object:PageOcrProgress{
                                            override fun isCurrent():Boolean {owner.ensureActive();return true}
                                        }).joinToString("\n"){it.text})
                                }
                            } finally {image.flush()}
                        }
                    }
                }
            }
            result + DesktopBundledModels.providers(models.library.directory)
        }
    private suspend fun execute(pipeline:PipelineService,input:PipelineInput,config:PipelineConfig):PipelineSnapshot {
        val session=pipeline.start(PipelineRequest(input,config))
        try {
            val result=session.state.first {it.terminal}
            check(result.status==PipelineStatus.COMPLETED){result.error ?: "Offline task failed: ${result.status}"}
            return result
        } finally {withContext(NonCancellable){if(!session.state.value.terminal)session.cancel()}}
    }
}
