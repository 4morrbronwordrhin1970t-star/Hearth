package com.sal7one.transiber.platform.android.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.sal7one.common_jni.translation.TranslationCatalog
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.resources.translation.MarianPackage
import com.sal7one.transiber.platform.android.registry.translation.MarianCascade
import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.ocr.OcrModels
import com.sal7one.transiber.platform.android.registry.speech.VoiceCatalog
import com.sal7one.transiber.platform.android.resources.speech.VoiceModels
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings
import com.sal7one.transiber.platform.android.storage.voice.VoiceGender
import com.sal7one.transiber.platform.android.storage.voice.VoiceGenderMapping
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Local bindings never travel in portable setup JSON. Imports remain immutable private copies. */
object ModelSourceBindings {
    val checks=ModelBindingStore.checks
    private val bindingMutex get()=ModelBindingStore.bindingMutex
    private val mutableChecks get()=ModelBindingStore.mutableChecks
    private val STORE get()=ModelBindingStore.STORE
    private fun read(context:Context)=ModelBindingStore.read(context)
    private fun encode(binding:SourceBinding)=ModelBindingStore.encode(binding)
    suspend fun recordImported(context:Context,modelId:String,source:Uri,artifactPaths:List<File>){
        ModelBindingStore.recordImported(context,modelId,source,artifactPaths)
        recheck(context)
    }
    /** Launch work is stat/access checks on private files plus the local grant table, never remote provider I/O or GB hashing. */
    suspend fun verifyAtLaunch(context: Context): List<ModelBindingCheck> = withContext(Dispatchers.IO) {
        recheck(context)
    }
    suspend fun recheck(context: Context): List<ModelBindingCheck> = withContext(Dispatchers.IO) {
        bindingMutex.withLock { recheckLocked(context) }
    }
    private suspend fun recheckLocked(context: Context): List<ModelBindingCheck> {
        bootstrap(context)
        val grants = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri.toString() }.toSet()
        val results = read(context).map { binding ->
            val states = binding.paths.map { ModelPathSnapshots.check(context.filesDir, it) }
            val ct2 = com.sal7one.common_jni.translation.Ct2Catalog.find(binding.id)
            val packageError = ct2?.takeUnless { com.sal7one.transiber.platform.android.resources.translation.Ct2Package.installed(context,it) }
                ?.let { "CT2 translation package is missing or truncated. Import or download all required model files." }
            ModelBindingCheck(binding.id, binding.paths.map { it.path }, packageError == null && binding.error == null && states.isNotEmpty() && states.all { it.available },
                packageError ?: binding.error ?: states.firstOrNull { !it.available }?.error, states.any { it.changed }, binding.sourceUri,
                when (binding.sourceUri) { null -> ModelSourceAccess.NOT_RECORDED; in grants -> ModelSourceAccess.GRANT_RETAINED_NOT_PROBED; else -> ModelSourceAccess.GRANT_MISSING },
                installationRecorded = binding.sourceUri != null || binding.error != null || binding.paths.any { it.files.isNotEmpty() })
        }.toMutableList()
        val config = CaptionConfigStore.config(context).first()
        val registered = ModelRegistry.getInstance(context).registeredModels.value
        if (config.engine in setOf(CaptionEngineChoice.WHISPER, CaptionEngineChoice.VOSK) && config.modelId.isNotBlank() &&
            registered.none { it.id == config.modelId } && results.none { it.modelId == config.modelId })
            results += ModelBindingCheck(config.modelId, emptyList(), false, "Selected speech model is no longer registered. Import or select the model again.")
        val selectedTranslations = setOf(config.localTranslationModelId,
            UserPreferences.store(context, "conversation-translators").getString("local-model", null),
            UserPreferences.store(context, "camera-translate").getString("local-model", null))
        selectedTranslations.filterNotNull().forEach { id ->
            val pair = MarianPackage.find(id)
            val route = MarianCascade.find(id)
            val parts = pair?.let(::listOf) ?: route?.let { listOf(it.first, it.second) }.orEmpty()
            if (parts.isNotEmpty()) {
                val models = parts.map { MarianPackage.installed(context, it) }
                val partChecks = models.map { model -> model?.let { value -> results.firstOrNull { it.modelId == value.id } } }
                val available = partChecks.all { it?.available == true }
                results += ModelBindingCheck(id, models.filterNotNull().map { it.path }, available,
                    if (available) null else "Selected translation route is missing a model or has an inaccessible path. Download or import its required models.")
            }
        }
        return results.sortedBy { it.modelId }.also { mutableChecks.value = it }
    }
    /** Explicit Check source action; a retained grant alone never claims that an original file exists. */
    suspend fun checkOriginalSource(context: Context, modelId: String): ModelSourceCheck = withContext(Dispatchers.IO) {
        val source = read(context).firstOrNull { it.id == modelId }?.sourceUri
            ?: return@withContext ModelSourceCheck(false, error = "No original source was recorded. Import or locate the model again.")
        try {
            val uri = Uri.parse(source)
            if (DocumentsContract.isTreeUri(uri)) {
                val document = DocumentFile.fromTreeUri(context, uri)
                return@withContext if (document?.exists() == true && document.isDirectory && document.canRead()) ModelSourceCheck(true)
                    else ModelSourceCheck(false, error = "The original model folder is unavailable")
            }
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
                ModelSourceCheck(true, it.length.takeIf { bytes -> bytes >= 0 })
            } ?: ModelSourceCheck(false, error = "The original source is unavailable")
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) { ModelSourceCheck(false, error = error.message ?: error.toString()) }
    }
    suspend fun forget(context:Context,modelId:String)=ModelBindingStore.forget(context,modelId)
    private suspend fun bootstrap(context: Context) {
        val existing = read(context).associateBy { it.id }.toMutableMap()
        val additions = mutableListOf<SourceBinding>()
        fun add(id: String, path: File, bytes: Long? = null, directory: Boolean = path.isDirectory) {
            val previous = existing[id]
            if (previous != null && previous.error == null && previous.paths.isNotEmpty() && previous.paths.all { it.error == null && it.files.isNotEmpty() }) return
            val captured = try { ModelPathSnapshots.capture(context.filesDir, path, bytes, directory) }
            catch (error: Exception) { BoundModelPath(path.absolutePath, directory, bytes ?: 0, emptyList(), error.message ?: error.toString()) }
            SourceBinding(id, previous?.sourceUri, listOf(captured)).also { additions += it; existing[id] = it }
        }
        ModelRegistry.getInstance(context).registeredModels.value.filter { File(it.path).isAbsolute }.forEach {
            add(it.id, File(it.path), it.sizeBytes.takeIf { size -> size >= 0 }, it.isDirectory)
        }
        val speechRoot = File(context.filesDir, "speech-models")
        speechRoot.listFiles().orEmpty().filter { it.isDirectory && it.name.matches(Regex("speech-[0-9a-f-]{36}")) }.forEach { add(it.name, it, directory = true) }
        val config = CaptionConfigStore.config(context).first()
        if (config.modelId.matches(Regex("speech-[0-9a-f-]{36}"))) add(config.modelId, File(speechRoot, config.modelId), directory = true)
        val selectedTranslations = setOf(config.localTranslationModelId,
            UserPreferences.store(context, "conversation-translators").getString("local-model", null),
            UserPreferences.store(context, "camera-translate").getString("local-model", null))
        com.sal7one.common_jni.translation.Ct2Catalog.models.forEach { spec ->
            val directory = com.sal7one.transiber.platform.android.resources.translation.Ct2Package.directory(context,spec)
            if (directory.exists() || spec.id in selectedTranslations) add(spec.id,directory,directory=true)
        }
        TranslationCatalog.models.forEach { spec ->
            val file = com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels(File(context.filesDir, "translation-models")).file(spec)
            if (file.exists() || spec.id in selectedTranslations) add(spec.id, file, spec.bytes, directory = false)
        }
        val camera = UserPreferences.store(context, "camera-translate")
        val selectedOcr = if (camera.contains("profile")) OcrCatalog.profiles.firstOrNull { it.id == camera.getString("profile", null) } else null
        val ocr = OcrModels(File(context.filesDir, "ocr-models"))
        OcrCatalog.assets.forEach { asset ->
            val file = ocr.file(asset)
            if (file.exists() || selectedOcr?.assets?.any { it.id == asset.id } == true) add(asset.id, file, asset.bytes, directory = false)
        }
        val voice = VoiceModels(File(context.filesDir, "voice-models"))
        val choice = VoiceSettings.choice(context)
        val selectedVoice = VoiceGenderMapping.supertonicVoice(choice.voice,
            runCatching { VoiceGender.valueOf(config.speakerGender.name) }.getOrDefault(VoiceGender.ANY))
        val requiredVoice = if (choice.backend == "supertonic") {
            if (choice.family != "supertonic") VoiceCatalog.familyAssets(choice.family) else VoiceCatalog.core + VoiceCatalog.supertonicAssets.filter { it.filename == "$selectedVoice.json" }
        } else emptyList()
        VoiceCatalog.assets.forEach { asset ->
            val file = voice.file(asset)
            if (file.exists() || asset in requiredVoice) add(asset.id, file, asset.installedBytes, directory = false)
        }
        val magpieRoot = File(context.filesDir, "voice-models/magpie")
        val magpieModels = com.sal7one.hearth.tts.magpie.MagpieModels(magpieRoot)
        com.sal7one.hearth.tts.magpie.MagpieCatalog.tokenizer.forEach { asset ->
            val file = magpieModels.file(asset)
            if (file.exists() || (choice.backend == "supertonic" && choice.family == "magpie")) add("voice-magpie-tokenizer-${asset.filename}", file, asset.bytes, directory = false)
        }
        if (additions.isNotEmpty()) {
            val editor = UserPreferences.store(context, STORE).edit()
            additions.forEach { editor.putString(it.id, encode(it).toString()) }
            check(editor.commit()) { "Could not save model path bindings" }
        }
    }
}
