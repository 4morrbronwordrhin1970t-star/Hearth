package com.sal7one.transiber.models

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.hearth.core.modules.StarterModels
import com.sal7one.transiber.downloads.*
import com.sal7one.transiber.ocr.OcrCatalog
import com.sal7one.transiber.ocr.OcrModels
import com.sal7one.transiber.translation.Ct2Package
import kotlinx.coroutines.*
import java.io.File

/** Recommended models are selections in the existing durable queue, not a second downloader. */
@Composable
internal fun RecommendedDownloadsUi(onQueue: (() -> Unit)? = null) {
    val context=LocalContext.current
    if(!com.sal7one.transiber.runtime.LocalModelPolicy.allowed(context)) return
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(zh)cn else en
    data class RowSpec(val id:String,val title:String,val detail:String,val filename:String)
    val rows=remember(zh) {
        val speech=WhisperDownloads.all.single {it.id=="whisper-base-q5_1"}
        listOf(
            RowSpec(StarterModels.parts[0].downloadId,t("多语言文字翻译","Multilingual text translation"),"SMaLL-100 · "+t("中、英、法、韩等","Chinese, English, French, Korean and more"),StarterModels.parts[0].name),
            RowSpec(StarterModels.parts[1].downloadId,t("拉丁语 → 英语","Latin → English"),"OPUS-MT",StarterModels.parts[1].name),
            RowSpec(StarterModels.parts[2].downloadId,t("英语 → 拉丁语","English → Latin"),"OPUS-MT",StarterModels.parts[2].name),
            RowSpec(speech.id,t("语音识别","Speech recognition"),"Whisper base · "+t("多语言","Multilingual"),speech.fileName)
        ) + OcrCatalog.profiles.filter {it.engine=="paddle"}.flatMap { profile->
            profile.assets.map { a->RowSpec(a.id,if(a.id==OcrCatalog.detector.id)t("图片文字检测","Image text detection") else "OCR · "+profile.label,"PaddleOCR",a.filename) }
        }.distinctBy{it.id} + RowSpec(StarterModels.VOICE_APK_ID,t("离线朗读","Offline read aloud"),"eSpeak NG · "+t("安装需系统确认","Android installation confirmation"),"espeak-android.apk")
    }
    val downloads=remember {FileDownloads(context.applicationContext)}
    var selected by remember {mutableStateOf(rows.map {it.id}.toSet())}
    var installed by remember {mutableStateOf(emptySet<String>())}
    var records by remember {mutableStateOf(emptyList<FileDownload>())}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    val voiceRow=records.firstOrNull {it.modelId==StarterModels.VOICE_APK_ID && it.complete}
    LaunchedEffect(Unit) {
        while(isActive) {
            try {
                val snapshot=withContext(Dispatchers.IO) {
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
                    entries to ready
                }
                records=snapshot.first;installed=snapshot.second
            } catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: e.toString()}
            delay(1500)
        }
    }
    val selectable=rows.filter {r->r.id !in installed && records.none {it.modelId==r.id && it.active} && !(r.id==StarterModels.VOICE_APK_ID && voiceRow!=null)}.map {it.id}.toSet()
    val pending=selected intersect selectable
    val total=pending.sumOf {DownloadAssets.find(it)?.bytes ?: 0L}
    Text(t("常用离线模型","Recommended offline models"),style=MaterialTheme.typography.titleMedium)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        TextButton(enabled=!busy && selectable.isNotEmpty(),onClick={selected=if(pending==selectable)emptySet() else selectable}){Text(if(selectable.isNotEmpty() && pending==selectable)t("取消全选","Clear selection") else t("全选","Select all"))}
        Text(t("已选 ${pending.size} 项 · ${(total+1048575)/1048576} MiB","${pending.size} selected · ${(total+1048575)/1048576} MiB"),style=MaterialTheme.typography.bodySmall)
    }
    for(r in rows) {
        val item=records.firstOrNull {it.modelId==r.id}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Checkbox(checked=r.id in selected && r.id in selectable,onCheckedChange={checked->selected=if(checked)selected+r.id else selected-r.id},enabled=!busy && r.id in selectable)
            Column(Modifier.weight(1f)) {
                Text(r.title,style=MaterialTheme.typography.bodyLarge)
                Text(r.detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                Text(when {
                    r.id in installed -> t("已安装","Installed")
                    r.id==StarterModels.VOICE_APK_ID && voiceRow!=null -> t("已下载，待系统安装","Downloaded, install required")
                    item?.active==true -> "${item.phase} · ${item.bytes/1048576}/${item.total.coerceAtLeast(0)/1048576} MiB"
                    item?.paused==true -> t("已暂停","Paused")
                    item?.failed==true -> t("下载失败，可重试","Failed, retry available")
                    else -> "${((DownloadAssets.find(r.id)?.bytes ?: 0L)+1048575)/1048576} MiB"
                },style=MaterialTheme.typography.bodySmall)
                if(item?.active==true && item.total>0) LinearProgressIndicator(progress={(item.bytes.toFloat()/item.total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
            }
        }
    }
    Button(enabled=!busy && pending.isNotEmpty(),onClick={
        scope.launch {
            busy=true;error=null
            try {
                withContext(Dispatchers.IO) {
                    rows.filter {it.id in pending}.forEach {r->
                        val asset=checkNotNull(DownloadAssets.find(r.id))
                        downloads.enqueue(DownloadSpec(asset.url,r.filename),true,r.id)
                    }
                }
                onQueue?.invoke()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: e.toString()}
            finally{busy=false}
        }
    },modifier=Modifier.fillMaxWidth()) {Text(t("下载所选模型","Download selected models"))}
    if(voiceRow!=null && StarterModels.VOICE_APK_ID !in installed) OutlinedButton(onClick={
        scope.launch {
            try {
                if(!context.packageManager.canRequestPackageInstalls()) {
                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${context.packageName}")))
                }else {
                    val id=voiceRow.id
                    check(downloads.inspect(id).original==DownloadHealth.VERIFIED){"Downloaded APK checksum failed"}
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(downloads.uri(id),"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: e.toString()}
        }
    }){Text(t("安装已下载的朗读引擎","Install downloaded voice engine"))}
    if(StarterModels.VOICE_APK_ID in installed) TextButton(onClick={
        val launch=context.packageManager.getLaunchIntentForPackage("com.reecedunn.espeak")
        if(launch!=null)context.startActivity(launch)
        else context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
    }){Text(t("初始化离线朗读","Initialize offline voice"))}
    error?.let {Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
    Text(t("下载后可断网使用。高级模型仍可按需添加。","Use offline after downloading. Add advanced models only as needed."),style=MaterialTheme.typography.bodySmall)
}
