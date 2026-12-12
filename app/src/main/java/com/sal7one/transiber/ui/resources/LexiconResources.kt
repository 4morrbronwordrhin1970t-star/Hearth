package com.sal7one.transiber.ui.resources

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.transiber.platform.android.resources.SyntaxModelStore
import com.sal7one.transiber.platform.android.resources.SyntaxResourceCatalog
import kotlinx.coroutines.*

@Composable
internal fun LexiconResources(language:String,analysis:Boolean=false) {
    val context=LocalContext.current
    val manager=remember(context){ResourceManager.get(context)}
    val state by manager.state.collectAsState()
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var message by remember{mutableStateOf<String?>(null)}
    var busy by remember{mutableStateOf(false)}
    var removing by remember{mutableStateOf<ResourceManager.ModelKey?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)scope.launch{
            busy=true;message=null
            try{val code=withContext(Dispatchers.IO){manager.importLexicon(uri)}
                message=t("已匯入詞典：","Imported dictionary: ")+code
            }catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}
            finally{busy=false}
        }
    }
    val syntaxStore=remember(context){SyntaxModelStore(context)}
    var pendingSyntax by remember{mutableStateOf<com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack?>(null)}
    var importingSyntax by remember{mutableStateOf<com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack?>(null)}
    var syntaxRevision by remember{mutableIntStateOf(0)}
    val syntaxPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val pack=importingSyntax;importingSyntax=null
        if(uri!=null && pack!=null)scope.launch{
            busy=true;message=null
            try{withContext(Dispatchers.IO){syntaxStore.install(pack,uri);manager.invalidate()};message=t("已匯入句法模型","Syntax model imported")}
            catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
        }
    }
    val inventory=state.snapshot?.inventory
    val models=inventory?.registry?.supporting(if(analysis)ModelCapability.TEXT_ANALYSIS else ModelCapability.DICTIONARY,language).orEmpty().filter{!analysis || it.adapter!="sqlite-lexicon"}
    if(models.none{inventory?.ready(it)==true})Text(if(analysis)t("尚未安裝文字分析資源","No text-analysis resources installed") else t("尚未安裝詞典","No dictionary installed"),style=MaterialTheme.typography.bodySmall)
    for(model in models){
        Text(model.label,style=MaterialTheme.typography.titleSmall)
        Text(listOfNotNull(model.provenance.source,model.provenance.license).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
        val ready=inventory?.ready(model)==true
        val pack=com.sal7one.transiber.platform.android.resources.LanguageResourceCatalog.find(model.id)
        val syntaxPack=SyntaxResourceCatalog.find(model.id)
        if(ready){
            Text(t("已安裝","Installed"),style=MaterialTheme.typography.labelMedium)
            TextButton(enabled=!busy,onClick={removing=ResourceManager.ModelKey(model.capability,model.id)}){
                Text(t("移除資源","Remove resource"))
            }
        }
        else if(syntaxPack!=null){
            if(!model.runtimeAvailable)Text(t("需要新版原生句法引擎","Requires updated native syntax runtime"),style=MaterialTheme.typography.bodySmall)
            else{
                val accepted=remember(syntaxPack,syntaxRevision){syntaxStore.accepted(syntaxPack)}
                if(!accepted)TextButton(enabled=!busy,onClick={pendingSyntax=syntaxPack}){Text(t("查看模型授權","Review model license"))}
                else{
                    if(com.sal7one.transiber.platform.android.runtime.ByokPolicy.FEATURE_BYOK)TextButton(enabled=!busy,onClick={
                        scope.launch{busy=true;message=null
                            try{withContext(Dispatchers.IO){manager.enqueueModels(listOf(ResourceManager.ModelKey(model.capability,model.id)))};message=t("已加入下載佇列","Added to downloads")}
                            catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
                        }
                    }){Text(t("下載句法模型","Download syntax model"))}
                    TextButton(enabled=!busy,onClick={importingSyntax=syntaxPack;syntaxPicker.launch(arrayOf("*/*"))}){Text(t("匯入固定版本模型檔","Import pinned model file"))}
                    Text(syntaxPack.filename,style=MaterialTheme.typography.bodySmall)
                    Text(syntaxPack.url,style=MaterialTheme.typography.labelSmall)
                }
            }
        }
        else if(pack!=null)TextButton(enabled=!busy,onClick={
            scope.launch{
                busy=true;message=null
                try{withContext(Dispatchers.IO){manager.enqueueModels(listOf(ResourceManager.ModelKey(model.capability,model.id)))}
                    message=t("已加入下載佇列","Added to downloads")
                }catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
            }
        }){Text(t("下載","Download")+" · "+(pack.bytes/1048576.0).let{java.lang.String.format(java.util.Locale.ROOT,"%.1f MiB",it)})}
    }
    removing?.let{key->
        AlertDialog(onDismissRequest={removing=null},title={Text(t("移除語言資源？","Remove language resource?"))},
            text={Text(t("將刪除已安裝的資源檔案，可重新匯入或下載。","Delete the installed resource file. You can import or download it again."))},
            confirmButton={TextButton(onClick={removing=null;scope.launch{
                busy=true;message=null
                try{manager.removeLanguageResource(key);message=t("已移除","Removed")}
                catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
            }}){Text(t("移除","Remove"))}},dismissButton={TextButton(onClick={removing=null}){Text(t("取消","Cancel"))}})
    }
    pendingSyntax?.let{pack->
        AlertDialog(onDismissRequest={pendingSyntax=null},title={Text(t("UDPipe 模型授權","UDPipe model license"))},
            text={Text(pack.license+"\n"+pack.licenseUrl+"\n"+t("僅非商業用途，並須遵守來源語料授權。","Noncommercial use only; additional source treebank conditions may apply."))},
            confirmButton={TextButton(onClick={try{syntaxStore.accept(pack);syntaxRevision++;manager.invalidate();pendingSyntax=null}catch(e:Exception){message=e.message}}){Text(t("接受並繼續","Accept and continue"))}},
            dismissButton={TextButton(onClick={pendingSyntax=null}){Text(t("取消","Cancel"))}})
    }
    TextButton(enabled=!busy,onClick={picker.launch(arrayOf("*/*"))}){Text(t("匯入語言資源","Import language resource"))}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    message?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
}

