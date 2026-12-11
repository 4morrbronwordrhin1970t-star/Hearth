package com.sal7one.transiber.inputs.camera

import android.graphics.Bitmap
import com.sal7one.common_jni.ocr.OcrEngine
import com.sal7one.common_jni.ocr.OcrLine
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.hearth.core.tasks.TaskService
import com.sal7one.hearth.core.vision.PageOcrProgress
import com.sal7one.transiber.platform.android.resources.ocr.OcrProfile
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A verified OCR binding, independent of camera, file, or screen presentation. */
internal class ImageRecognitionSession(
    private val profile:OcrProfile,
    open:(OcrProfile)->OcrEngine,
    io:CoroutineDispatcher=Dispatchers.IO,
    private val recognition:CoroutineDispatcher=Dispatchers.Default,
){
    private val owner=EngineLifecycle<OcrProfile,OcrEngine>({open(it)},OcrEngine::cancel,{it.close()},io)
    val preservesRegions get()=owner.inspect{checkNotNull(it).preservesRegions}
    suspend fun prepare()=owner.prepare(profile)
    suspend fun recognize(bitmap:Bitmap,maximumSide:Int,progress:PageOcrProgress):List<OcrLine> = withContext(recognition){
        val pixels=IntArray(Math.multiplyExact(bitmap.width,bitmap.height))
        bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
        TaskService.recognizeImage(pixels,bitmap.width,bitmap.height){
            owner.use(profile,recognition){it.recognizePage(pixels,bitmap.width,bitmap.height,maximumSide,progress)}
        }
    }
    fun cancel()=owner.cancel()
    suspend fun release()=owner.release()
}
