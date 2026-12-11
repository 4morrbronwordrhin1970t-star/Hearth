package com.sal7one.transiber.ui.resources.downloads

import com.sal7one.transiber.platform.android.localization.action
import com.sal7one.transiber.platform.android.localization.label
import com.sal7one.transiber.ui.i18n.label
import com.sal7one.transiber.platform.android.localization.message
import com.sal7one.transiber.platform.android.localization.title
import com.sal7one.transiber.ui.i18n.title
import com.sal7one.transiber.platform.android.localization.uiText
import com.sal7one.transiber.platform.android.resources.downloads.DownloadQueueGroup
import com.sal7one.transiber.platform.android.resources.downloads.DownloadQueuePreferences
import com.sal7one.transiber.platform.android.resources.downloads.DownloadRunner
import com.sal7one.transiber.platform.android.resources.downloads.DownloadStage
import com.sal7one.transiber.platform.android.resources.downloads.FileDownload
import com.sal7one.transiber.platform.android.resources.downloads.FileDownloads
import com.sal7one.transiber.platform.android.resources.downloads.downloadQueueGroups
import com.sal7one.transiber.platform.android.resources.downloads.preparationFraction
import com.sal7one.transiber.platform.android.resources.downloads.transferFraction
import com.sal7one.transiber.ui.components.ModelStatusLabel
import com.sal7one.transiber.ui.components.downloadStage
import com.sal7one.transiber.ui.i18n.rememberUiText

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.platform.android.runtime.ByokPolicy


import com.sal7one.transiber.ui.theme.AppDesign
import com.sal7one.transiber.ui.theme.glassPanel
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.*

