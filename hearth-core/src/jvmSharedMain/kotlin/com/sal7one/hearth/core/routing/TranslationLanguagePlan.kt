package com.sal7one.hearth.core.routing

import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes

/** Language discovery is independent of the installed inventory. A plan never starts I/O. */
class TranslationLanguagePlan private constructor(
    val available: List<Routes.Model>,
    val installed: List<Routes.Model>,
    private val downloadBytes: (String) -> Long,
    private val assetCosts: ((String) -> Map<String,Long>)?,
) {
    constructor(available:List<Routes.Model>,installed:List<Routes.Model>,downloadBytes:(String)->Long={1L}):
        this(available,installed,downloadBytes,null)
    companion object {
        fun fromInventory(inventory:com.sal7one.hearth.core.resources.ResourceInventory,preferred:String?=null,
                          assets:(String)->Map<String,Long>):TranslationLanguagePlan {
            val router=CapabilityRouter(inventory)
            return byAssets(router.translationModels(false,preferred),router.translationModels(true,preferred),assets)
        }
        /** Asset identities, rather than package identities, determine marginal acquisition cost. */
        fun byAssets(available:List<Routes.Model>,installed:List<Routes.Model>,
                     assets:(String)->Map<String,Long>):TranslationLanguagePlan =
            TranslationLanguagePlan(available,installed,{1L},assets)
    }
    private val ready = Routes.Graph(installed)
    private val candidates = (installed + available).distinctBy { it.id }
    private val catalog = Routes.Graph(candidates)
    private val installedIds = installed.map { it.id }.toSet()
    val languages = catalog.languages
    private val prices by lazy {
        candidates.associate { model ->
            model.id to (assetCosts?.invoke(model.id) ?: mapOf(model.id to downloadBytes(model.id).coerceAtLeast(1L)))
                .also { require(it.values.all { bytes->bytes>=0 }) }
        }
    }
    private val edges by lazy {
        languages.associateWith { from ->
            candidates.flatMap { model -> model.outputs(from).filter { it != from && it in model.targets }
                .map { to -> model.id to to } }
        }
    }
    private data class Request(val pairs:List<Pair<String,String>>,val preferences:Map<Pair<String,String>,String>)
    private val cache = java.util.concurrent.ConcurrentHashMap<Request,List<String>>()
    fun direct(source:String,target:String):List<Routes.Model> =
        candidates.filter{target in it.outputs(source)}
    fun installedFor(source:String,target:String,preferred:String?=null):List<Routes.Model> =
        if(preferred==null)installed else installed.filter{it.id==preferred && target in it.outputs(source)}
    fun canTranslate(source: String, target: String, preferred:String?=null): Boolean =
        source != target && if(preferred==null) ready.find(source,target)!=null else installedFor(source,target,preferred).isNotEmpty()
    fun canDownload(source: String, target: String, preferred:String?=null): Boolean =
        source != target && if(preferred==null) catalog.find(source,target)!=null else direct(source,target).any{it.id==preferred}
    /** The workspace consumes the same route and cost policy as preparation screens. */
    fun workspaceAvailability(source:String,target:String,explicit:String?=null,
        externalReady:Boolean=false):com.sal7one.hearth.core.workspace.WorkspaceAvailability {
        val ready=source==target || externalReady || canTranslate(source,target,explicit)
        if(ready)return com.sal7one.hearth.core.workspace.WorkspaceAvailability(com.sal7one.hearth.core.workspace.WorkspaceResourceStatus.READY)
        // Do not run the cost optimizer on every presentation update. This is a
        // compatibility preview; preparation still calls missing() for the optimal batch.
        val candidates=if(explicit!=null)direct(source,target).filter{it.id==explicit}.map{it.id}
            else catalog.find(source,target).orEmpty().map{it.modelId}
        val needed=candidates.filter{it !in installedIds}.toSet()
        return if(needed.isNotEmpty())com.sal7one.hearth.core.workspace.WorkspaceAvailability(com.sal7one.hearth.core.workspace.WorkspaceResourceStatus.NEEDS_RESOURCES,needed)
            else com.sal7one.hearth.core.workspace.WorkspaceAvailability(com.sal7one.hearth.core.workspace.WorkspaceResourceStatus.UNAVAILABLE)
    }
    fun missing(source: String, target: String): List<String> = missing(listOf(source to target))

    /** Search across all requested directions with a shared set of acquired assets.
     * Unsupported directions never prevent preparation of a supported direction.
     * The bounded fallback is a valid route union, never an incomplete plan.
     */
    fun missing(pairs: List<Pair<String, String>>,preferences:Map<Pair<String,String>,String> = emptyMap()): List<String> {
        if(cache.size>=256)cache.clear()
        return cache.computeIfAbsent(Request(pairs.distinct(),preferences.filterKeys{it in pairs})) { solve(it.pairs,it.preferences) }
    }
    private fun solve(pairs: List<Pair<String,String>>,preferences:Map<Pair<String,String>,String>): List<String> {
        // Explicit choices are not silently replaced by a cheaper installed model.
        val mandatory=pairs.mapNotNull{pair->preferences[pair]?.takeIf{id->
            canDownload(pair.first,pair.second,id) && id !in installedIds
        }}.toSet()
        val pending = pairs.filter { (a,b) -> (a to b) !in preferences && !canTranslate(a,b) && canDownload(a,b) }
        if (pending.isEmpty()) return mandatory.toList()
        val fallback = mandatory+pending.flatMap { (a,b) -> catalog.find(a,b).orEmpty().map { it.modelId } }
            .filterNot { it in installedIds }.toSet()
        fun cost(ids: Set<String>): Long {
            val assets=linkedMapOf<String,Long>()
            for(id in ids)for((asset,bytes) in prices.getValue(id)){
                val old=assets.putIfAbsent(asset,bytes)
                require(old==null || old==bytes){"Conflicting transfer size for $asset"}
            }
            return assets.values.fold(0L){total,bytes->if(Long.MAX_VALUE-total<bytes)Long.MAX_VALUE else total+bytes}
        }
        val upperBound = cost(fallback)
        data class Node(val stage: Int, val language: String, val ids: Set<String>, val cost: Long, val hops: Int)
        val queue = java.util.PriorityQueue(compareBy<Node> { it.cost }.thenBy { it.hops }
            .thenByDescending { it.stage }.thenBy { it.language })
        val frontier = mutableMapOf<Pair<Int,String>, MutableList<Node>>()
        var offered = 0
        fun offer(node: Node) {
            if (node.cost > upperBound || offered >= 20000) return
            val states = frontier.getOrPut(node.stage to node.language) { mutableListOf() }
            if (states.any { old -> node.ids.containsAll(old.ids) && old.cost <= node.cost &&
                    (old.cost < node.cost || old.hops <= node.hops) }) return
            states.removeAll { old -> old.ids.containsAll(node.ids) && node.cost <= old.cost &&
                    (node.cost < old.cost || node.hops <= old.hops) }
            states.add(node)
            queue.add(node)
            offered++
        }
        offer(Node(0,pending.first().first,mandatory,cost(mandatory),0))
        while (queue.isNotEmpty() && offered < 20000) {
            val current = queue.remove()
            if (current !in frontier[current.stage to current.language].orEmpty()) continue
            if (current.language == pending[current.stage].second) {
                if (current.stage == pending.lastIndex) return current.ids.toList()
                val nextStage = current.stage+1
                offer(current.copy(stage=nextStage,language=pending[nextStage].first))
                continue
            }
            for ((modelId,next) in edges[current.language].orEmpty()) {
                val ids = if (modelId in installedIds) current.ids else current.ids+modelId
                offer(Node(current.stage,next,ids,if(ids==current.ids) current.cost else cost(ids),current.hops+1))
            }
        }
        return fallback.toList()
    }
}
