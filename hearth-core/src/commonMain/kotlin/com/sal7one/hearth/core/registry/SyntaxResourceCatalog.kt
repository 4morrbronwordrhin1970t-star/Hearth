package com.sal7one.hearth.core.registry

/** Generated from pinned upstream UD 2.5 model manifests. No model weights are bundled. */
object SyntaxResourceCatalog {
    data class Pack(val language:String,val treebank:String,val filename:String,val url:String,
        val revision:String,val bytes:Long,val sha256:String,val license:String,val licenseUrl:String,val replaces:Set<String> = emptySet()){
        val id get()="udpipe-"+sha256
        fun descriptor(runtimeAvailable:Boolean)=ModelDescriptor(id,"UDPipe · "+treebank,ModelCapability.TEXT_ANALYSIS,
            setOf(language),"udpipe-1.4",setOf(id),
            provenance=ModelProvenance(url,license,revision,listOf(ResourcePin(id,url,bytes,sha256,revision)),
                installation=ModelInstallContract("udpipe-1.4",files=listOf(ModelFileRequirement(sha256+".udpipe",bytes,sha256)))),
            runtimeAvailable=runtimeAvailable)
        fun descriptors(runtimeAvailable:Boolean)=descriptor(runtimeAvailable).let{
            listOf(it,it.copy(capability=ModelCapability.SYNTAX))
        }
    }
    val packs=listOf(
        Pack("ca","catalan-ancora","catalan-ancora-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/catalan-ancora-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",18142787L,"a706a200017c3968e2c23ee229d7680d22140d948358e5a667cdece4a997d8ad","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("zh","chinese-gsd","chinese-gsd-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/chinese-gsd-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",13863905L,"08fdd26fcfa0634fa6b81d84eda51a7ca8ed88024dd5accf75c256c85793a001","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("en","english-ewt","english-ewt-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/english-ewt-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",16309608L,"784bd0fa85e3d831fd02a55290d0acfd05c953159dc38cc33d52e1b28add9957","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("fr","french-gsd","french-gsd-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/french-gsd-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",23811948L,"3b10b4c87e7667ac4cf5b301fa075720303c6a1d101cd11a62abde670bebea30","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("de","german-gsd","german-gsd-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/german-gsd-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",21301225L,"3a14db4ff1a7fa6eee756537d579b49c0a000e4fc9bed474b681e31e73f02274","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("it","italian-isdt","italian-isdt-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/italian-isdt-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",19298761L,"dad54daaa01c250f39ec0ae7d29b3f3830c1eea066db4e3a92c39b41f2dd1a40","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("la","latin-ittb","latin-ittb-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/latin-ittb-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",19810306L,"3e0743f35102c3497ff772006ed8ff87fbba57ec7e90b19346c2a4489985fbf2","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("pt","portuguese-bosque","portuguese-bosque-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/portuguese-bosque-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",16974480L,"6d6ff79c2388347426e8dc29c61b759a437ee55789f5925fe21a6df955aac4af","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("ro","romanian-rrt","romanian-rrt-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/romanian-rrt-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",15083269L,"396a0ab7fb21d0148c18049ee72e855e02248ca95897aa51ec8a7f60cd769340","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models"),
        Pack("es","spanish-ancora","spanish-ancora-ud-2.5-191206.udpipe","https://raw.githubusercontent.com/jwijffels/udpipe.models.ud.2.5/17d6bbfb7f138f9ba2cf04692f15d892becf0246/inst/udpipe-ud-2.5-191206/spanish-ancora-ud-2.5-191206.udpipe","17d6bbfb7f138f9ba2cf04692f15d892becf0246",20400504L,"eb7c37977de18072d1f63740c06c588620d48b51dc0c0d0a3604a21db12600fc","CC BY-NC-SA 4.0 (additional treebank conditions may apply)","https://ufal.mff.cuni.cz/udpipe/1/models")
    )
    val supersedes:Map<ResourceIdentity,Set<ResourceIdentity>> get()=packs.filter{it.replaces.isNotEmpty()}
        .flatMap{pack->listOf(ModelCapability.TEXT_ANALYSIS,ModelCapability.SYNTAX).map{cap->
            ResourceIdentity(cap,pack.id) to pack.replaces.map{ResourceIdentity(cap,it)}.toSet()}}.toMap()
    fun find(id:String)=packs.firstOrNull{it.id==id}
}
