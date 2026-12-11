package com.sal7one.transiber.ui.history

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.platform.android.localization.languageName
import com.sal7one.transiber.platform.android.storage.history.WorkspaceRecord
import com.sal7one.transiber.platform.android.storage.history.WorkspaceRecordStore
import com.sal7one.transiber.ui.i18n.rememberUiText
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

/** History lists never restore or mutate the active translation by selecting a row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkspaceHistoryScreen(onUse:(WorkspaceRecord)->Unit,onConversation:()->Unit,onCaption:()->Unit,onFileTasks:()->Unit,initialKind:String="translation"){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val text=rememberUiText()
    val scope=rememberCoroutineScope()
    val store=remember(context){WorkspaceRecordStore.get(context)}
    val revision by store.changes.collectAsState()
    var kind by rememberSaveable{mutableStateOf(initialKind)}
    var query by rememberSaveable{mutableStateOf("")}
    var selected by rememberSaveable{mutableStateOf<String?>(null)}
    var list by remember{mutableStateOf(emptyList<WorkspaceRecord>())}
    var loading by remember{mutableStateOf(true)}
    var error by remember{mutableStateOf<String?>(null)}
    var deleting by rememberSaveable{mutableStateOf<String?>(null)}
    var rename by rememberSaveable{mutableStateOf(false)}
    var title by rememberSaveable{mutableStateOf("")}
    var export by rememberSaveable{mutableStateOf<String?>(null)}
    var portion by rememberSaveable{mutableStateOf<String?>(null)}
    val limit=com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings.current(context).inputLimit
    var multi by rememberSaveable{mutableStateOf(false)}
    var checked by remember{mutableStateOf(emptySet<String>())}
    val item=list.firstOrNull{it.id==selected}
    fun body(r:WorkspaceRecord)=listOf(r.original,r.translation).filter{it.isNotBlank()}.joinToString("\n\n")
    fun work(block:suspend ()->Unit){scope.launch{try{error=null;block()}catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}}}
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){uri->
        val value=export;export=null
        if(uri!=null && value!=null)work{withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{it.write(value.toByteArray(Charsets.UTF_8))} ?: error("Cannot open output")}}
    }
    LaunchedEffect(kind,revision){
        loading=true
        try{list=withContext(Dispatchers.IO){store.list(if(kind=="file")setOf("file","image","screen")else setOf("translation"))};checked=checked.intersect(list.map{it.id}.toSet())}
        catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}
        finally{loading=false}
    }
    BackHandler(selected!=null || multi){if(selected!=null)selected=null else{multi=false;checked=emptySet()}}
    Column(Modifier.fillMaxSize()){
        if(selected==null){
            ScrollableTabRow(if(kind=="file")1 else 0,edgePadding=16.dp){
                Tab(kind=="translation",{kind="translation";checked=emptySet();multi=false},text={Text(t("翻譯","Translations"))})
                Tab(kind=="file",{kind="file";checked=emptySet();multi=false},text={Text(t("任務","Tasks"))})
                Tab(false,onConversation,text={Text(t("對話","Conversations"))})
                Tab(false,onCaption,text={Text(t("字幕","Captions"))})
            }
            OutlinedTextField(query,{query=it.take(120)},singleLine=true,label={Text(t("搜尋記錄","Search history"))},modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),horizontalArrangement=Arrangement.SpaceBetween){
                if(kind=="file")TextButton(onClick=onFileTasks){Text(t("目前檔案任務","Current file task"))}
                TextButton(onClick={multi=!multi;checked=emptySet()}){Text(if(multi)t("完成","Done")else t("選取","Select"))}
                if(multi)TextButton(enabled=checked.isNotEmpty(),onClick={deleting="*"}){Text(t("刪除所選","Delete selected")+" (${checked.size})")}
            }
        }
        if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let{Text(it,Modifier.padding(16.dp),color=MaterialTheme.colorScheme.error)}
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            if(item!=null){
                item{
                    Text(item.title.ifBlank{if(item.kind=="translation")t("翻譯記錄","Translation") else t("任務結果","Task result")},style=MaterialTheme.typography.titleLarge)
                    Text(DateFormat.getDateTimeInstance().format(Date(item.created)),style=MaterialTheme.typography.bodySmall)
                    if(item.source.isNotBlank())Text(text.languageName(item.source)+(if(item.target.isNotBlank())" → "+text.languageName(item.target)else ""))
                    if(item.detail.isNotBlank())Text(item.detail,style=MaterialTheme.typography.bodySmall)
                    if(item.original.isNotBlank()){
                        Text(t("原文","Original"),style=MaterialTheme.typography.titleSmall)
                        SelectionContainer{Text(item.original)}
                    }
                    if(item.translation.isNotBlank()){
                        HorizontalDivider()
                        Text(t("譯文","Translation"),style=MaterialTheme.typography.titleSmall)
                        SelectionContainer{Text(item.translation)}
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        if(item.original.isNotBlank() && item.source.isNotBlank())Button(onClick={if(item.original.length<=limit)onUse(item)else portion=""}){Text(t("使用記錄","Use in workspace"))}
                        TextButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Hearth",body(item)))}){Text(t("複製","Copy"))}
                        TextButton(onClick={context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,body(item)),null))}){Text(t("分享","Share"))}
                        TextButton(onClick={export=body(item);save.launch("Hearth-${item.kind}.txt")}){Text(t("儲存","Save"))}
                        TextButton(onClick={title=item.title;rename=true}){Text(t("重新命名","Rename"))}
                        TextButton(onClick={deleting=item.id}){Text(t("刪除","Delete"))}
                    }
                }
            }else{
                val shown=list.filter{query.isBlank()||listOf(it.title,it.original,it.translation,it.source,it.target).any{v->v.contains(query,true)}}
                if(!loading && shown.isEmpty())item{Text(t("沒有記錄","No records"),color=MaterialTheme.colorScheme.onSurfaceVariant)}
                items(shown,key={it.id}){r->
                    OutlinedCard(onClick={if(multi)checked=if(r.id in checked)checked-r.id else checked+r.id else selected=r.id},modifier=Modifier.fillMaxWidth()){
                        Row(Modifier.padding(14.dp)){
                            if(multi)Checkbox(r.id in checked,null)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text(r.title.ifBlank{r.original.ifBlank{r.translation}.take(80)},style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(r.created)),style=MaterialTheme.typography.labelSmall)
                                if(r.translation.isNotBlank())Text(r.translation,maxLines=2,overflow=TextOverflow.Ellipsis)
                                if(r.detail.isNotBlank())Text(r.detail,maxLines=1,style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
    portion?.let{value->AlertDialog(onDismissRequest={portion=null},title={Text(t("選取要使用的原文","Choose original text"))},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(t("完整記錄保留不變；請貼上要帶回工作區的文字（上限 $limit 字）。","The full record is retained. Paste the text to use (up to $limit characters)."))
            TextButton(onClick={portion=item?.original?.take(limit).orEmpty()}){Text(t("使用開頭","Use beginning"))}
            OutlinedTextField(value,{portion=it.take(limit)},minLines=3,maxLines=6,modifier=Modifier.fillMaxWidth())
        }},confirmButton={TextButton(enabled=value.isNotBlank(),onClick={val record=item;portion=null;if(record!=null)onUse(record.copy(original=value,translation=""))}){Text(t("使用","Use"))}},
        dismissButton={TextButton(onClick={portion=null}){Text(t("取消","Cancel"))}})}
    deleting?.let{id->AlertDialog(onDismissRequest={deleting=null},title={Text(t("刪除記錄？","Delete records?"))},
        text={Text(t("只刪除所選歷史記錄，不會清除工作區、模型或其他任務。","Only the selected records will be deleted. Workspace text, models and other tasks remain.") )},
        confirmButton={TextButton(onClick={val ids=if(id=="*")checked else setOf(id);deleting=null;work{withContext(Dispatchers.IO){ids.forEach(store::delete)};if(selected in ids)selected=null;checked=emptySet();multi=false}}){Text(t("刪除","Delete"))}},
        dismissButton={TextButton(onClick={deleting=null}){Text(t("取消","Cancel"))}})}
    if(rename)AlertDialog(onDismissRequest={rename=false},title={Text(t("重新命名","Rename"))},text={OutlinedTextField(title,{title=it.take(120)},singleLine=true)},
        confirmButton={TextButton(onClick={rename=false;val id=selected ?: return@TextButton;work{withContext(Dispatchers.IO){store.rename(id,title)}}}){Text(t("儲存","Save"))}},
        dismissButton={TextButton(onClick={rename=false}){Text(t("取消","Cancel"))}})
}
