package com.sal7one.transiber.translation

import android.content.Context
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.*
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Android adapter: discover installed model capabilities, without selecting or loading an engine. */
internal object InstalledTranslationModels {
    fun catalogModel(id: String): Routes.Model? {
        Ct2Catalog.find(id)?.let { return Routes.Model(it.id, it.sources, it.targets,it.directions.map{d->Routes.Direction(d.source,d.target)}.toSet()) }
        val gguf = TranslationCatalog.models.firstOrNull { it.id == id } ?: return null
        val pairs = gguf.directions.map { Routes.Direction(it.source,it.target) }.toSet()
        return Routes.Model(gguf.id,gguf.sourceLanguages,gguf.targetLanguages,pairs)
    }

    fun installed(context: Context, preferred: String): List<Routes.Model> {
        // A missing preference must not hide verified installed models. Explicit
        // platform and legacy engines retain their own independent routing.
        if (preferred == TranslationOptions.ML_KIT || MarianPackage.find(preferred) != null ||
            MarianCascade.find(preferred) != null) return emptyList()
        return available(context,preferred)
    }

    fun available(context: Context, preferred: String): List<Routes.Model> {
        val ct2 = if (Ct2Package.runtimeSupported()) Ct2Catalog.models.filter { Ct2Package.installed(context,it) }.map { it.id }
            else emptyList()
        val gguf = LocalTranslationModels(File(context.filesDir,"translation-models")).installed().map { it.id }
        val models = (ct2 + gguf).distinct().mapNotNull(::catalogModel).sortedBy { it.id != preferred }.take(128)
        return models
    }

    fun open(context: Context, id: String, acceleration: TranslationAcceleration, dialect: String): CancellableTextTranslator {
        Ct2Catalog.find(id)?.let { spec ->
            Ct2Package.requireRuntime(context)
            return Ct2TranslationSession.open(Ct2Package.directory(context,spec),spec,dialect)
        }
        MarianPackage.find(id)?.let { pair ->
            return com.sal7one.common_jni.marian.MarianTranslationSession.open(
                MarianPackage.modelDirectory(context,pair),TranslationDirection(pair.source,pair.target),TranslationOptions.label(id))
        }
        val spec = TranslationCatalog.find(id)
        return LocalTranslationSession.open(LocalTranslationModels(File(context.filesDir,"translation-models")).file(spec),
            spec,acceleration,File(context.cacheDir,"translation-opencl"))
    }
}

/** One resident model at a time. The shared graph owns routing; platform adapters own native handles. */
internal class InstalledOfflineTranslator(
    private val models: List<Routes.Model>,
    private val openModel: (String) -> CancellableTextTranslator,
) : CancellableTextTranslator {
    private val graph = Routes.Graph(models)
    private val calls = Mutex()
    private val lock = Any()
    @Volatile private var cancelled = false
    private var active: Pair<String,CancellableTextTranslator>? = null
    override val id = "installed-offline-models"
    override val executionInfo = "Installed offline models · automatic language routing"
    override val directions by lazy { graph.directions().map { TranslationDirection(it.source,it.target) }.toSet() }

    private fun engine(modelId: String): CancellableTextTranslator {
        val previous = synchronized(lock) {
            check(!cancelled) { "Translation cancelled" }
            active?.takeIf { it.first == modelId }?.let { return it.second }
            active.also { active = null }
        }
        previous?.second?.close()
        val next = openModel(modelId)
        synchronized(lock) {
            if (cancelled) {
                next.close()
                error("Translation cancelled")
            }
            active = modelId to next
        }
        return next
    }

    override suspend fun translate(text: String, direction: TranslationDirection): String =
        withContext(Dispatchers.IO) {
            calls.withLock {
                graph.execute(text,direction.source,direction.target) { step,input ->
                    currentCoroutineContext().ensureActive()
                    check(!cancelled) { "Translation cancelled" }
                    val backend=engine(step.modelId)
                    val leg=TranslationDirection(step.source,step.target)
                    check(leg in backend.directions) {"${step.modelId} does not support ${step.source} → ${step.target}"}
                    try {
                        // Every pivot leg has its own text limit; a previous leg may expand the input.
                        TextTranslationChunks.translate(backend,input,leg)
                    } catch(e: kotlinx.coroutines.CancellationException){throw e}
                    catch(e: Exception){throw IllegalStateException("${step.modelId} · ${step.source} → ${step.target}: ${e.message ?: e}",e)}
                    catch(e: LinkageError){throw IllegalStateException("${step.modelId} native runtime: ${e.message ?: e}",e)}
                }
            }
        }
    override fun cancel() {
        cancelled = true
        synchronized(lock) { active?.second?.cancel() }
    }
    override fun close() {
        cancelled = true
        val previous = synchronized(lock) { active.also { active = null } }
        previous?.second?.close()
    }
}
