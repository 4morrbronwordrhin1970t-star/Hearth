package com.sal7one.hearth.core

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Platform-neutral translation graph. A model declares exact edges or a Cartesian language inventory.
 * Installed engines remain independent; the graph never loads weights, starts a process or accesses a network.
 */
object OfflineTranslationRoutes {
    data class Direction(val source: String, val target: String)
    data class Model(val id: String, val sources: Set<String>, val targets: Set<String>,
                     val pairs: Set<Direction>? = null) {
        fun outputs(source: String): Set<String> = if (source !in sources) emptySet()
            else pairs?.asSequence()?.filter { it.source == source }?.map { it.target }?.toSet()
                ?: targets
    }
    data class Step(val modelId: String, val source: String, val target: String)

    class Graph(models: List<Model>) {
        private val models = models.toList()
        init { require(this.models.map { it.id }.distinct().size == this.models.size) { "Duplicate translation model identity" } }
        val languages: Set<String> = languages(this.models)
        private val edges = languages.associateWith { from ->
            buildMap<String, Step> {
                for (model in this@Graph.models) for (to in model.outputs(from).sorted()) {
                    if (from != to && to in model.targets && to !in this) put(to, Step(model.id,from,to))
                }
            }
        }
        private fun paths(source: String, target: String? = null): Map<String, List<Step>> {
            val seen = mutableMapOf(source to emptyList<Step>())
            val queue = ArrayDeque<String>()
            queue.add(source)
            while (queue.isNotEmpty()) {
                val from = queue.removeFirst()
                for ((to,step) in edges[from].orEmpty()) {
                    if (to in seen) continue
                    seen[to] = seen.getValue(from) + step
                    if (to == target) return seen
                    queue.add(to)
                }
            }
            return seen
        }
        fun find(source: String, target: String): List<Step>? =
            if (source == target) emptyList() else paths(source,target)[target]
        fun targets(source: String): Set<String> = paths(source).keys - source
        fun directions(): Set<Direction> = languages.flatMap { from -> targets(from).map { Direction(from,it) } }.toSet()
        /** A path is immutable for the job. Native handles and resource ownership belong to adapters. */
        suspend fun execute(text: String, source: String, target: String,
                            translate: suspend (Step, String) -> String): String {
            val path = requireNotNull(find(source,target)) { "No installed offline translation route: $source → $target" }
            var result = text
            for (step in path) {
                currentCoroutineContext().ensureActive()
                result = translate(step,result)
                check(result.isNotBlank()) { "Translation model ${step.modelId} returned empty text" }
            }
            return result
        }
    }
    fun find(models: List<Model>, source: String, target: String): List<Step>? = Graph(models).find(source,target)
    fun languages(models: List<Model>): Set<String> = models.flatMap { it.sources + it.targets }.toSet()

    /** The common pipeline reads declared capabilities, never runtime-specific option encodings. */
    fun model(selection: EngineSelection): Model {
        fun codes(key: String) = selection.options[key].orEmpty().split(',').map(String::trim)
            .filter { it.isNotBlank() && it !in setOf("auto","multilingual","und","mul") }.toSet()
        val sources = codes("sources")
        val targets = codes("targets")
        val pairs = if (selection.options["family"] == "riva-translate")
            sources.flatMap { from -> targets.filter { from == "en" || it == "en" }.map { Direction(from,it) } }.toSet()
            else null
        return Model(selection.modelId,sources,targets,pairs)
    }
}
