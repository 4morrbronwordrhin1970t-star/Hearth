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
        data class Node(val language: String,val cost: Long,val ids: List<String>,val hops: Int)
        val queue=java.util.PriorityQueue(compareBy<Node>{it.cost}.thenBy{it.hops})
        val best=mutableMapOf(source to 0L)
        queue.add(Node(source,0L,emptyList(),0))
        while(queue.isNotEmpty()) {
            val current=queue.remove()
            if(current.cost != best[current.language])continue
            if(current.language==target)return current.ids
            for(model in candidates) {
                val missing=model.id !in installedIds
                val cost=current.cost + if(missing)downloadBytes(model.id).coerceAtLeast(1L) else 0L
                for(next in model.outputs(current.language)) {
                    if(next==current.language || next !in model.targets || cost >= (best[next] ?: Long.MAX_VALUE))continue
                    best[next]=cost
                    queue.add(Node(next,cost,if(missing)(current.ids+model.id).distinct() else current.ids,current.hops+1))
                }
            }
        }
        return emptyList()
    }
}
