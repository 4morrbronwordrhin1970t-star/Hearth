package com.sal7one.transiber.translation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.common_jni.translation.TranslationCatalog
import com.sal7one.transiber.downloads.FileDownloads
import com.sal7one.transiber.downloads.FileDownload
import kotlinx.coroutines.*

internal data class LanguageInventory(val plan:TranslationLanguagePlan,val checked:Boolean,val error:String?=null)

@Composable
internal fun rememberLanguageInventory(preferred:String, enabled:Boolean):LanguageInventory {
    val context=LocalContext.current.applicationContext
    val ct2 by Ct2Catalog.installedLocalModules.collectAsState()
    val gguf by TranslationCatalog.installedLocalModules.collectAsState()
    val catalog=remember(ct2,gguf){TranslationLanguageSetup.catalog()}
    var installed by remember(preferred,enabled){mutableStateOf(emptyList<com.sal7one.hearth.core.OfflineTranslationRoutes.Model>())}
    var checked by remember(preferred,enabled){mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(preferred,enabled,ct2,gguf){
        if(enabled)while(true){
            try {
                installed=withContext(Dispatchers.IO){TranslationLanguageSetup.installed(context,preferred)}
                checked=true;error=null
            }catch(e:CancellationException){throw e}
            catch(e:Exception){installed=emptyList();error=e.message ?: e.toString();checked=false}
            delay(1800)
        }
    }
    return LanguageInventory(remember(catalog,installed){TranslationLanguagePlan(catalog,installed,TranslationLanguageSetup::bytes)},checked,error)
}

/** The same confirmed, pinned language preparation action works in every translation workspace. */
@Composable
internal fun PrepareLanguages(inventory:LanguageInventory,pairs:List<Pair<String,String>>,onDownloads:()->Unit,modifier:Modifier=Modifier,onQueued:()->Unit={}) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(zh)cn else en
    val plan=inventory.plan
    val missing=remember(plan,pairs){pairs.flatMap{(a,b)->plan.missing(a,b)}.distinct()}
    val ids=remember(missing){TranslationLanguageSetup.downloadIds(missing)}
    var rows by remember(ids){mutableStateOf(emptyList<FileDownload>())}
    var busy by remember{mutableStateOf(false)}
    var error by remember(ids){mutableStateOf<String?>(null)}
    LaunchedEffect(ids){
        if(ids.isNotEmpty())while(true){
            try{rows=withContext(Dispatchers.IO){FileDownloads(context.applicationContext).list().filter{it.modelId in ids}}}
            catch(e:CancellationException){throw e}
            catch(e:Exception){error=e.message ?: e.toString()}
            delay(1500)
        }
    }
    if(!inventory.checked) { inventory.error?.let { Text(it,color=MaterialTheme.colorScheme.error) }; return }
    val needed=pairs.any{(a,b)->a!=b && !plan.canTranslate(a,b)}
    if(!needed)return
    Column(modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
        if(missing.isNotEmpty()){
            val active=rows.filter{it.active}
            if(active.isNotEmpty()){
                Text(t("正在下載所需語言","Downloading required languages"),style=MaterialTheme.typography.bodyMedium)
                val total=active.sumOf{it.total.coerceAtLeast(0)}
                if(total>0)LinearProgressIndicator(progress={ (active.sumOf{it.bytes}.toFloat()/total).coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
                TextButton(onClick=onDownloads){Text(t("下載進度","Download progress"))}
            }else if(rows.any { it.failed || it.paused || it.phase == "Interrupted" }) {
                Text(rows.firstOrNull { it.error.isNotBlank() }?.error ?: t("下載暫停或失敗","Download paused or failed"),color=MaterialTheme.colorScheme.error)
                TextButton(enabled=!busy,onClick={scope.launch{
                    busy=true;error=null
                    try{withContext(Dispatchers.IO){val manager=FileDownloads(context.applicationContext);rows.filter{it.id<0 && (it.failed || it.paused || it.phase=="Interrupted")}.forEach{manager.retry(it.id)}}}
                    catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
                }}){Text(t("繼續或重試","Resume / retry"))}
            }else Button(enabled=!busy,onClick={
                scope.launch{
                    busy=true;error=null
                    try{withContext(Dispatchers.IO){TranslationLanguageSetup.enqueue(context,missing)};onQueued()}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){error=e.message ?: e.toString()}
                    finally{busy=false}
                }
            },modifier=Modifier.fillMaxWidth()){
                Text(t("下載所需語言 · ${(TranslationLanguageSetup.bytes(missing)+1048575)/1048576} MB","Download required languages · ${(TranslationLanguageSetup.bytes(missing)+1048575)/1048576} MB"))
            }
        }else Text(t("此翻譯方向暫不支援","This translation direction is not available"),style=MaterialTheme.typography.bodySmall)
        (error ?: inventory.error)?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
    }
}
