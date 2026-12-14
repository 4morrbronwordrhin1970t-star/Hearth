package com.sal7one.transiber.ui.resources

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.registry.ModelDescriptor
import com.sal7one.transiber.platform.android.resources.ResourceManager
import kotlinx.coroutines.*

/** All formats use the existing prepared-model confirmation and queue. */
@Composable
internal fun ResourceVersionUpdates(language:String,onDownloads:()->Unit){
    val context=LocalContext.current
    val manager=remember(context){ResourceManager.get(context)}
    val state by manager.state.collectAsState()
    val snapshot=state.snapshot
    val scope=rememberCoroutineScope()
    val uriHandler=LocalUriHandler.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val upgrades=remember(snapshot,language){
        val inventory=snapshot?.inventory
        inventory?.registry?.models.orEmpty().filter{language in it.languages && it.capability!=ModelCapability.TEXT_ANALYSIS}
            .flatMap{old->inventory?.updates(old).orEmpty().map{old to it}}
            .distinctBy{it.first.id to it.second.id}
    }
    var selected by remember(language){mutableStateOf<Pair<ModelDescriptor,ModelDescriptor>?>(null)}
    var plan by remember{mutableStateOf<ResourceManager.PreparedModels?>(null)}
    var accepted by remember{mutableStateOf(emptySet<String>())}
    var error by remember{mutableStateOf<String?>(null)}
    var busy by remember{mutableStateOf(false)}
    var expanded by remember(language){mutableStateOf(false)}
    if(upgrades.isNotEmpty()){
        TextButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth()){
            Text(t("可更新資源","Resource updates")+" · "+upgrades.size)
        }
        if(expanded)for((old,new) in upgrades){
            TextButton(enabled=!busy,onClick={selected=old to new;plan=null;accepted=emptySet();error=null}){
                Text(old.label+" → "+new.label)
            }
        }
    }
    LaunchedEffect(selected,snapshot){
        val pair=selected
        if(pair!=null && snapshot!=null){
            plan=null
            try{plan=withContext(Dispatchers.Default){manager.prepareModelUpdate(
                ResourceManager.ModelKey(pair.first.capability,pair.first.id),
                ResourceManager.ModelKey(pair.second.capability,pair.second.id),snapshot)}}
            catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}
        }
    }
    selected?.let{(old,new)->
        val preview=plan
        AlertDialog(onDismissRequest={if(!busy)selected=null},title={Text(t("更新資源","Update resource"))},text={
            Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState())){
                Text(old.label+" → "+new.label)
                Text(t("新版本獨立安裝及驗證，原版本保留。","The new version is installed and verified independently; the old version remains."))
                Text(new.provenance.revision.orEmpty(),style=MaterialTheme.typography.bodySmall)
                if(preview==null && error==null)LinearProgressIndicator(Modifier.fillMaxWidth())
                preview?.let{p->
                    Text(t("剩餘下載：","Remaining download: ")+p.batch.remainingBytes/1048576+" MiB")
                    Text(t("安裝空間：","Installation space: ")+(p.batch.installationBytes+p.included.sumOf(manager::bundledBytes))/1048576+" MiB")
                    for(review in p.licenses){
                        Text(review.label+" · "+review.license)
                        TextButton(onClick={uriHandler.openUri(review.url)}){Text(t("查看授權條款","Read license terms"))}
                        Row{Checkbox(review.id in accepted,{yes->accepted=if(yes)accepted+review.id else accepted-review.id})
                            Text(t("接受授權","Accept license"))}
                    }
                }
                error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            }
        },confirmButton={TextButton(enabled=!busy && preview!=null && (preview.batch.transfers.isNotEmpty() || preview.included.isNotEmpty()) &&
            preview.licenses.all{it.id in accepted},onClick={
            val p=checkNotNull(preview)
            scope.launch{
                busy=true;error=null
                try{withContext(Dispatchers.IO){manager.enqueuePreparedModels(p,accepted)};selected=null;if(p.batch.transfers.isNotEmpty())onDownloads()}
                catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:e.toString()}finally{busy=false}
            }
        }){Text(t("確認更新","Download update"))}},dismissButton={TextButton(enabled=!busy,onClick={selected=null}){Text(t("取消","Cancel"))}})
    }
}


/** One installed-resource entry for legacy and new formats; physical impact comes from the manager. */
@Composable
internal fun InstalledResourceRemoval(language:String){
    val context=LocalContext.current
    val manager=remember(context){ResourceManager.get(context)}
    val state by manager.state.collectAsState()
    val snapshot=state.snapshot
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val installed=remember(snapshot,language){
        val inventory=snapshot?.inventory
        inventory?.registry?.models.orEmpty().filter{language in it.languages && it.capability!=ModelCapability.TEXT_ANALYSIS &&
            (it.capability to it.id) in inventory?.installed.orEmpty()}.distinctBy{it.id}
    }
    var expanded by remember(language){mutableStateOf(false)}
    var selected by remember(language){mutableStateOf<ModelDescriptor?>(null)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    if(installed.isNotEmpty()){
        TextButton(onClick={expanded=!expanded},modifier=Modifier.fillMaxWidth()){
            Text(t("管理已安裝資源","Manage installed resources")+" · "+installed.size)
        }
        if(expanded)for(model in installed){
            Row(Modifier.fillMaxWidth()){
                Column(Modifier.weight(1f)){
                    Text(model.label,style=MaterialTheme.typography.bodyMedium)
                    Text(t("支援 ","Supports ")+model.languages.size+t(" 種語言"," languages"),style=MaterialTheme.typography.labelSmall)
                }
                TextButton(enabled=!busy,onClick={selected=model;error=null}){Text(t("移除","Remove"))}
            }
        }
    }
    selected?.let{model->
        val key=ResourceManager.ModelKey(model.capability,model.id)
        val plan=remember(key,snapshot){snapshot?.let{runCatching{manager.removalPreview(key,it)}.getOrNull()}}
        AlertDialog(onDismissRequest={if(!busy)selected=null},title={Text(t("移除已安裝資源？","Remove installed resource?"))},
            text={Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState())){
                Text(model.label)
                Text(t("移除應用程式內的資源，所有使用同一模型的語言與能力將受影響。外部檔案只取消註冊，不會刪除原始檔。","Remove the app-managed resource. All languages and abilities using this model are affected. External files are only unregistered, not deleted."))
                plan?.let{p->
                    if(p.preserveAssets.isNotEmpty())Text(t("保留其他資源共用的檔案：","Shared files retained: ")+p.preserveAssets.size)
                    if(p.blockedBy.isNotEmpty())Text(t("其他已安裝資源依賴此模型：","Required by other installed resources: ")+
                        p.blockedBy.joinToString{snapshot?.inventory?.registry?.find(it.capability,it.id)?.label?:it.id},color=MaterialTheme.colorScheme.error)
                    if(!p.allowed && p.blockedBy.isEmpty())Text(t("全部檔案均由其他模型共用。","All files are shared by other models."),color=MaterialTheme.colorScheme.error)
                }
                error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            }},confirmButton={TextButton(enabled=!busy && plan?.allowed==true,onClick={
                scope.launch{
                    busy=true;error=null
                    try{manager.removeResource(key);selected=null}
                    catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:e.toString()}
                    finally{busy=false}
                }
            }){Text(t("確認移除","Remove"))}},dismissButton={TextButton(enabled=!busy,onClick={selected=null}){Text(t("取消","Cancel"))}})
    }
}
