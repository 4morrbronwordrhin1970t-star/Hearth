package com.sal7one.transiber.platform.android.registry

import android.content.Context
import com.sal7one.hearth.core.registry.*
import com.sal7one.common_jni.translation.LocalTranslationSession
import com.sal7one.common_jni.translation.UnderstandingModelCatalog
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy

/** Installed capability declarations and model identity, independent of execution ownership. */
internal object UnderstandingModelRegistry {
    const val MODEL_ID="eurollm-17b-q4"
    fun descriptor(model:ModelDescriptor):ModelDescriptor? =
        model.takeIf{it.id==MODEL_ID && it.capability==ModelCapability.TRANSLATION}?.copy(
            capability=ModelCapability.LANGUAGE_UNDERSTANDING,translation=null,adapter="llama-instruct-eurollm")
    fun qwenDescriptor(context:Context):ModelDescriptor {
        return UnderstandingResource.descriptor(LocalModelPolicy.allowed(context) &&
            android.os.Process.is64Bit() && LocalTranslationSession.qwenUnderstandingAvailable())
    }
    fun qwenFile(context:Context)=com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels(java.io.File(context.filesDir,"translation-models")).file(UnderstandingModelCatalog.qwen)
}
