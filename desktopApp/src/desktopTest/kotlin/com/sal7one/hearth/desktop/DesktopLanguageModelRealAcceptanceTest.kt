package com.sal7one.hearth.desktop

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.desktop.data.*
import com.sal7one.hearth.desktop.features.workspace.*
import com.sal7one.hearth.desktop.resources.DesktopModelController
import com.sal7one.hearth.desktop.runtime.DesktopEngines
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.*

/** Owner-selected existing exact publisher files; the test never downloads or
 * substitutes a smaller model. Acceptance uses the production controller,
 * inventory, pipeline, engine lifecycle and native inference. */
class DesktopLanguageModelRealAcceptanceTest {
    @Test fun realPinnedTranslationAndUnderstanding()=runBlocking<Unit>{
        assumeTrue("Set HEARTH_LANGUAGE_REAL_SMOKE=1 and supply both pinned models",System.getenv("HEARTH_LANGUAGE_REAL_SMOKE")=="1")
        val native=Path.of(checkNotNull(System.getenv("HEARTH_LANGUAGE_NATIVE_DIR")))
        val hy=Path.of(checkNotNull(System.getenv("HEARTH_LANGUAGE_HY_MODEL")))
        val qwen=Path.of(checkNotNull(System.getenv("HEARTH_LANGUAGE_QWEN_MODEL")))
        System.setProperty("hearth.native.dir",native.toAbsolutePath().toString())
        val root=Files.createTempDirectory("hearth-real-language-")
        try{
            DesktopEngines(CredentialResolver{error("Offline acceptance must not request credentials")},root).use{engines->
                check(engines.understandingAvailable){"Updated native understanding runtime is required"}
                val capabilities=engines.capabilities()
                check(capabilities.any{it.id=="llama-translation-local" && it.available})
                val config=PipelineConfig(sourceLanguage="en",targetLanguage="zh")
                val library=DesktopModelLibrary(root)
                val controller=DesktopWorkspaceController(HearthPipeline(engines,this),MutableStateFlow(config),root,this,
                    persist={},putSecret={_,_->},removeSecret={},exportSetup={},importSetup={},capabilities=capabilities)
                val models=DesktopModelController(library,this,{controller.showError(it)},
                    understandingAvailable={engines.understandingAvailable},explainModel=engines::explain)
                try{
                    for((id,file) in listOf("hy-mt2-q4" to hy,UnderstandingResource.id to qwen)){
                        val artifact=library.find(id).artifacts.single()
                        check(Files.isRegularFile(file) && Files.size(file)==artifact.bytes){"Wrong pinned model file for $id"}
                        models.verify(id,file)
                        val verified=withTimeout(300_000){models.state.first{id in it.verifiedImports || id in it.issues}}
                        check(id in verified.verifiedImports){verified.issues[id].orEmpty()}
                    }
                    val resources=models.languageResources(config,capabilities)
                    check(resources.inventory.registry.find(ModelCapability.TRANSLATION,UnderstandingResource.id)==null)
                    val tasks=DesktopWorkspaceTasks(controller,models)
                    val document=LanguageContent("real-hy","  The museum opens at nine.\r\n\r\nIt closes at six.  ","en",ContentOrigin.TYPED)
                    val options=DocumentTranslationOptions.parse(TranslationStyle.FORMAL,"museum=博物馆")
                    check(tasks.translate(document,WorkspaceTask(1,WorkspaceDirection("en","zh",0),WorkspaceTaskKind.TRANSLATION),"hy-mt2-q4",options))
                    val translated=withTimeout(180_000){controller.languageState.first{it[WorkspaceTaskKind.TRANSLATION]?.phase in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.FAILED)}}
                    val output=checkNotNull(translated.translation){translated[WorkspaceTaskKind.TRANSLATION]?.error.orEmpty()}
                    check(output==document.translated(output.text,"zh"))
                    check(output.text.startsWith("  ") && output.text.endsWith("  ") && output.text.count{it=='\n'}==2 && "\r\n\r\n" in output.text)
                    val paragraphs=output.text.trim().split("\r\n\r\n")
                    check(paragraphs.size==2 && paragraphs.all{p->p.any{it in '\u4e00'..'\u9fff'}})
                    check("博物馆" in paragraphs.first() || "博物館" in paragraphs.first()){"Museum translation missing: "+paragraphs.first()}
                    println("REAL HY-MT2: "+output.text)
                    withTimeout(30_000){controller.state.first{!it.active}}
                    val subject=LanguageContent("real-qwen","The children are running.","en",ContentOrigin.TYPED)
                    check(tasks.translate(subject,WorkspaceTask(2,WorkspaceDirection("en","zh",0),WorkspaceTaskKind.TRANSLATION),"hy-mt2-q4"))
                    val sentence=withTimeout(180_000){controller.languageState.first{it[WorkspaceTaskKind.TRANSLATION]?.phase in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.FAILED)}}
                    val previous=checkNotNull(sentence.translation)
                    withTimeout(30_000){controller.state.first{!it.active}}
                    tasks.updateLanguageResources(subject,"zh",resources.inventory)
                    tasks.requestLanguageOperation(subject,"zh",WorkspaceTaskKind.LANGUAGE_UNDERSTANDING,resources.inventory)
                    val explained=withTimeout(180_000){controller.languageState.first{it[WorkspaceTaskKind.LANGUAGE_UNDERSTANDING]?.phase in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.FAILED)}}
                    val stage=checkNotNull(explained[WorkspaceTaskKind.LANGUAGE_UNDERSTANDING])
                    val explanation=checkNotNull(stage.result?.structuredExplanation){stage.error.orEmpty()}
                    check(explained.translation==previous)
                    check(explanation.source==UnderstandingResource.label && explanation.meaning.any{it in '\u4e00'..'\u9fff'})
                    check(explanation.grammar.isNotBlank())
                    println("REAL QWEN: "+explanation)
                }finally{controller.close();models.close()}
            }
        }finally{root.toFile().deleteRecursively()}
    }
}
