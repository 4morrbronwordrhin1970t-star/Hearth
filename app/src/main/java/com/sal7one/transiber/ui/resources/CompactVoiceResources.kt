package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.platform.android.registry.speech.LocalVoiceFamilies
import com.sal7one.transiber.platform.android.registry.speech.VoiceCatalog
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets
import com.sal7one.transiber.platform.android.storage.voice.VoiceGender
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings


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
internal fun CompactVoiceResources(language:String,onSelected:()->Unit={}){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val scope=rememberCoroutineScope()
    val manager=remember(context){ResourceManager.get(context)}
    val resourceState by manager.state.collectAsState()
    var choice by remember(language){mutableStateOf(runCatching{VoiceSettings.choiceForLanguage(context,language)}.getOrElse{VoiceSettings.choice(context).copy(backend="system")})}
    val snapshot=resourceState.snapshot
    val languageCode=java.util.Locale.forLanguageTag(language).language
    val families=snapshot?.inventory?.let{inventory->
        com.sal7one.hearth.core.routing.CapabilityRouter(inventory)
            .candidates(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_OUTPUT,languageCode)
            .mapNotNull{LocalVoiceFamilies.find(it.id)}
    }.orEmpty()
    val installed=snapshot?.presentAssets.orEmpty()
    val records=snapshot?.downloads.orEmpty()
    val loaded=snapshot!=null
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    var expanded by remember{mutableStateOf<String?>(null)}
    var selectedVoices by remember(language){mutableStateOf(emptyMap<String,String>())}
    fun assets(family:String,voice:String)=VoiceCatalog.familyAssets(family).let{all->if(family=="supertonic")VoiceCatalog.core+all.filter{it.filename=="$voice.json"} else all}
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f)){Text(t("系統語音","Android voice"));Text(t("使用裝置的朗讀引擎","Uses device speech engine"),style=MaterialTheme.typography.labelSmall)}
        TextButton(onClick={choice=choice.copy(backend="system");VoiceSettings.saveForLanguage(context,language,choice);onSelected()}){Text(if(choice.backend=="system")t("已選擇","Selected") else t("使用","Use"))}
    }
    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
    if(!loaded||busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    families.forEach{family->
        val voice=selectedVoices[family.id] ?: if(choice.family==family.id)choice.voice else VoiceSettings.familyVoice(context,family.id)
        val isReady=snapshot?.voiceReady(family.id,voice)==true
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
                        VoiceSettings.saveForLanguage(context,language,choice);onSelected()
                    }else{
                        withContext(Dispatchers.IO){manager.enqueueAssets(missing.map{it.id to it.filename}+
                            if(tokenizer)listOf(DownloadAssets.MAGPIE_TOKENIZER to "magpie-tokenizer.ranges") else emptyList())}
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

/** The panel's voice sheet previews real text without changing its input or its engine. */
@Composable
internal fun WorkspaceVoiceControls(language:String,sample:String){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var rate by remember(language){mutableFloatStateOf(runCatching{VoiceSettings.choiceForLanguage(context,language).rate}.getOrDefault(1f))}
    var playing by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    val player=remember(context){com.sal7one.transiber.outputs.speech.VoicePlayer(context,languageVoices=true){active,message->playing=active;error=message}}
    DisposableEffect(player){onDispose{player.close()}}
    Text(t("語速","Speed")+" · "+String.format(java.util.Locale.ROOT,"%.2f×",rate),style=MaterialTheme.typography.labelLarge)
    Slider(rate,{rate=it},valueRange=.5f..2f,steps=14,onValueChangeFinished={VoiceSettings.saveLanguageRate(context,language,rate)})
    OutlinedButton(enabled=sample.isNotBlank() || playing,onClick={if(playing)player.stop()else{error=null;player.speak(sample.take(5000),language)}},modifier=Modifier.fillMaxWidth()){
        Text(if(playing)t("停止試聽","Stop preview")else t("試聽目前文字","Preview current text"))
    }
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
}
