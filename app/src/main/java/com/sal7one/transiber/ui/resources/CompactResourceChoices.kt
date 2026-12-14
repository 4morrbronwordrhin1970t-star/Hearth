package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.platform.android.registry.TranslationOptions
import com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifactCatalog
import com.sal7one.transiber.platform.android.resources.recognition.label
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings

import com.sal7one.transiber.platform.android.resources.TranslationLanguageSetup
import com.sal7one.transiber.platform.android.resources.ResourceManager


import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp



import com.sal7one.transiber.ui.i18n.rememberUiText
import kotlinx.coroutines.*
import java.io.File
import com.sal7one.transiber.ui.components.ModelStatusLabel
import com.sal7one.transiber.ui.theme.AppDesign

@Composable
internal fun CompactTranslationChoice(inventory: LanguageInventory, source:String,target:String,preferred:String,onDownloads:()->Unit,onQueued:()->Unit,bothDirections:Boolean=false,preferences:Map<Pair<String,String>,String> = emptyMap(), initiallyExpanded:Boolean=false, onChoose:(String,String,String?)->Unit={_,_,_->}) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var expanded by remember(source,target){mutableStateOf(initiallyExpanded)}
    var error by remember {mutableStateOf<String?>(null)}
    var busy by remember {mutableStateOf(false)}
    val plan=inventory.plan
    val installed=plan.installed.map{it.id}.toSet()
    val pairs=if(bothDirections)listOf(source to target,target to source) else listOf(source to target)
    val direct=remember(plan,source,target,bothDirections){(plan.installed+plan.available).distinctBy{it.id}.filter{target in it.outputs(source) || (bothDirections && source in it.outputs(target))}.sortedWith(compareBy({it.id !in installed},{TranslationLanguageSetup.bytes(it.id)}))}
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
        if(!initiallyExpanded)Row(verticalAlignment=Alignment.CenterVertically){
            Text(t("翻譯模型","Translation model"),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
            TextButton(onClick={expanded=!expanded}){Text(if(expanded)t("收合","Collapse") else t("選擇模型","Choose model"))}
        }
        if(expanded)Column(Modifier.heightIn(max=200.dp).verticalScroll(rememberScrollState())){
            TextButton(enabled=pairs.any{preferences[it]!=null},onClick={pairs.forEach{(a,b)->onChoose(a,b,null)}}){Text(if(pairs.none{preferences[it]!=null})t("自動選擇路線（已選擇）","Automatic routing (selected)") else t("自動選擇路線","Automatic routing"))}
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
                            else pairs.filter{(a,b)->b in model.outputs(a)}.forEach{(a,b)->onChoose(a,b,model.id)}
                        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
                    }}){Text(if(model.id in installed)if(pairs.any{preferences[it]==model.id})t("已選擇","Selected") else t("使用","Use") else t("下載","Download"))}
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
            }
            if(direct.isEmpty())Text(t("無直接模型，使用自動路線","No direct model; use automatic routing"),style=MaterialTheme.typography.bodySmall)
        }
        PrepareLanguages(inventory,pairs,onDownloads,onQueued=onQueued,preferences=preferences)
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
    }
}

@Composable
internal fun CompactSpeechResources(language:String,config:CaptionOverlayConfig,onDownloads:()->Unit,onSelected:()->Unit={},captionSelection:Boolean=false,onCaptionModel:(String)->Unit={}) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val resourceManager=remember(context){ResourceManager.get(context)}
    val resourceState by resourceManager.state.collectAsState()
    val snapshot=resourceState.snapshot
    val models=remember(snapshot,language){snapshot?.inventory?.let{
        com.sal7one.hearth.core.routing.CapabilityRouter(it).candidates(
            com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION,language,
            if(captionSelection)snapshot.speechBindings.entries.firstOrNull{it.value.installedId==config.modelId && it.value.engine==config.engine}?.key
            else com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.selected(context,language),
            cost={m->m.provenance.pins.sumOf{pin->pin.bytes}})
    }.orEmpty()}
    val rows=snapshot?.downloads.orEmpty()
    var error by remember {mutableStateOf<String?>(null)}
    var busy by remember {mutableStateOf("")}
    if(snapshot==null)LinearProgressIndicator(Modifier.fillMaxWidth())
    else if(models.isEmpty())Text(t("沒有相容的語音辨識模型","No compatible speech recognizer"))
    var selectedId by remember(language,captionSelection,config.modelId,snapshot){mutableStateOf(
        if(captionSelection)snapshot?.speechBindings?.entries?.firstOrNull{it.value.installedId==config.modelId && it.value.engine==config.engine}?.key
        else com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.selected(context,language))}
    if(!captionSelection)TextButton(enabled=selectedId!=null,onClick={
        com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.select(context,language,null)
        selectedId=null;onSelected()
    }){Text(if(selectedId==null)t("自動選擇（已選擇）","Automatic selection (selected)")else t("自動選擇","Automatic selection"))}
    models.forEach{item->
        val installed=snapshot?.inventory?.ready(item)==true
        val queue=rows.filter{it.modelId in item.assets}
        val active=queue.any{it.active}
        val selected=installed && selectedId==item.id && (!captionSelection || config.streamLanguage==language)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text(item.label,style=MaterialTheme.typography.titleSmall)
                if(installed||active)ModelStatusLabel(if(installed)t("已安裝","Installed") else t("下載中","Downloading"),selected=installed)
                else Text("${item.provenance.pins.sumOf{it.bytes}/1048576} MiB",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(active){val total=queue.sumOf{it.total.coerceAtLeast(0)};if(total>0)LinearProgressIndicator(progress={(queue.sumOf{it.bytes}.toFloat()/total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())}
                queue.firstOrNull{it.failed}?.error?.takeIf{it.isNotBlank()}?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelSmall)}
            }
            TextButton(enabled=snapshot!=null && busy.isEmpty() && !active && !selected && (installed||item.assets.isNotEmpty()),onClick={scope.launch{
                busy=item.id;error=null
                try{
                    if(!installed)withContext(Dispatchers.IO){resourceManager.enqueueSpeech(item.id)}
                    else {
                        if(captionSelection)onCaptionModel(item.id)
                        else{
                            com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.select(context,language,item.id,snapshot)
                            selectedId=item.id;onSelected()
                        }
                    }
                }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=""}
            }}){Text(if(selected)t("已選擇","Selected") else if(installed)t("使用","Use") else if(queue.any{it.failed || it.paused})t("重試","Retry") else t("下載","Download"))}
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
    }
    error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
}

