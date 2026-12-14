package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.routing.CapabilityRouter
import com.sal7one.hearth.core.resources.LanguagePreparationRequest
import com.sal7one.hearth.core.resources.LanguagePreparationPlan
import com.sal7one.hearth.core.resources.PreparationStatus
import com.sal7one.hearth.desktop.data.DesktopLanguageResources
import com.sal7one.hearth.desktop.ui.components.*
import com.sal7one.hearth.desktop.ui.language.languageLabel
import com.sal7one.hearth.desktop.ui.theme.HearthType
import com.sal7one.hearth.desktop.ui.theme.HearthTheme
import kotlinx.coroutines.*

/** The panel's language owns the model selection. This is not a second pipeline editor. */
@Composable
internal fun WorkspaceLanguageResources(language:String,other:String,resources:DesktopLanguageResources,
    initialCapability:ModelCapability,onChoose:(ModelCapability,ModelDescriptor)->Unit,
    onPrepare:(List<String>)->Unit,onClose:()->Unit,onAdvanced:()->Unit,
    selected:(ModelCapability)->String?,onAcceptSyntax:(String)->Unit={},onImportResource:(ModelDescriptor)->Unit={},onRemoveResource:(String)->Unit={},preferences:Map<Pair<String,String>,String> = emptyMap(),onAutomatic:()->Unit={},onPrepareBundle:((LanguagePreparationPlan,Set<String>)->Unit)?=null,
    acceptedSyntax:Set<String> = emptySet(),initialBundle:Boolean=false ){
    var capability by remember(language,initialCapability){mutableStateOf(initialCapability)}
    var needed by remember(resources,language,other,preferences){mutableStateOf<List<String>?>(null)}
    LaunchedEffect(resources,language,other,preferences){needed=withContext(Dispatchers.Default){resources.downloadIds(listOf(language to other,other to language),preferences)}}
    val router=remember(resources){CapabilityRouter(resources.inventory)}
    val bundleCapabilities=listOf(ModelCapability.TRANSLATION to "Translation",ModelCapability.DICTIONARY to "Dictionary / IPA",
        ModelCapability.SPELLING to "Spelling",ModelCapability.MORPHOLOGY to "Word forms",ModelCapability.SYNTAX to "Syntax",
        ModelCapability.LANGUAGE_UNDERSTANDING to "AI explanation",ModelCapability.SPEECH_RECOGNITION to "Speech",
        ModelCapability.TEXT_RECOGNITION to "Images",ModelCapability.SPEECH_OUTPUT to "Voice")
    var bundle by remember(language,other,initialBundle){mutableStateOf(initialBundle)}
    var selectedCaps by remember(language,other,initialCapability){mutableStateOf(
        if(initialCapability==ModelCapability.TEXT_ANALYSIS)setOf(ModelCapability.DICTIONARY,ModelCapability.SYNTAX) else setOf(initialCapability))}
    var bundlePreview by remember(resources,language,other,preferences){mutableStateOf<LanguagePreparationPlan?>(null)}
    var bundlePlan by remember(resources,language,other,preferences,selectedCaps){mutableStateOf<LanguagePreparationPlan?>(null)}
    var reviewed by remember(language,other){mutableStateOf(emptySet<String>())}
    var bundleIssue by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(bundle,resources,language,other,preferences){
        if(bundle)try{bundlePreview=withContext(Dispatchers.Default){
            resources.prepareLanguage(LanguagePreparationRequest(language,other,bundleCapabilities.map{it.first}.toSet(),translationPreferences=preferences))
        }}catch(e:CancellationException){throw e}catch(e:Exception){bundleIssue=e.message?:e.toString()}
    }
    LaunchedEffect(bundle,resources,language,other,preferences,selectedCaps){
        bundlePlan=null
        if(bundle)try{bundlePlan=withContext(Dispatchers.Default){
            resources.prepareLanguage(LanguagePreparationRequest(language,other,selectedCaps,translationPreferences=preferences))
        }}catch(e:CancellationException){throw e}catch(e:Exception){bundleIssue=e.message?:e.toString()}
    }
    val colors=HearthTheme.colors
    var review by remember{mutableStateOf<ModelDescriptor?>(null)}
    var reviewAction by remember{mutableStateOf("download")}
    var removing by remember{mutableStateOf<ModelDescriptor?>(null)}
    val uri=androidx.compose.ui.platform.LocalUriHandler.current
    var issue by remember{mutableStateOf<String?>(null)}
    DialogWindow(onCloseRequest=onClose,title=languageLabel(language),state=rememberDialogState(width=650.dp,height=620.dp)){
        Surface(Modifier.fillMaxSize(),color=colors.bg){
            Column(Modifier.fillMaxSize().padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(languageLabel(language),style=HearthType.h1,color=colors.text)
                if(onPrepareBundle!=null)HearthButton(if(bundle)"Manage resources" else "Prepare language",
                    {bundle=!bundle},tone=ButtonTone.Secondary,size=ButtonSize.Small)
                if(!bundle){
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf(ModelCapability.TRANSLATION to "Translation",ModelCapability.SPEECH_RECOGNITION to "Speech",
                        ModelCapability.TEXT_RECOGNITION to "Images",ModelCapability.SPEECH_OUTPUT to "Voice").forEach{(kind,label)->
                        HearthButton(label,{capability=kind},size=ButtonSize.Small,
                            tone=if(kind==capability)ButtonTone.Primary else ButtonTone.Secondary)
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf(ModelCapability.DICTIONARY to "Dictionary / IPA",ModelCapability.SPELLING to "Spelling",ModelCapability.MORPHOLOGY to "Word forms",ModelCapability.SYNTAX to "Syntax",ModelCapability.LANGUAGE_UNDERSTANDING to "AI explanation").forEach{(kind,label)->
                        HearthButton(label,{capability=kind},size=ButtonSize.Small,
                            tone=if(kind==capability)ButtonTone.Primary else ButtonTone.Secondary)
                    }
                }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                    if(bundle){
                        Text("Choose language tools",style=HearthType.small,color=colors.muted)
                        val preview=bundlePreview
                        if(preview==null)LinearProgressIndicator()
                        for((cap,label) in bundleCapabilities){
                            val rows=preview?.choices.orEmpty().filter{it.capability==cap}
                            val available=rows.any{it.status!=PreparationStatus.UNAVAILABLE}
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Checkbox(checked=cap in selectedCaps,enabled=available || cap in selectedCaps,onCheckedChange={checked->
                                    selectedCaps=if(checked)selectedCaps+cap else selectedCaps-cap
                                })
                                Column(Modifier.weight(1f)){
                                    Text(label,style=HearthType.rowTitle,color=colors.text)
                                    for(row in rows)Text((row.direction?.let{(from,to)->"$from → $to · "}.orEmpty())+
                                        when(row.status){PreparationStatus.READY->"Ready";PreparationStatus.NEEDS_RESOURCES->"Needs resources";PreparationStatus.UNAVAILABLE->"Unavailable"},
                                        style=HearthType.small,color=colors.muted)
                                }
                            }
                        }
                        val plan=bundlePlan
                        if(plan==null)LinearProgressIndicator()
                        else{
                            HorizontalDivider()
                            Text("Download: ${(plan.batch.remainingBytes+1048575)/1048576} MiB · Install: ${(plan.batch.installationBytes+1048575)/1048576} MiB",style=HearthType.body,color=colors.text)
                            Text("${plan.missingAssets.size} unique files",style=HearthType.small,color=colors.muted)
                            for(identity in plan.models.distinctBy{it.id}){
                                resources.inventory.registry.find(identity.capability,identity.id)?.let{model->
                                    Text(model.label,style=HearthType.rowTitle,color=colors.text)
                                    Text(listOfNotNull(model.provenance.source,model.provenance.license).joinToString(" · "),style=HearthType.small,color=colors.muted)
                                }
                            }
                            val reviews=plan.licenseResources.mapNotNull{SyntaxResourceCatalog.find(it.id)}.distinctBy{it.id}.filter{it.id !in acceptedSyntax}
                            for(pack in reviews){
                                Text(pack.license+" · "+pack.licenseUrl,style=HearthType.small,color=colors.text)
                                TextButton(onClick={try{uri.openUri(pack.licenseUrl)}catch(e:Exception){bundleIssue=e.message}}){Text("Read full license")}
                                Row(verticalAlignment=Alignment.CenterVertically){
                                    Checkbox(pack.id in reviewed,{checked->reviewed=if(checked)reviewed+pack.id else reviewed-pack.id})
                                    Text("Accept license and treebank conditions",style=HearthType.small,color=colors.text)
                                }
                            }
                            HearthButton("Download and install",{
                                onPrepareBundle?.invoke(plan,reviews.map{it.id}.toSet());onClose()
                            },enabled=onPrepareBundle!=null && plan.batch.transfers.isNotEmpty() && reviews.all{it.id in reviewed})
                        }
                        bundleIssue?.let{Text(it,color=colors.warn)}
                    }else{
                    if(capability==ModelCapability.TRANSLATION){
                        Text("${languageLabel(language)} ↔ ${languageLabel(other)}",style=HearthType.h3,color=colors.text)
                        HearthButton("Automatic routing",onAutomatic,tone=ButtonTone.Ghost,size=ButtonSize.Small)
                        val ids=needed
                        if(ids==null)LinearProgressIndicator()
                        else if(ids.isNotEmpty())HearthButton("Prepare both languages · ${(resources.bytes(ids)+1048575)/1048576} MiB",{onPrepare(ids)})
                        else if(resources.plan.canTranslate(language,other,preferences[language to other])&&resources.plan.canTranslate(other,language,preferences[other to language]) || language==other)
                            Text("Ready",color=colors.ok)
                        listOf(language to other,other to language).distinct().filter{(a,b)->a!=b&&!resources.plan.canDownload(a,b,preferences[a to b])}.forEach{(a,b)->
                            Text("Unavailable: ${languageLabel(a)} → ${languageLabel(b)}",color=colors.warn)
                        }
                    }
                    val routed=router.candidates(capability,language,selected(capability)){model->
                        if(model.assets.isEmpty())0L else resources.bytes(model.assets.toList())
                    }
                    val extra=resources.inventory.registry.supporting(capability,language).filter{
                        !it.runtimeAvailable && capability in setOf(ModelCapability.TEXT_ANALYSIS,ModelCapability.DICTIONARY,ModelCapability.SPELLING,ModelCapability.MORPHOLOGY,ModelCapability.SYNTAX,ModelCapability.LANGUAGE_UNDERSTANDING)
                    }
                    val options=(routed+extra).distinctBy{it.id}.filter{when(capability){
                        ModelCapability.TRANSLATION->it.translation?.let{route->other in route.outputs(language)||language in route.outputs(other)}==true
                        ModelCapability.TEXT_ANALYSIS->it.adapter!="sqlite-lexicon"
                        ModelCapability.LANGUAGE_UNDERSTANDING->other in it.languages
                        else->true
                    }}
                    if(options.isEmpty())Text("No compatible model for this language",color=colors.muted)
                    options.forEach{model->
                        var details by remember(model.id){mutableStateOf(false)}
                        val autoResource=capability in setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING,ModelCapability.MORPHOLOGY,ModelCapability.SYNTAX,ModelCapability.TEXT_ANALYSIS,ModelCapability.LANGUAGE_UNDERSTANDING)
                        val installed=resources.inventory.ready(model)
                        val missing=resources.inventory.pending(listOf(model)).toList()
                        val active=model.assets.any{resources.inventory.assets[it]?.active==true}
                        HearthCard(Modifier.fillMaxWidth(),padding=12.dp){
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){
                                    Text(model.label,style=HearthType.rowTitle,color=colors.text)
                                    if(autoResource)TextButton(onClick={details=!details}){Text(if(details)"Hide details" else "Source and file details")}
                                    if(details && capability in setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING,ModelCapability.MORPHOLOGY,ModelCapability.SYNTAX,ModelCapability.TEXT_ANALYSIS,ModelCapability.LANGUAGE_UNDERSTANDING))
                                        Text(listOfNotNull(model.provenance.source,model.provenance.revision,model.provenance.license).joinToString(" · "),style=HearthType.small,color=colors.muted)
                                    if(details && autoResource){
                                        com.sal7one.hearth.core.registry.LanguageResourceCatalog.find(model.id)?.let{pack->
                                            Text(pack.filename+" · "+((pack.bytes+1048575)/1048576)+" MiB archive · "+
                                                ((pack.installedBytes+1048575)/1048576)+" MiB installed",style=HearthType.small,color=colors.muted)
                                            if(!pack.downloadable)Text("SHA-256: "+pack.sha256,style=HearthType.small,color=colors.muted)
                                        }
                                        val pins=model.provenance.pins
                                        if(pins.isNotEmpty())Text("SHA-256: "+pins.first().sha256,style=HearthType.small,color=colors.muted)
                                    }
                                    Text(when{installed && !model.runtimeAvailable->"Installed · runtime unavailable";installed->"Installed";!model.runtimeAvailable->"Runtime unavailable";active->"Preparing";missing.isNotEmpty()->"${(resources.bytes(missing)+1048575)/1048576} MiB";else->"Import required"},style=HearthType.small,color=colors.muted)
                                }
                                if((installed && !autoResource) || (!installed && missing.isNotEmpty()))HearthButton(if(installed)if(autoResource)"Installed" else if(selected(capability)==model.id)"Selected" else "Use" else if(active)"Preparing" else "Download",{
                                    if(installed)onChoose(capability,model) else {if(model.adapter=="udpipe-1.4"){reviewAction="download";review=model} else {if(!autoResource)onChoose(capability,model);onPrepare(missing)}}
                                },tone=ButtonTone.Secondary,size=ButtonSize.Small,
                                    enabled=model.runtimeAvailable && if(installed)!autoResource && selected(capability)!=model.id else missing.isNotEmpty())
                            }
                            if(autoResource && !active){
                                if(installed)HearthButton("Remove resource",{removing=model},tone=ButtonTone.Ghost,size=ButtonSize.Small)
                                else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    HearthButton("Import pinned file",{
                                        if(model.adapter=="udpipe-1.4"){reviewAction="import";review=model}
                                        else onImportResource(model)
                                    },tone=ButtonTone.Ghost,size=ButtonSize.Small)
                                    val pin=model.provenance.pins.singleOrNull()
                                    if(pin!=null)HearthButton("Publisher download",{
                                        if(model.adapter=="udpipe-1.4"){reviewAction="browser";review=model}
                                        else try{uri.openUri(pin.source)}catch(e:Exception){issue=e.message?:e.toString()}
                                    },tone=ButtonTone.Ghost,size=ButtonSize.Small)
                                }
                            }
                        }
                    }
                    if(capability==ModelCapability.SPEECH_OUTPUT)HearthButton("System voice settings",onAdvanced,tone=ButtonTone.Ghost)
                    }
                }
                issue?.let{Text(it,color=colors.warn)}
                removing?.let{model->
                    AlertDialog(onDismissRequest={removing=null},title={Text("Remove resource?")},
                        text={Text("Remove Hearth-managed files and forget imported copies. Original external files are kept.")},
                        confirmButton={TextButton(onClick={removing=null;onRemoveResource(model.id)}){Text("Remove")}},
                        dismissButton={TextButton(onClick={removing=null}){Text("Cancel")}})
                }
                review?.let{model->
                    val pack=checkNotNull(SyntaxResourceCatalog.find(model.id))
                    AlertDialog(onDismissRequest={review=null},
                        title={Text("Review UDPipe model license")},
                        text={Text(pack.license+"\n"+pack.licenseUrl+"\nModel data is for noncommercial use, subject to its treebank conditions.")},
                        confirmButton={TextButton(onClick={review=null;onAcceptSyntax(model.id);when(reviewAction){
                            "import"->onImportResource(model)
                            "browser"->try{uri.openUri(pack.url)}catch(e:Exception){issue=e.message?:e.toString()}
                            else->onPrepare(model.assets.toList())
                        }}){Text("Accept and prepare")}},
                        dismissButton={TextButton(onClick={review=null}){Text("Cancel")}})
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                    HearthButton("Done",onClose)
                }
            }
        }
    }
}
