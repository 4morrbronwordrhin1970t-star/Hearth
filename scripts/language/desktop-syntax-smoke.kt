package com.sal7one.hearth.desktop

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.registry.SyntaxResourceCatalog
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.WorkspaceSubject
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind
import com.sal7one.hearth.core.workspace.WorkspacePhase
import com.sal7one.hearth.desktop.data.*
import com.sal7one.hearth.desktop.features.workspace.*
import com.sal7one.hearth.desktop.resources.DesktopModelController
import com.sal7one.common_jni.syntax.DesktopUdpipe
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.nio.file.*

fun main(args:Array<String>)=runBlocking {
    val cached=Path.of(args.single())
    val root=Files.createTempDirectory("hearth-desktop-syntax-")
    try{
        check(DesktopUdpipe.available)
        val library=DesktopModelLibrary(root)
        val samples=mapOf(
            "en" to ("The children are running." to "run"),
            "zh" to ("我們正在學習中文。" to "學習"),
            "es" to ("Los niños están corriendo." to "correr"),
            "fr" to ("Les chevaux courent." to "cheval"),
            "it" to ("I bambini stanno correndo." to "correre"),
            "pt" to ("As crianças correm." to "criança"),
            "de" to ("Die Kinder laufen." to "Kind"),
            "ro" to ("Copiii aleargă." to "copil"),
            "ca" to ("Els nens corren." to "córrer"),
            "la" to ("Amamus linguam Latinam." to "amo"))
        val pipeline=object:PipelineService{
            override fun capabilities()=emptyList<EngineDescriptor>()
            override fun start(request:PipelineRequest):PipelineSession=error("Syntax must never launch translation")
        }
        val config=PipelineConfig(sourceLanguage="en",targetLanguage="zh")
        val controller=DesktopWorkspaceController(pipeline,MutableStateFlow(config),root,this,
            persist={},putSecret={_,_->},removeSecret={},exportSetup={},importSetup={})
        val models=DesktopModelController(library,this,{error(it)})
        val tasks=DesktopWorkspaceTasks(controller,models)
        try{
            for(pack in SyntaxResourceCatalog.packs){
                val (text,lemma)=samples.getValue(pack.language)
                val input=LanguageContent("syntax-"+pack.language,text,pack.language,ContentOrigin.TYPED)
                controller.bindContent(input,"zh")
                var resources=models.languageResources(config,controller.capabilities)
                tasks.updateLanguageResources(input,"zh",resources.inventory)
                tasks.requestLanguageOperation(input,"zh",WorkspaceTaskKind.TEXT_ANALYSIS,resources.inventory)
                check(controller.languageState.value[WorkspaceTaskKind.TEXT_ANALYSIS]?.phase==WorkspacePhase.NEEDS_RESOURCES)
                val folder=root.resolve("models").resolve(pack.id)
                Files.createDirectories(folder)
                val path=folder.resolve(pack.sha256+".udpipe")
                Files.copy(cached.resolve(pack.filename),path)
                check(runCatching{library.download(pack.id)}.isFailure){"License bypass"}
                // A disposable test profile simulates the explicit confirmation.
                library.downloads.acceptSyntaxLicense(pack.id)
                library.download(pack.id)
                check(pack.id in DesktopDownloadStore(root).state.value.acceptedSyntaxLicenses)
                resources=models.languageResources(config,controller.capabilities)
                tasks.updateLanguageResources(input,"zh",resources.inventory)
                val result=withTimeout(20000){controller.languageState.first{it[WorkspaceTaskKind.TEXT_ANALYSIS]?.phase in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.FAILED)}}
                val stage=checkNotNull(result[WorkspaceTaskKind.TEXT_ANALYSIS])
                check(stage.phase==WorkspacePhase.COMPLETE){stage.error.orEmpty()}
                val syntax=checkNotNull(stage.result?.syntax)
                check(syntax.sentences.flatMap{it.words}.any{it.lemma==lemma}){pack.language+": "+syntax}
                check(syntax.sentences.all{it.words.count{w->w.head==0}==1})
                check(result.translation==null)
                println(pack.language+" actual controller inference: "+syntax.sentences.flatMap{it.words}.joinToString(" "){it.form+"/"+it.lemma+"/"+it.relation})
                if(pack.language=="en"){
                    java.io.RandomAccessFile(path.toFile(),"rw").use{it.seek(0);it.writeByte(0)}
                    check(runCatching{DesktopUdpipe.analyze(pack,path,input)}.isFailure)
                    println("Modified native model rejected")
                }
                Files.delete(path)
            }
        }finally{controller.close();models.close()}
        println("10 real models, license gate, durable receipt, shared task resumption, dependency validation: PASS")
    }finally{root.toFile().deleteRecursively()}
}
