package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** UI-confined job owner. The registry is a snapshot; code execution requires a fresh trusted binding. */
class OfflineTaskSession<F>(private val scope: CoroutineScope, private val service: OfflineTaskService<F> = OfflineTaskService()) : AutoCloseable {
    private val mutable=MutableStateFlow(OfflineTaskState<F>())
    val state=mutable.asStateFlow()
    private var job: Job?=null
    private var closed=false
    private fun edit(change: (OfflineTaskState<F>)->OfflineTaskState<F>) {
        if(!closed && job==null) mutable.value=change(mutable.value).validFollowups()
    }
    fun setSource(value: String)=edit { before ->
        val changed=before.copy(source=value)
        changed.copy(target=changed.target.takeIf { it in changed.primaryTargets } ?: changed.primaryTargets.firstOrNull() ?: changed.target)
    }
    fun setTarget(value: String)=edit {it.copy(target=value)}
    fun setText(value: String)=edit {it.copy(text=value)}
    fun setInput(value: F?)=edit {it.copy(input=value)}
    fun trust(value: Boolean)=edit { before ->
        val key=before.binding?.key ?: return@edit before
        before.copy(catalog=before.catalog.copy(trustedKeys=if(value)before.trustedKeys+key else before.trustedKeys-key))
    }
    fun error(message: String)=edit {it.copy(error=message)}
    fun select(op: Protocol.Operation)=edit { before ->
        val b=checkNotNull(before.binding);require(op in b.descriptor.operations)
        selected(before,OfflineTaskChoice(b.key,op.id))
    }
    fun selectProvider(key: String)=edit { before ->
        val b=before.providers.single {it.key==key}
        selected(before,OfflineTaskChoice(key,b.descriptor.operations.first().id))
    }
    private fun selected(before: OfflineTaskState<F>, choice: OfflineTaskChoice): OfflineTaskState<F> {
        val op=requireNotNull(before.op(choice))
        val next=before.copy(primary=choice,source=op.sources.firstOrNull().orEmpty(),target=op.targets.firstOrNull().orEmpty(),
            input=null,translation=null,translationTarget="",voice=null)
        return next.copy(target=next.primaryTargets.firstOrNull() ?: next.target)
    }
    fun setTranslation(choice: OfflineTaskChoice?)=edit { before ->
        require(choice==null || choice in before.translators)
        before.copy(translation=choice,translationTarget=choice?.let {before.targets(it).firstOrNull()}.orEmpty(),voice=null)
    }
    fun setTranslationTarget(code: String)=edit { it.copy(translationTarget=code) }
    fun setVoice(choice: OfflineTaskChoice?)=edit { before -> require(choice==null || choice in before.voices);before.copy(voice=choice) }
    private fun releaseOutput() {
        val output=mutable.value.output
        mutable.value=mutable.value.copy(output=null)
        output?.close()
    }
    private fun launch(block:suspend ()->Unit) {
        if(closed || job!=null)return
        mutable.value=mutable.value.copy(busy=true,error=null)
        val next=scope.launch(start=CoroutineStart.LAZY) {
            try {block()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){if(!closed)mutable.value=mutable.value.copy(error=e.message ?: e.toString())}
            catch(e:LinkageError){if(!closed)mutable.value=mutable.value.copy(error=e.message ?: e.toString())}
            finally {job=null;if(!closed)mutable.value=mutable.value.copy(busy=false)}
        }
        job=next;next.start()
    }
    fun loadNative(load:suspend ()->List<OfflineProviderBinding<F>>)=launch {
        val list=load()
        require(list.all {it.builtIn} && list.map {it.key}.distinct().size==list.size)
        val before=mutable.value
        val next=before.copy(catalog=before.catalog.copy(bindings=list+before.catalog.bindings.filterNot {it.builtIn}))
        mutable.value=when {
            next.binding!=null->next.validFollowups()
            next.providers.isNotEmpty()->selected(next,OfflineTaskChoice(next.providers.first().key,next.providers.first().descriptor.operations.first().id))
            else->next.copy(primary=null,translation=null,voice=null)
        }
    }
    fun open(load:suspend ()->OfflineProviderBinding<F>)=launch {
        val binding=load()
        currentCoroutineContext().ensureActive()
        val next=mutable.value.let {it.copy(catalog=it.catalog.copy(bindings=it.catalog.bindings.filterNot {old->old.key==binding.key}+binding,
            trustedKeys=it.trustedKeys-binding.key))}
        mutable.value=selected(next,OfflineTaskChoice(binding.key,binding.descriptor.operations.first().id))
    }
    fun forget(key: String)=edit { before ->
        val next=before.copy(catalog=before.catalog.copy(bindings=before.catalog.bindings.filterNot {it.key==key},trustedKeys=before.trustedKeys-key))
        if(before.primary?.providerKey==key)next.copy(primary=null,translation=null,voice=null) else next
    }
    fun run() {
        val before=mutable.value
        if(!before.canRun)return
        val plan=before.plan()
        launch {
            releaseOutput()
            val result=service.run(plan,if(before.operation?.input=="file")before.input else null,before.text,before.trustedKeys)
            if(closed || !currentCoroutineContext().isActive) {result.close();currentCoroutineContext().ensureActive()}
            else mutable.value=mutable.value.copy(output=result)
        }
    }
    fun save(write:suspend (OfflineTaskResult)->Unit) {
        val output=mutable.value.output ?: return
        launch {write(output)}
    }
    fun cancel(){job?.cancel()}
    override fun close() {
        if(closed)return
        closed=true
        val running=job
        val output=mutable.value.output
        mutable.value=mutable.value.copy(output=null)
        if(running!=null){running.invokeOnCompletion{runCatching{output?.close()}};running.cancel()}
        else runCatching{output?.close()}
    }
}
