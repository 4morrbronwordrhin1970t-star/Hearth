package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.registry.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class SharedCoreTest {
    @Test fun sameLanguageDoesNotInvokeEngine()=runBlocking {
        val input=LanguageContent("1","你好","zh",ContentOrigin.IMAGE,startMs=1,endMs=2)
        assertEquals(input,TaskService.translate(input,"zh","test"){_,_,_->error("called adapter")})
        val output=TaskService.translate(input,"en","test"){_,_,_->"hello"}
        assertEquals(input.copy(text="hello",language="en"),output)
    }
    @Test fun finalizedRecognitionEmitsOnce()=runBlocking {
        val ledger=FinalContentLedger()
        val input=LanguageContent("1","hello","en",ContentOrigin.MICROPHONE)
        val output=mutableListOf<LanguageContent>()
        repeat(2){TaskService.recognize(ledger,input){output+=it}}
        assertEquals(listOf(input),output)
        assertTrue(runCatching{ledger.accept(input.copy(text="different"))}.isFailure)
    }
    @Test fun invalidImageNeverInvokesNativeAdapter()=runBlocking {
        assertTrue(runCatching{
            TaskService.recognizeImage(IntArray(3),2,2){error("called adapter")}
        }.exceptionOrNull() is IllegalArgumentException)
    }
    @Test fun languageDiscoveryDoesNotDependOnWeights() {
        val descriptor=ModelDescriptor("ocr","reader",ModelCapability.TEXT_RECOGNITION,setOf("zh"),"ocr",setOf("weights"))
        val registry=CapabilityRegistry(listOf(descriptor))
        assertEquals(setOf("zh"),registry.languages(ModelCapability.TEXT_RECOGNITION))
        assertEquals(descriptor,registry.modelRegistry.find(ModelCapability.TEXT_RECOGNITION,"ocr"))
        assertThrows(IllegalArgumentException::class.java){ModelRegistry(listOf(descriptor,descriptor))}
    }
    @Test fun downloadPreflightAndDeduplication() {
        val transfer=ResourceTransfer("weights",100,200)
        val batch=ResourceCoordinator.plan(listOf(transfer,transfer),emptySet(),emptySet(),emptyMap())
        val submitted=mutableListOf<ResourceTransfer>()
        assertThrows(IllegalStateException::class.java){ResourceCoordinator.enqueue(batch,false,0){submitted+=it}}
        assertTrue(submitted.isEmpty())
        ResourceCoordinator.enqueue(batch,false,Long.MAX_VALUE){submitted+=it}
        assertEquals(listOf(transfer),submitted)
    }
    @Test fun ownerReusesAndReplacesResources()=runBlocking {
        val opened=mutableListOf<String>();val closed=mutableListOf<String>()
        val owner=EngineLifecycle<String,String>({opened+=it;it},{},{closed+=it})
        assertEquals("a",owner.use("a"){it})
        assertEquals("a",owner.use("a"){it})
        assertEquals("b",owner.use("b"){it})
        owner.release();owner.release()
        assertEquals(listOf("a","b"),opened)
        assertEquals(opened,closed)
    }
    @Test fun queueLimitsAdmissionAndSerializesExecution()=runBlocking {
        val queue=TaskQueue(2);val order=mutableListOf<Int>();val gate=CompletableDeferred<Unit>()
        val first=queue.create(this){order+=1;gate.await();order+=2}
        val second=queue.create(this){order+=3}
        assertThrows(IllegalStateException::class.java){queue.create(this){}}
        first.start();yield();second.start();yield()
        assertEquals(listOf(1),order)
        gate.complete(Unit);joinAll(first,second)
        assertEquals(listOf(1,2,3),order)
    }

    @Test fun allLanguageWorkflowsUseOneOrderedTaskPlan()=runBlocking {
        val steps=mutableListOf<String>()
        val input=LanguageContent("region-1","hello","en",ContentOrigin.IMAGE,
            region=com.sal7one.hearth.core.vision.OcrRect(1,2,3,4))
        val result=TaskService.execute<String>(
            acquire={steps+="recognize";input},recognition=true,target="la",
            translation={content,target->steps+="translate";content.translated("salve",target)},
            speech={content->steps+="speak:${content.language}:${content.text}";"audio"},
            stage={steps+=it.name}
        )
        assertEquals(listOf("RECOGNITION","recognize","TRANSLATION","translate","SPEECH_OUTPUT","speak:la:salve"),steps)
        assertEquals(input.region,result.text.region)
        assertEquals(input.id,result.text.id)
        assertEquals("audio",result.audio)
    }
    @Test fun failedTranslationNeverReachesVoice()=runBlocking {
        var spoken=false
        val result=runCatching{TaskService.execute<Unit>(
            acquire={LanguageContent("1","hello","en",ContentOrigin.TYPED)},target="la",
            translation={_,_->error("model failed")},speech={spoken=true}
        )}
        assertEquals("model failed",result.exceptionOrNull()?.message)
        assertFalse(spoken)
    }
    @Test fun noOpTranslationPreservesContentAndSkipsAdapter()=runBlocking {
        val input=LanguageContent("1","hello","en",ContentOrigin.TYPED)
        val result=TaskService.execute<Unit>(acquire={input},target="en",translation={_,_->error("called adapter")})
        assertEquals(input,result.translation)
    }
    @Test fun pipelineCompositionRunsTheSameTaskAndPreservesFinalIdentity()=runBlocking {
        val calls=mutableListOf<String>()
        val engines=object:com.sal7one.hearth.core.PipelineEngines {
            override fun capabilities()=listOf(
                com.sal7one.hearth.core.EngineDescriptor("speech","Speech",com.sal7one.hearth.core.PipelineStage.STT,com.sal7one.hearth.core.EngineKind.LOCAL),
                com.sal7one.hearth.core.EngineDescriptor("mt","Translation",com.sal7one.hearth.core.PipelineStage.TRANSLATION,com.sal7one.hearth.core.EngineKind.LOCAL),
                com.sal7one.hearth.core.EngineDescriptor("voice","Voice",com.sal7one.hearth.core.PipelineStage.TTS,com.sal7one.hearth.core.EngineKind.LOCAL))
            override suspend fun recognize(input:com.sal7one.hearth.core.PipelineInput,selection:com.sal7one.hearth.core.EngineSelection,sourceLanguage:String,emit:suspend(com.sal7one.hearth.core.SpeechSegment)->Unit){
                emit(com.sal7one.hearth.core.SpeechSegment("one","hel",false,language="en"))
                repeat(2){emit(com.sal7one.hearth.core.SpeechSegment("one","hello",true,language="en"))}
            }
            override suspend fun translate(text:String,selection:com.sal7one.hearth.core.EngineSelection,sourceLanguage:String,targetLanguage:String):String {
                calls+="translate:$text";return "salve"
            }
            override suspend fun synthesize(text:String,selection:com.sal7one.hearth.core.EngineSelection,language:String,voiceId:String):com.sal7one.hearth.core.GeneratedAudio{
                calls+="speak:$language:$text";return com.sal7one.hearth.core.GeneratedAudio("out.wav")
            }
        }
        val config=com.sal7one.hearth.core.PipelineConfig(speech=com.sal7one.hearth.core.EngineSelection("speech"),
            translation=com.sal7one.hearth.core.EngineSelection("mt"),voice=com.sal7one.hearth.core.EngineSelection("voice"),sourceLanguage="en",targetLanguage="la")
        val pipeline=com.sal7one.hearth.core.HearthPipeline(engines,this)
        val job=pipeline.start(com.sal7one.hearth.core.PipelineRequest(com.sal7one.hearth.core.PipelineInput.AudioFile("a.wav"),config))
        val result=job.state.first{it.terminal}
        assertEquals(com.sal7one.hearth.core.PipelineStatus.COMPLETED,result.status)
        assertEquals("hello",result.transcript)
        assertEquals("salve",result.translatedText)
        assertEquals(listOf("translate:hello","speak:la:salve"),calls)
    }

    @Test fun orderedAndLatestTaskAdmission()=runBlocking {
        val ordered=TaskInbox.ordered<Int>(2)
        assertTrue(ordered.offer(1));assertTrue(ordered.offer(2));assertFalse(ordered.offer(3))
        ordered.finish()
        val seen=mutableListOf<Int>()
        for(value in ordered)seen+=value
        assertEquals(listOf(1,2),seen)
        val latest=TaskInbox.latest<Int>()
        assertTrue(latest.offer(1));assertTrue(latest.offer(2));latest.finish()
        val current=mutableListOf<Int>()
        for(value in latest)current+=value
        assertEquals(listOf(2),current)
    }
    @Test fun clearRetainsNoObsoletePendingTasks()=runBlocking {
        val queue=TaskInbox.ordered<Int>(2)
        queue.offer(1);queue.offer(2);queue.clear();assertTrue(queue.offer(3));queue.finish()
        val seen=mutableListOf<Int>();for(value in queue)seen+=value
        assertEquals(listOf(3),seen)
    }
    @Test fun liveAdmissionRejectsExcessJobs()=runBlocking {
        val queue=TaskQueue(1)
        val first=checkNotNull(queue.tryCreate(this){})
        assertNull(queue.tryCreate(this){})
        first.start();first.join()
        checkNotNull(queue.tryCreate(this){}).apply{start();join()};Unit
    }

    @Test fun explicitCapabilityChoiceNeverFallsBack(){
        val kind=ModelCapability.SPEECH_RECOGNITION
        val imported=ModelDescriptor("imported","Imported speech",kind,setOf("en"),"asr",emptySet())
        val download=ModelDescriptor("download","Publisher model",kind,setOf("en"),"asr",setOf("weights"))
        val other=ModelDescriptor("other","Other language",kind,setOf("fr"),"asr",emptySet())
        val router=com.sal7one.hearth.core.routing.CapabilityRouter(
            ResourceInventory(CapabilityRegistry(listOf(imported,download,other)),setOf(kind to imported.id,kind to other.id),emptyMap()))
        assertEquals(imported,router.resolve(kind,"en"))
        assertEquals(imported,router.resolve(kind,"en","imported"))
        assertNull(router.resolve(kind,"en","download"))
        assertNull(router.resolve(kind,"en","other"))
        assertEquals(setOf("imported","download"),router.candidates(kind,"en").map{it.id}.toSet())
    }
}
