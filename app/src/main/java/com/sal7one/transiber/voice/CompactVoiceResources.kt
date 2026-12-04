package com.sal7one.transiber.voice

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
internal fun CompactVoiceResources(language:String,onSelected:()->Unit={}){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val scope=rememberCoroutineScope()
    val downloads=remember{FileDownloads(context.applicationContext)}
    var choice by remember{mutableStateOf(VoiceSettings.choice(context))}
    val families=remember(language){LocalVoiceFamilies.providers.filter{language in it.languages && LocalVoiceFamilies.available(context,it.id)}}
    var installed by remember{mutableStateOf(emptySet<String>())}
    var ready by remember{mutableStateOf(emptySet<String>())}
    var records by remember{mutableStateOf(emptyList<FileDownload>())}
    var loaded by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    var expanded by remember{mutableStateOf<String?>(null)}
    var selectedVoices by remember{mutableStateOf(families.associate{it.id to VoiceSettings.familyVoice(context,it.id)})}
    fun assets(family:String,voice:String)=VoiceCatalog.familyAssets(family).let{all->if(family=="supertonic")VoiceCatalog.core+all.filter{it.filename=="$voice.json"} else all}
    LaunchedEffect(language,selectedVoices){
        while(true){
            try{
                val data=withContext(Dispatchers.IO){
                    val vm=VoiceModels(File(context.filesDir,"voice-models"))
                    Triple(VoiceCatalog.assets.filter(vm::installed).map{it.id}.toSet(),families.filter{it.packageReady(LocalVoiceFamilies.directory(context,it.id),selectedVoices[it.id].orEmpty(),VoiceGender.ANY)}.map{it.id}.toSet(),downloads.list())
                }
                installed=data.first;ready=data.second;records=data.third;loaded=true
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}
            delay(1500)
        }
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){Text(t("系統語音","Android voice"));Text(t("使用裝置的朗讀引擎","Uses device speech engine"),style=MaterialTheme.typography.labelSmall)}
        TextButton(onClick={choice=choice.copy(backend="system");VoiceSettings.save(context,choice);onSelected()}){Text(if(choice.backend=="system")t("已選擇","Selected") else t("使用","Use"))}
    }
    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
    if(!loaded||busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    families.forEach{family->
        val voice=selectedVoices[family.id].orEmpty()
        val isReady=family.id in ready
        val missing=assets(family.id,voice).filter{it.id !in installed}
        val tokenizer=family.id=="magpie" && !isReady && records.none{it.modelId==DownloadAssets.MAGPIE_TOKENIZER && it.installed}
        val ids=missing.map{it.id}.toSet()+if(tokenizer)setOf(DownloadAssets.MAGPIE_TOKENIZER)else emptySet()
        val queued=records.filter{it.modelId in ids}
        val active=queued.any{it.active}
        val selected=choice.backend=="supertonic" && choice.family==family.id && choice.voice==voice
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(family.label,style=MaterialTheme.typography.titleSmall)
                Text(if(isReady)t("已安裝","Installed") else if(active)t("下載中","Downloading") else "${ids.sumOf{DownloadAssets.find(it)?.bytes ?: 0L}/1048576} MiB",style=MaterialTheme.typography.labelSmall)
                if(active){val total=queued.sumOf{it.total.coerceAtLeast(0)};if(total>0)LinearProgressIndicator(progress={(queued.sumOf{it.bytes}.toFloat()/total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())}
                queued.firstOrNull{it.failed}?.error?.takeIf{it.isNotBlank()}?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelSmall)}
            }
            TextButton(onClick={expanded=if(expanded==family.id)null else family.id}){Text(t("音色","Voice"))}
            TextButton(enabled=loaded && !busy && !active && (!selected||!isReady),onClick={scope.launch{
                busy=true;error=null
                try{
                    if(isReady){
                        choice=choice.copy(backend="supertonic",family=family.id,voice=voice)
                        VoiceSettings.save(context,choice);onSelected()
                    }else withContext(Dispatchers.IO){
                        val retry=queued.filter{it.id<0 && (it.paused||it.failed)}
                        retry.forEach{downloads.retry(it.id)}
                        missing.filter{asset->retry.none{it.modelId==asset.id}}.forEach{downloads.enqueue(DownloadSpec.parse(it.url,it.filename),true,it.id)}
                        if(tokenizer && retry.none{it.modelId==DownloadAssets.MAGPIE_TOKENIZER}){
                            val a=checkNotNull(DownloadAssets.find(DownloadAssets.MAGPIE_TOKENIZER))
                            downloads.enqueue(DownloadSpec.parse(a.url,"magpie-tokenizer.ranges"),true,a.id)
                        }
                    }
                }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
            }}){Text(if(selected && isReady)t("已選擇","Selected") else if(isReady)t("使用","Use") else if(queued.any{it.failed||it.paused})t("重試","Retry") else t("下載","Download"))}
        }
        if(expanded==family.id){
            family.voices.forEach{v->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(voice==v,{selectedVoices=selectedVoices+(family.id to v)});Text(v)}}
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
    }
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
}
