package com.sal7one.hearth.desktop.ui.screens.models

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.routing.CapabilityRouter
import com.sal7one.hearth.desktop.data.DesktopLanguageResources
import com.sal7one.hearth.desktop.ui.components.*
import com.sal7one.hearth.desktop.ui.language.*
import com.sal7one.hearth.desktop.ui.theme.*
import kotlinx.coroutines.*

private data class LanguageRow(val code:String,val ready:Boolean,val assets:Set<String>,val supported:Boolean)

/** Language-first resource management. Model details remain the alternate view of the same library. */
@Composable
internal fun LanguageResourceBrowser(resources:DesktopLanguageResources,initialBase:String,onPrepare:(List<String>)->Unit){
    val colors=HearthTheme.colors
    var batchMode by remember{mutableStateOf(false)}
    var kind by remember{mutableStateOf(ModelCapability.TRANSLATION)}
    var base by remember{mutableStateOf(initialBase.takeUnless{it=="auto"} ?: "en")}
    var query by remember{mutableStateOf("")}
    var filter by remember{mutableStateOf(0)}
    var selected by remember(kind,base){mutableStateOf(emptySet<String>())}
    var expanded by remember(kind,batchMode){mutableStateOf<String?>(null)}
    var detailKind by remember(expanded,batchMode){mutableStateOf<ModelCapability?>(if(batchMode)kind else null)}
    var rows by remember(resources,kind,base){mutableStateOf<List<LanguageRow>?>(null)}
    LaunchedEffect(resources,kind,base){
        rows=withContext(Dispatchers.Default){
            val router=CapabilityRouter(resources.inventory)
            resources.inventory.registry.languages(kind).sorted().mapNotNull{code->
                ensureActive()
                if(kind==ModelCapability.TRANSLATION){
                    if(code==base)return@mapNotNull null
                    val pairs=listOf(base to code,code to base)
                    val supported=pairs.filter{(a,b)->resources.plan.canDownload(a,b)}
                    if(supported.isEmpty())LanguageRow(code,false,emptySet(),false)
                    else LanguageRow(code,supported.size==2&&supported.all{(a,b)->resources.plan.canTranslate(a,b)},
                        resources.downloadIds(supported).toSet(),true)
                }else{
                    val options=router.candidates(kind,code){m->if(m.assets.isEmpty())Long.MAX_VALUE else resources.bytes(m.assets.toList())}
                    val choice=options.firstOrNull()
                    if(choice==null)LanguageRow(code,false,emptySet(),false)
                    else LanguageRow(code,resources.inventory.ready(choice),resources.inventory.pending(listOf(choice)),true)
                }
            }
        }
    }
    val allRows=remember(resources){resources.inventory.registry.models.filter{it.runtimeAvailable}.flatMap{it.languages}.distinct()
        .filterNot{it in setOf("auto","model","und","mul","multilingual","")}.map{LanguageRow(it,false,emptySet(),true)}}
    val visible=LanguageBrowseOrder.sorted((if(batchMode)rows.orEmpty() else allRows).filter{row->
        (query.isBlank()||row.code.contains(query,true)||languageLabel(row.code).contains(query,true)) &&
            (!batchMode || filter==0 || row.ready==(filter==1))
    },DesktopLanguageFavorites.codes,{it.code},{languageLabel(it.code)})
    val eligible=visible.filter{it.assets.isNotEmpty()}.map{it.code}.toSet()
    val picked=rows.orEmpty().filter{it.code in selected}
    var planned by remember(resources,kind,base,selected,rows){mutableStateOf<List<String>?>(null)}
    LaunchedEffect(resources,kind,base,selected,rows){
        planned=withContext(Dispatchers.Default){
            if(kind==ModelCapability.TRANSLATION)
                resources.downloadIds(picked.flatMap{listOf(base to it.code,it.code to base)})
            else picked.flatMap{it.assets}.distinct()
        }
    }
    var confirmation by remember{mutableStateOf<List<String>?>(null)}
    HearthCard(Modifier.fillMaxWidth(),padding=16.dp){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("Languages",Modifier.weight(1f),style=HearthType.h3,color=colors.text)
            HearthButton(if(batchMode)"Browse languages" else "Batch download",{batchMode=!batchMode;selected=emptySet()},tone=ButtonTone.Secondary,size=ButtonSize.Small)
        }
        if(batchMode)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
            listOf(ModelCapability.TRANSLATION to "Translation",ModelCapability.SPEECH_RECOGNITION to "Speech",
                ModelCapability.TEXT_RECOGNITION to "Images",ModelCapability.SPEECH_OUTPUT to "Voice").forEach{(capability,label)->
                HearthButton(label,{kind=capability},tone=if(kind==capability)ButtonTone.Primary else ButtonTone.Secondary,size=ButtonSize.Small)
            }
            Spacer(Modifier.weight(1f))
            if(kind==ModelCapability.TRANSLATION)LanguagePicker("Pair with",base,
                resources.languages.map{LanguageOption(it,languageLabel(it))}.sortedBy{it.label},{base=it})
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(query,{query=it},singleLine=true,label={Text("Search languages")},modifier=Modifier.weight(1f))
            if(batchMode)listOf("All","Installed","Missing").forEachIndexed{i,label->HearthButton(label,{filter=i},
                size=ButtonSize.Small,tone=if(i==filter)ButtonTone.Primary else ButtonTone.Ghost)}
        }
        if(batchMode)Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            HearthButton("Select all",{selected=selected+eligible},tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=eligible.isNotEmpty())
            HearthButton("Invert",{selected=(selected-eligible)+(eligible-selected)},tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=eligible.isNotEmpty())
            HearthButton("Clear",{selected=emptySet()},tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=selected.isNotEmpty())
        }
        if(batchMode && rows==null)LinearProgressIndicator(Modifier.fillMaxWidth())
        visible.forEachIndexed{index,row->
            val group=LanguageBrowseOrder.group(row.code,DesktopLanguageFavorites.codes)
            if(index==0 || LanguageBrowseOrder.group(visible[index-1].code,DesktopLanguageFavorites.codes)!=group)
                Text(when(group){1->"Favorites";2->"Widely spoken";else->"Other languages"},style=HearthType.small,color=colors.muted)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                if(batchMode)Checkbox(row.code in selected,{checked->selected=if(checked)selected+row.code else selected-row.code},enabled=row.code in eligible)
                Text(languageLabel(row.code),modifier=Modifier.weight(1f),style=HearthType.body,color=colors.text)
                if(!batchMode){
                    val compatible=resources.inventory.registry.models.filter{it.runtimeAvailable && row.code in it.languages}
                    Text("${compatible.map{it.capability}.distinct().size} capabilities",style=HearthType.small,color=colors.muted)
                }else Text(when{row.ready->"Installed";!row.supported->"Unavailable";row.assets.isEmpty()->"Preparing / import required";else->"${(resources.bytes(row.assets.toList())+1048575)/1048576} MiB"},style=HearthType.small,color=if(row.ready)colors.ok else colors.muted)
                DesktopLanguageStar(row.code)
                TextButton(onClick={expanded=if(expanded==row.code)null else row.code}){Text(if(expanded==row.code)"−" else "+")}
            }
            if(expanded==row.code){
                Column(Modifier.fillMaxWidth().padding(start=if(batchMode)40.dp else 12.dp,bottom=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    val sections=listOf(ModelCapability.TRANSLATION to "Translation",ModelCapability.SPEECH_RECOGNITION to "Speech recognition",
                        ModelCapability.TEXT_RECOGNITION to "Image recognition",ModelCapability.SPEECH_OUTPUT to "Read-aloud voice")
                    for((section,label) in sections){
                        TextButton(onClick={detailKind=if(detailKind==section)null else section},modifier=Modifier.fillMaxWidth()){
                            Text(label,Modifier.weight(1f));Text(if(detailKind==section)"−" else "+")
                        }
                        if(detailKind!=section)continue
                        if(section==ModelCapability.TRANSLATION)Row(verticalAlignment=Alignment.CenterVertically){
                            Text("Pair with",Modifier.weight(1f),style=HearthType.small,color=colors.muted)
                            LanguagePicker("Pair with",base,resources.languages.map{LanguageOption(it,languageLabel(it))},{base=it})
                        }
                        val options=CapabilityRouter(resources.inventory).candidates(section,row.code).filter{model->
                            section!=ModelCapability.TRANSLATION || model.translation?.let{base in it.outputs(row.code) || row.code in it.outputs(base)}==true
                        }
                        if(section==ModelCapability.TRANSLATION && row.code!=base){
                            var required by remember(resources,base,row.code){mutableStateOf<List<String>?>(null)}
                            LaunchedEffect(resources,base,row.code){required=withContext(Dispatchers.Default){resources.downloadIds(listOf(base to row.code,row.code to base))}}
                            required?.takeIf{it.isNotEmpty()}?.let{ids->HearthButton("Prepare automatic route",{confirmation=ids},tone=ButtonTone.Secondary,size=ButtonSize.Small)}
                        }
                        if(options.isEmpty())Text(if(section==ModelCapability.TRANSLATION)"No direct model; automatic routing may use intermediate languages" else "No compatible model",style=HearthType.small,color=colors.muted)
                        options.forEach{model->
                            val ready=resources.inventory.ready(model)
                            val missing=resources.inventory.pending(listOf(model)).toList()
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                Text(model.label,Modifier.weight(1f),style=HearthType.small,color=colors.text)
                                if(ready)Text("Installed",style=HearthType.small,color=colors.ok)
                                else HearthButton(if(missing.isEmpty())"Import required" else "Download · ${(resources.bytes(missing)+1048575)/1048576} MiB",{confirmation=missing},enabled=missing.isNotEmpty(),size=ButtonSize.Small,tone=ButtonTone.Secondary)
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color=colors.border)
        }
        Spacer(Modifier.height(12.dp))
        val plan=planned
        if(batchMode)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("${picked.size} selected · ${(resources.bytes(plan.orEmpty())+1048575)/1048576} MiB",modifier=Modifier.weight(1f),style=HearthType.small,color=colors.text)
            HearthButton("Download selected",{confirmation=plan?.toList()},enabled=!plan.isNullOrEmpty())
        }
    }
    confirmation?.let{ids->AlertDialog(onDismissRequest={confirmation=null},title={Text("Prepare selected languages")},
        text={Text("${ids.size} model packages · ${(resources.bytes(ids)+1048575)/1048576} MiB. Shared packages are counted once.")},
        confirmButton={TextButton(onClick={confirmation=null;onPrepare(ids);selected=emptySet()}){Text("Download")}},
        dismissButton={TextButton(onClick={confirmation=null}){Text("Cancel")}})}
}
