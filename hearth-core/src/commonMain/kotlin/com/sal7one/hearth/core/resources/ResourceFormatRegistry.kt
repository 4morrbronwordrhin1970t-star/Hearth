package com.sal7one.hearth.core.resources

/** A format is independent of language and execution engine; unknown schemas never get guessed. */
data class ResourceFormatKey(val format:String,val schema:Int){
    init{require(format.isNotBlank() && schema>0)}
}
class ResourceFormatAdapter<B:Any>(val key:ResourceFormatKey,ids:Collection<String>,val bind:(String)->B?){
    val identities=ids.toList().also{require(it.all(String::isNotBlank) && it.distinct().size==it.size)}
}

/** Immutable registration, shared by platform composition roots. This holds no file or download state. */
class ResourceFormatRegistry<B:Any>(adapters:List<ResourceFormatAdapter<B>>){
    private val byFormat=adapters.associateBy{it.key}
    private val byResource=buildMap{
        for(adapter in adapters)for(id in adapter.identities){
            require(put(id,adapter)==null){"Conflicting resource format: $id"}
        }
    }
    init{require(byFormat.size==adapters.size){"Duplicate resource format"}}
    fun format(id:String)=byResource[id]?.key
    fun find(id:String):B?=byResource[id]?.let{checkNotNull(it.bind(id)){"Registered resource cannot be bound: $id"}}
    fun find(id:String,key:ResourceFormatKey):B?=if(format(id)==key)find(id)else null
    fun all():List<B> = byResource.keys.map{checkNotNull(find(it))}
}
object LanguageResourceFormats {
    val sqlite=ResourceFormatKey("hearth.sqlite-language",1)
    val udpipe=ResourceFormatKey("udpipe-1.4",1)
    val gguf=ResourceFormatKey("gguf",1)
}
