package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.routing.CapabilityRouter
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
    selected:(ModelCapability)->String?,onAcceptSyntax:(String)->Unit={},preferences:Map<Pair<String,String>,String> = emptyMap(),onAutomatic:()->Unit={} ){
    var capability by remember(language,initialCapability){mutableStateOf(initialCapability)}
    var needed by remember(resources,language,other,preferences){mutableStateOf<List<String>?>(null)}
    LaunchedEffect(resources,language,other,preferences){needed=withContext(Dispatchers.Default){resources.downloadIds(listOf(language to other,other to language),preferences)}}
    val router=remember(resources){CapabilityRouter(resources.inventory)}
    val colors=HearthTheme.colors
    var review by remember{mutableStateOf<ModelDescriptor?>(null)}
    DialogWindow(onCloseRequest=onClose,title=languageLabel(language),state=rememberDialogState(width=650.dp,height=620.dp)){
        Surface(Modifier.fillMaxSize(),color=colors.bg){
            Column(Modifier.fillMaxSize().padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Text(languageLabel(language),style=HearthType.h1,color=colors.text)
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf(ModelCapability.TRANSLATION to "Translation",ModelCapability.SPEECH_RECOGNITION to "Speech",
                        ModelCapability.TEXT_RECOGNITION to "Images",ModelCapability.SPEECH_OUTPUT to "Voice").forEach{(kind,label)->
                        HearthButton(label,{capability=kind},size=ButtonSize.Small,
                            tone=if(kind==capability)ButtonTone.Primary else ButtonTone.Secondary)
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    listOf(ModelCapability.DICTIONARY to "Dictionary",ModelCapability.TEXT_ANALYSIS to "Text analysis",
                        ModelCapability.LANGUAGE_UNDERSTANDING to "Understanding").forEach{(kind,label)->
                        HearthButton(label,{capability=kind},size=ButtonSize.Small,
                            tone=if(kind==capability)ButtonTone.Primary else ButtonTone.Secondary)
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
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
                    val options=router.candidates(capability,language,selected(capability)){model->
                        if(model.assets.isEmpty())0L else resources.bytes(model.assets.toList())
                    }.filter{when(capability){
                        ModelCapability.TRANSLATION->it.translation?.let{route->other in route.outputs(language)||language in route.outputs(other)}==true
                        ModelCapability.TEXT_ANALYSIS->it.adapter!="sqlite-lexicon"
                        ModelCapability.LANGUAGE_UNDERSTANDING->other in it.languages
                        else->true
                    }}
                    if(options.isEmpty())Text("No compatible model for this language",color=colors.muted)
                    options.forEach{model->
                        val installed=resources.inventory.ready(model)
                        val missing=resources.inventory.pending(listOf(model)).toList()
                        val active=model.assets.any{resources.inventory.assets[it]?.active==true}
                        HearthCard(Modifier.fillMaxWidth(),padding=12.dp){
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){
                                    Text(model.label,style=HearthType.rowTitle,color=colors.text)
                                    if(capability in setOf(ModelCapability.DICTIONARY,ModelCapability.TEXT_ANALYSIS,ModelCapability.LANGUAGE_UNDERSTANDING))
                                        Text(listOfNotNull(model.provenance.source,model.provenance.revision,model.provenance.license).joinToString(" · "),style=HearthType.small,color=colors.muted)
                                    Text(when{installed->"Installed";active->"Preparing";missing.isNotEmpty()->"${(resources.bytes(missing)+1048575)/1048576} MiB";else->"Import required"},style=HearthType.small,color=colors.muted)
                                }
                                val autoResource=capability in setOf(ModelCapability.DICTIONARY,ModelCapability.TEXT_ANALYSIS,ModelCapability.LANGUAGE_UNDERSTANDING)
                                HearthButton(if(installed)if(autoResource)"Installed" else if(selected(capability)==model.id)"Selected" else "Use" else if(active)"Preparing" else "Download",{
                                    if(installed)onChoose(capability,model) else {if(model.adapter=="udpipe-1.4")review=model else {if(!autoResource)onChoose(capability,model);onPrepare(missing)}}
                                },tone=ButtonTone.Secondary,size=ButtonSize.Small,
                                    enabled=if(installed)!autoResource && selected(capability)!=model.id else missing.isNotEmpty())
                            }
                        }
                    }
                    if(capability==ModelCapability.SPEECH_OUTPUT)HearthButton("System voice settings",onAdvanced,tone=ButtonTone.Ghost)
                }
                review?.let{model->
                    val pack=checkNotNull(SyntaxResourceCatalog.find(model.id))
                    AlertDialog(onDismissRequest={review=null},
                        title={Text("Review UDPipe model license")},
                        text={Text(pack.license+"\n"+pack.licenseUrl+"\nModel data is for noncommercial use, subject to its treebank conditions.")},
                        confirmButton={TextButton(onClick={review=null;onAcceptSyntax(model.id);onPrepare(model.assets.toList())}){Text("Accept and prepare")}},
                        dismissButton={TextButton(onClick={review=null}){Text("Cancel")}})
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                    HearthButton("Done",onClose)
                }
            }
        }
    }
}
