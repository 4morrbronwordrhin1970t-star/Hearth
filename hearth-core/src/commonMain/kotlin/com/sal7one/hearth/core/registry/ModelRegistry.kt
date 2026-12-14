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
class CapabilityRegistry(descriptors:List<ModelDescriptor>,requirements:Map<ResourceIdentity,List<ResourceRequirement>>,
    supersedes:Map<ResourceIdentity,Set<ResourceIdentity>>) {
    constructor(descriptors:List<ModelDescriptor>):this(descriptors,emptyMap(),emptyMap())
    constructor(descriptors:List<ModelDescriptor>,requirements:Map<ResourceIdentity,List<ResourceRequirement>>):this(descriptors,requirements,emptyMap())
    val supersedes=supersedes.mapValues{it.value.toSet()}.toMap()
    val requirements=requirements.mapValues{(_,items)->items.toList()}.toMap()
    val modelRegistry = ModelRegistry(descriptors)
    init{
        val visiting=mutableSetOf<ResourceIdentity>()
        val done=mutableSetOf<ResourceIdentity>()
        fun visit(key:ResourceIdentity){
            if(key in done)return
            require(visiting.add(key)){"Cyclic resource version relation: ${key.id}"}
            for(old in this.supersedes[key].orEmpty()){
                require(old.capability==key.capability){"Incompatible resource version capability"}
                visit(old)
            }
            visiting.remove(key);done.add(key)
        }
        this.supersedes.keys.forEach(::visit)
    }
    val models get() = modelRegistry.models
    val languages = LanguageRegistry(models)
    val pins get() = modelRegistry.pins
    override fun equals(other: Any?): Boolean = other is CapabilityRegistry && models == other.models && requirements==other.requirements && supersedes==other.supersedes
    override fun hashCode(): Int = 31*(31*models.hashCode()+requirements.hashCode())+supersedes.hashCode()
    fun models(capability: ModelCapability) = modelRegistry.models(capability)
    fun languages(capability: ModelCapability) = languages.codes(capability)
    fun supporting(capability: ModelCapability,language:String) = models(capability).filter { language in it.languages }
    fun find(capability: ModelCapability,id:String) = modelRegistry.find(capability,id)

    /** Upgrade relations are explicit publisher/catalog declarations, never sorted revision strings. */
    fun replacements(old:ModelDescriptor):List<ModelDescriptor> = models(old.capability).filter{candidate->
        candidate.id!=old.id && old.identity in supersedes[candidate.identity].orEmpty() &&
            candidate.adapter==old.adapter && candidate.languages.containsAll(old.languages) &&
            candidate.provenance.revision!=null && candidate.provenance.revision!=old.provenance.revision &&
            old.translation?.let{before->candidate.translation?.let{after->
                before.sources.all{source->after.outputs(source).containsAll(before.outputs(source))}
            }==true}!=false &&
            resolveResources(listOf(candidate.identity)).available
    }

    fun resolveResources(roots:List<ResourceIdentity>):ResourceResolution {
        val done=linkedMapOf<ResourceIdentity,ModelDescriptor>()
        val visiting=mutableSetOf<ResourceIdentity>()
        fun visit(key:ResourceIdentity,revision:String?):String?{
            val model=find(key.capability,key.id)?:return "Missing resource: ${key.id} (${key.capability.name})"
            if(revision!=null && model.provenance.revision!=revision)return "Resource revision mismatch: ${key.id}"
            if(!model.runtimeAvailable)return "Incompatible runtime: ${key.id}"
            if(key in done)return null
            if(!visiting.add(key))return "Resource dependency cycle: ${key.id}"
            for(requirement in requirements[key].orEmpty()){
                val error=visit(requirement.resource,requirement.revision)
                if(error!=null)return error
            }
            visiting.remove(key)
            done[key]=model
            return null
        }
        for(root in roots){
            val error=visit(root,null)
            if(error!=null)return ResourceResolution(emptyList(),error)
        }
        return ResourceResolution(done.values.toList())
    }
}
