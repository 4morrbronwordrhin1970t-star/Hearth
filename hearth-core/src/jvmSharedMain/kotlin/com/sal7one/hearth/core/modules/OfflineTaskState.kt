package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol

data class OfflineTaskState<F>(
    val catalog: OfflineProviderCatalog<F> = OfflineProviderCatalog(),
    val primary: OfflineTaskChoice? = null,
    val source: String = "",
    val target: String = "",
    val text: String = "",
    val input: F? = null,
    val translation: OfflineTaskChoice? = null,
    val translationTarget: String = "",
    val voice: OfflineTaskChoice? = null,
    val output: OfflineTaskResult? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val execution:OfflineTaskExecution?=null,
) {
    val providers get() = catalog.available
    val trustedKeys get() = catalog.trustedKeys
    fun provider(choice: OfflineTaskChoice?) = providers.firstOrNull { it.key==choice?.providerKey }
    fun op(choice: OfflineTaskChoice?) = provider(choice)?.descriptor?.operations?.firstOrNull { it.id==choice?.operationId }
    fun isTrusted(binding: OfflineProviderBinding<F>) = catalog.isTrusted(binding)
    val binding get() = provider(primary)
    val operation get() = op(primary)
    val trusted get() = binding?.let(::isTrusted)==true
    val primaryTargets get() = operation?.targets.orEmpty().filter { code ->
        val selected=binding ?: return@filter false
        val operation=operation ?: return@filter false
        selected.supports(operation,source,code) && (operation.taskKind()!=OfflineTaskKind.TRANSLATION || code!=source)
    }
    val language get() = operation?.let { outputLanguage(it,source,target) }
    private fun choices(kind: OfflineTaskKind) = providers.filter(::isTrusted).flatMap { binding ->
        binding.descriptor.operations.filter { it.taskKind()==kind }.map { OfflineTaskChoice(binding.key,it.id) }
    }
    fun label(choice: OfflineTaskChoice) = "${provider(choice)?.descriptor?.label.orEmpty()} · ${op(choice)?.label.orEmpty()}"
    fun targets(choice: OfflineTaskChoice): List<String> {
        val from=language ?: return emptyList()
        val operation=op(choice) ?: return emptyList()
        val binding=provider(choice) ?: return emptyList()
        return operation.targets.filter { it!=from && explicit(it) && binding.supports(operation,from,it) }
    }
    val translators get() = if(operation?.taskKind()==OfflineTaskKind.RECOGNITION && language!=null)
        choices(OfflineTaskKind.TRANSLATION).filter { targets(it).isNotEmpty() } else emptyList()
    val finalLanguage get() = if(translation!=null)translationTarget.takeIf(::explicit) else language
    fun voiceSource(choice: OfflineTaskChoice,language: String) = if(op(choice)?.sources.isNullOrEmpty()) "" else language
    val voices get() = finalLanguage?.let { language -> choices(OfflineTaskKind.SPEECH).filter { choice ->
        provider(choice)?.supports(requireNotNull(op(choice)),voiceSource(choice,language),language)==true
    } }.orEmpty()
    val canRun get() = !busy && trusted && binding?.let { b -> operation?.let { op ->
        b.supports(op,source,target) && (op.taskKind()!=OfflineTaskKind.TRANSLATION || explicit(source) && explicit(target) && source!=target) &&
            (if(op.input=="file")input!=null else text.isNotBlank())
    } }==true && (translation==null || translation in translators && translationTarget in targets(translation)) &&
        (voice==null || voice in voices)

    fun plan(): List<OfflineTaskStep<F>> = buildList {
        add(OfflineTaskStep(requireNotNull(binding),requireNotNull(operation),source,target))
        translation?.let { add(OfflineTaskStep(requireNotNull(provider(it)),requireNotNull(op(it)),requireNotNull(language),translationTarget)) }
        voice?.let { val code=requireNotNull(finalLanguage);add(OfflineTaskStep(requireNotNull(provider(it)),requireNotNull(op(it)),voiceSource(it,code),code)) }
    }
    fun validFollowups(): OfflineTaskState<F> {
        val next = if(translation!=null && (translation !in translators || translationTarget !in targets(translation)))
            copy(translation=null,translationTarget="",voice=null) else this
        return if(next.voice!=null && next.voice !in next.voices)next.copy(voice=null) else next
    }
}
