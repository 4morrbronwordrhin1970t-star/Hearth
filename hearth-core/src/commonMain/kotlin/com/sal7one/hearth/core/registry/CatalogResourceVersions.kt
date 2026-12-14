package com.sal7one.hearth.core.registry

/**
 * Explicit successor declarations for independently installed catalog resources.
 * A new release is a new immutable model/asset ID, not a mutation of an existing pin.
 * This applies to translation, speech, OCR, voice and language data; never infer
 * that a different quantization, engine or language coverage is an upgrade.
 */
object CatalogResourceVersions {
    private data class Successor(val capability:ModelCapability,val previous:String,val replacement:String)
    private val reviewed=listOf(
        // Existing publisher releases, matching Q4_K_M variant and runtime family.
        // HY-MT2 is the workspace's requested successor; older explicit selections survive.
        Successor(ModelCapability.TRANSLATION,"hy-mt15-q4","hy-mt2-q4")
    )
    fun relations(models:List<ModelDescriptor>):Map<ResourceIdentity,Set<ResourceIdentity>>{
        val identities=models.map{it.identity}.toSet()
        val declared=reviewed.groupBy{ResourceIdentity(it.capability,it.replacement)}.mapValues{(_,rows)->
            rows.map{ResourceIdentity(it.capability,it.previous)}.toSet()
        }
        val groups=listOf(LanguageResourceCatalog.supersedes,SyntaxResourceCatalog.supersedes,declared)
        return groups.flatMap{it.entries}.filter{it.key in identities}
            .groupBy({it.key},{it.value}).mapValues{(_,values)->values.flatten().filter{it in identities}.toSet()}
            .filterValues{it.isNotEmpty()}
    }
}
