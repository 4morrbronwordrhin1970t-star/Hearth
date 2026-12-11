package com.sal7one.hearth.desktop.features.files

import com.sal7one.hearth.desktop.features.workspace.DesktopWorkspaceController
import com.sal7one.hearth.desktop.features.reading.decodeReadingImage
import com.sal7one.hearth.desktop.resources.DesktopModelController
import com.sal7one.hearth.desktop.resources.DesktopBundledModels

import com.sal7one.hearth.desktop.*

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.tasks.TaskService
import com.sal7one.hearth.core.engines.EngineLifecycle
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
            val resources=models.languageResources(preferred,controller.capabilities)
            val graph=OfflineTranslationRoutes.Graph(resources.installed)
            if(graph.directions().isNotEmpty())result+=native("translation:auto","Automatic offline translation",
                OfflineNativeOperations.translation(graph.languages,graph.languages),{_,from,to->from!=to && graph.find(from,to)!=null}){request->
                val config=requireNotNull(resources.translation(PipelineConfig(sourceLanguage=request.source,targetLanguage=request.target)))
                OfflineTaskArtifact(execute(controller.pipeline,PipelineInput.Text(request.text),config).translatedText)
            }
            val selected=translators.firstOrNull {it.second.modelId==preferred.translation?.modelId} ?: translators.firstOrNull()
            if(selected!=null) {
                val candidates=resources.installedSelections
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
                val languages=if(card.engineId=="whisper-local" && "multilingual" in card.languages) com.sal7one.hearth.desktop.data.desktopWhisperLanguageCodes else card.languages.filter {it !in setOf("auto","multilingual","und","mul")}.toSet()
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
                            val image=decodeReadingImage(requireNotNull(request.input))
                            try {
                                val owner=currentCoroutineContext()
                                val lifecycle=EngineLifecycle<Unit,DesktopMangaOcr>({DesktopMangaOcr(Path.of(selection.modelPath),card.id)},
                                    DesktopMangaOcr::cancel,{it.close()})
                                try{
                                    val pixels=image.getRGB(0,0,image.width,image.height,null,0,image.width)
                                    OfflineTaskArtifact(TaskService.recognizeImage(pixels,image.width,image.height){
                                        lifecycle.use(Unit){engine->engine.recognize(pixels,image.width,image.height,object:PageOcrProgress{
                                            override fun isCurrent():Boolean {owner.ensureActive();return true}
                                        })}
                                    }.joinToString("\n"){it.text})
                                }finally{lifecycle.release()}
                            } finally {image.flush()}
                        }
                    }
                }
            }
            result + DesktopBundledModels.providers(models.library.directory)
        }
    /** The normal workspace imports use the same verified provider and task plan as file tasks.
     * Return null only for missing capabilities; real provider/recognition failures remain errors.
     */
    suspend fun recognizeFile(controller:DesktopWorkspaceController,models:DesktopModelController,
        input:Path,kind:String,language:String,preferred:String?):String? {
        require(kind in setOf("asr","ocr"))
        val config=controller.config.value
        val resources=models.languageResources(config,controller.capabilities)
        val capability=if(kind=="asr")com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION
            else com.sal7one.hearth.core.registry.ModelCapability.TEXT_RECOGNITION
        val available=installed(controller,models)
        val router=com.sal7one.hearth.core.routing.CapabilityRouter(resources.inventory)
        fun key(id:String)=if(id=="tesseract")"bundled:tesseract" else "native:$kind:$id"
        val candidates=router.installed(capability,language).filter{model->
            available.any{it.key==key(model.id) && it.descriptor.operations.any{op->op.kind==kind && it.supports(op,language,"")}}
        }
        val selected=if(preferred!=null)candidates.firstOrNull{it.id==preferred}
            else candidates.minWithOrNull(compareBy<com.sal7one.hearth.core.registry.ModelDescriptor>{it.id!=config.speech?.modelId}
                .thenBy{it.provenance.pins.sumOf{pin->pin.bytes}}.thenBy{it.id})
        if(selected==null)return null
        return OfflineTaskService<Path>().recognizeFile(input,kind,language,key(selected.id),available)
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
