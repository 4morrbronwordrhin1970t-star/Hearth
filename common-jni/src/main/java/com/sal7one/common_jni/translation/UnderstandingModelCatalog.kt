package com.sal7one.common_jni.translation

/** Official Qwen weights, pinned independently of the translation model catalogue. */
object UnderstandingModelCatalog {
    val qwen = TranslationModelSpec("qwen3-4b-understanding-q4", "Qwen3 4B · Q4_K_M", "qwen3-understanding", "Q4_K_M",
        2497280256L, "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
        "Qwen/Qwen3-4B-GGUF", "bc640142c66e1fdd12af0bd68f40445458f3869b", "Qwen3-4B-Q4_K_M.gguf")
    // Requested initial coverage, not a measured model accuracy claim.
    val languages = setOf("en","zh","es","fr","it","pt","de","ro","ca","la")
    fun find(id:String)=qwen.takeIf{it.id==id}
}
