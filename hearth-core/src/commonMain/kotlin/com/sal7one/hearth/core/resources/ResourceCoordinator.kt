package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.registry.ResourceIdentity
import com.sal7one.hearth.core.registry.ModelDescriptor

/**
 * The portable resource manager. Platform stores supply verified presence and active transfers,
 * and transport adapters commit the plan. Budget and deduplication are identical on both platforms.
 */
object ResourceCoordinator {
    /** Resolve declared dependencies once, before platform download planning. */
    fun preparationModels(inventory:ResourceInventory,selection:List<ResourceIdentity>):List<ModelDescriptor>{
        val resolution=inventory.registry.resolveResources(selection)
        check(resolution.available){resolution.error?:"Resource unavailable"}
        return resolution.models.filterNot(inventory::ready)
    }

    fun plan(transfers:List<ResourceTransfer>,present:Set<String>,active:Set<String>,downloaded:Map<String,Long>):ResourceBatch =
        ResourceBatch.plan(transfers,present,active,downloaded)

    fun enqueue(batch:ResourceBatch,customFolder:Boolean,availableBytes:Long,submit:(ResourceTransfer)->Unit) {
        if (batch.transfers.isEmpty()) return
        val required=batch.required(customFolder)
        check(availableBytes>=required) {
            "Not enough storage: ${required/1048576} MiB required, ${availableBytes/1048576} MiB available."
        }
        batch.transfers.forEach(submit)
    }
}
