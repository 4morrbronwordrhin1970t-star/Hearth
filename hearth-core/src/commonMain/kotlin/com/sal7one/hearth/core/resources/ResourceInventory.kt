package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.registry.CapabilityRegistry
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.registry.ModelDescriptor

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
    fun ready(model: ModelDescriptor) = (model.capability to model.id) in installed
    fun missing(model: ModelDescriptor) = if (ready(model)) emptySet() else
        model.assets.filter { assets[it]?.phase != AssetPhase.PRESENT }.toSet()
    fun pending(models: List<ModelDescriptor>): Set<String> = models.flatMap { missing(it) }
        .filter { assets[it]?.active != true }.toSet()
    fun installedModels(capability: ModelCapability) = registry.models(capability).filter(::ready)
}
