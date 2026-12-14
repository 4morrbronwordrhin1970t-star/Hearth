package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.features.captions.CaptionLanguageChoices
import com.sal7one.transiber.platform.android.localization.*
import com.sal7one.transiber.platform.android.localization.languageName
import com.sal7one.transiber.platform.android.localization.message
import com.sal7one.transiber.platform.android.localization.title
import com.sal7one.transiber.ui.i18n.title
import com.sal7one.transiber.platform.android.localization.uiText
import com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifactCatalog
import com.sal7one.transiber.platform.android.registry.speech.VoiceCatalog
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets
import com.sal7one.transiber.platform.android.resources.downloads.DownloadBudget
import com.sal7one.transiber.platform.android.resources.downloads.DownloadStorage
import com.sal7one.transiber.platform.android.resources.downloads.FileDownload
import com.sal7one.transiber.platform.android.resources.downloads.FileDownloads
import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.recognition.*
import com.sal7one.transiber.ui.components.ModelSearchField
import com.sal7one.transiber.ui.components.ModelStatusLabel
import com.sal7one.transiber.ui.continuous.captions.LanguagePickerContent
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.transiber.ui.workspace.rememberTypedTranslationPreferences

import com.sal7one.hearth.core.routing.TranslationLanguagePlan
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.resources.LanguagePreparationRequest
import com.sal7one.hearth.core.resources.PreparationStatus
import com.sal7one.hearth.core.resources.ResourceCoordinator
import com.sal7one.hearth.core.resources.ResourceTransfer
import com.sal7one.hearth.core.registry.LanguageBrowseOrder
import com.sal7one.transiber.ui.continuous.captions.rememberLanguageFavorites
import com.sal7one.transiber.ui.continuous.captions.LanguageFavoriteButton
import com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings
import com.sal7one.transiber.platform.android.resources.TranslationLanguageSetup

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






import kotlinx.coroutines.*
import java.io.File

import com.sal7one.transiber.ui.theme.AppDesign
import com.sal7one.transiber.ui.theme.glassPanel
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role


private val libraryCategories=listOf(ModelCapability.TRANSLATION,ModelCapability.SPEECH_RECOGNITION,
    ModelCapability.TEXT_RECOGNITION,ModelCapability.SPEECH_OUTPUT,ModelCapability.DICTIONARY,
    ModelCapability.SYNTAX,ModelCapability.LANGUAGE_UNDERSTANDING,ModelCapability.SPELLING,ModelCapability.MORPHOLOGY)

internal data class CompactResource(val id:String,val label:String,val category:Int,val languages:Set<String>,val parts:Set<String>,val ready:Boolean,val languageRow:Boolean=false,val members:Set<String> = emptySet(),val oneWay:Boolean=false)

