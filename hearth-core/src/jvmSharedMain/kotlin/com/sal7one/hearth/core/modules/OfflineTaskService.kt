package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A frozen plan is validated before execution. Intermediate results are always released.
 * Only declared text-producing recognition/translation can feed another stage.
 * A batch file operation never claims to implement a streaming audio or camera engine.
 */
class OfflineTaskService<F> {
    suspend fun run(plan: List<OfflineTaskStep<F>>, input: F?, text: String, trusted: Set<String>): OfflineTaskResult {
        require(plan.size in 1..3)
        plan.forEachIndexed { index, step ->
            require(step.binding.builtIn || step.binding.key in trusted) { "Trust the selected provider before execution" }
            require(step.binding.supports(step.operation,step.source,step.target)) { "Unsupported operation or language pair" }
            require((index == 0 && input != null) == (step.operation.input == "file"))
            if(index>0) {
                val previous = plan[index-1]
                val language = outputLanguage(previous.operation,previous.source,previous.target)
                require(previous.operation.output == "text" && step.operation.input == "text" && language != null)
                when(step.operation.taskKind()) {
                    OfflineTaskKind.TRANSLATION -> require(previous.operation.taskKind()==OfflineTaskKind.RECOGNITION && step.source==language && step.target!=language)
                    OfflineTaskKind.SPEECH -> require(step.target==language && (step.source.isEmpty() || step.source==language))
                    else -> error("Unsupported workflow connection")
                }
            }
            Protocol.request(step.operation,step.source,step.target,
                if(index==0 && step.operation.input=="text")text else "")
        }
        val results = mutableListOf<OfflineStageText>()
        var value = text
        var owned: OfflineTaskOutput? = null
        try {
            for((index,step) in plan.withIndex()) {
                currentCoroutineContext().ensureActive()
                val request = OfflineTaskRequest(step.operation.id,step.source,step.target,
                    if(step.operation.input=="text") value else "",if(index==0)input else null)
                Protocol.request(step.operation,request.source,request.target,request.text)
                owned = step.binding.invoke(step.operation,request)
                currentCoroutineContext().ensureActive()
                val result=checkNotNull(owned)
                require((result.artifact != null)==(step.operation.output=="file")) { "Provider returned the wrong artifact type" }
                require(result.text.toByteArray(Charsets.UTF_8).size<=Protocol.MAX_TEXT_BYTES) { "Provider result exceeds text limit" }
                result.artifact?.let { require(it.isFile && it.length() in 1..Protocol.MAX_FILE_BYTES) }
                if(index<plan.lastIndex) require(result.text.isNotBlank()) { "No recognized text to pass to the next stage" }
                if(result.text.isNotBlank()) results += OfflineStageText(step.operation.label,result.text)
                value=result.text
                if(index==plan.lastIndex) return OfflineTaskResult(results.toList(),result).also { owned=null }
                result.close()
                owned=null
            }
            error("Empty task plan")
        } finally { owned?.close() }
    }
}
