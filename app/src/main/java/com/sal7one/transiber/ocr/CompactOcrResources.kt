package com.sal7one.transiber.ocr

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.downloads.*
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
    val models=remember{OcrModels(File(context.filesDir,"ocr-models"))}
    val downloads=remember{FileDownloads(context.applicationContext)}
    val profiles=remember(language){OcrCatalog.profiles.filter{language in it.languages}}
    var installed by remember{mutableStateOf(emptySet<String>())}
    var rows by remember{mutableStateOf(emptyList<FileDownload>())}
    var loaded by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(language){
        while(true){
            try{
                val data=withContext(Dispatchers.IO){OcrCatalog.assets.filter(models::installed).map{it.id}.toSet() to downloads.list()}
                installed=data.first;rows=data.second;loaded=true
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}
            delay(1200)
        }
    }
    if(!loaded||busy)LinearProgressIndicator(Modifier.fillMaxWidth())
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
                onSelect(profile.id)
                if(missing.isNotEmpty())scope.launch{
                    busy=true;error=null
                    try{withContext(Dispatchers.IO){
                        missing.forEach{asset->
                            val row=queue.firstOrNull{it.modelId==asset.id && it.id<0 && (it.failed||it.paused)}
                            if(row!=null)downloads.retry(row.id)
                            else downloads.enqueue(DownloadSpec.parse(asset.url,asset.filename),true,asset.id)
                        }
                    }}catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
                }
            }){Text(if(missing.isEmpty())if(selected==profile.id)t("已選擇","Selected")else t("使用","Use") else if(queue.any{it.failed||it.paused})t("重試","Retry")else t("下載","Download"))}
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
    }
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
}
