package com.sal7one.transiber.translation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.caption.*
import com.sal7one.transiber.models.*
import com.sal7one.transiber.downloads.*
import com.sal7one.transiber.i18n.rememberUiText
import kotlinx.coroutines.*
import java.io.File
import com.sal7one.transiber.ui.components.ModelStatusLabel
import com.sal7one.transiber.ui.theme.AppDesign

@Composable
internal fun CompactTranslationChoice(inventory: LanguageInventory, source:String,target:String,preferred:String,onDownloads:()->Unit,onQueued:()->Unit,bothDirections:Boolean=false) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var expanded by remember {mutableStateOf(false)}
    var error by remember {mutableStateOf<String?>(null)}
    var busy by remember {mutableStateOf(false)}
    val plan=inventory.plan
    val installed=plan.installed.map{it.id}.toSet()
    val pairs=if(bothDirections)listOf(source to target,target to source) else listOf(source to target)
    val direct=remember(plan,source,target,bothDirections){(plan.installed+plan.available).distinctBy{it.id}.filter{target in it.outputs(source) || (bothDirections && source in it.outputs(target))}.sortedWith(compareBy({it.id !in installed},{TranslationLanguageSetup.bytes(it.id)}))}
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(t("翻譯模型","Translation model"),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
            TextButton(onClick={expanded=!expanded}){Text(if(expanded)t("收合","Collapse") else t("選擇模型","Choose model"))}
        }
        if(expanded)Column(Modifier.heightIn(max=200.dp).verticalScroll(rememberScrollState())){
            direct.forEach { model ->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(TranslationOptions.label(model.id),style=MaterialTheme.typography.titleSmall)
                        if(bothDirections)Text(if(target in model.outputs(source) && source in model.outputs(target))t("雙向","Both directions") else if(target in model.outputs(source))"$source → $target" else "$target → $source",style=MaterialTheme.typography.labelSmall)
                        Text(if(model.id in installed)t("已安裝","Installed") else "${TranslationLanguageSetup.bytes(model.id)/1048576} MiB",style=MaterialTheme.typography.labelSmall)
                    }
                    TextButton(enabled=!busy,onClick={scope.launch{
                        busy=true;error=null
                        try {
                            if(model.id !in installed){withContext(Dispatchers.IO){TranslationLanguageSetup.enqueue(context,listOf(model.id))};onQueued()}
                            ConversationTranslationSettings.select(context,"local",model.id)
                        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
                    }}){Text(if(model.id in installed)if(preferred==model.id)t("已選擇","Selected") else t("使用","Use") else t("下載","Download"))}
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
            }
            if(direct.isEmpty())Text(t("無直接模型，使用自動路線","No direct model; use automatic routing"),style=MaterialTheme.typography.bodySmall)
        }
        PrepareLanguages(inventory,pairs,onDownloads,onQueued=onQueued)
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    }
}

@Composable
internal fun CompactSpeechResources(language:String,config:CaptionOverlayConfig,onDownloads:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val downloads=remember{FileDownloads(context.applicationContext)}
    val registry=remember{ModelRegistry.getInstance(context)}
    val root=remember{File(context.filesDir,"speech-models")}
    val artifacts=remember(language){SpeechArtifactCatalog.all.filter{language in it.languages && android.os.Build.SUPPORTED_ABIS.any{abi->abi in it.supportedAbis}}.sortedBy{it.bytes}}
    var snapshot by remember {mutableStateOf<SpeechCatalogInstallationSnapshot?>(null)}
    var rows by remember {mutableStateOf(emptyList<FileDownload>())}
    var error by remember {mutableStateOf<String?>(null)}
    var busy by remember {mutableStateOf("")}
    LaunchedEffect(language){
        while(true){
            try{
                val next=withContext(Dispatchers.IO){
                    SpeechCatalogInstallations(root).scan(artifacts,registry.registeredModels.value,LocalSpeechModels(root).inspect().models,config.modelId) to downloads.list()
                }
                snapshot=next.first;rows=next.second
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}
            delay(2000)
        }
    }
    if(snapshot==null)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(artifacts.isEmpty())Text(t("沒有相容的語音辨識模型","No compatible speech recognizer"))
    artifacts.forEach{item->
        val installed=snapshot?.installedIds?.contains(item.id)==true
        val ids=item.components?.parts?.map{it.id}?.toSet() ?: setOf(item.id)
        val queue=rows.filter{it.modelId in ids}
        val active=queue.any{it.active}
        val selected=snapshot?.registered?.get(item.id)?.id==config.modelId || snapshot?.publisher?.get(item.id)?.id==config.modelId
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(item.label,style=MaterialTheme.typography.titleSmall)
                if(installed||active)ModelStatusLabel(if(installed)t("已安裝","Installed") else t("下載中","Downloading"),selected=installed) else Text("${item.bytes/1048576} MiB",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(active){val total=queue.sumOf{it.total.coerceAtLeast(0)};if(total>0)LinearProgressIndicator(progress={(queue.sumOf{it.bytes}.toFloat()/total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())}
                queue.firstOrNull{it.failed}?.error?.takeIf{it.isNotBlank()}?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelSmall)}
            }
            TextButton(enabled=snapshot!=null && busy.isEmpty() && !active && !selected,onClick={scope.launch{
                busy=item.id;error=null
                try{
                    if(installed){
                        val id=snapshot?.registered?.get(item.id)?.id ?: checkNotNull(snapshot?.publisher?.get(item.id)).id
                        CaptionConfigStore.update(context){it.copy(engine=item.engine,modelId=id,streamLanguage=language,speechSelectionRevision=it.speechSelectionRevision+1)}
                    }else withContext(Dispatchers.IO){
                        val retry=queue.filter{it.id<0 && (it.paused || it.failed)}
                        if(retry.isNotEmpty())retry.forEach{downloads.retry(it.id)}
                        else if(item.components!=null)SpeechComponents.enqueue(context,downloads,item.components)
                        else downloads.enqueue(DownloadSpec.parse(item.url,item.fileName),true,item.id)
                    }
                }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=""}
            }}){Text(if(selected)t("已選擇","Selected") else if(installed)t("使用","Use") else if(queue.any{it.failed || it.paused})t("重試","Retry") else t("下載","Download"))}
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
    }
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
}
