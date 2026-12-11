package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.hearth.core.modules.*
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.routing.CapabilityRouter
import com.sal7one.hearth.core.routing.TranslationLanguagePlan
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.vision.OcrRect
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Executable contract of the two-panel product, using the same core services as both clients.
 * Native adapters are deterministic test ports, not substitute implementations of task policy. */
class WorkspaceArchitectureAcceptanceTest {
    @Test fun everyCaptureOriginReturnsToItsOwnPanelAndUsesItsLanguage()=runBlocking {
        val origins=listOf(ContentOrigin.MICROPHONE,ContentOrigin.CAMERA,ContentOrigin.IMAGE,
            ContentOrigin.AUDIO_FILE,ContentOrigin.FILE)
        for(side in 0..1)for(origin in origins){
            val before=WorkspaceInput()
            val direction=WorkspaceDirection("en","ar",side)
            val capture=WorkspaceTask(before.revision,direction,WorkspaceTaskKind.RECOGNITION)
            val result=TaskService.execute<Unit>(recognition=true,acquire={
                LanguageContent("capture","original",direction.source,origin)
            })
            val accepted=requireNotNull(capture.acceptInput(before,"en","ar",result.original))
            assertEquals(side,accepted.activeSide)
            assertEquals("original",accepted.text)
            assertEquals(result.original,accepted.content(direction.source))
            assertEquals(origin,accepted.swapPanels().content(direction.source).origin)
            assertEquals(ContentOrigin.TYPED,accepted.edit(side,"new").content(direction.source).origin)
            val calls=mutableListOf<Pair<String,String>>()
            val translation=TaskService.execute<Unit>(acquire={accepted.content(direction.source)},target=direction.target,
                translation={c,target->
                    calls+=c.language to target
                    c.translated("translated",target)
                })
            assertEquals(listOf(direction.source to direction.target),calls)
            assertEquals("original",accepted.value(side,translation.text.text))
            assertEquals("translated",accepted.value(1-side,translation.text.text))
        }
    }
    @Test fun staleCaptureCannotChangePanelOrLanguage(){
        val input=WorkspaceInput().edit(0,"initial")
        val task=WorkspaceTask(input.revision,WorkspaceDirection("en","ar",1),WorkspaceTaskKind.RECOGNITION)
        val result=LanguageContent("capture","new","ar",ContentOrigin.IMAGE)
        assertNull(task.acceptInput(input.edit(0,"changed"),"en","ar",result))
        assertNull(task.acceptInput(input,"en","fr",result))
        assertNull(task.acceptInput(input.swapPanels(),"ar","en",result))
        assertThrows(IllegalArgumentException::class.java){task.acceptInput(input,"en","ar",result.copy(language="en"))}
        assertThrows(IllegalArgumentException::class.java){task.acceptInput(input,"en","ar",result.copy(final=false))}
        assertThrows(IllegalArgumentException::class.java){task.acceptInput(input,"en","ar",result.copy(text="x".repeat(input.limit+1)))}
        assertEquals("initial",input.text)
    }
    @Test fun uninstalledLanguageIsDiscoverableAndSharedAssetIsAcquiredOnce(){
        val route=OfflineTranslationRoutes.Model("bilingual",setOf("en","ar"),setOf("en","ar"))
        val model=ModelDescriptor(route.id,"Bilingual",ModelCapability.TRANSLATION,route.sources+route.targets,"ct2",setOf("weights"),route)
        val inventory=ResourceInventory(CapabilityRegistry(listOf(model)),emptySet(),emptyMap())
        val plan=TranslationLanguagePlan.fromInventory(inventory){mapOf("weights" to 100L)}
        assertEquals(setOf("en","ar"),plan.languages)
        assertFalse(plan.canTranslate("en","ar"))
        val missing=plan.missing(listOf("en" to "ar","ar" to "en"))
        assertEquals(listOf("bilingual"),missing)
        val transfers=missing.flatMap{inventory.registry.find(ModelCapability.TRANSLATION,it)!!.assets}.map{ResourceTransfer(it,100,100)}
        val submitted=mutableListOf<String>()
        ResourceCoordinator.enqueue(ResourceCoordinator.plan(transfers,emptySet(),emptySet(),emptyMap()),false,Long.MAX_VALUE){submitted+=it.id}
        assertEquals(listOf("weights"),submitted)
        val installed=inventory.copy(installed=setOf(model.capability to model.id))
        assertEquals("bilingual",CapabilityRouter(installed).translationGraph().find("en","ar")!!.single().modelId)
        assertTrue(TranslationLanguagePlan.fromInventory(installed){emptyMap()}.missing(listOf("en" to "ar","ar" to "en")).isEmpty())
    }
    @Test fun fileRecognitionUsesExplicitProviderAndTaskService()=runBlocking {
        val calls=mutableListOf<String>();val disposed=mutableListOf<String>()
        fun binding(id:String,kind:String)=OfflineProviderBinding<String>(
            id,OfflineExtensionProtocol.Descriptor("hearth.native",id,listOf(
                OfflineNativeOperations.recognition(kind,setOf("ar"),if(kind=="ocr")"image/*" else "audio/wav"))),true
        ){_,request->
            assertEquals("ar",request.source);assertEquals("file",request.input)
            calls+=id;OfflineTaskArtifact("recognized"){disposed+=id}
        }
        val models=listOf(binding("other","asr"),binding("selected","asr"),binding("image","ocr"))
        val service=OfflineTaskService<String>()
        assertNull(service.recognizeFile("file","asr","ar","missing",models))
        assertTrue(calls.isEmpty())
        assertEquals("recognized",service.recognizeFile("file","asr","ar","selected",models))
        assertEquals("recognized",service.recognizeFile("file","ocr","ar","image",models))
        assertEquals(listOf("selected","image"),calls)
        assertEquals(calls,disposed)
    }
    @Test fun fileRecognitionTranslationAndSpeechShareOneTaskAndDisposeIntermediates()=runBlocking {
        val events=mutableListOf<String>()
        val file=File.createTempFile("hearth-contract-",".wav").apply{writeBytes(byteArrayOf(1,2))}
        try{
            val ocr=OfflineNativeOperations.recognition("ocr",setOf("en"),"image/*")
            val mt=OfflineNativeOperations.translation(setOf("en"),setOf("ar"))
            val tts=OfflineNativeOperations.speech(setOf("ar"))
            fun binding(id:String,op:OfflineExtensionProtocol.Operation,
                        run:suspend (OfflineTaskRequest<String>)->OfflineTaskOutput)=OfflineProviderBinding<String>(
                id,OfflineExtensionProtocol.Descriptor("hearth.native",id,listOf(op)),true){_,req->run(req)}
            val reader=binding("ocr",ocr){events+="ocr";OfflineTaskArtifact("original"){events+="release-ocr"}}
            val translator=binding("mt",mt){req->assertEquals("original",req.text);events+="mt";OfflineTaskArtifact("translated"){events+="release-mt"}}
            val voice=binding("tts",tts){req->assertEquals("translated",req.text);events+="tts";OfflineTaskArtifact("",file){events+="release-tts"}}
            OfflineTaskService<String>().run(listOf(
                OfflineTaskStep(reader,ocr,"en",""),OfflineTaskStep(translator,mt,"en","ar"),
                OfflineTaskStep(voice,tts,"","ar")),"image","",emptySet()).use{
                assertEquals("translated",it.text);assertEquals(file,it.artifact)
            }
            assertEquals(listOf("ocr","release-ocr","mt","release-mt","tts","release-tts"),events)
        }finally{file.delete()}
        Unit
    }
    @Test fun screenRegionTranslationKeepsGeometryAndUsesOneEngineOwner()=runBlocking {
        val region=OcrRect(12,18,100,24)
        val source=LanguageContent("region","original","en",ContentOrigin.SCREEN,region=region)
        val opened=mutableListOf<String>();val released=mutableListOf<String>()
        val route=OfflineTranslationRoutes.Graph(listOf(
            OfflineTranslationRoutes.Model("en-fr",setOf("en"),setOf("fr")),
            OfflineTranslationRoutes.Model("fr-ar",setOf("fr"),setOf("ar"))))
        val owner=EngineLifecycle<String,String>({opened+=it;it},{},{released+=it},Dispatchers.Unconfined)
        try {
            val out=TaskService.execute<Unit>(recognition=true,acquire={source},target="ar",
                translation={content,to->TaskService.translateRoute(content,to,route){step,leg->
                    owner.use(step.modelId){id->leg.translated(id,step.target)}
                }})
            assertEquals("fr-ar",out.text.text)
            assertEquals(region,out.text.region)
            assertEquals(source.id,out.text.id)
            assertEquals(listOf("en-fr","fr-ar"),opened)
            assertEquals(listOf("en-fr"),released)
        }finally{owner.release()}
        assertEquals(opened,released)
    }
}
