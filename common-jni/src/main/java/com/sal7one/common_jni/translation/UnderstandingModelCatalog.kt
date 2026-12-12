package com.sal7one.common_jni.translation

import com.sal7one.hearth.core.registry.UnderstandingResource as Pin

/** Android native adapter view of the shared understanding resource identity. */
object UnderstandingModelCatalog {
    val qwen=TranslationModelSpec(Pin.id,Pin.label,Pin.family,"Q4_K_M",Pin.bytes,Pin.sha256,Pin.repo,Pin.revision,Pin.filename)
    val languages=Pin.languages
    fun find(id:String)=qwen.takeIf{it.id==id}
}
