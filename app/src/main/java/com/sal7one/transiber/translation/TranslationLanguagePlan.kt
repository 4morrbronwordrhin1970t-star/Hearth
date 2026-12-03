package com.sal7one.transiber.translation

import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes

/** Language discovery is independent of the installed inventory. A plan never starts I/O. */
internal class TranslationLanguagePlan(
    val available: List<Routes.Model>,
    val installed: List<Routes.Model>,
    private val downloadBytes: (String) -> Long = { 1L },
) {
    private val ready = Routes.Graph(installed)
    private val candidates = (installed + available).distinctBy { it.id }
    private val catalog = Routes.Graph(candidates)
    private val installedIds = installed.map { it.id }.toSet()
    val languages = catalog.languages
    fun canTranslate(source: String, target: String): Boolean =
        source != target && ready.find(source, target) != null
    fun canDownload(source: String, target: String): Boolean =
        source != target && catalog.find(source, target) != null
    fun missing(source: String, target: String): List<String> {
        if (canTranslate(source,target)) return emptyList()
        if (!canDownload(source,target)) return emptyList()
        // Choose the least additional transfer, not the shortest hop count through
        // a multi-gigabyte model. Existing compatible engines have zero transfer cost.
        // The search state includes purchased model IDs. A model may supply
        // several edges but its archive is downloaded only once.
        data class Node(val language: String, val cost: Long, val ids: Set<String>, val hops: Int)
        val queue = java.util.PriorityQueue(compareBy<Node> { it.cost }.thenBy { it.hops })
        val frontier = mutableMapOf<String, MutableList<Node>>()
        fun offer(node: Node) {
            val states = frontier.getOrPut(node.language) { mutableListOf() }
            if (states.any { old -> node.ids.containsAll(old.ids) && old.cost <= node.cost &&
                    (old.cost < node.cost || old.hops <= node.hops) }) return
            states.removeAll { old -> old.ids.containsAll(node.ids) && node.cost <= old.cost &&
                    (node.cost < old.cost || node.hops <= old.hops) }
            states.add(node)
            queue.add(node)
        }
        offer(Node(source, 0L, emptySet(), 0))
        while (queue.isNotEmpty()) {
            val current = queue.remove()
            if (current !in frontier[current.language].orEmpty()) continue
            if (current.language == target) return current.ids.toList()
            for (model in candidates) {
                val purchase = model.id !in installedIds && model.id !in current.ids
                val bytes = if (purchase) downloadBytes(model.id).coerceAtLeast(1L) else 0L
                val cost = if (Long.MAX_VALUE - current.cost < bytes) Long.MAX_VALUE else current.cost + bytes
                for (next in model.outputs(current.language)) {
                    if (next == current.language || next !in model.targets) continue
                    offer(Node(next, cost, if (purchase) current.ids + model.id else current.ids, current.hops + 1))
                }
            }
        }
        return emptyList()
    }
}
