package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog

import androidx.compose.foundation.layout.*
import com.sal7one.transiber.platform.android.resources.ResourceManager
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

import kotlinx.coroutines.*
import java.io.File
import com.sal7one.transiber.ui.components.ModelStatusLabel
import com.sal7one.transiber.ui.theme.AppDesign

@Composable
internal fun CompactOcrResources(language:String,selected:String,onSelect:(String)->Unit){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val manager=remember(context){ResourceManager.get(context)}
    val resourceState by manager.state.collectAsState()
    val profiles=remember(resourceState.snapshot,language){
        resourceState.snapshot?.inventory?.let{inventory->
            com.sal7one.hearth.core.routing.CapabilityRouter(inventory).candidates(
                com.sal7one.hearth.core.registry.ModelCapability.TEXT_RECOGNITION,language,selected)
                .mapNotNull{model->OcrCatalog.profiles.firstOrNull{it.id==model.id}}
        }.orEmpty()
    }
    val installed=resourceState.snapshot?.presentAssets.orEmpty()
    val rows=resourceState.snapshot?.downloads.orEmpty()
    val loaded=resourceState.snapshot!=null
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    if(!loaded||busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(loaded && profiles.isEmpty())Text(t("沒有相容的圖片辨識模型","No compatible image recognition model"))
    if(profiles.isNotEmpty())TextButton(enabled=selected.isNotBlank(),onClick={onSelect("")}){
        Text(if(selected.isBlank())t("自動選擇（已選擇）","Automatic selection (selected)")else t("自動選擇","Automatic selection"))
    }
    profiles.forEach{profile->
        val missing=profile.assets.filter{it.id !in installed}
        val queue=rows.filter{row->missing.any{it.id==row.modelId}}
        val active=queue.any{it.active}
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(profile.label,style=MaterialTheme.typography.titleSmall)
                Text(if(missing.isEmpty())t("已安裝","Installed") else if(active)t("下載中","Downloading") else "${missing.sumOf{it.bytes}/1048576} MiB",style=MaterialTheme.typography.labelSmall)
                if(active){val total=queue.sumOf{it.total.coerceAtLeast(0)};if(total>0)LinearProgressIndicator(progress={(queue.sumOf{it.bytes}.toFloat()/total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())}
                queue.firstOrNull{it.failed}?.error?.takeIf{it.isNotBlank()}?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
            }
            TextButton(enabled=loaded && !busy && !active && (missing.isNotEmpty()||selected!=profile.id),onClick={
                if(missing.isEmpty())onSelect(profile.id)
                else scope.launch{
                    busy=true;error=null
                    try{withContext(Dispatchers.IO){
                        manager.enqueueModels(listOf(ResourceManager.ModelKey(com.sal7one.hearth.core.registry.ModelCapability.TEXT_RECOGNITION,profile.id)))
                    }}catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
                }
            }){Text(if(missing.isEmpty())if(selected==profile.id)t("已選擇","Selected")else t("使用","Use") else if(queue.any{it.failed||it.paused})t("重試","Retry")else t("下載","Download"))}
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
    }
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
}
