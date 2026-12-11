package com.sal7one.transiber.ui.workspace.camera

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import com.sal7one.transiber.features.ocr.CameraOcrController
import com.sal7one.hearth.core.tasks.ContentOrigin

/** Owned by the entry task, not by the temporary camera/settings composition. */
internal class CameraCaptureState(context:Context):AutoCloseable {
    val controller=CameraOcrController(context.applicationContext)
    val frozen=mutableStateOf<Bitmap?>(null)
    val fullImage=mutableStateOf<Bitmap?>(null)
    val origin=mutableStateOf(ContentOrigin.CAMERA)
    fun reset(){controller.stop();controller.invalidate();frozen.value=null;fullImage.value=null;origin.value=ContentOrigin.CAMERA}
    override fun close(){controller.close();frozen.value=null;fullImage.value=null}
}
