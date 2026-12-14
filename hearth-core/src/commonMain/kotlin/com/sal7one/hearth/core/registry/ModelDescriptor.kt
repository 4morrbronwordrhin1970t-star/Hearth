package com.sal7one.hearth.core.registry

import com.sal7one.hearth.core.OfflineTranslationRoutes

enum class ModelCapability { TRANSLATION, SPEECH_RECOGNITION, TEXT_RECOGNITION, SPEECH_OUTPUT, DICTIONARY, TEXT_ANALYSIS, LANGUAGE_UNDERSTANDING, SPELLING, MORPHOLOGY, SYNTAX }

/** A transport pin is separate from model identity and the installation directory.
 * Range packages pin the transferred concatenation rather than pretending it is the entire source file.
 */
data class ResourcePin(
    val id: String, val source: String, val bytes: Long, val sha256: String,
    val revision: String? = null, val sourceBytes: Long? = null,
    val ranges: List<LongRange> = emptyList(),
) {
    init {
        require(id.isNotBlank() && source.startsWith("https://") && bytes > 0)
        require(sha256.matches(Regex("[a-f0-9]{64}")))
        if(ranges.isNotEmpty()){
            require(sourceBytes != null && sourceBytes >= bytes)
            require(ranges.all{it.first >= 0 && it.last >= it.first && it.last < sourceBytes})
            require(ranges.zipWithNext().all{(a,b)->a.last < b.first})
            require(ranges.sumOf{it.last-it.first+1}==bytes)
        }
    }
}

/** Installed-file pins are distinct from transport/archive pins. */
data class ModelFileRequirement(val path:String,val bytes:Long,val sha256:String){
    init{
        require(path.isNotBlank() && path.split('/').all{it.isNotBlank() && it!="." && it!=".." && '\\' !in it && ':' !in it})
        require(bytes>0 && sha256.matches(Regex("[a-f0-9]{64}")))
    }
}
/** Contract of the current adapter, not the upstream model release version. Archive-backed
 * formats can publish a manifest requirement before their exact member inventory is known. */
data class ModelInstallContract(val adapterId:String,val schemaVersion:Int=1,
    val manifestName:String?=null,val files:List<ModelFileRequirement> = emptyList(),
    val treeSha256:String?=null){
    init {
        require(adapterId.isNotBlank() && schemaVersion>0)
        require(files.map{it.path}.distinct().size==files.size)
        require(treeSha256==null || treeSha256.matches(Regex("[a-f0-9]{64}")))
    }
}
/** Publisher/license information is never invented for an imported or legacy catalog item. */
data class ModelProvenance(
    val source: String? = null, val license: String? = null,
    val revision: String? = null, val pins: List<ResourcePin> = emptyList(),
    val compatiblePlatforms: Set<String> = emptySet(),
    val installation: ModelInstallContract? = null,
)

/** Stable capability identity, independent of installation and of engine availability. */
data class ModelDescriptor(
    val id: String,
    val label: String,
    val capability: ModelCapability,
    val languages: Set<String>,
    val adapter: String,
    val assets: Set<String>,
    val translation: OfflineTranslationRoutes.Model? = null,
    val provenance: ModelProvenance = ModelProvenance(),
    val runtimeAvailable: Boolean = true,
) {
    init {
        require(id.isNotBlank() && adapter.isNotBlank())
        require((capability == ModelCapability.TRANSLATION) == (translation != null))
        translation?.let { require(it.id == id && languages == it.sources + it.targets) }
    }
}
