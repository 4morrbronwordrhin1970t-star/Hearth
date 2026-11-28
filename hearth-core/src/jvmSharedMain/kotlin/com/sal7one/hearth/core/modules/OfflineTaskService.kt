package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The platform supplies an opaque input file handle and an owned result.
 * Neither the task API nor the UI needs a JNI, Binder or process-launch dependency.
 */
interface OfflineTaskOutput : AutoCloseable {
    val text: String
}

data class OfflineProviderBinding<P>(val provider: P, val descriptor: Protocol.Descriptor)
data class OfflineTaskRequest<F>(val operationId: String, val source: String, val target: String,
                                 val text: String, val input: F?)

/** Common service boundary for explicit, trusted execution. The transport rechecks identity and pins. */
class OfflineTaskService<P,F,O : OfflineTaskOutput>(
    private val invoke: suspend (OfflineProviderBinding<P>,Protocol.Operation,OfflineTaskRequest<F>) -> O,
) {
    suspend fun run(binding: OfflineProviderBinding<P>, request: OfflineTaskRequest<F>, trusted: Boolean): O {
        require(trusted) { "Choose and trust an installed provider before execution" }
        val op = binding.descriptor.operations.singleOrNull { it.id == request.operationId }
            ?: error("Provider does not declare this operation")
        require((request.input != null) == (op.input == "file")) { "Choose the operation's input file" }
        Protocol.request(op,request.source,request.target,request.text)
        return invoke(binding,op,request)
    }
}

/** Shared workbench state, used by both Compose screens. Platform file pickers and discovery stay outside. */
data class OfflineTaskState<P,F,O : OfflineTaskOutput>(
    val binding: OfflineProviderBinding<P>? = null,
    val operation: Protocol.Operation? = null,
    val source: String = "",
    val target: String = "",
    val text: String = "",
    val input: F? = null,
    val trusted: Boolean = false,
    val output: O? = null,
    val busy: Boolean = false,
    val error: String? = null,
) {
    val canRun: Boolean get() = trusted && !busy && operation?.let {
        if (it.input == "file") input != null else text.isNotBlank()
    } == true
}

/** One job and one owned result per workbench. Cancellation never changes the selected provider. */
class OfflineTaskSession<P,F,O : OfflineTaskOutput>(
    private val scope: CoroutineScope,
    private val service: OfflineTaskService<P,F,O>,
) : AutoCloseable {
    private val mutable = MutableStateFlow(OfflineTaskState<P,F,O>())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    @Volatile private var closed = false

    private fun edit(change: (OfflineTaskState<P,F,O>) -> OfflineTaskState<P,F,O>) {
        if (!closed && job == null) mutable.value = change(mutable.value)
    }
    fun setSource(value: String) = edit { it.copy(source=value) }
    fun setTarget(value: String) = edit { it.copy(target=value) }
    fun setText(value: String) = edit { it.copy(text=value) }
    fun setInput(value: F?) = edit { it.copy(input=value) }
    fun trust(value: Boolean) = edit { it.copy(trusted=value) }
    fun error(message: String) = edit { it.copy(error=message) }
    fun select(op: Protocol.Operation) = edit {
        require(op in checkNotNull(it.binding).descriptor.operations)
        it.copy(operation=op,source=op.sources.firstOrNull().orEmpty(),target=op.targets.firstOrNull().orEmpty(),input=null)
    }

    private fun releaseOutput() {
        val old = mutable.value.output
        mutable.value = mutable.value.copy(output=null)
        old?.close()
    }
    private fun launch(block: suspend () -> Unit) {
        if (closed || job != null) return
        mutable.value = mutable.value.copy(busy=true,error=null)
        val next = scope.launch(start=CoroutineStart.LAZY) {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (!closed) mutable.value = mutable.value.copy(error=e.message ?: e.toString()) }
            finally { job=null; if (!closed) mutable.value = mutable.value.copy(busy=false) }
        }
        job=next
        next.start()
    }
    fun open(load: suspend () -> OfflineProviderBinding<P>) = launch {
        releaseOutput()
        mutable.value = mutable.value.copy(binding=null,operation=null,trusted=false,input=null)
        val binding = load()
        currentCoroutineContext().ensureActive()
        val op = binding.descriptor.operations.first()
        mutable.value = mutable.value.copy(binding=binding,operation=op,
            source=op.sources.firstOrNull().orEmpty(),target=op.targets.firstOrNull().orEmpty())
    }
    fun forget() = edit {
        it.output?.close()
        OfflineTaskState<P,F,O>()
    }
    fun run() {
        val before = mutable.value
        if (!before.canRun) return
        val binding = requireNotNull(before.binding)
        val op = requireNotNull(before.operation)
        val request = OfflineTaskRequest(op.id,before.source,before.target,
            if(op.input=="text") before.text else "",if(op.input=="file") before.input else null)
        launch {
            releaseOutput()
            val result = service.run(binding,request,before.trusted)
            if (closed || !currentCoroutineContext().isActive) {
                result.close()
                currentCoroutineContext().ensureActive()
            } else mutable.value = mutable.value.copy(output=result)
        }
    }
    fun save(write: suspend (O) -> Unit) {
        val output = mutable.value.output ?: return
        launch { write(output) }
    }
    fun cancel() { job?.cancel() }
    override fun close() {
        if(closed) return
        closed=true
        val running=job
        val output=mutable.value.output
        mutable.value=mutable.value.copy(output=null)
        if(running!=null) {
            running.invokeOnCompletion { runCatching { output?.close() } }
            running.cancel()
        } else runCatching { output?.close() }
    }
}
