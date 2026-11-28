package com.sal7one.transiber.translation

import android.content.Context
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.*
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Only already-installed CT2 models; never downloads or selects cloud. */
internal class InstalledCt2Translator(
    private val context: Context,
    private val specs: List<Ct2ModelSpec>,
    private val dialect: String,
) : CancellableTextTranslator {
    private val models = specs.map { Routes.Model(it.id, it.sources, it.targets) }
    private val lock = Any()
    @Volatile private var cancelled = false
    private var active: Ct2TranslationSession? = null
    override val id = "ct2-installed-auto"
    override val executionInfo = "Installed offline models · automatic language routing"
    override val directions = Routes.languages(models).flatMap { a ->
        Routes.languages(models).filter { b -> a != b && Routes.find(models,a,b) != null }.map { b -> TranslationDirection(a,b) }
    }.toSet()
    override suspend fun translate(text: String, direction: TranslationDirection): String {
        val path = requireNotNull(Routes.find(models, direction.source, direction.target)) { "Install models connecting the selected languages" }
        var result = text
        for (step in path) {
            currentCoroutineContext().ensureActive()
            check(!cancelled) { "Translation cancelled" }
            val spec = specs.single { it.id == step.modelId }
            val engine = synchronized(lock) {
                check(!cancelled)
                active?.close()
                Ct2TranslationSession.open(Ct2Package.directory(context,spec),spec,dialect).also { active = it }
            }
            try { result = engine.translate(result,TranslationDirection(step.source,step.target)) }
            finally { synchronized(lock) { if (active === engine) { active = null; engine.close() } } }
        }
        return result
    }
    override fun cancel() { cancelled = true; synchronized(lock) { active?.cancel() } }
    override fun close() { cancelled = true; synchronized(lock) { active?.close(); active = null } }
}
