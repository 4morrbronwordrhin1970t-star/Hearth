package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.registry.*

/** Plan physical removal separately from capability aliases and dependency relationships. */
data class ResourceRemovalPlan(val resource:ResourceIdentity,val aliases:Set<ResourceIdentity>,
    val removeAssets:Set<String>,val preserveAssets:Set<String>,val blockedBy:Set<ResourceIdentity>){
    val allowed get()=blockedBy.isEmpty() && (removeAssets.isNotEmpty() || preserveAssets.isEmpty())
}
fun ResourceInventory.removalPlan(model:ModelDescriptor,physicalAssets:Set<String> = model.assets):ResourceRemovalPlan{
    val aliases=registry.models.filter{it.id==model.id}.map{it.identity}.toSet()
    val otherUsers=registry.models.filter{it.identity !in aliases &&
        ((it.capability to it.id) in installed || it.assets.any{asset->assets[asset]?.active==true})}
    val preserved=physicalAssets.intersect(otherUsers.flatMap{it.assets}.toSet())
    val removed=physicalAssets-preserved
    val blockers=removalDependents(model).map{it.identity}.toSet()
    return ResourceRemovalPlan(model.identity,aliases,removed,preserved,blockers)
}
