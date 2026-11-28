package com.sal7one.hearth.core

/** Direct model first; otherwise use a shortest offline path. Model ordering is user preference. */
object OfflineTranslationRoutes {
    data class Model(val id: String, val sources: Set<String>, val targets: Set<String>)
    data class Step(val modelId: String, val source: String, val target: String)
    fun find(models: List<Model>, source: String, target: String): List<Step>? {
        if (source == target) return emptyList()
        val seen = mutableSetOf(source)
        val queue = ArrayDeque<Pair<String, List<Step>>>()
        queue.add(source to emptyList())
        while (queue.isNotEmpty()) {
            val (from, path) = queue.removeFirst()
            for (model in models) {
                if (from !in model.sources) continue
                for (to in model.targets.sorted()) {
                    if (!seen.add(to)) continue
                    val next = path + Step(model.id, from, to)
                    if (to == target) return next
                    queue.add(to to next)
                }
            }
        }
        return null
    }
    fun languages(models: List<Model>): Set<String> = models.flatMap { it.sources + it.targets }.toSet()
}
