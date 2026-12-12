package com.sal7one.hearth.desktop

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.UnderstandingOutput
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.desktop.data.*
import com.sal7one.hearth.desktop.runtime.DesktopEngines
import com.sal7one.hearth.desktop.features.workspace.*
import com.sal7one.hearth.desktop.resources.DesktopModelController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.nio.file.*

fun main()=runBlocking{
    val root=Files.createTempDirectory("hearth-document-understanding-")
    try{
        val pin=UnderstandingResource
        val library=DesktopModelLibrary(root)
        val card=library.find(pin.id)
        check(card.stage==null && card.engineId==pin.adapter && card.artifacts.single().sha256==pin.sha256)
        val unavailable=DesktopCapabilityInventory.build(library.catalog,emptyMap(),emptyList())
        check(unavailable.registry.find(ModelCapability.TRANSLATION,pin.id)==null)
        val subject=WorkspaceSubject(LanguageContent("explain","The children are running.","en",ContentOrigin.TYPED),"zh")
        check(WorkspaceResourcePlan(unavailable,subject).availability(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING).status==WorkspaceResourceStatus.UNAVAILABLE)
        val readyRuntime=DesktopCapabilityInventory.build(library.catalog,emptyMap(),emptyList(),understandingRuntimeAvailable=true)
        check(WorkspaceResourcePlan(readyRuntime,subject).availability(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING).assetIds==setOf(pin.id))
        val proof=EngineSelection(pin.adapter,pin.id,root.resolve("qwen.gguf").toString(),options=mapOf("sha256" to pin.sha256))
        val withModel=DesktopCapabilityInventory.build(library.catalog,mapOf(pin.id to proof),emptyList(),understandingRuntimeAvailable=true)
        check(WorkspaceResourcePlan(withModel,subject).installedUnderstanding==setOf(pin.id))
        check(withModel.registry.find(ModelCapability.TRANSLATION,pin.id)==null)
        check(UnderstandingOutput.parse("""{"meaning":"孩子們正在跑。","grammar":"進行式","tone":"","alternative":""}""",pin.label).meaning=="孩子們正在跑。")
        for(raw in listOf("""{"meaning":true}""","""{"meaning":""}""","[]","invalid"))check(runCatching{UnderstandingOutput.parse(raw,pin.label)}.isFailure)
        DesktopEngines(CredentialResolver{error("No credentials")},root).use{engines->
            val failure=runCatching{engines.translate("test",proof,"en","zh")}.exceptionOrNull()
            check(failure is IllegalArgumentException && failure.message?.contains("Understanding models")==true)
        }
        val ordinary="Translate the source."
        check(HyMt2DocumentPrompt.create("source","Chinese",TranslationContext(),ordinary)==ordinary)
        val nativeBudget=HyMt2DocumentPrompt.budgetFailure(RuntimeException("Caption exceeds the local translation context (2048 tokens)"))
        check(nativeBudget is DocumentTokenBudgetExceeded)
        check(HyMt2DocumentPrompt.budgetFailure(RuntimeException("broken model")) !is DocumentTokenBudgetExceeded)
        val input=LanguageContent("document","  First paragraph.\r\n\r\nSecond paragraph.  ","en",ContentOrigin.TYPED)
        val options=DocumentTranslationOptions.parse(TranslationStyle.FORMAL,"paragraph=段落")
        val seen=mutableListOf<TranslationContext>()
        val engine=EngineDescriptor("llama-translation-local","fixture",PipelineStage.TRANSLATION,EngineKind.LOCAL,setOf("en","zh"))
        val route=EngineSelection(engine.id,"fixture-hy",options=mapOf("family" to "hy-mt2"))
        val fixture=object:PipelineEngines{
            override fun capabilities()=listOf(engine)
            override suspend fun recognize(input:PipelineInput,selection:EngineSelection,sourceLanguage:String,emit:suspend (SpeechSegment)->Unit){error("Unexpected recognition")}
            override suspend fun translate(text:String,selection:EngineSelection,sourceLanguage:String,targetLanguage:String):String=error("Legacy translation route called")
            override suspend fun synthesize(text:String,selection:EngineSelection,language:String,voiceId:String):GeneratedAudio=error("Unexpected voice")
            override suspend fun translateDocument(input:LanguageContent,selection:EngineSelection,target:String,options:DocumentTranslationOptions):LanguageContent{
                check(selection.modelId=="fixture-hy")
                return DocumentTranslation.translate(input,target,style=options.style,terminology=options.terminology){part,context->
                    seen+=context
                    if(part.startsWith("First"))"第一段。" else "第二段。"
                }
            }
        }
        val config=PipelineConfig(translation=route,sourceLanguage="en",targetLanguage="zh")
        val controller=DesktopWorkspaceController(HearthPipeline(fixture,this),MutableStateFlow(config),root,this,
            persist={},putSecret={_,_->},removeSecret={},exportSetup={},importSetup={})
        try{
            controller.bindContent(input,"zh")
            controller.start(WorkspaceInput.TEXT,input.text,"",null,false,config,WorkspaceTask(1,WorkspaceDirection("en","zh",0),WorkspaceTaskKind.TRANSLATION),input,options)
            val final=withTimeout(5000){controller.languageState.first{it[WorkspaceTaskKind.TRANSLATION]?.phase in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.FAILED)}}
            check(final.translation?.text=="  第一段。\r\n\r\n第二段。  "){final.toString()}
            check(seen.size==2 && seen.last().previousSource=="First paragraph." && seen.last().previousTranslation=="第一段。")
            check(seen.all{it.style==TranslationStyle.FORMAL && it.terminology==mapOf("paragraph" to "段落")})
            val prompt=HyMt2DocumentPrompt.create("Second paragraph.","Chinese",seen.last(),ordinary)
            check("Previous source: First paragraph." in prompt && "paragraph = 段落" in prompt && "formal" in prompt)
            println("Actual desktop controller/pipeline: document options, whitespace, prior context and identity PASS")
        }finally{controller.close()}
        println("Understanding capability isolation, real pin registration, absent runtime and strict JSON contract PASS (no model inference claimed)")
    }finally{root.toFile().deleteRecursively()}
}
