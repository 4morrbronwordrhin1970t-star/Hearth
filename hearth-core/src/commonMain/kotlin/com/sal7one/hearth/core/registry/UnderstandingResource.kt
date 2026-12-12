package com.sal7one.hearth.core.registry

/** The pinned understanding model is never a translation route. */
object UnderstandingResource {
    const val id="qwen3-4b-understanding-q4"
    const val label="Qwen3 4B · Q4_K_M"
    const val family="qwen3-understanding"
    const val bytes=2497280256L
    const val sha256="7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5"
    const val repo="Qwen/Qwen3-4B-GGUF"
    const val revision="bc640142c66e1fdd12af0bd68f40445458f3869b"
    const val filename="Qwen3-4B-Q4_K_M.gguf"
    const val license="Apache-2.0"
    const val adapter="llama-instruct-qwen3"
    const val modelCard="https://huggingface.co/"+repo
    const val url=modelCard+"/resolve/"+revision+"/"+filename
    val languages=setOf("en","zh","es","fr","it","pt","de","ro","ca","la")
    fun descriptor(available:Boolean)=ModelDescriptor(id,label,ModelCapability.LANGUAGE_UNDERSTANDING,languages,adapter,setOf(id),
        provenance=ModelProvenance(modelCard,license,revision,listOf(ResourcePin(id,url,bytes,sha256,revision)),
            installation=ModelInstallContract(adapter,files=listOf(ModelFileRequirement(id+".gguf",bytes,sha256)))),
        runtimeAvailable=available)
}
