package com.sal7one.transiber.ui.resources

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.ui.theme.AppDesign
import androidx.compose.foundation.clickable
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.registry.LanguageResourceCatalog
import com.sal7one.hearth.core.resources.*
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.transiber.platform.android.resources.formats.ResourceLicenseReview
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.transiber.platform.android.localization.languageName
import kotlinx.coroutines.*

private val installableCapabilities=listOf(
    ModelCapability.TRANSLATION,ModelCapability.DICTIONARY,ModelCapability.SPELLING,ModelCapability.MORPHOLOGY,
    ModelCapability.SYNTAX,ModelCapability.LANGUAGE_UNDERSTANDING,ModelCapability.SPEECH_RECOGNITION,
    ModelCapability.TEXT_RECOGNITION,ModelCapability.SPEECH_OUTPUT
)

/** The global resource library and contextual language disclosures use exactly this preparation sheet. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LanguageBundlePreparation(language:String,reference:String,preferences:Map<Pair<String,String>,String>,
    onDismiss:()->Unit,onDownloads:()->Unit,initialCapabilities:Set<ModelCapability> = emptySet(),stayInWorkspace:Boolean=false){
    val context=LocalContext.current
    val uriHandler=LocalUriHandler.current
    val manager=remember(context){ResourceManager.get(context)}
    val state by manager.state.collectAsState()
    val uiText=rememberUiText()
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    fun label(cap:ModelCapability)=when(cap){
        ModelCapability.TRANSLATION->t("翻譯","Translation")
        ModelCapability.DICTIONARY->t("詞典／音標","Dictionary / IPA")
        ModelCapability.SPELLING->t("拼寫","Spelling")
        ModelCapability.MORPHOLOGY->t("詞形","Word forms")
        ModelCapability.SYNTAX->t("句法","Grammar / syntax")
        ModelCapability.LANGUAGE_UNDERSTANDING->t("AI 深入理解","AI explanation")
        ModelCapability.SPEECH_RECOGNITION->t("語音辨識","Speech recognition")
        ModelCapability.TEXT_RECOGNITION->t("圖片辨識","Image recognition")
        ModelCapability.SPEECH_OUTPUT->t("朗讀","Read aloud")
        else->cap.name
    }
    fun gloss(id:String):String? = LanguageResourceCatalog.find(id)?.takeUnless{it.morphology || it.glossLanguage=="und"}
        ?.let{uiText.languageName(it.glossLanguage)+t("釋義"," definitions")}
    fun statusText(row:CapabilityPreparation):String=when(row.status){
        PreparationStatus.READY->t("已備妥","Ready")
        PreparationStatus.NEEDS_RESOURCES->t("待安裝","Needs resources")
        PreparationStatus.UNAVAILABLE->t("不支援或無相容資源","Unavailable")
    }
    fun bytes(value:Long)=java.lang.String.format(java.util.Locale.ROOT,"%.1f MiB",value/1048576.0)
    val snapshot=state.snapshot
    val free=remember(snapshot){com.sal7one.transiber.platform.android.resources.downloads.DownloadStorage.available(context)}
    var selected by remember(language,reference){mutableStateOf(initialCapabilities.intersect(installableCapabilities.toSet()))}
    var chosenModels by remember(language,reference){mutableStateOf(emptyMap<ModelCapability,Set<String>>())}
    var choosing by remember(language,reference){mutableStateOf<ModelCapability?>(null)}
    var preview by remember(language,reference){mutableStateOf<LanguagePreparationPlan?>(null)}
    var approved by remember(language,reference){mutableStateOf<LanguagePreparationPlan?>(null)}
    var licenses by remember(language,reference){mutableStateOf(emptyList<ResourceLicenseReview>())}
    var reviewed by remember(language,reference){mutableStateOf(emptySet<String>())}
    var details by remember(language,reference){mutableStateOf(false)}
    var progress by remember(language,reference){mutableStateOf<String?>(null)}
    var planning by remember(language,reference){mutableStateOf(true)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf<String?>(null)}
    var importStatus by remember(language){mutableStateOf<String?>(null)}
    val importPinned=rememberPinnedArchiveImport(manager,{busy=it},{importStatus=it})
    fun request(caps:Set<ModelCapability>,explicit:Boolean=true)=LanguagePreparationRequest(language,reference,caps,
        selectedModels=if(explicit)chosenModels.filterKeys{it in caps} else emptyMap(),translationPreferences=preferences)
    LaunchedEffect(snapshot,language,reference,preferences){
        if(snapshot!=null){
            try{preview=withContext(Dispatchers.Default){manager.prepareLanguage(request(installableCapabilities.toSet(),false),snapshot)}}
            catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:e.toString()}
        }
    }
    LaunchedEffect(snapshot,selected,chosenModels,language,reference,preferences){
        planning=true;approved=null
        if(snapshot!=null){
            try{
                val plan=withContext(Dispatchers.Default){manager.prepareLanguage(request(selected),snapshot)}
                val required=withContext(Dispatchers.IO){manager.languageLicenseReviews(plan)}
                licenses=required;reviewed=reviewed.intersect(required.map{it.id}.toSet())
                approved=plan
            }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:e.toString()}
            finally{planning=false}
        }
    }
    val available=preview?.choices.orEmpty().filter{it.status!=PreparationStatus.UNAVAILABLE}.map{it.capability}.toSet()
    val plan=approved?.takeIf{it.request==request(selected)}
    val included=plan?.let(manager::bundledIds).orEmpty()
    val remote=plan?.batch?.transfers?.isNotEmpty()==true
    val pending=remote || included.isNotEmpty()
    val storage=(plan?.batch?.installationBytes?:0L)+included.sumOf(manager::bundledBytes)
    val selectedModels=plan?.models.orEmpty().mapNotNull{snapshot?.inventory?.registry?.find(it.capability,it.id)}.distinctBy{it.id}
    val queue=snapshot?.downloads.orEmpty().filter{it.modelId in plan?.missingAssets.orEmpty()}
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text(uiText.languageName(language)+" · "+t("準備語言","Prepare language"))},
        text={
            Column(Modifier.fillMaxWidth().heightIn(max=540.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
                    TextButton(enabled=!busy && available.isNotEmpty(),onClick={
                        selected=available.intersect(setOf(ModelCapability.DICTIONARY,ModelCapability.MORPHOLOGY,ModelCapability.SPELLING,ModelCapability.SYNTAX))
                    }){Text(t("查詞與分析","Study tools"))}
                    TextButton(enabled=!busy && available.isNotEmpty(),onClick={selected=available.intersect(setOf(ModelCapability.TRANSLATION,ModelCapability.DICTIONARY))}){Text(t("基本組合","Basic"))}
                    TextButton(enabled=!busy && available.isNotEmpty(),onClick={selected=available}){Text(t("全選","All"))}
                    TextButton(enabled=!busy && selected.isNotEmpty(),onClick={selected=emptySet();chosenModels=emptyMap();choosing=null}){Text(t("清空","Clear"))}
                }
                if(preview==null && error==null && state.error==null)LinearProgressIndicator(Modifier.fillMaxWidth())
                for(cap in installableCapabilities){
                    val rows=(if(cap in selected && plan!=null)plan else preview)?.choices.orEmpty().filter{it.capability==cap}
                    val enabled=(cap in available || cap in selected) && !busy
                    val options=remember(snapshot?.inventory,cap,language,reference){
                        if(cap==ModelCapability.TRANSLATION)emptyList() else snapshot?.inventory?.let{inventory->
                            com.sal7one.hearth.core.routing.CapabilityRouter(inventory).candidates(cap,language).filter{
                                it.runtimeAvailable && (cap!=ModelCapability.LANGUAGE_UNDERSTANDING || reference in it.languages)
                            }.distinctBy{it.id}
                        }.orEmpty()
                    }
                    val selectable=options.filter{it.assets.isNotEmpty() || manager.bundledLanguageFile(it.id)!=null || snapshot?.inventory?.ready(it)==true}
                    val imports=options.filterNot{it in selectable}.mapNotNull{com.sal7one.hearth.core.registry.LanguageResourceCatalog.find(it.id)}
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Row(Modifier.weight(1f).heightIn(min=52.dp).toggleable(cap in selected,enabled=enabled,role=Role.Checkbox,
                            onValueChange={checked->selected=if(checked)selected+cap else selected-cap;if(!checked && choosing==cap)choosing=null}),
                            verticalAlignment=Alignment.CenterVertically){
                            Checkbox(cap in selected,null,enabled=enabled,modifier=Modifier.size(40.dp))
                            Column(Modifier.weight(1f)){
                                Text(label(cap),style=MaterialTheme.typography.titleSmall)
                                for(row in rows){
                                    val direction=row.direction?.let{uiText.languageName(it.first)+" → "+uiText.languageName(it.second)+" · "}.orEmpty()
                                    val hasIncluded=row.models.any{manager.bundledLanguageFile(it.id)!=null}
                                    val status=when{
                                        row.status==PreparationStatus.READY->t("已安裝","Ready")
                                        row.status==PreparationStatus.NEEDS_RESOURCES && hasIncluded && row.missingAssets.isEmpty()->t("內建 · 免下載","Included · offline")
                                        row.status==PreparationStatus.NEEDS_RESOURCES->t("待下載","Download needed")
                                        imports.isNotEmpty()->t("可匯入檔案","File import")
                                        else->statusText(row)
                                    }
                                    val meanings=if(cap==ModelCapability.DICTIONARY)row.models.mapIndexedNotNull{index,id->
                                        if(index>0 && cap !in chosenModels)t("補充讀音","Extra pronunciations") else gloss(id.id)
                                    }.distinct() else if(cap==ModelCapability.LANGUAGE_UNDERSTANDING)
                                        row.models.mapNotNull{snapshot?.inventory?.registry?.find(it.capability,it.id)?.label}.distinct()
                                    else emptyList()
                                    Text(direction+(meanings+status).joinToString(" · "),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        if((cap in selected && selectable.size>1) || imports.isNotEmpty())
                            TextButton(enabled=!busy,onClick={choosing=if(choosing==cap)null else cap}){
                                Text(if(choosing==cap)t("收合","Less") else if(cap !in selected)t("匯入","Import") else t("選擇","Choose"))
                            }
                    }
                    if(choosing==cap){
                        if(cap in selected && selectable.isNotEmpty()){
                            TextButton(enabled=!busy,onClick={chosenModels=chosenModels-cap}){Text(t("自動選擇","Automatic"))}
                            for(option in selectable){
                                val checked=option.id in (chosenModels[cap]?:rows.flatMap{it.models}.map{it.id}.toSet())
                                Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(checked,enabled=!busy,role=Role.Checkbox,onValueChange={yes->
                                    val previous=chosenModels[cap]?:rows.flatMap{it.models}.map{it.id}.toSet()
                                    val next=if(yes)previous+option.id else previous-option.id
                                    chosenModels=if(next.isEmpty())chosenModels-cap else chosenModels+(cap to next)
                                }),verticalAlignment=Alignment.CenterVertically){
                                    Checkbox(checked,null,enabled=!busy,modifier=Modifier.size(40.dp))
                                    Column(Modifier.weight(1f)){
                                        val title=if(cap==ModelCapability.DICTIONARY)gloss(option.id)?.let{meaning->
                                            LanguageResourceCatalog.find(option.id)?.let{meaning+" · "+it.entries+t(" 筆"," entries")}
                                        } else null
                                        Text(title?:option.label,style=MaterialTheme.typography.bodyMedium)
                                        val status=when{
                                            snapshot?.inventory?.ready(option)==true->t("已安裝","Ready")
                                            manager.bundledLanguageFile(option.id)!=null->t("內建","Included")
                                            else->option.provenance.pins.sumOf{it.bytes}.takeIf{it>0}?.let(::bytes)?:t("下載","Download")
                                        }
                                        Text(listOfNotNull(status,option.provenance.revision?.take(16)).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        for(pack in imports)TextButton(enabled=!busy,onClick={importPinned(pack.id)}){Text(t("匯入 ","Import ")+pack.filename)}
                    }
                }
                importStatus?.let{Text(it,style=MaterialTheme.typography.bodyMedium)}
                HorizontalDivider()
                if(planning || busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                progress?.let{Text(it,style=MaterialTheme.typography.labelLarge)}
                if(plan!=null && selected.isNotEmpty()){
                    if(pending){
                        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).clickable{details=!details},verticalAlignment=Alignment.CenterVertically){
                            Column(Modifier.weight(1f)){
                                Text(t("下載 ","Download ")+bytes(plan.batch.remainingBytes),style=MaterialTheme.typography.titleSmall)
                                Text(t("安裝 ","Storage ")+bytes(storage)+" · "+t("內建 ","Included ")+included.size+" · "+t("可用 ","Free ")+bytes(free),style=MaterialTheme.typography.bodySmall)
                            }
                            Text(if(details)t("收合","Less") else t("資源詳情","Details"),color=MaterialTheme.colorScheme.primary)
                        }
                        if(details)for(model in selectedModels){
                            Text(model.label,style=MaterialTheme.typography.titleSmall)
                            Text(listOfNotNull(model.provenance.revision,model.provenance.license,model.provenance.source).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                        }
                    }else if(plan.choices.all{it.status==PreparationStatus.READY})
                        Text(t("已可使用","Ready to use"),style=MaterialTheme.typography.titleSmall)
                    if(queue.any{it.active}){
                        val active=queue.filter{it.active}.distinctBy{it.modelId}
                        val total=active.sumOf{it.total}
                        if(total>0 && active.all{it.total>0}){
                            val done=active.sumOf{it.bytes}
                            LinearProgressIndicator(progress={(done.toFloat()/total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                            Text(bytes(done)+" / "+bytes(total),style=MaterialTheme.typography.labelSmall)
                        }else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if(queue.any{it.active || it.failed || it.paused})TextButton(enabled=!busy,onClick={onDismiss();onDownloads()}){Text(t("查看下載","View downloads"))}
                    queue.firstOrNull{it.failed || it.paused}?.error?.takeIf{it.isNotBlank()}?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
                    for(review in licenses){
                        HorizontalDivider()
                        Text(review.label,style=MaterialTheme.typography.titleSmall)
                        Text(review.license,style=MaterialTheme.typography.bodySmall)
                        TextButton(onClick={try{uriHandler.openUri(review.url)}catch(e:Exception){error=e.message}}){Text(t("查看完整授權條件","Read license terms"))}
                        Row(Modifier.fillMaxWidth().toggleable(review.id in reviewed,enabled=!busy,role=Role.Checkbox,
                            onValueChange={checked->reviewed=if(checked)reviewed+review.id else reviewed-review.id}),verticalAlignment=Alignment.CenterVertically){
                            Checkbox(review.id in reviewed,null,enabled=!busy)
                            Text(t("我已閱讀並接受授權條件","I have reviewed and accept the license terms"))
                        }
                    }
                }
                (error?:state.error)?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            }
        },confirmButton={
            if(pending)Button(enabled=!busy && !planning && plan!=null && licenses.all{it.id in reviewed},onClick={
                val acceptedPlan=checkNotNull(plan);val acceptedLicenses=reviewed.toSet()
                busy=true;error=null;progress=t("正在準備…","Preparing…")
                scope.launch{
                    try{
                        manager.installLanguage(acceptedPlan,acceptedLicenses)
                        progress=null
                        onDismiss()
                        if(remote && !stayInWorkspace)onDownloads()
                    }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:e.toString()}
                    finally{busy=false;progress=null}
                }
            }){Text(if(remote)t("下載並安裝 ","Download ")+bytes(checkNotNull(plan).batch.remainingBytes) else t("安裝內建資源","Install included"))}
        },dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text(if(!pending)t("完成","Done") else t("取消","Cancel"))}})
}
