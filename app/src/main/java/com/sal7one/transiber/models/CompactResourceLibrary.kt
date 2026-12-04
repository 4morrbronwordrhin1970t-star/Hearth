package com.sal7one.transiber.models

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.caption.*
import com.sal7one.transiber.downloads.*
import com.sal7one.transiber.translation.*
import com.sal7one.transiber.ocr.*
import com.sal7one.transiber.voice.*
import com.sal7one.transiber.i18n.*
import kotlinx.coroutines.*
import java.io.File
import com.sal7one.transiber.ui.components.*
import com.sal7one.transiber.ui.theme.AppDesign
import com.sal7one.transiber.ui.theme.glassPanel
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role


internal data class CompactResource(val id:String,val label:String,val category:Int,val languages:Set<String>,val parts:Set<String>,val ready:Boolean,val languageRow:Boolean=false,val members:Set<String> = emptySet())

@Composable
internal fun CompactResourceLibrary(onExpert:()->Unit,onDownloads:()->Unit){
    val context=LocalContext.current
    val uiText=rememberUiText()
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val downloads=remember{FileDownloads(context.applicationContext)}
    var category by rememberSaveable{mutableIntStateOf(0)}
    var byLanguage by rememberSaveable{mutableStateOf(true)}
    val pair=rememberTypedTranslationPreferences()
    var baseLanguage by rememberSaveable{mutableStateOf(pair.source)}
    var chooseBase by remember{mutableStateOf(false)}
    var translationPlan by remember{mutableStateOf<TranslationLanguagePlan?>(null)}
    var languageRows by remember{mutableStateOf(emptyList<CompactResource>())}
    var languageLoading by remember{mutableStateOf(true)}
    var query by rememberSaveable{mutableStateOf("")}
    var filter by rememberSaveable{mutableIntStateOf(0)}
    var chosen by remember{mutableStateOf(emptySet<String>())}
    var resources by remember{mutableStateOf(emptyList<CompactResource>())}
    var readyParts by remember{mutableStateOf(emptySet<String>())}
    var records by remember{mutableStateOf(emptyList<FileDownload>())}
    var busy by remember{mutableStateOf(false)}
    var loaded by remember{mutableStateOf(false)}
    var confirm by remember{mutableStateOf(false)}
    var details by remember{mutableStateOf<String?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    var message by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(Unit){
        while(true){
            try{
                val data=withContext(Dispatchers.IO){
                    val installedModels=TranslationLanguageSetup.installed(context,"")
                    val installed=installedModels.map{it.id}.toSet()
                    val catalog=TranslationLanguageSetup.catalog()
                    val planner=TranslationLanguagePlan(catalog,installedModels,TranslationLanguageSetup::bytes)
                    val tr=(catalog+installedModels).distinctBy{it.id}.map{
                        CompactResource(it.id,TranslationOptions.label(it.id),0,it.sources+it.targets,TranslationLanguageSetup.downloadIds(listOf(it.id)),it.id in installed)
                    }
                    val root=File(context.filesDir,"speech-models")
                    val speech=SpeechArtifactCatalog.all.filter{android.os.Build.SUPPORTED_ABIS.any{abi->abi in it.supportedAbis}}
                    val ready=SpeechCatalogInstallations(root).scan(speech,ModelRegistry.getInstance(context).registeredModels.value,LocalSpeechModels(root).inspect().models).installedIds
                    val st=speech.map{CompactResource(it.id,it.label,1,it.languages,it.components?.parts?.map{p->p.id}?.toSet() ?: setOf(it.id),it.id in ready)}
                    val ocr=OcrModels(File(context.filesDir,"ocr-models"))
                    val oc=OcrCatalog.profiles.map{CompactResource(it.id,it.label,2,it.languages,it.assets.map{a->a.id}.toSet(),ocr.ready(it))}
                    val voiceRoot=File(context.filesDir,"voice-models")
                    val vm=VoiceModels(voiceRoot)
                    val vo=LocalVoiceFamilies.providers.filter{LocalVoiceFamilies.available(context,it.id)}.map{family->
                        val assets=VoiceCatalog.familyAssets(family.id).let{all->if(family.id=="supertonic")VoiceCatalog.core+all.filter{it.filename.substringBefore(".")==VoiceSettings.familyVoice(context,family.id)} else all}
                        val ids=assets.map{it.id}.toSet()+(if(family.id=="magpie")setOf(DownloadAssets.MAGPIE_TOKENIZER)else emptySet())
                        CompactResource(family.id,family.label,3,family.languages,ids,family.packageReady(LocalVoiceFamilies.directory(context,family.id),VoiceSettings.familyVoice(context,family.id),VoiceGender.ANY))
                    }
                    val all=tr+st+oc+vo
                    val present=all.filter{it.ready}.flatMap{it.parts}.toSet()+OcrCatalog.assets.filter(ocr::installed).map{it.id}+VoiceCatalog.assets.filter(vm::installed).map{it.id}
                    Pair(Triple(all,present,downloads.list()),planner)
                }
                resources=data.first.first;readyParts=data.first.second;records=data.first.third;if(translationPlan?.installed!=data.second.installed || translationPlan?.available!=data.second.available)translationPlan=data.second;loaded=true
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}
            delay(2400)
        }
    }
    LaunchedEffect(resources,translationPlan,baseLanguage){
        languageLoading=true
        languageRows=withContext(Dispatchers.Default){
            val planner=translationPlan
            val translations=resources.filter{it.category==0}.associateBy{it.id}
            val out=mutableListOf<CompactResource>()
            planner?.languages?.filter{it!=baseLanguage}?.forEach{lang->
                ensureActive()
                if(planner.canDownload(baseLanguage,lang)){
                    val ready=planner.canTranslate(baseLanguage,lang)
                    val ids=if(ready)emptySet() else planner.missing(baseLanguage,lang).toSet()
                    val members=ids.mapNotNull{translations[it]}
                    out+=CompactResource(lang,lang,0,setOf(lang),members.flatMap{it.parts}.toSet(),ready,true,ids)
                }
            }
            for(kind in 1..3){
                val models=resources.filter{it.category==kind}
                models.flatMap{it.languages}.toSet().forEach{lang->
                    val options=models.filter{lang in it.languages}
                    val best=options.minWithOrNull(compareBy<CompactResource>{!it.ready}.thenBy{it.parts.sumOf{id->DownloadAssets.find(id)?.bytes ?: 0L}})
                    if(best!=null)out+=CompactResource(lang,lang,kind,setOf(lang),best.parts,best.ready,true,setOf(best.id))
                }
            }
            out
        }
        languageLoading=false
    }
    fun pending(r:CompactResource)=r.parts.filter{it !in readyParts && DownloadAssets.find(it)!=null && records.none{row->row.modelId==it && row.active}}.toSet()
    val shown=(if(byLanguage)languageRows else resources).filter{r->r.category==category && (query.isBlank() || r.label.contains(query,true) || r.languages.any{it.contains(query,true)||uiText.languageName(it).contains(query,true)}) && (filter==0 || (filter==1)==r.ready)}
    fun key(r:CompactResource)="${if(r.languageRow) "lang" else "model"}:${r.category}:${r.id}"
    val eligible=shown.filter{!it.ready && pending(it).isNotEmpty()}.map(::key).toSet()
    val selected=(resources+languageRows).filter{key(it) in chosen && !it.ready}
    val selectedModels=selected.flatMap{r->if(r.languageRow)resources.filter{it.category==r.category && it.id in r.members} else listOf(r)}.distinctBy(::key)
    val parts=selectedModels.flatMap{pending(it)}.toSet()
    val bytes=parts.sumOf{DownloadAssets.find(it)?.bytes ?: 0L}
    val free=remember(records){DownloadStorage.available(context)}
    fun enqueue(items:List<CompactResource>){
        scope.launch{
            busy=true;error=null;message=null
            try{
                withContext(Dispatchers.IO){
                    val required=parts.sumOf{id->
                        val asset=checkNotNull(DownloadAssets.find(id))
                        val done=records.filter{it.modelId==id}.maxOfOrNull{it.bytes.coerceIn(0L,asset.bytes)} ?: 0L
                        val budget=DownloadBudget.estimate(asset.bytes,asset.installedBytes,done)
                        if(downloads.folderUri!=null)budget.privateVolumeRequired else budget.sameVolumeRequired
                    }
                    check(DownloadStorage.available(context)>=required) { "Not enough storage for this selection: ${required/1048576} MiB required." }
                    val queued=mutableSetOf<String>()
                    items.forEach{r->
                        if(r.ready)return@forEach
                        if(r.category==0){TranslationLanguageSetup.enqueue(context,listOf(r.id));return@forEach}
                        if(r.category==1){val speech=SpeechArtifactCatalog.find(r.id);if(speech?.components!=null){SpeechComponents.enqueue(context,downloads,speech.components);return@forEach}}
                        pending(r).filter{queued.add(it)}.forEach{id->
                            val asset=checkNotNull(DownloadAssets.find(id))
                            val retry=records.firstOrNull{it.modelId==id && it.id<0 && (it.failed||it.paused)}
                            if(retry!=null)downloads.retry(retry.id)
                            else{
                                val filename=OcrCatalog.find(id)?.filename ?: VoiceCatalog.find(id)?.filename ?: SpeechArtifactCatalog.find(id)?.fileName ?: if(id==DownloadAssets.MAGPIE_TOKENIZER)"magpie-tokenizer.ranges" else asset.url.substringAfterLast('/')
                                downloads.enqueue(DownloadSpec.parse(asset.url,filename),true,id)
                            }
                        }
                    }
                }
                chosen=emptySet();message=t("已加入下載佇列","Added to download queue")
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=AppDesign.Dimens.SpacingMd),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick=onDownloads){Text(t("下載管理","Downloads"))}
            Spacer(Modifier.weight(1f))
            TextButton(onClick=onExpert){Text(t("模型詳情／匯入","Details / import"))}
        }
        ScrollableTabRow(category,edgePadding=0.dp,containerColor=androidx.compose.ui.graphics.Color.Transparent){
            listOf(t("翻譯","Translation"),t("辨識","Speech"),"OCR",t("朗讀","Voice")).forEachIndexed{i,label->Tab(category==i,{category=i},text={Text(label)})}
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            FilterChip(byLanguage,{byLanguage=true},label={Text(t("按語言","Languages"))})
            Spacer(Modifier.width(AppDesign.Dimens.SpacingXs))
            FilterChip(!byLanguage,{byLanguage=false},label={Text(t("按模型","Models"))})
            Spacer(Modifier.weight(1f))
            if(byLanguage && category==0)TextButton(onClick={chooseBase=true}){Text(uiText.languageName(baseLanguage)+" ↔");Icon(Icons.Default.ExpandMore,null)}
        }
        ModelSearchField(query,{query=it},label=t("搜尋語言或模型","Search language or model"))
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
            listOf(t("全部","All"),t("已安裝","Installed"),t("未安裝","Missing")).forEachIndexed{i,label->FilterChip(filter==i,{filter=i},label={Text(label)})}
            Spacer(Modifier.weight(1f))
            Box{
                var actions by remember{mutableStateOf(false)}
                IconButton(onClick={actions=true}){Icon(Icons.Default.MoreVert,t("多選操作","Selection actions"))}
                DropdownMenu(actions,{actions=false}){
                    DropdownMenuItem(text={Text(t("全選","Select all"))},enabled=!busy && eligible.isNotEmpty(),onClick={chosen=chosen+eligible;actions=false})
                    DropdownMenuItem(text={Text(t("反選","Invert selection"))},enabled=!busy && eligible.isNotEmpty(),onClick={chosen=(chosen-eligible)+(eligible-chosen);actions=false})
                    DropdownMenuItem(text={Text(t("清空","Clear selection"))},enabled=chosen.isNotEmpty(),onClick={chosen=emptySet();actions=false})
                }
            }
        }
        if(!loaded||busy||(byLanguage && languageLoading))LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
        message?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
        LazyColumn(Modifier.weight(1f).fillMaxWidth().glassPanel(),contentPadding=PaddingValues(horizontal=AppDesign.Dimens.SpacingSm,vertical=AppDesign.Dimens.SpacingXs)){
            items(shown,key={key(it)}){r->
                val id=key(r);val missing=pending(r);val active=records.any{it.modelId in r.parts && it.active}
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp).toggleable(id in chosen,enabled=id in eligible && !busy,role=Role.Checkbox,onValueChange={v->chosen=if(v)chosen+id else chosen-id}),verticalAlignment=Alignment.CenterVertically){
                    Checkbox(id in chosen,null,enabled=id in eligible && !busy,modifier=Modifier.size(48.dp))
                    Column(Modifier.weight(1f)){
                        Text(if(r.languageRow)uiText.languageName(r.id) else r.label,style=MaterialTheme.typography.titleSmall)
                        if(r.ready || active) ModelStatusLabel(if(r.ready)t("已安裝","Installed") else t("下載中","Downloading"),selected=r.ready)
                        else Text("${missing.sumOf{DownloadAssets.find(it)?.bytes ?: 0L}/1048576} MiB"+if(r.languageRow)"" else " · ${r.languages.size} "+t("種語言","languages"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick={details=if(details==id)null else id}){Icon(if(details==id)Icons.Default.ExpandLess else Icons.Default.ExpandMore,t("詳情","Details"))}
                }
                if(details==id)Column(Modifier.padding(start=48.dp,end=AppDesign.Dimens.SpacingSm,bottom=AppDesign.Dimens.SpacingSm),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
                    if(r.languageRow)resources.filter{it.category==r.category && it.id in r.members}.forEach{Text(it.label,style=MaterialTheme.typography.bodySmall)}
                    else Text(r.languages.sorted().joinToString(" · "){uiText.languageName(it)},style=MaterialTheme.typography.bodySmall)
                    TextButton(onClick=onExpert){Text(t("模型詳情、匯入及移除","Model details, import and removal"))}
                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
            }
            if(loaded && (!byLanguage || !languageLoading) && shown.isEmpty())item{Text(t("沒有符合條件的模型","No matching resources"),Modifier.padding(16.dp))}
        }
        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){Text(t("已選 ${selected.size} 項","Selected ${selected.size}"),style=MaterialTheme.typography.labelMedium);Text("${bytes/1048576} MiB",style=MaterialTheme.typography.titleMedium)}
            Button(enabled=!busy && parts.isNotEmpty(),onClick={confirm=true}){Text(t("下載所選","Download selected"))}
        }
    }
    if(chooseBase)androidx.compose.ui.window.Dialog(onDismissRequest={chooseBase=false},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(),color=MaterialTheme.colorScheme.surface){
            LanguagePickerContent(t("來源語言","Source language"),CaptionLanguageChoices(translationPlan?.languages.orEmpty(),t("選擇下載方向","Choose download direction")),baseLanguage,{code->
                baseLanguage=code
                chosen=chosen.filterNot{it.startsWith("lang:0:")}.toSet()
                chooseBase=false
            },{chooseBase=false})
        }
    }
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text(t("下載所選資源","Download resources"))},text={Text(t("${selected.size} 個模型 · ${parts.size} 個待下載檔案 · ${bytes/1048576} MiB（共用檔案只計一次） · 可用 ${free/1048576} MiB","${selected.size} models · ${parts.size} files · ${bytes/1048576} MiB (shared files counted once) · ${free/1048576} MiB free"))},confirmButton={TextButton(onClick={confirm=false;enqueue(selectedModels)}){Text(t("下載","Download"))}},dismissButton={TextButton(onClick={confirm=false}){Text(t("取消","Cancel"))}})
}
