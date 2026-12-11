package com.sal7one.hearth.desktop

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.workspace.WorkspaceDirection
import com.sal7one.hearth.core.workspace.WorkspaceTask
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind
import com.sal7one.hearth.desktop.features.workspace.DesktopWorkspaceController
import com.sal7one.hearth.desktop.runtime.DesktopPcmCapture
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlin.test.*
import java.nio.file.Files

/** The production desktop controller with its production core pipeline. Only hardware/engine I/O is substituted. */
class DesktopProductArchitectureTest {
    @Test fun bothPanelsAndContinuousModesExecuteTheSamePipeline()=runBlocking {
        val root=Files.createTempDirectory("hearth-desktop-contract")
        val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
        val calls=java.util.Collections.synchronizedList(mutableListOf<String>())
        val engines=object:PipelineEngines{
            override fun capabilities()=listOf(
                EngineDescriptor("asr","ASR",PipelineStage.STT,EngineKind.LOCAL),
                EngineDescriptor("mt","MT",PipelineStage.TRANSLATION,EngineKind.LOCAL),
                EngineDescriptor("tts","TTS",PipelineStage.TTS,EngineKind.LOCAL))
            override suspend fun recognize(input:PipelineInput,selection:EngineSelection,sourceLanguage:String,emit:suspend (SpeechSegment)->Unit){
                assertIs<PipelineInput.AudioStream>(input)
                calls+="asr:$sourceLanguage"
                input.frames.collect{}
                emit(SpeechSegment("segment","original",true,language=sourceLanguage))
            }
            override suspend fun translate(text:String,selection:EngineSelection,sourceLanguage:String,targetLanguage:String):String{
                calls+="mt:$sourceLanguage->$targetLanguage";return "translated"
            }
            override suspend fun synthesize(text:String,selection:EngineSelection,language:String,voiceId:String):GeneratedAudio{
                calls+="tts:$language";return GeneratedAudio(root.resolve("audio.wav").toString(),text=text)
            }
        }
        val pipeline=HearthPipeline(engines,scope)
        val base=PipelineConfig(translation=EngineSelection("mt"),speech=EngineSelection("asr"),voice=EngineSelection("tts"))
        val config=MutableStateFlow(base)
        val capture=object:DesktopPcmCapture{
            override fun start()=flowOf(PcmFrame(byteArrayOf(0,0)))
            override suspend fun finish(){}
            override fun cancel(){}
        }
        val controller=DesktopWorkspaceController(pipeline,config,root,scope,
            persist={config.value=it},putSecret={_,_->},removeSecret={},exportSetup={},importSetup={},
            captureFactory={_,_->capture})
        suspend fun finished():PipelineSnapshot=withTimeout(5000){
            controller.state.first{it.snapshot?.terminal==true && !it.active}.snapshot!!
        }
        try{
            for(side in 0..1){
                val direction=WorkspaceDirection("en","ar",side)
                val task=WorkspaceTask(side.toLong(),direction,WorkspaceTaskKind.TRANSLATION)
                controller.start(WorkspaceInput.TEXT,"original","",null,includeVoice=false,
                    overrideConfig=base.copy(sourceLanguage=direction.source,targetLanguage=direction.target),task=task)
                assertEquals("translated",finished().translatedText)
                assertEquals(task,controller.state.value.workspaceTask)
            }
            val direction=WorkspaceDirection("en","ar",1)
            val task=WorkspaceTask(3,direction,WorkspaceTaskKind.RECOGNITION)
            controller.start(WorkspaceInput.MICROPHONE,"","",null,overrideConfig=base.copy(
                translation=null,voice=null,sourceLanguage="ar",targetLanguage="ar"),task=task)
            assertEquals("original",finished().transcript)
            assertEquals(task,controller.state.value.workspaceTask)
            controller.start(WorkspaceInput.SYSTEM_AUDIO,"","",null,overrideConfig=base.copy(
                sourceLanguage="en",targetLanguage="ar"))
            val captions=finished()
            assertEquals("original",captions.transcript)
            assertEquals("translated",captions.translatedText)
            assertEquals("translated",captions.audio.single().text)
            assertEquals(listOf("mt:en->ar","mt:ar->en","asr:ar","asr:en","mt:en->ar","tts:ar"),calls)
        }finally{controller.close();scope.cancel();root.toFile().deleteRecursively()}
        Unit
    }
}
