package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.registry.CapabilityRegistry
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.registry.ModelDescriptor
import com.sal7one.hearth.core.registry.identity
import com.sal7one.hearth.core.registry.ResourceIdentity

enum class AssetPhase { ABSENT, QUEUED, TRANSFERRING, VERIFYING, INSTALLING, PAUSED, FAILED, PRESENT }

data class AssetState(val id: String, val phase: AssetPhase, val bytes: Long = 0, val total: Long = 0,
                      val error: String? = null) {
    val active get() = phase in setOf(AssetPhase.QUEUED, AssetPhase.TRANSFERRING, AssetPhase.VERIFYING, AssetPhase.INSTALLING)
}

/** Installation readiness belongs to the engine's verified model, not a transfer's progress. */
data class ResourceInventory(
    val registry: CapabilityRegistry,
    val installed: Set<Pair<ModelCapability, String>>,
    val assets: Map<String, AssetState>,
) {
    fun resolution(model:ModelDescriptor)=registry.resolveResources(listOf(model.identity))
    fun ready(model:ModelDescriptor):Boolean {
        val resolved=resolution(model)
        return resolved.available && resolved.models.all{(it.capability to it.id) in installed}
    }
    fun missing(model:ModelDescriptor):Set<String> {
        val resolved=resolution(model)
        if(!resolved.available)return emptySet()
        return resolved.models.filter{(it.capability to it.id) !in installed}
            .flatMap{it.assets}.filter{assets[it]?.phase!=AssetPhase.PRESENT}.toSet()
    }
    fun pending(models: List<ModelDescriptor>): Set<String> = models.flatMap { missing(it) }
        .filter { assets[it]?.active != true }.toSet()
    fun updates(model:ModelDescriptor):List<ModelDescriptor> =
        if((model.capability to model.id) !in installed)emptyList() else registry.replacements(model).filterNot(::ready)

    /** Removing a file affects every capability alias of that file. Block removal when other installed
     * resources require it. The caller must separately confirm shared-capability removal. */
    fun removalDependents(model:ModelDescriptor):List<ModelDescriptor> {
        val aliases=registry.models.filter{it.id==model.id}.map{it.identity}.toSet()
        fun dependsOnAlias(key:ResourceIdentity,seen:MutableSet<ResourceIdentity>):Boolean{
            if(key in aliases)return true
            if(!seen.add(key))return false
            return registry.requirements[key].orEmpty().any{dependsOnAlias(it.resource,seen)}
        }
        return registry.models.filter{other->
            other.identity !in aliases && (other.capability to other.id) in installed &&
                dependsOnAlias(other.identity,mutableSetOf())
        }
    }
    fun installedModels(capability: ModelCapability) = registry.models(capability).filter(::ready)
}
