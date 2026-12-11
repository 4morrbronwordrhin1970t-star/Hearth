package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.registry.recognition.WhisperDownloads
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets
import com.sal7one.transiber.platform.android.resources.downloads.DownloadSpec
import com.sal7one.transiber.platform.android.resources.downloads.FileDownload
import com.sal7one.transiber.platform.android.resources.downloads.FileDownloads

import android.content.Context
import java.util.Locale
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.hearth.core.modules.StarterModels

import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.ocr.OcrModels
import com.sal7one.transiber.platform.android.resources.translation.Ct2Package
import java.io.File

/** Curated catalog and installation state. UI never owns download or model storage. */
internal object OfflineModelLibrary {
    private fun part(id: String) = StarterModels.parts.single { it.id == id }
    val defaultSelection get() = setOf(part(StarterModels.MULTILINGUAL).downloadId)
    data class RowSpec(val id:String,val title:String,val detail:String,val filename:String,val group: OfflineModelGroup)
    fun rows(zh: Boolean): List<RowSpec> {
        fun t(cn:String,en:String)=if(zh)cn else en
        val speech=WhisperDownloads.all.single {it.id=="whisper-base-q5_1"}
        return listOf(
            RowSpec(part(StarterModels.MULTILINGUAL).downloadId,t("多语言文字翻译","Multilingual text translation"),"SMaLL-100 · "+t("中、英、法、韩等","Chinese, English, French, Korean and more"),part(StarterModels.MULTILINGUAL).name,OfflineModelGroup.TRANSLATION),
        ) + StarterModels.parts.mapNotNull { model ->
            val from=model.source ?: return@mapNotNull null
            val to=checkNotNull(model.target)
            val locale=if(zh) Locale.TRADITIONAL_CHINESE else Locale.ENGLISH
            val title="${Locale.forLanguageTag(from).getDisplayLanguage(locale)} → ${Locale.forLanguageTag(to).getDisplayLanguage(locale)}"
            RowSpec(model.downloadId,title,model.family.orEmpty(),model.name,OfflineModelGroup.TRANSLATION)
        } + listOf(
            RowSpec(speech.id,t("语音识别","Speech recognition"),"Whisper base · "+t("多语言","Multilingual"),speech.fileName,OfflineModelGroup.RECOGNITION)
        ) + OcrCatalog.profiles.filter {it.engine=="paddle"}.flatMap { profile->
            profile.assets.map { a->RowSpec(a.id,if(a.id==OcrCatalog.detector.id)t("图片文字检测","Image text detection") else "OCR · "+profile.label,"PaddleOCR",a.filename,OfflineModelGroup.CAMERA) }
        }.distinctBy{it.id} + RowSpec(StarterModels.VOICE_APK_ID,t("离线朗读","Offline read aloud"),"eSpeak NG · "+t("安装需系统确认","Android installation confirmation"),"espeak-android.apk",OfflineModelGroup.READ_ALOUD)
    }

    fun snapshot(context: Context, downloads: FileDownloads): Pair<List<FileDownload>, Set<String>> {
                    val entries=downloads.list()
                    val ready=buildSet {
                        Ct2Catalog.restoreLocal(File(context.filesDir,"ct2-models"))
                        StarterModels.parts.forEach {p->if(Ct2Catalog.find(p.id)?.let {Ct2Package.installed(context,it)}==true)add(p.downloadId)}
                        val speech=WhisperDownloads.all.single {it.id=="whisper-base-q5_1"}
                        if(ModelRegistry.getInstance(context).registeredModels.value.any {it.isValid && it.digest?.hex==speech.sha256})add(speech.id)
                        val ocr=OcrModels(File(context.filesDir,"ocr-models"))
                        OcrCatalog.assets.filter(ocr::installed).forEach {add(it.id)}
                        if(runCatching {context.packageManager.getPackageInfo("com.reecedunn.espeak",0)}.isSuccess)add(StarterModels.VOICE_APK_ID)
                    }
                    return entries to ready
    }
    /** Recommended OCR readers share one detector. Always enqueue missing dependencies,
     * never redownload an already installed or active component. */
    fun pendingSelection(selected: Set<String>, selectable: Set<String>): Set<String> {
        val pending = selected intersect selectable
        val readerIds = OcrCatalog.profiles.filter { it.engine == "paddle" }.map { it.asset.id }.toSet()
        return if (pending.any { it in readerIds } && OcrCatalog.detector.id in selectable)
            pending + OcrCatalog.detector.id else pending
    }
    fun enqueue(downloads: FileDownloads, rows: List<RowSpec>, pending: Set<String>) {
                    rows.filter {it.id in pending}.forEach {r->
                        val asset=checkNotNull(DownloadAssets.find(r.id))
                        downloads.enqueue(DownloadSpec(asset.url,r.filename),true,r.id)
                    }
    }
}
