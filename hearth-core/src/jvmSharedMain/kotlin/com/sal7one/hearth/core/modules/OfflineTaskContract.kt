package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import java.io.File

/** Native engines and external transports both implement this file/text task port. */
interface OfflineTaskOutput : AutoCloseable {
    val text: String
    val artifact: File? get() = null
}
class OfflineTaskArtifact(override val text: String, override val artifact: File? = null,
                          private val dispose: () -> Unit = {}) : OfflineTaskOutput {
    override fun close() = dispose()
}
data class OfflineTaskRequest<F>(val operationId: String, val source: String, val target: String,
                                 val text: String, val input: F?)
class OfflineProviderBinding<F>(
    val key: String,
    val descriptor: Protocol.Descriptor,
    val builtIn: Boolean,
    private val accepts: (Protocol.Operation,String,String) -> Boolean = { _,_,_ -> true },
    val invoke: suspend (Protocol.Operation,OfflineTaskRequest<F>) -> OfflineTaskOutput,
) {
    fun supports(op: Protocol.Operation, source: String, target: String): Boolean =
        op in descriptor.operations &&
        (op.sources.isEmpty() || source in op.sources) &&
        (op.targets.isEmpty() || target in op.targets) &&
        accepts(op,source,target)
}
enum class OfflineTaskKind { TRANSLATION, RECOGNITION, SPEECH, OTHER }
fun Protocol.Operation.taskKind(): OfflineTaskKind = when {
    kind == "translation" && input == "text" && output == "text" -> OfflineTaskKind.TRANSLATION
    kind == "ocr" && input == "file" && inputMime.startsWith("image/") && output == "text" -> OfflineTaskKind.RECOGNITION
    kind == "asr" && input == "file" && inputMime.startsWith("audio/") && output == "text" -> OfflineTaskKind.RECOGNITION
    kind == "tts" && input == "text" && output == "file" && outputMime.startsWith("audio/") -> OfflineTaskKind.SPEECH
    else -> OfflineTaskKind.OTHER
}
object OfflineNativeOperations {
    fun translation(sources: Set<String>, targets: Set<String>) = Protocol.Operation("translate","Translate","translation",
        "text","text","text/plain","text/plain","translation.txt",sources.sorted(),targets.sorted())
    fun recognition(kind: String, languages: Set<String>, mime: String) = Protocol.Operation("recognize",
        if(kind=="ocr") "Recognize image text" else "Recognize speech",kind,
        "file","text",mime,"text/plain","recognized.txt",languages.sorted(),emptyList())
    fun speech(languages: Set<String>) = Protocol.Operation("speak","Synthesize speech","tts",
        "text","file","text/plain","audio/wav","speech.wav",emptyList(),languages.sorted())
}
data class OfflineTaskChoice(val providerKey: String, val operationId: String)
data class OfflineTaskStep<F>(val binding: OfflineProviderBinding<F>, val operation: Protocol.Operation,
                              val source: String, val target: String)
data class OfflineStageText(val label: String,val text: String)
class OfflineTaskResult(val stages: List<OfflineStageText>, private val owned: OfflineTaskOutput) : OfflineTaskOutput {
    override val text: String get() = stages.lastOrNull { it.text.isNotBlank() }?.text.orEmpty()
    override val artifact: File? get() = owned.artifact
    override fun close() = owned.close()
}

internal fun explicit(code: String) = code.isNotBlank() && code !in setOf("auto","und","mul","multilingual")
fun outputLanguage(op: Protocol.Operation,source: String,target: String): String? =
    when(op.taskKind()) {
        OfflineTaskKind.RECOGNITION -> source.takeIf(::explicit)
        OfflineTaskKind.TRANSLATION -> target.takeIf(::explicit)
        else -> null
    }


/** Real stage state is emitted at adapter boundaries, never guessed from elapsed time. */
enum class OfflineStageStatus { PENDING, RUNNING, COMPLETE, FAILED, CANCELLED }
data class OfflineStageProgress(val label:String,val kind:OfflineTaskKind,val language:String,
    val status:OfflineStageStatus=OfflineStageStatus.PENDING,val text:String="",val error:String?=null)
data class OfflineTaskExecution(val id:String,val stages:List<OfflineStageProgress>,val started:Long,
    val finished:Boolean=false,val error:String?=null){
    val successful get()=finished && error==null && stages.all{it.status==OfflineStageStatus.COMPLETE}
}
