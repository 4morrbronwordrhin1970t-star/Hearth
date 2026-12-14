package com.sal7one.transiber.ui.resources.downloads

import com.sal7one.transiber.platform.android.localization.languageName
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

@OptIn(ExperimentalLayoutApi::class)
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
    var selecting by remember{mutableStateOf(false)}
    var selected by remember{mutableStateOf(emptySet<String>())}
    var expanded by remember{mutableStateOf(emptySet<String>())}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    var message by remember{mutableStateOf<String?>(null)}
    var confirmedIds by remember{mutableStateOf(emptySet<Long>())}
    var recordsOnly by remember{mutableStateOf(false)}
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
    androidx.activity.compose.BackHandler(selecting){selecting=false;selected=emptySet()}
    fun operate(action:()->Unit){
        scope.launch{
            busy=true;error=null;message=null
            try{records=withContext(Dispatchers.IO){action();downloads.list()}}
            catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
        }
    }
    fun retry(group:DownloadQueueGroup){
        val retry=group.representatives.filter{it.id<0 && (it.paused||it.failed||it.phase=="Interrupted")}
        retry.forEach{downloads.retry(it.id)}
        if(retry.isEmpty())group.representatives.filter{it.complete && !it.installed && it.id<0 && it.modelId.isNotBlank()}.forEach{downloads.reinstall(it.id)}
    }
    fun title(g:DownloadQueueGroup)=g.modelId?.let{com.sal7one.hearth.core.registry.LanguageResourceCatalog.find(it)?.label}
        ?:g.modelId?.let{com.sal7one.hearth.core.registry.SyntaxResourceCatalog.find(it)?.let{pack->"UDPipe · "+uiText.languageName(pack.language)}}
        ?:g.modelId?.let{com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifactCatalog.find(it)?.label}
        ?: g.voiceFamily?.let{com.sal7one.transiber.platform.android.registry.speech.LocalVoiceFamilies.find(it)?.label}
        ?:g.modelId?.let{com.sal7one.transiber.platform.android.registry.TranslationOptions.label(it)}
        ?:g.rows.first().title
    Column(Modifier.fillMaxSize().padding(horizontal=AppDesign.Dimens.SpacingMd),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(t("${groups.count{it.active}} 進行中 · ${groups.count{it.priority==1}} 待處理","${groups.count{it.active}} active · ${groups.count{it.priority==1}} need attention"),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
            if(groups.isNotEmpty() || selecting)TextButton(onClick={selecting=!selecting;selected=emptySet()}){
                Text(if(selecting)t("完成","Done")else t("多選","Select"))
            }
            IconButton(onClick={queueSettings=true}){Icon(Icons.Default.Settings,t("下載設定","Queue settings"))}
        }
        ScrollableTabRow(filter,edgePadding=0.dp,containerColor=androidx.compose.ui.graphics.Color.Transparent){
            listOf(t("全部","All"),t("進行中","Active"),t("待處理","Attention"),t("已完成","Finished")).forEachIndexed{i,label->Tab(filter==i,{filter=i},text={Text(label)})}
        }
        if(selecting)FlowRow(Modifier.fillMaxWidth()){
            TextButton(onClick={selected=selected+keys}){Text(t("全選","All"))}
            TextButton(onClick={selected=(selected-keys)+(keys-selected)}){Text(t("反選","Invert"))}
            TextButton(onClick={selected=emptySet()}){Text(t("清空","Clear"))}
            Text(t("已選 ","Selected ")+picked.size,Modifier.padding(vertical=14.dp),style=MaterialTheme.typography.labelMedium)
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
                    if(selecting)Checkbox(g.key in selected,{v->selected=if(v)selected+g.key else selected-g.key})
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
                                Text("%.1f MiB".format(done/1048576.0)+(if(total>0)" / %.1f MiB".format(total/1048576.0)else "")+if(speed>0)" · ${"%.1f".format(speed/1048576.0)} MiB/s" else "",style=MaterialTheme.typography.labelSmall)
                            }
                        }
                        g.failure?.error?.takeIf{it.isNotBlank()}?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelSmall)}
                    }
                    if(g.representatives.any{it.active && it.id<0})IconButton(enabled=!busy,onClick={operate{g.rows.filter{it.id<0 && it.active}.forEach{downloads.pause(it.id)}}}){Icon(Icons.Default.Pause,t("暫停","Pause"))}
                    else if(g.representatives.any{it.id<0 && (it.failed || it.paused || it.phase=="Interrupted" || it.complete && it.modelId.isNotBlank() && !it.installed)} && !g.active)IconButton(enabled=!busy,onClick={operate{retry(g)}}){Icon(if(stage==DownloadStage.PAUSED)Icons.Default.PlayArrow else Icons.Default.Refresh,t("繼續或重試","Resume or retry"))}
                    IconButton(onClick={expanded=if(g.key in expanded)expanded-g.key else expanded+g.key}){Icon(if(g.key in expanded)Icons.Default.ExpandLess else Icons.Default.ExpandMore,t("詳情","Details"))}
                }
                if(g.key in expanded)Column(Modifier.fillMaxWidth().padding(start=if(selecting)48.dp else 0.dp,bottom=8.dp)){
                    g.rows.forEach{file->Text("${file.title} · ${file.phase}",style=MaterialTheme.typography.bodySmall)}
                    TextButton(onClick={settings=true}){Text(t("檔案、安裝與完整詳情","Files, installation and full details"))}
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
            }
            if(shown.isEmpty())item{
                Column(Modifier.fillMaxWidth().padding(AppDesign.Dimens.SpacingMd)){
                    Text(if(groups.isEmpty())t("尚無下載","No downloads") else t("此分類暫無項目","No items in this filter"))
                    if(groups.isEmpty())TextButton(onClick=onModels){Text(t("瀏覽語言資源","Browse language resources"))}
                }
            }
        }
        val active=picked.flatMap{it.rows}.filter{it.id<0 && it.active}
        val retries=picked.flatMap{it.rows}.filter{it.id<0 && (it.paused||it.failed||it.phase=="Interrupted")}
        val completed=picked.flatMap{it.rows}.filter{it.id<0 && it.phase in setOf("Installed","Complete")}
        if(picked.isNotEmpty() || !selecting && groups.any{it.active || it.priority==1})FlowRow(Modifier.fillMaxWidth()){
            TextButton(enabled=!busy && (if(picked.isEmpty())groups.any{it.active} else active.isNotEmpty()),onClick={operate{if(picked.isEmpty())downloads.pauseAll() else active.forEach{downloads.pause(it.id)}}}){Text(if(picked.isEmpty())t("全部暫停","Pause all")else t("暫停","Pause"))}
            TextButton(enabled=!busy && (if(picked.isEmpty())groups.any{it.priority==1} else retries.isNotEmpty()),onClick={operate{if(picked.isEmpty()){downloads.resumeAll();downloads.retryFailed()}else retries.forEach{downloads.retry(it.id)}}}){Text(t("繼續／重試","Resume / retry"))}
            if(completed.isNotEmpty())TextButton(enabled=!busy,onClick={
                recordsOnly=true
                confirmedIds=completed.map{it.id}.toSet()
            }){Text(t("清除已完成記錄","Clear finished records"))}
            if(picked.isNotEmpty())TextButton(enabled=!busy,onClick={
                recordsOnly=false
                confirmedIds=picked.flatMap{it.rows}.map{it.id}.toSet()
            }){Text(t("移除下載","Remove downloads"))}
        }
    }
    if(queueSettings)DownloadQueueSettings(preferences.read(),DownloadRunner.ariaAvailable(context),onDismiss={queueSettings=false}){updated->
        operate{preferences.save(updated);if(records.any{it.id<0 && it.active})DownloadRunner.start(context)}
        queueSettings=false
    }
    if(confirmedIds.isNotEmpty()){
        val ids=confirmedIds
        AlertDialog(onDismissRequest={confirmedIds=emptySet()},
            title={Text(if(recordsOnly)t("清除已完成記錄","Clear finished records")else t("移除下載","Remove downloads"))},
            text={Text(if(recordsOnly)t("清除 ${ids.size} 筆記錄，保留下載檔案與已安裝模型。","Clear ${ids.size} records and keep downloaded files and installed models.")
                else t("取消並刪除 ${ids.size} 筆下載及其檔案，保留已安裝模型。","Cancel and delete ${ids.size} downloads and their files. Keep installed models."))},
            confirmButton={TextButton(onClick={
                val keep=recordsOnly
                confirmedIds=emptySet()
                operate{if(keep)downloads.clearCompleted(ids)else ids.forEach{downloads.remove(it)}}
                selected=emptySet()
            }){Text(if(recordsOnly)t("清除記錄","Clear records")else t("移除","Remove"))}},
            dismissButton={TextButton(onClick={confirmedIds=emptySet()}){Text(t("取消","Cancel"))}})
    }
}
