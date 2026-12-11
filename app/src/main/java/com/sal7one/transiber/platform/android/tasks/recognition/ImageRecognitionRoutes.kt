package com.sal7one.transiber.platform.android.tasks.recognition

import android.content.Context
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.routing.CapabilityRouter
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.ocr.OcrProfile

internal object ImageRecognitionRoutes {
    fun resolve(context:Context,language:String,selected:String?,preferred:String?=null):OcrProfile? {
        val snapshot=ResourceManager.get(context).read()
        val model=CapabilityRouter(snapshot.inventory).resolve(ModelCapability.TEXT_RECOGNITION,language,selected,
            compareBy<com.sal7one.hearth.core.registry.ModelDescriptor>{it.id!=preferred}
                .thenBy{it.provenance.pins.sumOf{pin->pin.bytes}}.thenBy{it.id}) ?: return null
        return OcrCatalog.profiles.firstOrNull{it.id==model.id}
    }
}
