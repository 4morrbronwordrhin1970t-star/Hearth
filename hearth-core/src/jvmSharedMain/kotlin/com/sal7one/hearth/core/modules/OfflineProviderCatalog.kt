package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes

/** A registry snapshot is changed only when providers or trust change, never when text is edited.
 * The virtual translator contains only explicitly authorized, concretely declared directions.
 */
data class OfflineProviderCatalog<F>(
    val bindings: List<OfflineProviderBinding<F>> = emptyList(),
    val trustedKeys: Set<String> = emptySet(),
) {
    init {require(bindings.map {it.key}.distinct().size==bindings.size && bindings.none {it.key==AUTO_KEY})}
    fun isTrusted(binding: OfflineProviderBinding<F>) = binding.builtIn || binding.key in trustedKeys
    val available:List<OfflineProviderBinding<F>> by lazy { listOfNotNull(automaticTranslator())+bindings }

    private fun automaticTranslator():OfflineProviderBinding<F>? {
        val operations=bindings.filter(::isTrusted).flatMap {binding->
            binding.descriptor.operations.filter {it.taskKind()==OfflineTaskKind.TRANSLATION &&
                it.sources.isNotEmpty() && it.targets.isNotEmpty()}.map {binding to it}
        }
        if(operations.size<2)return null
        val models=operations.mapIndexed {index,(binding,op)->
            val pairs=op.sources.filter(::explicit).flatMap {from->
                op.targets.filter {to->explicit(to) && from!=to && binding.supports(op,from,to)}.map {Routes.Direction(from,it)}
            }.toSet()
            Routes.Model(index.toString(),pairs.map {it.source}.toSet(),pairs.map {it.target}.toSet(),pairs)
        }
        val graph=Routes.Graph(models)
        val sources=graph.languages.filter {graph.targets(it).isNotEmpty()}.toSet()
        val targets=sources.flatMap {graph.targets(it)}.toSet()
        if(sources.isEmpty() || targets.isEmpty())return null
        val op=OfflineNativeOperations.translation(sources,targets)
        return OfflineProviderBinding(AUTO_KEY,OfflineExtensionProtocol.Descriptor("hearth.auto","Automatic offline translation",listOf(op)),
            true,{_,from,to->graph.find(from,to)?.isNotEmpty()==true}) {_,request->
            val translated=graph.execute(request.text,request.source,request.target){step,input->
                val (binding,operation)=operations[step.modelId.toInt()]
                OfflineTaskService<F>().run(listOf(OfflineTaskStep(binding,operation,step.source,step.target)),null,input,trustedKeys)
                    .use {it.text}
            }
            OfflineTaskArtifact(translated)
        }
    }
    companion object {const val AUTO_KEY="hearth:auto-translation"}
}