/** A language disclosure is not a second language picker or a global model chooser.
 * The caller supplies an explicit language and pair. Only one capability is open.
 */
@Composable
internal fun LanguageResourceSections(
    language:String,other:String,inventory:LanguageInventory,preferred:String,
    preferences:Map<Pair<String,String>,String>,selectedOcr:String,
    config:CaptionOverlayConfig,localAllowed:Boolean,onDownloads:()->Unit,
    onTranslation:(String,String,String?)->Unit,onOcr:(String)->Unit,
    initialSection:String?=null,
){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var section by remember(language,other,initialSection){mutableStateOf(initialSection)}
    var prepareBundle by remember(language,other){mutableStateOf(false)}
    Button(onClick={prepareBundle=true},modifier=Modifier.fillMaxWidth()){
        Text(t("選擇並安裝資源","Prepare language resources"))
    }
    if(prepareBundle)LanguageBundlePreparation(language,other,preferences,{prepareBundle=false},onDownloads,initialCapabilities=emptySet(),stayInWorkspace=false)
    ResourceVersionUpdates(language,onDownloads)
    InstalledResourceRemoval(language)
    @Composable fun sectionRow(key:String,title:String,content:@Composable ()->Unit){
        TextButton(onClick={section=if(section==key)null else key},modifier=Modifier.fillMaxWidth()){
            Text(title,Modifier.weight(1f));Text(if(section==key)"−" else "+")
        }
        if(section==key)content()
    }
    if(localAllowed){
        sectionRow("translation",t("翻譯模型","Translation models")){
            if(language==other)Text(t("相同語言不需要翻譯模型","No translation model required for the same language"),style=MaterialTheme.typography.bodySmall)
            else CompactTranslationChoice(inventory,language,other,preferred,onDownloads,onQueued={},bothDirections=true,preferences=preferences,
                initiallyExpanded=true,onChoose=onTranslation)
        }
        sectionRow("speech",t("語音辨識","Speech recognition")){CompactSpeechResources(language,config,onDownloads)}
        sectionRow("image",t("圖片辨識","Image recognition")){
            if(language !in com.sal7one.transiber.features.ocr.OcrSelection.sourceLanguages)Text(t("沒有相容模型","No compatible model"))
            else CompactOcrResources(language,selectedOcr,onOcr)
        }
    }
    sectionRow("dictionary",t("詞典與音標","Dictionary and pronunciation")){LexiconResources(language)}
    sectionRow("spelling",t("拼寫","Spelling")){LexiconResourcesForCapability(language,com.sal7one.hearth.core.registry.ModelCapability.SPELLING)}
    sectionRow("morphology",t("詞形","Word forms")){LexiconResourcesForCapability(language,com.sal7one.hearth.core.registry.ModelCapability.MORPHOLOGY)}
    sectionRow("analysis",t("句法","Syntax")){LexiconResourcesForCapability(language,com.sal7one.hearth.core.registry.ModelCapability.SYNTAX)}
    if(localAllowed)sectionRow("understanding",t("語言理解","Language understanding")){UnderstandingResources(language,other)}
    sectionRow("voice",t("朗讀語音","Read-aloud voice")){CompactVoiceResources(language)}
}
