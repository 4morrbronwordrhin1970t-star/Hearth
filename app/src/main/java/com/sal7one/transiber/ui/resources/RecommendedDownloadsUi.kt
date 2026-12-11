package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets
import com.sal7one.transiber.platform.android.resources.downloads.DownloadHealth
import com.sal7one.transiber.platform.android.resources.downloads.FileDownload
import com.sal7one.transiber.platform.android.resources.downloads.FileDownloads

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

import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.ocr.OcrModels
import com.sal7one.transiber.platform.android.resources.translation.Ct2Package
import kotlinx.coroutines.*
import java.io.File

/** Recommended models are selections in the existing durable queue, not a second downloader. */
@Composable
internal fun RecommendedDownloadsUi(onQueue: (() -> Unit)? = null) {
    val context=LocalContext.current
    if(!com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context)) return
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(zh)cn else en
    val rows=remember(zh) { OfflineModelLibrary.rows(zh) }
    val downloads=remember {FileDownloads(context.applicationContext)}
    var selected by remember {mutableStateOf(OfflineModelLibrary.defaultSelection)}
    var installed by remember {mutableStateOf(emptySet<String>())}
    var records by remember {mutableStateOf(emptyList<FileDownload>())}
    var busy by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    val voiceRow=records.firstOrNull {it.modelId==StarterModels.VOICE_APK_ID && it.complete}
    LaunchedEffect(Unit) {
        while(isActive) {
            try {
                val snapshot=withContext(Dispatchers.IO) {
                    OfflineModelLibrary.snapshot(context, downloads)
                }
                records=snapshot.first;installed=snapshot.second
            } catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: e.toString()}
            delay(1500)
        }
    }
    val selectable=rows.filter {r->r.id !in installed && records.none {it.modelId==r.id && it.active} && !(r.id==StarterModels.VOICE_APK_ID && voiceRow!=null)}.map {it.id}.toSet()
    val pending=OfflineModelLibrary.pendingSelection(selected, selectable)
    val total=pending.sumOf {DownloadAssets.find(it)?.bytes ?: 0L}
    Text(t("按用途選擇離線模型","Choose offline models by task"),style=MaterialTheme.typography.titleMedium)
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        TextButton(enabled=!busy && selectable.isNotEmpty(),onClick={selected=if(pending==selectable)emptySet() else selectable}){Text(if(selectable.isNotEmpty() && pending==selectable)t("取消全选","Clear selection") else t("全选","Select all"))}
        Text(t("已选 ${pending.size} 项 · ${(total+1048575)/1048576} MiB","${pending.size} selected · ${(total+1048575)/1048576} MiB"),style=MaterialTheme.typography.bodySmall)
    }
    val uiText = com.sal7one.transiber.ui.i18n.rememberUiText()
    for (group in OfflineModelGroup.entries) {
        val grouped = rows.filter { it.group == group }
        if (grouped.isEmpty()) continue
        OutlinedCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(uiText(group.title), style=MaterialTheme.typography.titleMedium)
                Text(uiText(group.detail), style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                for(r in grouped) {
        val item=records.firstOrNull {it.modelId==r.id}
        val required = r.id == OcrCatalog.detector.id &&
            r.id in OfflineModelLibrary.pendingSelection(selected - r.id, selectable)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Checkbox(checked=r.id in pending,onCheckedChange={checked->selected=if(checked)selected+r.id else selected-r.id},enabled=!busy && r.id in selectable && !required)
            Column(Modifier.weight(1f)) {
                Text(r.title,style=MaterialTheme.typography.bodyLarge)
                Text(r.detail,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if (required) Text(t("辨識模型所需，自動加入","Required by selected readers; added automatically"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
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
            }
        }
    }
    Button(enabled=!busy && pending.isNotEmpty(),onClick={
        scope.launch {
            busy=true;error=null
            try {
                withContext(Dispatchers.IO) {
                    OfflineModelLibrary.enqueue(downloads, rows, pending)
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
    Text(uiText(com.sal7one.transiber.R.string.v9_model_flow),style=MaterialTheme.typography.bodySmall)
}