@Composable
internal fun CompactResourceLibrary(onExpert:()->Unit,onDownloads:()->Unit){
    val context=LocalContext.current
    val uiText=rememberUiText()
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val downloads=remember{FileDownloads(context.applicationContext)}
    var category by rememberSaveable{mutableIntStateOf(0)}
    var batchMode by rememberSaveable{mutableStateOf(false)}
    val favorites=rememberLanguageFavorites()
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
    var confirmedPlan by remember{mutableStateOf<ResourceManager.PreparedModels?>(null)}
    var acceptedBatchLicenses by remember{mutableStateOf(emptySet<String>())}
    var confirmationSummary by remember{mutableStateOf("")}
    var details by remember{mutableStateOf<String?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    var message by remember{mutableStateOf<String?>(null)}
    androidx.activity.compose.BackHandler(batchMode){batchMode=false;chosen=emptySet();details=null}
    val resourceManager=remember(context){ResourceManager.get(context)}
    val inventoryState by resourceManager.state.collectAsState()
    LaunchedEffect(inventoryState){
        error=inventoryState.error
        inventoryState.snapshot?.let { data ->
            resources=data.inventory.registry.models.filter{it.runtimeAvailable && it.capability in libraryCategories}.map{model->
                CompactResource(model.id,model.label,libraryCategories.indexOf(model.capability),model.languages,model.assets,data.inventory.ready(model))
            }
            if(translationPlan?.installed!=data.translationInstalled || translationPlan?.available!=data.translationAvailable || readyParts!=data.presentAssets)
                translationPlan=TranslationLanguageSetup.plan(data.translationAvailable,data.translationInstalled,data.presentAssets)
            readyParts=data.presentAssets;records=data.downloads
            loaded=true
        }
    }
    LaunchedEffect(resources,translationPlan,baseLanguage,pair.target,inventoryState.snapshot?.inventory){
        languageLoading=true
        languageRows=withContext(Dispatchers.Default){
            val planner=translationPlan
            val translations=resources.filter{it.category==0}.associateBy{it.id}
            val out=mutableListOf<CompactResource>()
            planner?.languages?.filter{it!=baseLanguage}?.forEach{lang->
                ensureActive()
                val pairs=listOf(baseLanguage to lang,lang to baseLanguage).filter{(a,b)->planner.canDownload(a,b)}
                if(pairs.isNotEmpty()){
                    val ready=pairs.all{(a,b)->planner.canTranslate(a,b)}
                    val ids=if(ready)emptySet() else planner.missing(pairs).toSet()
                    val members=ids.mapNotNull{translations[it]}
                    out+=CompactResource(lang,lang,0,setOf(lang),members.flatMap{it.parts}.toSet(),ready,true,ids,pairs.size==1)
                }
            }
            for(kind in 1 until libraryCategories.size){
                val models=resources.filter{it.category==kind}
                models.flatMap{it.languages}.toSet().forEach{lang->
                    ensureActive()
                    val snapshot=inventoryState.snapshot?:return@forEach
                    val reference=if(lang==baseLanguage)pair.target else baseLanguage
                    val request=LanguagePreparationRequest(lang,reference,setOf(libraryCategories[kind]))
                    val plan=resourceManager.prepareLanguage(request,snapshot)
                    val choice=plan.choices.single()
                    if(choice.status!=PreparationStatus.UNAVAILABLE){
                        val local=resourceManager.bundledIds(plan)
                        out+=CompactResource(lang,lang,kind,setOf(lang),choice.missingAssets+local,
                            choice.status==PreparationStatus.READY,true,choice.models.map{it.id}.toSet())
                    }
                }
            }
            out
        }
        languageLoading=false
    }
    fun included(id:String)=resourceManager.bundledLanguageFile(id)!=null
    fun pending(r:CompactResource)=r.parts.filter{it !in readyParts && (included(it) ||
        DownloadAssets.find(it)!=null && records.none{row->row.modelId==it && row.active})}.toSet()
    // The ordinary library is one row per language. Batch planning is a separate
    // explicit mode and never downloads every capability simply by choosing a language.
    val allLanguages=remember(inventoryState.snapshot,translationPlan){
        (inventoryState.snapshot?.inventory?.registry?.languages?.entries.orEmpty().map{it.code}+translationPlan?.languages.orEmpty()).toSet()
            .filterNot{it in setOf("auto","model","und","mul","multilingual","")}.map{code->
                CompactResource(code,code,-1,setOf(code),emptySet(),false,true)
            }
    }
    val shown=LanguageBrowseOrder.sorted((if(batchMode)languageRows.filter{it.category==category && (filter==0 || (filter==1)==it.ready)} else allLanguages)
        .filter{r->query.isBlank() || r.label.contains(query,true) || r.languages.any{it.contains(query,true)||uiText.languageName(it).contains(query,true)||
            com.sal7one.common_jni.language.LanguageCatalog.option(it).nativeName.contains(query,true)}},
        favorites.codes,{it.id},{uiText.languageName(it.id)})
    fun key(r:CompactResource)="${if(r.languageRow) "lang" else "model"}:${r.category}:${r.id}"
    val eligible=shown.filter{batchMode && !it.ready && pending(it).isNotEmpty()}.map(::key).toSet()
    val selected=languageRows.filter{key(it) in chosen && !it.ready}
    var selectedModels by remember(selected,resources,translationPlan,baseLanguage){mutableStateOf(emptyList<CompactResource>())}
    var planningBatch by remember(selected,resources,translationPlan,baseLanguage){mutableStateOf(true)}
    LaunchedEffect(selected,resources,translationPlan,baseLanguage){
        planningBatch=true
        selectedModels=withContext(Dispatchers.Default){
            val explicit=selected.filterNot{it.languageRow && it.category==0}.flatMap{r->
                if(r.languageRow)resources.filter{it.category==r.category && it.id in r.members} else listOf(r)
            }
            val pairs=selected.filter{it.languageRow && it.category==0}.flatMap{listOf(baseLanguage to it.id,it.id to baseLanguage)}
            val planner=translationPlan
            val explicitTranslation=explicit.filter{it.category==0}.map{it.id}.toSet()
            val joint=if(planner==null)emptyList() else {
                // Explicitly selected models are acquired anyway; route optimization can reuse them.
                val plan=if(explicitTranslation.isEmpty())planner else
                    TranslationLanguageSetup.plan(planner.available,(planner.installed+planner.available.filter{it.id in explicitTranslation}).distinctBy{it.id},readyParts)
                val ids=plan.missing(pairs).toSet()
                resources.filter{it.category==0 && it.id in ids}
            }
            (explicit+joint).distinctBy(::key)
        }
        planningBatch=false
    }
    var batchPreview by remember(selectedModels,inventoryState.snapshot){mutableStateOf<ResourceManager.PreparedModels?>(null)}
    LaunchedEffect(selectedModels,inventoryState.snapshot){
        val snapshot=inventoryState.snapshot
        if(snapshot!=null){
            try{batchPreview=withContext(Dispatchers.Default){resourceManager.prepareModels(
                selectedModels.map{ResourceManager.ModelKey(libraryCategories[it.category],it.id)},snapshot)}}
            catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}
        }
    }
    val parts=batchPreview?.batch?.transfers.orEmpty().map{it.id}.toSet()
    val local=batchPreview?.included.orEmpty()
    val bytes=batchPreview?.batch?.remainingBytes ?: 0L
    val free=remember(records){DownloadStorage.available(context)}
    fun enqueue(plan:ResourceManager.PreparedModels,accepted:Set<String>){
        scope.launch{
            busy=true;error=null;message=null
            try{
                withContext(Dispatchers.IO){
                    resourceManager.enqueuePreparedModels(plan,accepted)
                }
                chosen=emptySet();message=if(plan.batch.transfers.isEmpty())t("安裝完成","Installed") else t("已加入下載佇列","Added to download queue")
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}finally{busy=false}
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=AppDesign.Dimens.SpacingMd),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick=onDownloads){Text(t("下載管理","Downloads"))}
            Spacer(Modifier.weight(1f))
            TextButton(onClick={batchMode=!batchMode;chosen=emptySet();details=null}){Text(if(batchMode)t("返回語言","Browse languages") else t("批次下載","Batch download"))}
            TextButton(onClick=onExpert){Text(t("進階","Advanced"))}
        }
        if(batchMode)ScrollableTabRow(category,edgePadding=0.dp,containerColor=androidx.compose.ui.graphics.Color.Transparent){
            listOf(t("翻譯","Translation"),t("辨識","Speech"),"OCR",t("朗讀","Voice"),t("詞典","Dictionary"),t("句法","Syntax"),t("理解","Understanding"),t("拼寫","Spelling"),t("詞形","Word forms")).forEachIndexed{i,label->Tab(category==i,{if(category!=i){category=i;details=null}},text={Text(label)})}
        }
        if(batchMode && category==0)Row(verticalAlignment=Alignment.CenterVertically){
            Text(t("翻譯配對","Translation pair"),Modifier.weight(1f),style=MaterialTheme.typography.labelMedium)
            TextButton(onClick={chooseBase=true}){Text(uiText.languageName(baseLanguage)+" ↔");Icon(Icons.Default.ExpandMore,null)}
        }
        ModelSearchField(query,{query=it},label=t("搜尋語言","Search languages"))
        if(batchMode)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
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
        if(!loaded||busy||(batchMode && (planningBatch||languageLoading)))LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
        message?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
        LazyColumn(Modifier.weight(1f).fillMaxWidth().glassPanel(),contentPadding=PaddingValues(horizontal=AppDesign.Dimens.SpacingSm,vertical=AppDesign.Dimens.SpacingXs)){
            items(shown,key={key(it)}){r->
                val id=key(r);val missing=pending(r);val active=records.any{it.modelId in r.parts && it.active}
                val group=LanguageBrowseOrder.group(r.id,favorites.codes)
                val index=shown.indexOf(r)
                if(index==0 || LanguageBrowseOrder.group(shown[index-1].id,favorites.codes)!=group)Text(
                    when(group){1->t("收藏","Favorites");2->t("常用語言","Common languages");else->t("其他語言","Other languages")},
                    Modifier.padding(vertical=8.dp),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                Row(Modifier.fillMaxWidth().heightIn(min=56.dp).then(
                    if(batchMode)Modifier.toggleable(id in chosen,enabled=id in eligible && !busy,role=Role.Checkbox,onValueChange={v->chosen=if(v)chosen+id else chosen-id})
                    else Modifier.clickable{details=if(details==id)null else id}),verticalAlignment=Alignment.CenterVertically){
                    if(batchMode)Checkbox(id in chosen,null,enabled=id in eligible && !busy,modifier=Modifier.size(48.dp))
                    Column(Modifier.weight(1f)){
                        Text(uiText.languageName(r.id),style=MaterialTheme.typography.titleSmall)
                        if(!batchMode){
                            val inventory=inventoryState.snapshot?.inventory
                            val languageModels=inventory?.registry?.models.orEmpty().filter{r.id in it.languages && it.capability!=ModelCapability.TEXT_ANALYSIS && it.runtimeAvailable}
                            val kinds=languageModels.map{it.capability}.distinct().size
                            val readyKinds=languageModels.filter{inventory?.ready(it)==true}.map{it.capability}.distinct().size
                            Text(t("$kinds 種能力 · $readyKinds 種已備妥","$kinds capabilities · $readyKinds ready"),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }else if(r.ready || active) ModelStatusLabel(if(r.ready)if(r.oneWay)t("單向已安裝","One direction installed") else t("已安裝","Installed") else t("下載中","Downloading"),selected=r.ready)
                        else Text(listOfNotNull(
                            missing.count(::included).takeIf{it>0}?.let{t("內建 ","Included ")+it},
                            missing.filterNot(::included).takeIf{it.isNotEmpty()}?.let{ids->
                                val remaining=ids.sumOf{asset->((DownloadAssets.find(asset)?.bytes?:0L)-
                                    (inventoryState.snapshot?.inventory?.assets?.get(asset)?.bytes?:0L)).coerceAtLeast(0L)}
                                "%.1f MiB".format(remaining/1048576.0)
                            },if(r.oneWay)t("單向","One direction")else null).joinToString(" · "),
                            style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LanguageFavoriteButton(r.id,favorites)
                    IconButton(onClick={details=if(details==id)null else id}){Icon(if(details==id)Icons.Default.ExpandLess else Icons.Default.ExpandMore,t("詳情","Details"))}
                }
                if(details==id)Column(Modifier.padding(start=if(batchMode)48.dp else 4.dp,end=AppDesign.Dimens.SpacingSm,bottom=AppDesign.Dimens.SpacingSm),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
                    val language=r.id
                    val planner=translationPlan
                    if(planner!=null){
                        val other=if(language==baseLanguage && !batchMode)pair.target else baseLanguage
                        if(!batchMode)Row(verticalAlignment=Alignment.CenterVertically){
                            Text(t("翻譯配對","Translation pair"),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                            TextButton(onClick={chooseBase=true}){Text(uiText.languageName(other)+" ↔");Icon(Icons.Default.ExpandMore,null)}
                        }
                        val preferences=listOf(other to language,language to other).mapNotNull{(a,b)->pair.model("TRANSLATION",a,b)?.let{(a to b) to it}}.toMap()
                        LanguageResourceSections(language,other,LanguageInventory(planner,loaded,error),"",preferences,
                            pair.model("TEXT_RECOGNITION",language).orEmpty(),
                            com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig(),
                            com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context),onDownloads,
                            onTranslation={a,b,model->TypedTranslationSettings.model(context,"TRANSLATION",a,b,model)},
                            onOcr={TypedTranslationSettings.model(context,"TEXT_RECOGNITION",language,id=it)},
                            initialSection=if(batchMode)listOf("translation","speech","image","voice","dictionary","analysis","understanding","spelling","morphology")[r.category] else null)
                    }else LinearProgressIndicator(Modifier.fillMaxWidth())

                }
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
            }
            if(loaded && (!batchMode || !languageLoading) && shown.isEmpty())item{Text(t("沒有符合條件的語言","No matching languages"),Modifier.padding(16.dp))}
        }
        if(batchMode)Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){Text(t("已選 ${selected.size} 項","Selected ${selected.size}"),style=MaterialTheme.typography.labelMedium);Text("${bytes/1048576} MiB",style=MaterialTheme.typography.titleMedium)}
            Button(enabled=!busy && !planningBatch && !languageLoading && (parts.isNotEmpty() || local.isNotEmpty()),onClick={confirmedPlan=batchPreview;acceptedBatchLicenses=emptySet();confirmationSummary=t("${selected.size} 項 · 內建 ${local.size} · ${parts.size} 個待下載檔案 · ${bytes/1048576} MiB（共用檔案只計一次） · 可用 ${free/1048576} MiB","${selected.size} selections · ${local.size} included · ${parts.size} downloads · ${bytes/1048576} MiB (shared files counted once) · ${free/1048576} MiB free");confirm=true}){Text(t("準備所選","Prepare selected"))}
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
    if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text(t("準備所選資源","Prepare resources"))},text={
        Column(Modifier.heightIn(max=320.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(confirmationSummary)
            confirmedPlan?.let{plan->
                Text(t("安裝空間：","Installation space: ")+"${(plan.batch.installationBytes+plan.included.sumOf(resourceManager::bundledBytes))/1048576} MiB")
                plan.resolved.forEach{key->
                    val label=inventoryState.snapshot?.inventory?.registry?.find(key.capability,key.id)?.label?:key.id
                    Text(label,style=MaterialTheme.typography.bodyMedium)
                }
                for(review in plan.licenses){
                    HorizontalDivider()
                    Text(review.label+" · "+review.license)
                    val licenseUri=androidx.compose.ui.platform.LocalUriHandler.current
                    TextButton(onClick={try{licenseUri.openUri(review.url)}catch(e:Exception){error=e.message}}){Text(t("查看授權","Read license"))}
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Checkbox(review.id in acceptedBatchLicenses,{yes->acceptedBatchLicenses=if(yes)acceptedBatchLicenses+review.id else acceptedBatchLicenses-review.id})
                        Text(t("接受授權條款","Accept license terms"))
                    }
                }
            }
        }
    },confirmButton={TextButton(enabled=confirmedPlan?.licenses?.all{it.id in acceptedBatchLicenses}==true,onClick={
        val plan=checkNotNull(confirmedPlan);confirm=false;enqueue(plan,acceptedBatchLicenses)}){Text(t("確認安裝","Confirm installation"))}},dismissButton={TextButton(onClick={confirm=false}){Text(t("取消","Cancel"))}})
}
