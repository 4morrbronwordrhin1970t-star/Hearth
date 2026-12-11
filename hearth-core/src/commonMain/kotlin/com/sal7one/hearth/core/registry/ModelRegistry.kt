package com.sal7one.hearth.core.registry

/** Immutable model identities and shared asset pins; never owns platform files. */
class ModelRegistry(descriptors: List<ModelDescriptor>) {
    val models = descriptors.toList()
    private val byIdentity = models.associateBy { it.capability to it.id }
    private val byCapability = models.groupBy { it.capability }
    val pins: Map<String, ResourcePin> = buildMap {
        for (model in models) for (pin in model.provenance.pins) {
            val previous = get(pin.id)
            require(previous == null || previous.copy(revision=null)==pin.copy(revision=null)) {
                "Conflicting pinned asset: ${pin.id}"
            }
            put(pin.id,pin)
        }
    }
    init { require(byIdentity.size == models.size) { "Duplicate model identity" } }
    fun models(capability: ModelCapability) = byCapability[capability].orEmpty()
    fun find(capability: ModelCapability,id: String) = byIdentity[capability to id]
}

/** Joins the independent language and model indexes for capability discovery. */
class CapabilityRegistry(descriptors: List<ModelDescriptor>) {
    val modelRegistry = ModelRegistry(descriptors)
    val models get() = modelRegistry.models
    val languages = LanguageRegistry(models)
    val pins get() = modelRegistry.pins
    override fun equals(other: Any?): Boolean = other is CapabilityRegistry && models == other.models
    override fun hashCode(): Int = models.hashCode()
    fun models(capability: ModelCapability) = modelRegistry.models(capability)
    fun languages(capability: ModelCapability) = languages.codes(capability)
    fun supporting(capability: ModelCapability,language:String) = models(capability).filter { language in it.languages }
    fun find(capability: ModelCapability,id:String) = modelRegistry.find(capability,id)
}
