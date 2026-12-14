package com.sal7one.common_jni.translation

import com.sal7one.common_jni.model.ModelIntegrity
import com.sal7one.common_jni.speech.SpeechTextTranslator
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.hearth.core.tasks.DocumentPromptBudget
import com.sal7one.hearth.core.tasks.LanguageLookup
import com.sal7one.hearth.core.tasks.UnderstandingPrompt
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object LocalTranslationNative {
    init { System.loadLibrary("transiber_translation") }
    external fun understandingProtocolVersion(): Int
    external fun promptProtocolVersion(): Int
    external fun create(path: ByteArray, promptMode: Int): Long
    external fun documentBudgetProtocolVersion(): Int
    external fun measurePrompt(handle: Long, prompt: ByteArray, source: ByteArray): IntArray
    external fun translate(handle: Long, prompt: ByteArray): ByteArray
    external fun cancel(handle: Long)
    external fun destroy(handle: Long)
}
/** Kept in a separate DSO so choosing CPU never initializes a phone's Vulkan driver. */
internal object LocalTranslationVulkanNative {
    init { System.loadLibrary("transiber_translation_vulkan") }
    external fun promptProtocolVersion(): Int
    external fun create(path: ByteArray, promptMode: Int): Long
    external fun executionInfo(handle: Long): ByteArray
    external fun documentBudgetProtocolVersion(): Int
    external fun measurePrompt(handle: Long, prompt: ByteArray, source: ByteArray): IntArray
    external fun translate(handle: Long, prompt: ByteArray): ByteArray
    external fun cancel(handle: Long)
    external fun destroy(handle: Long)
}
/** Loaded only by an explicit Adreno choice; CPU and TVs never touch its driver. */
internal object LocalTranslationOpenClNative {
    init { System.loadLibrary("transiber_translation_opencl") }
    external fun promptProtocolVersion(): Int
    external fun configureCache(directory: ByteArray)
    external fun create(path: ByteArray, promptMode: Int): Long
    external fun executionInfo(handle: Long): ByteArray
    external fun documentBudgetProtocolVersion(): Int
    external fun measurePrompt(handle: Long, prompt: ByteArray, source: ByteArray): IntArray
    external fun translate(handle: Long, prompt: ByteArray): ByteArray
    external fun cancel(handle: Long)
    external fun destroy(handle: Long)
}
internal interface TranslationRuntime {
    fun configure(cacheDirectory: File?) = Unit
    fun protocolVersion(): Int
    fun documentBudgetVersion():Int=0
    fun create(path: ByteArray, promptMode: Int): Long
    fun executionInfo(handle: Long): String
    fun measurePrompt(handle:Long,prompt:ByteArray,source:ByteArray):IntArray = error("Native token measurement unavailable")
    fun translate(handle: Long, prompt: ByteArray): ByteArray
    fun cancel(handle: Long)
    fun destroy(handle: Long)
}
private object CpuTranslationRuntime : TranslationRuntime {
    override fun protocolVersion() = LocalTranslationNative.promptProtocolVersion()
    override fun create(path: ByteArray, promptMode: Int) = LocalTranslationNative.create(path, promptMode)
    override fun executionInfo(handle: Long) = "CPU · llama.cpp"
    override fun documentBudgetVersion()=try{LocalTranslationNative.documentBudgetProtocolVersion()}catch(_:UnsatisfiedLinkError){0}
    override fun measurePrompt(handle:Long,prompt:ByteArray,source:ByteArray) = LocalTranslationNative.measurePrompt(handle,prompt,source)
    override fun translate(handle: Long, prompt: ByteArray) = LocalTranslationNative.translate(handle, prompt)
    override fun cancel(handle: Long) = LocalTranslationNative.cancel(handle)
    override fun destroy(handle: Long) = LocalTranslationNative.destroy(handle)
}
private object VulkanTranslationRuntime : TranslationRuntime {
    override fun protocolVersion() = LocalTranslationVulkanNative.promptProtocolVersion()
    override fun create(path: ByteArray, promptMode: Int) = LocalTranslationVulkanNative.create(path, promptMode)
    override fun executionInfo(handle: Long) = LocalTranslationVulkanNative.executionInfo(handle).toString(Charsets.UTF_8).trim()
        .also { check(it.isNotBlank()) { "Vulkan translation returned no execution information" } }
    override fun documentBudgetVersion()=try{LocalTranslationVulkanNative.documentBudgetProtocolVersion()}catch(_:UnsatisfiedLinkError){0}
    override fun measurePrompt(handle:Long,prompt:ByteArray,source:ByteArray) = LocalTranslationVulkanNative.measurePrompt(handle,prompt,source)
    override fun translate(handle: Long, prompt: ByteArray) = LocalTranslationVulkanNative.translate(handle, prompt)
    override fun cancel(handle: Long) = LocalTranslationVulkanNative.cancel(handle)
    override fun destroy(handle: Long) = LocalTranslationVulkanNative.destroy(handle)
}
private object OpenClTranslationRuntime : TranslationRuntime {
    override fun configure(cacheDirectory: File?) {
        val directory = cacheDirectory?.absoluteFile?.also {
            check((it.isDirectory || it.mkdirs()) && it.canWrite()) { "OpenCL kernel cache directory is unavailable: $it" }
        }?.path.orEmpty()
        LocalTranslationOpenClNative.configureCache(directory.toByteArray(Charsets.UTF_8))
    }
    override fun protocolVersion() = LocalTranslationOpenClNative.promptProtocolVersion()
    override fun create(path: ByteArray, promptMode: Int) = LocalTranslationOpenClNative.create(path, promptMode)
    override fun executionInfo(handle: Long) = LocalTranslationOpenClNative.executionInfo(handle).toString(Charsets.UTF_8).trim()
        .also { check(it.isNotBlank()) { "OpenCL translation returned no execution information" } }
    override fun documentBudgetVersion()=try{LocalTranslationOpenClNative.documentBudgetProtocolVersion()}catch(_:UnsatisfiedLinkError){0}
    override fun measurePrompt(handle:Long,prompt:ByteArray,source:ByteArray) = LocalTranslationOpenClNative.measurePrompt(handle,prompt,source)
    override fun translate(handle: Long, prompt: ByteArray) = LocalTranslationOpenClNative.translate(handle, prompt)
    override fun cancel(handle: Long) = LocalTranslationOpenClNative.cancel(handle)
    override fun destroy(handle: Long) = LocalTranslationOpenClNative.destroy(handle)
}
interface CancellableTextTranslator : SpeechTextTranslator, AutoCloseable {
    fun cancel()
    val executionInfo: String? get() = null
}
/** One model/context per bridge. Calls are serialized natively; close cancels before retiring the handle. */
class LocalTranslationSession private constructor(
    private val spec: TranslationModelSpec,
    handle: Long,
    private val runtime: TranslationRuntime,
    override val executionInfo: String,
    private val documentBudgetVersion:Int,
) : CancellableTextTranslator {
    private val handle = AtomicLong(handle)
    override val id get() = spec.id
    override val directions get() = spec.directions
    override suspend fun translate(text: String, direction: TranslationDirection): String = withContext(Dispatchers.IO) {
        require(spec.family!="qwen3-understanding"){"Understanding models cannot run translation tasks"}
        val current = handle.get(); check(current != 0L) { "Local translation session is closed" }
        val prompt = spec.prompt(text, direction.source, direction.target)
        val bytes = prompt.toByteArray(Charsets.UTF_8)
        runtime.translate(current, bytes).toString(Charsets.UTF_8).trim()
            .also { check(it.isNotBlank()) { "Local translation returned empty text" } }
    }
    /** Explicit instruction capability for the pinned general instruction model. */
    suspend fun generateUnderstanding(lookup:LanguageLookup,target:String):String=withContext(Dispatchers.IO){
        val current=handle.get()
        check(current!=0L){"Local understanding session is closed"}
        val source=lookup.original.text.toByteArray()
        val prompt=if(documentBudgetVersion==1)UnderstandingPrompt.fit(lookup,target){candidate->
            coroutineContext.ensureActive()
            DocumentPromptBudget.fromNative(runtime.measurePrompt(current,candidate.toByteArray(),source))
        }else UnderstandingPrompt.create(lookup,target)
        coroutineContext.ensureActive()
        generateUnderstanding(prompt)
    }
    suspend fun generateUnderstanding(prompt:String):String=withContext(Dispatchers.IO){
        require((spec.family=="eurollm" && spec.id=="eurollm-17b-q4") || spec==UnderstandingModelCatalog.qwen){"Model is not an approved understanding adapter"}
        require(prompt.isNotBlank() && prompt.toByteArray(Charsets.UTF_8).size<=6000)
        val current=handle.get();check(current!=0L){"Local understanding session is closed"}
        runtime.translate(current,prompt.toByteArray(Charsets.UTF_8)).toString(Charsets.UTF_8).trim()
            .also{check(it.isNotBlank()){"Local understanding returned empty text"}}
    }
    val supportsDocumentTokenMeasurement get()=spec.family=="hy-mt2" && documentBudgetVersion==1
    suspend fun measureDocumentPrompt(text:String,direction:TranslationDirection,context:com.sal7one.hearth.core.tasks.TranslationContext):com.sal7one.hearth.core.tasks.DocumentPromptBudget =
        withContext(Dispatchers.IO){
            require(supportsDocumentTokenMeasurement)
            val current=handle.get();check(current!=0L){"Local translation session is closed"}
            val prompt=spec.contextualPrompt(text,direction.source,direction.target,context).toByteArray(Charsets.UTF_8)
            if(prompt.size>12000)throw com.sal7one.hearth.core.tasks.DocumentTokenBudgetExceeded("Document prompt exceeds native UTF-8 transport limit")
            try{
                com.sal7one.hearth.core.tasks.DocumentPromptBudget.fromNative(runtime.measurePrompt(current,prompt,text.toByteArray(Charsets.UTF_8)))
            }catch(e:LinkageError){
                throw IllegalStateException("Local translation runtime requires document token measurement support",e)
            }
        }
    suspend fun translateWithContext(text:String,direction:TranslationDirection,context:com.sal7one.hearth.core.tasks.TranslationContext):String =
        if(spec.family!="hy-mt2")translate(text,direction) else withContext(Dispatchers.IO){
            val current=handle.get();check(current!=0L){"Local translation session is closed"}
            val prompt=spec.contextualPrompt(text,direction.source,direction.target,context)
            try{
                runtime.translate(current,prompt.toByteArray(Charsets.UTF_8)).toString(Charsets.UTF_8).trim()
                    .also{check(it.isNotBlank()){"Local translation returned empty text"}}
            }catch(e:RuntimeException){
                throw com.sal7one.hearth.core.tasks.HyMt2DocumentPrompt.budgetFailure(e)
            }
        }
    override fun cancel() { handle.get().takeIf { it != 0L }?.let(runtime::cancel) }
    override fun close() { handle.getAndSet(0).takeIf { it != 0L }?.let(runtime::destroy) }
    companion object {
        private val understandingRuntime by lazy {
            try { LocalTranslationNative.understandingProtocolVersion()==1 } catch(_:LinkageError){false}
        }
        fun qwenUnderstandingAvailable():Boolean=understandingRuntime
        /** Blocking ownership-safe load; caller must keep this off Main and close even after cancellation. */
        fun open(file: File, spec: TranslationModelSpec, acceleration: TranslationAcceleration = TranslationAcceleration.CPU,
            cacheDirectory: File? = null): LocalTranslationSession =
            openWithRuntime(file, spec, acceleration, cacheDirectory) { selected ->
                when (selected) {
                    TranslationAcceleration.CPU -> CpuTranslationRuntime
                    TranslationAcceleration.VULKAN -> VulkanTranslationRuntime
                    TranslationAcceleration.OPENCL -> OpenClTranslationRuntime
                }
            }

        internal fun openWithRuntime(file: File, spec: TranslationModelSpec, acceleration: TranslationAcceleration,
            cacheDirectory: File? = null,
            resolve: (TranslationAcceleration) -> TranslationRuntime): LocalTranslationSession {
            if(spec.family=="qwen3-understanding")check(spec==UnderstandingModelCatalog.qwen && acceleration==TranslationAcceleration.CPU && qwenUnderstandingAvailable()){"Qwen understanding requires the updated CPU runtime"}
            val runtime = resolve(acceleration)
            val gpuName = if (acceleration == TranslationAcceleration.OPENCL) "OpenCL" else "Vulkan"
            val protocol = try {
                runtime.configure(cacheDirectory)
                runtime.protocolVersion()
            } catch (e: LinkageError) {
                if (acceleration != TranslationAcceleration.CPU) throw IllegalStateException(
                    "$gpuName translation runtime is unavailable: ${e.message}. Select CPU in Models → Translation.", e)
                throw IllegalStateException("Local translation native runtime is outdated: ${e.message}", e)
            }
            check(protocol == 3) { "Local translation native prompt protocol mismatch: expected 3, got $protocol" }
            check(file.length() == spec.bytes) { "Local translation model is missing or has the wrong size" }
            ModelIntegrity.inspect(file, spec.sha256)
            val path = file.absolutePath.toByteArray(Charsets.UTF_8)
            val handle = try {
                runtime.create(path, spec.promptMode)
            } catch (e: Exception) {
                if (acceleration != TranslationAcceleration.CPU) throw IllegalStateException(
                    "$gpuName translation could not start: ${e.message}. Select CPU in Models → Translation.", e)
                throw e
            } catch (e: LinkageError) {
                if (acceleration != TranslationAcceleration.CPU) throw IllegalStateException(
                    "$gpuName translation runtime is incompatible: ${e.message}. Select CPU in Models → Translation.", e)
                throw e
            }
            check(handle != 0L) { "Local translation returned an invalid native handle" }
            // If metadata retrieval fails, the just-created context still belongs to this call.
            try {
                val info = runtime.executionInfo(handle)
                check(info.isNotBlank()) { "Local translation returned no execution information" }
                val budgetVersion=if(spec.family=="hy-mt2" || spec.family=="qwen3-understanding" || spec.id=="eurollm-17b-q4")runtime.documentBudgetVersion() else 0
                val status=if(spec.family=="hy-mt2" && budgetVersion!=1)
                    "$info · Compatible document segmentation (native token measurement unavailable)" else info
                return LocalTranslationSession(spec, handle, runtime, status,budgetVersion)
            } catch (e: Throwable) {
                try { runtime.destroy(handle) } catch (cleanup: Throwable) { e.addSuppressed(cleanup) }
                throw e
            }
        }
    }
}
