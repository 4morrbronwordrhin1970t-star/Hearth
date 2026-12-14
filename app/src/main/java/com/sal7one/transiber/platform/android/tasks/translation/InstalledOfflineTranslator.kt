package com.sal7one.transiber.platform.android.tasks.translation

import com.sal7one.transiber.platform.android.registry.TranslationModelRegistry


import android.content.Context
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.*
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Android adapter: discover installed model capabilities, without selecting or loading an engine. */
internal object InstalledTranslationModels {
    fun catalogModel(id: String): Routes.Model? = TranslationModelRegistry.find(id)?.route

    fun available(context: Context, preferred: String): List<Routes.Model> =
        TranslationModelRegistry.installed(context,preferred)

    fun open(context: Context, id: String, acceleration: TranslationAcceleration, dialect: String): CancellableTextTranslator {
        val registration = checkNotNull(TranslationModelRegistry.find(id)) { "Unknown translation model: $id" }
        check(registration.installed(context)) { "Install ${registration.label} before translation" }
        return registration.open(context,acceleration,dialect)
    }
}

/** One resident model at a time. The shared graph owns routing; platform adapters own native handles. */
internal class InstalledOfflineTranslator(
    private val models: List<Routes.Model>,
    private val resolvedPath:List<Routes.Step>?=null,
    private val documentMode:Boolean=false,
    private val documentOptions:com.sal7one.hearth.core.tasks.DocumentTranslationOptions=com.sal7one.hearth.core.tasks.DocumentTranslationOptions(),
    private val openModel: (String) -> CancellableTextTranslator,
) : ProgressTextTranslator {
    private val graph = Routes.Graph(models)
    private val owner=com.sal7one.hearth.core.engines.EngineLifecycle<String,CancellableTextTranslator>(
        {openModel(it)},CancellableTextTranslator::cancel,{it.close()})
    override val id = "installed-offline-models"
    override val executionInfo = "Installed offline models · automatic language routing"
    override val directions by lazy { graph.directions().map { TranslationDirection(it.source,it.target) }.toSet() }

    private val calls=Mutex()
    override suspend fun translate(text:String,direction:TranslationDirection):String =
        translateWithProgress(text,direction){_,_->}
    override suspend fun translateWithProgress(text:String,direction:TranslationDirection,progress:(Int,Int)->Unit):String = calls.withLock {
        val path=resolvedPath ?: checkNotNull(graph.find(direction.source,direction.target)){"No installed offline translation route"}
        com.sal7one.hearth.core.tasks.TaskService.translatePath(
            com.sal7one.hearth.core.tasks.LanguageContent("route",text,direction.source,com.sal7one.hearth.core.tasks.ContentOrigin.PROVIDER),
            direction.target,path){step,content->
            val input=content.text
            owner.use(step.modelId) { backend ->
                val leg=TranslationDirection(step.source,step.target)
                check(leg in backend.directions) {"${step.modelId} does not support ${step.source} → ${step.target}"}
                try {
                    val translated=if(documentMode)TextTranslationChunks.translateDocument(backend,input,leg,documentOptions){done,total->owner.checkActive();progress(done,total)}
                        else TextTranslationChunks.translate(backend,input,leg){done,total->owner.checkActive();progress(done,total)}
                    content.translated(translated,step.target)
                } catch(e: kotlinx.coroutines.CancellationException){throw e}
                catch(e: Exception){throw IllegalStateException("${step.modelId} · ${step.source} → ${step.target}: ${e.message ?: e}",e)}
                catch(e: LinkageError){throw IllegalStateException("${step.modelId} native runtime: ${e.message ?: e}",e)}
            }
        }.text
    }
    override fun cancel()=owner.cancel()
    override fun close()=kotlinx.coroutines.runBlocking{owner.release()}
}
