package com.sal7one.transiber.platform.android.resources

import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.registry.recognition.WhisperDownloads
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings

import com.sal7one.transiber.platform.android.resources.translation.Ct2Package

import android.content.Context
import com.sal7one.common_jni.model.ModelIntegrity
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.hearth.core.modules.StarterModels

import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.ocr.OcrModels

import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Installer-owned assets use the normal verified model import APIs. No network or duplicate registry. */
internal object BundledModels {
    private const val VERSION = 1
    private val lock = Mutex()
    private const val ROOT = "hearth-bundled"
    const val VOICE_APK = "$ROOT/espeak-android.apk"
    fun present(context: Context) = context.assets.list(ROOT)?.contains("starter.zip") == true
    suspend fun prepare(context: Context, repair: Boolean = false, progress: (String) -> Unit = {}) = lock.withLock {
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            if (!LocalModelPolicy.allowed(app) || !present(app)) return@withContext
            val prefs = app.getSharedPreferences("bundled-models",Context.MODE_PRIVATE)
            if (!repair && prefs.getInt("version",0)==VERSION) return@withContext
            val owner = currentCoroutineContext()
            Ct2Catalog.restoreLocal(File(app.filesDir,"ct2-models"))
            if (StarterModels.parts.any { part -> Ct2Catalog.find(part.id)?.let { Ct2Package.installed(app,it) } != true }) {
                progress("Translation")
                app.assets.open("$ROOT/starter.zip").use { input ->
                    StarterModels.install(input,app.cacheDir,{_,_->}) { part,file ->
                        val spec=Ct2Catalog.find(part.id)
                        if(spec!=null && Ct2Package.installed(app,spec)) spec.verify(Ct2Package.directory(app,spec))
                        else check(file.inputStream().use { Ct2Package.importZip(app,it,Ct2Catalog.models,allowLocal=true,expected=part){owner.ensureActive()} }.first.id==part.id)
                    }
                }
            }
            val registry = ModelRegistry.getInstance(app)
            val speech = WhisperDownloads.all.single { it.id=="whisper-base-q5_1" }
            progress("Speech recognition")
            val registered=registry.registeredModels.value.firstOrNull { it.isValid && it.digest?.hex==speech.sha256 } ?: run {
                val staged=app.assets.open("$ROOT/ggml-base-q5_1.bin").use { input ->
                    ModelIntegrity.stageFile(input,File(app.filesDir,"models"),"ggml-base-q5_1.bin",speech.sha256,speech.bytes)
                }
                checkNotNull(registry.registerStagedModel(staged))
            }
            val ocr = OcrModels(File(app.filesDir,"ocr-models"))
            progress("Image recognition")
            val available=app.assets.list("$ROOT/ocr").orEmpty().toSet()
            for(asset in OcrCatalog.assets.filter { it.id+".onnx" in available }) {
                owner.ensureActive()
                if(!ocr.installed(asset)) app.assets.open("$ROOT/ocr/${asset.id}.onnx").use { ocr.import(it,asset){owner.ensureActive()} }
            }
            val config=CaptionConfigStore.config(app).first()
            if(config.modelId.isBlank()) CaptionConfigStore.update(app) { it.copy(engine=CaptionEngineChoice.WHISPER,modelId=registered.id) }
            if(ConversationTranslationSettings.localModel(app,config.localTranslationModelId).isBlank()) {
                ConversationTranslationSettings.useEverywhere(app,ConversationTranslationSettings.LOCAL,StarterModels.MULTILINGUAL)
                TypedTranslationSettings.source(app,"en")
                TypedTranslationSettings.target(app,if(app.resources.configuration.locales[0].language=="zh")"zh" else "fr")
            }
            com.sal7one.transiber.platform.android.storage.ModelSourceBindings.recheck(app)
            check(prefs.edit().putInt("version",VERSION).commit())
        }
    }
}
