package com.sal7one.transiber.ui.resources

import com.sal7one.hearth.core.routing.TranslationLanguagePlan
import com.sal7one.transiber.platform.android.resources.TranslationLanguageSetup
import com.sal7one.transiber.platform.android.resources.ResourceManager


import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal data class LanguageInventory(val plan:TranslationLanguagePlan,val checked:Boolean,val error:String?=null)

@Composable
internal fun rememberLanguageInventory(preferred:String, enabled:Boolean):LanguageInventory {
    val context=LocalContext.current.applicationContext
    val manager=remember(context){ResourceManager.get(context)}
    val lifecycle=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle,manager){
        val observer=androidx.lifecycle.LifecycleEventObserver{_,event->if(event==androidx.lifecycle.Lifecycle.Event.ON_RESUME)manager.invalidate()}
        lifecycle.addObserver(observer)
        onDispose{lifecycle.removeObserver(observer)}
    }
    if(!enabled)return LanguageInventory(remember{TranslationLanguagePlan(emptyList(),emptyList())},false)
    val state by manager.state.collectAsState()
    val initialCatalog=remember{TranslationLanguageSetup.catalog()}
    val catalog=state.snapshot?.translationAvailable ?: initialCatalog
    val installed=state.snapshot?.translationInstalled.orEmpty().sortedBy{it.id!=preferred}
    val present=state.snapshot?.presentAssets.orEmpty()
    return LanguageInventory(remember(catalog,installed,present,preferred){state.snapshot?.let{TranslationLanguageSetup.plan(it,preferred)}
            ?: TranslationLanguageSetup.plan(catalog,installed,present)},
        state.snapshot!=null && state.error==null,state.error)

}

/** The same confirmed, pinned language preparation action works in every translation workspace. */
@Composable
internal fun PrepareLanguages(inventory:LanguageInventory,pairs:List<Pair<String,String>>,onDownloads:()->Unit,modifier:Modifier=Modifier,onQueued:()->Unit={},preferences:Map<Pair<String,String>,String> = emptyMap()) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(zh)cn else en
    val plan=inventory.plan
    var planned by remember(plan,pairs,preferences){mutableStateOf<List<String>?>(null)}
    LaunchedEffect(plan,pairs,preferences) { planned=withContext(Dispatchers.Default){plan.missing(pairs,preferences)} }
    val missing=planned.orEmpty()
    val ids=remember(missing){TranslationLanguageSetup.downloadIds(missing)}
    val manager=remember(context){ResourceManager.get(context)}
    val resourceState by manager.state.collectAsState()
    val rows=resourceState.snapshot?.downloads.orEmpty().filter{it.modelId in ids}
    val remainingBytes=remember(ids,resourceState.snapshot){
        val present=resourceState.snapshot?.presentAssets.orEmpty()
        ids.filter{it !in present}.sumOf{id->
            val total=com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets.find(id)?.bytes ?: 0L
            total-(rows.filter{it.modelId==id}.maxOfOrNull{it.bytes} ?: 0L).coerceIn(0,total)
        }
    }
    var busy by remember{mutableStateOf(false)}
    var confirm by remember(ids){mutableStateOf(false)}
    var error by remember(ids){mutableStateOf<String?>(null)}
    if(!inventory.checked) { inventory.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }; return }
    val unsupported=pairs.filter{(a,b)->a!=b && !plan.canDownload(a,b,preferences[a to b])}
    val needed=pairs.any{(a,b)->a!=b && !plan.canTranslate(a,b,preferences[a to b])}
    if(!needed)return
    if(planned==null){LinearProgressIndicator(modifier.fillMaxWidth());return}
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
        if(missing.isNotEmpty()){
            val active=rows.filter{it.active}
            if(active.isNotEmpty()){
                Text(t("正在下載所需語言","Downloading required languages"),style=MaterialTheme.typography.bodyMedium)
                val total=active.sumOf{it.total.coerceAtLeast(0)}
                if(total>0)LinearProgressIndicator(progress={ (active.sumOf{it.bytes}.toFloat()/total).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
                TextButton(onClick=onDownloads){Text(t("下載進度","Download progress"))}
            }
            val outstanding=ids.any{id->id !in resourceState.snapshot?.presentAssets.orEmpty() && rows.none{it.modelId==id && it.active}}
            if(outstanding && rows.any { it.failed || it.paused || it.phase == "Interrupted" }) {
                Text(rows.firstOrNull { it.error.isNotBlank() }?.error ?: t("下載暫停或失敗","Download paused or failed"),color=MaterialTheme.colorScheme.error)
                TextButton(enabled=!busy,onClick={scope.launch{
                    busy=true;error=null
                    try{withContext(Dispatchers.IO){TranslationLanguageSetup.enqueue(context,missing)};onQueued()}
                    catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
                }}){Text(t("繼續或重試","Resume / retry"))}
            }else if(outstanding)Button(enabled=!busy,onClick={confirm=true},modifier=Modifier.fillMaxWidth()){
                Text(t("下載所需語言 · ${(remainingBytes+1048575)/1048576} MB","Download required languages · ${(remainingBytes+1048575)/1048576} MB"))
            }
        }
        if(unsupported.isNotEmpty()) Text(t("暫不支援：","Unavailable: ")+unsupported.joinToString(" · "){(a,b)->"$a → $b"},style=MaterialTheme.typography.bodySmall)
        (error ?: inventory.error)?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
    }
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text(t("準備翻譯資源","Prepare translation resources"))},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(t("共用檔案只計一次 · 尚需下載 ${(remainingBytes+1048575)/1048576} MiB","Shared files counted once · ${(remainingBytes+1048575)/1048576} MiB remaining"))
            missing.forEach{Text(com.sal7one.transiber.platform.android.registry.TranslationOptions.label(it),style=MaterialTheme.typography.bodySmall)}
            Text(t("可用空間：","Available storage: ")+
                "${com.sal7one.transiber.platform.android.resources.downloads.DownloadStorage.available(context)/1048576} MiB")
        }},confirmButton={TextButton(enabled=!busy,onClick={
            confirm=false;scope.launch{
                busy=true;error=null
                try{withContext(Dispatchers.IO){TranslationLanguageSetup.enqueue(context,missing)};onQueued()}
                catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}
                finally{busy=false}
            }
        }){Text(t("下載","Download"))}},dismissButton={TextButton(onClick={confirm=false}){Text(t("取消","Cancel"))}})
}
