package com.sal7one.hearth.core.registry

/** Stable resource identity; required revision is exact, not an inferred semantic version. */
data class ResourceIdentity(val capability:ModelCapability,val id:String){
    init{require(id.isNotBlank())}
}
data class ResourceRequirement(val resource:ResourceIdentity,val revision:String?=null){
    init{require(revision==null || revision.isNotBlank())}
}
val ModelDescriptor.identity get()=ResourceIdentity(capability,id)

/** A resolved graph has dependencies first, and may be unavailable without corrupting the registry. */
data class ResourceResolution(val models:List<ModelDescriptor>,val error:String?=null){
    val available get()=error==null
}