@Composable
internal fun CompactDownloadQueue(onModels:()->Unit,onVoices:()->Unit){
    val context=LocalContext.current
    val uiText=rememberUiText()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val scope=rememberCoroutineScope()
    val downloads=remember{FileDownloads(context.applicationContext)}
    var records by remember{mutableStateOf(emptyList<FileDownload>())}
    var filter by rememberSaveable{mutableIntStateOf(0)}
    var selected by remember{mutableStateOf(emptySet<String>())}
    var expanded by remember{mutableStateOf(emptySet<String>())}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    var message by remember{mutableStateOf<String?>(null)}
    var confirm by remember{mutableStateOf(false)}
    var settings by rememberSaveable{mutableStateOf(false)}
    var queueSettings by rememberSaveable{mutableStateOf(false)}
    val preferences=remember{DownloadQueuePreferences(context.applicationContext)}
    LaunchedEffect(Unit){if(ByokPolicy.MODEL_DOWNLOADS)while(true){
        try{records=withContext(Dispatchers.IO){downloads.list()}}
        catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}
        delay(1000)
    }}
    if(settings){
        androidx.activity.compose.BackHandler{settings=false}
        Column {
            TextButton(onClick={settings=false}){Text(t("‹ 下載管理","‹ Downloads"))}
            Box(Modifier.weight(1f)){DownloadsScreen(onModels,onVoices,compact=false)}
        }
        return
    }
    val groups=remember(records){downloadQueueGroups(records).sortedBy{it.priority}}
    val shown=groups.filter{filter==0 || (filter==1 && it.priority==0) || (filter==2 && it.priority==1) || (filter==3 && it.priority>=2)}
    val keys=shown.map{it.key}.toSet()
    val picked=groups.filter{it.key in selected}
    fun operate(action:()->Unit){
        scope.launch{
            busy=true;error=null;message=null
            try{records=withContext(Dispatchers.IO){action();downloads.list()};message=t("操作已完成","Action completed")}
            catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
        }
    }
    fun retry(group:DownloadQueueGroup){
        val retry=group.representatives.filter{it.id<0 && (it.paused||it.failed||it.phase=="Interrupted")}
        retry.forEach{downloads.retry(it.id)}
        if(retry.isEmpty())group.representatives.filter{it.complete && !it.installed && it.id<0}.forEach{downloads.reinstall(it.id)}
    }
    fun title(g:DownloadQueueGroup)=g.modelId?.let{com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifactCatalog.find(it)?.label}
        ?: g.voiceFamily?.let{com.sal7one.transiber.platform.android.registry.speech.LocalVoiceFamilies.find(it)?.label}
        ?:g.modelId?.let{com.sal7one.transiber.platform.android.registry.TranslationOptions.label(it)}
        ?:g.rows.first().title
    Column(Modifier.fillMaxSize().padding(horizontal=AppDesign.Dimens.SpacingMd),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(t("${groups.count{it.active}} 進行中 · ${groups.count{it.priority==1}} 待處理","${groups.count{it.active}} active · ${groups.count{it.priority==1}} need attention"),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
            IconButton(onClick={queueSettings=true}){Icon(Icons.Default.Settings,t("下載設定","Queue settings"))}
        }
        ScrollableTabRow(filter,edgePadding=0.dp,containerColor=androidx.compose.ui.graphics.Color.Transparent){
            listOf(t("全部","All"),t("進行中","Active"),t("待處理","Attention"),t("已完成","Finished")).forEachIndexed{i,label->Tab(filter==i,{filter=i},text={Text(label)})}
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick={selected=selected+keys}){Text(t("全選","All"))}
            TextButton(onClick={selected=(selected-keys)+(keys-selected)}){Text(t("反選","Invert"))}
            TextButton(onClick={selected=emptySet()}){Text(t("清空","Clear"))}
            Spacer(Modifier.weight(1f));Text("${picked.size}",style=MaterialTheme.typography.labelMedium)
        }
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
        message?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
        LazyColumn(Modifier.weight(1f).fillMaxWidth().glassPanel(),contentPadding=PaddingValues(horizontal=AppDesign.Dimens.SpacingSm,vertical=AppDesign.Dimens.SpacingXs)){
            items(shown,key={it.key}){g->
                val stage=g.stage
                val row=g.representatives.first()
                val status=stage?.let{uiText.downloadStage(it)} ?: row.phase
                Row(Modifier.fillMaxWidth().heightIn(min=62.dp),verticalAlignment=Alignment.CenterVertically){
                    Checkbox(g.key in selected,{v->selected=if(v)selected+g.key else selected-g.key})
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                        Text(title(g),style=MaterialTheme.typography.titleSmall)
                        if(stage==DownloadStage.FAILED)Text(status,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelMedium) else ModelStatusLabel(status,selected=stage==DownloadStage.INSTALLED)
                        if(g.active){
                            val progress=if(g.multipart)g.fraction else row.transferFraction() ?: row.preparationFraction()
                            if(progress!=null)LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth())
                            else if(stage!=DownloadStage.WAITING)LinearProgressIndicator(Modifier.fillMaxWidth())
                            if(stage==DownloadStage.TRANSFERRING){
                                val total=if(g.multipart)g.total else row.total
                                val done=if(g.multipart)g.transferred else row.bytes
                                val speed=g.representatives.sumOf{it.bytesPerSecond}
                                Text("${done/1048576} / ${total/1048576} MiB"+if(speed>0)" · ${"%.1f".format(speed/1048576.0)} MiB/s" else "",style=MaterialTheme.typography.labelSmall)
                            }
                        }
                        g.failure?.error?.takeIf{it.isNotBlank()}?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelSmall)}
                    }
                    if(g.active)IconButton(enabled=!busy,onClick={operate{g.rows.filter{it.id<0 && it.active}.forEach{downloads.pause(it.id)}}}){Icon(Icons.Default.Pause,t("暫停","Pause"))}
                    else if(stage==DownloadStage.PAUSED || stage==DownloadStage.FAILED || stage==DownloadStage.READY)IconButton(enabled=!busy,onClick={operate{retry(g)}}){Icon(if(stage==DownloadStage.PAUSED)Icons.Default.PlayArrow else Icons.Default.Refresh,t("繼續或重試","Resume or retry"))}
                    IconButton(onClick={expanded=if(g.key in expanded)expanded-g.key else expanded+g.key}){Icon(if(g.key in expanded)Icons.Default.ExpandLess else Icons.Default.ExpandMore,t("詳情","Details"))}
                }
                if(g.key in expanded)Column(Modifier.fillMaxWidth().padding(start=48.dp,bottom=8.dp)){
                    g.rows.forEach{file->Text("${file.title} · ${file.phase}",style=MaterialTheme.typography.bodySmall)}
                    TextButton(onClick={settings=true}){Text(t("檔案、安裝與完整詳情","Files, installation and full details"))}
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
            }
            if(shown.isEmpty())item{Text(t("沒有下載任務","No download tasks"),Modifier.padding(18.dp))}
        }
        val active=picked.flatMap{it.rows}.filter{it.id<0 && it.active}
        val retries=picked.flatMap{it.rows}.filter{it.id<0 && (it.paused||it.failed||it.phase=="Interrupted")}
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            TextButton(enabled=!busy && (if(picked.isEmpty())groups.any{it.active} else active.isNotEmpty()),onClick={operate{if(picked.isEmpty())downloads.pauseAll() else active.forEach{downloads.pause(it.id)}}}){Text(if(picked.isEmpty())t("全部暫停","Pause all")else t("暫停","Pause"))}
            TextButton(enabled=!busy && (if(picked.isEmpty())groups.any{it.priority==1} else retries.isNotEmpty()),onClick={operate{if(picked.isEmpty()){downloads.resumeAll();downloads.retryFailed()}else retries.forEach{downloads.retry(it.id)}}}){Text(t("繼續／重試","Resume / retry"))}
            Spacer(Modifier.weight(1f))
            TextButton(enabled=!busy && picked.isNotEmpty(),onClick={confirm=true}){Text(t("移除","Remove"))}
        }
    }
    if(queueSettings)DownloadQueueSettings(preferences.read(),DownloadRunner.ariaAvailable(context),onDismiss={queueSettings=false}){updated->
        operate{preferences.save(updated);if(records.any{it.id<0 && it.active})DownloadRunner.start(context)}
        queueSettings=false
    }
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text(t("移除所選下載","Remove selected downloads"))},text={Text(t("取消傳輸並刪除 ${picked.size} 個任務的下載檔案。已安裝模型不會移除。","Cancel transfers and delete downloaded files for ${picked.size} tasks. Installed models remain."))},confirmButton={TextButton(onClick={confirm=false;operate{picked.flatMap{it.rows}.distinctBy{it.id}.forEach{downloads.remove(it.id)}};selected=emptySet()}){Text(t("移除","Remove"))}},dismissButton={TextButton(onClick={confirm=false}){Text(t("取消","Cancel"))}})
}
