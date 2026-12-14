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
import com.sal7one.transiber.platform.android.resources.SyntaxResourceCatalog
import kotlinx.coroutines.*

@Composable
internal fun LexiconResources(language:String,analysis:Boolean=false) {
    LexiconResourcesForCapability(language,if(analysis)ModelCapability.TEXT_ANALYSIS else ModelCapability.DICTIONARY,analysis)
}

@Composable
internal fun LexiconResourcesForCapability(language:String,capability:ModelCapability,analysis:Boolean=false) {
    val context=LocalContext.current
    val uriHandler=androidx.compose.ui.platform.LocalUriHandler.current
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
    val importPinned=rememberPinnedArchiveImport(manager,{busy=it},{message=it})
    var pendingSyntax by remember{mutableStateOf<com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack?>(null)}
    var importingSyntax by remember{mutableStateOf<com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack?>(null)}
    var syntaxRevision by remember{mutableIntStateOf(0)}
    val syntaxPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val pack=importingSyntax;importingSyntax=null
        if(uri!=null && pack!=null)scope.launch{
            busy=true;message=null
            try{withContext(Dispatchers.IO){manager.importPinnedLanguageResource(pack.id,uri)};message=t("已匯入句法模型","Syntax model imported")}
            catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
        }
    }
    val inventory=state.snapshot?.inventory
    val models=inventory?.registry?.supporting(capability,language).orEmpty().filter{!analysis || it.adapter!="sqlite-lexicon"}
    if(models.none{inventory?.ready(it)==true})Text(when(capability){
        ModelCapability.DICTIONARY->t("尚未安裝詞典","No dictionary installed")
        ModelCapability.MORPHOLOGY->t("尚未安裝詞形資源","No morphology resources installed")
        ModelCapability.SPELLING->t("尚未安裝拼寫資源","No spelling resources installed")
        ModelCapability.SYNTAX->t("尚未安裝句法資源","No syntax resources installed")
        else->t("尚未安裝文字分析資源","No text-analysis resources installed")
    },style=MaterialTheme.typography.bodySmall)
    var expandedId by remember(language,capability){mutableStateOf<String?>(null)}
    for(model in models.distinctBy{it.id}){
        val details=expandedId==model.id
        val ready=inventory?.ready(model)==true
        val included=manager.bundledLanguageFile(model.id)!=null
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
        Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Text(model.label,Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
            TextButton(onClick={expandedId=if(details)null else model.id}){
                Text(if(details)t("收合","Less") else t("詳情","Details"))
            }
        }
        if(details){
            Text(listOfNotNull(model.provenance.revision,model.provenance.license,model.provenance.source).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
            model.provenance.pins.firstOrNull()?.let{pin->Text("SHA-256 · "+pin.sha256,style=MaterialTheme.typography.bodySmall)}
        }
        val pack=com.sal7one.transiber.platform.android.resources.LanguageResourceCatalog.find(model.id)
        if(pack!=null){
            Text(java.lang.String.format(java.util.Locale.ROOT,t("資源檔 %.1f MiB · 安裝 %.1f MiB","Archive %.1f MiB · Installed %.1f MiB"),
                pack.bytes/1048576.0,pack.installedBytes/1048576.0),style=MaterialTheme.typography.labelSmall)
            if(details && !pack.downloadable)Text("SHA-256: "+pack.sha256,style=MaterialTheme.typography.labelSmall)
        }
        val syntaxPack=SyntaxResourceCatalog.find(model.id)
        if(!ready && included && model.runtimeAvailable)BundledLanguageInstall(manager,model.id,busy,{busy=it},{message=it})
        if(ready){
            Text(t("已安裝","Installed"),style=MaterialTheme.typography.labelMedium)
            if(!model.runtimeAvailable)Text(t("目前原生執行環境不相容","Native runtime unavailable"),style=MaterialTheme.typography.bodySmall)
            if(details)TextButton(enabled=!busy,onClick={removing=ResourceManager.ModelKey(model.capability,model.id)}){
                Text(t("移除資源","Remove resource"))
            }
        }
        else if(syntaxPack!=null && (!included || details)){
            if(!model.runtimeAvailable)Text(t("需要新版原生句法引擎","Requires updated native syntax runtime"),style=MaterialTheme.typography.bodySmall)
            else{
                val accepted=remember(syntaxPack,syntaxRevision){manager.pendingLanguageLicense(syntaxPack.id)==null}
                if(!accepted && !included)TextButton(enabled=!busy,onClick={pendingSyntax=syntaxPack}){Text(t("查看模型授權","Review model license"))}
                else{
                    if(accepted && !included && com.sal7one.transiber.platform.android.runtime.ByokPolicy.MODEL_DOWNLOADS)TextButton(enabled=!busy,onClick={
                        scope.launch{busy=true;message=null
                            try{withContext(Dispatchers.IO){manager.enqueueModels(listOf(ResourceManager.ModelKey(model.capability,model.id)))};message=t("已加入下載佇列","Added to downloads")}
                            catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
                        }
                    }){Text(t("下載句法模型","Download syntax model"))}
                    TextButton(enabled=!busy,onClick={importingSyntax=syntaxPack;syntaxPicker.launch(arrayOf("*/*"))}){Text(t("匯入固定版本模型檔","Import pinned model file"))}
                    Text(syntaxPack.filename,style=MaterialTheme.typography.bodySmall)
                    TextButton(enabled=!busy,onClick={try{uriHandler.openUri(syntaxPack.url)}catch(e:Exception){message=e.message?:e.toString()}}){Text(t("從官方來源下載","Download from publisher"))}
                }
            }
        }
        else if(pack!=null && pack.downloadable && !included)TextButton(enabled=!busy,onClick={
            scope.launch{
                busy=true;message=null
                try{withContext(Dispatchers.IO){manager.enqueueModels(listOf(ResourceManager.ModelKey(model.capability,model.id)))}
                    message=t("已加入下載佇列","Added to downloads")
                }catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
            }
        }){Text(t("下載","Download")+" · "+(pack.bytes/1048576.0).let{java.lang.String.format(java.util.Locale.ROOT,"%.1f MiB",it)})}
        if(pack!=null && !ready && (details || (!included && !pack.downloadable))){
            Text(pack.filename,style=MaterialTheme.typography.labelSmall)
            TextButton(enabled=!busy,onClick={importPinned(pack.id)}){
                Text(t("匯入已驗證的資源檔","Import pinned resource file"))
            }
            if(pack.downloadable)TextButton(enabled=!busy,onClick={try{uriHandler.openUri(pack.url)}catch(e:Exception){message=e.message?:e.toString()}}){Text(t("從資源來源下載","Download resource file"))}
        }
    }
    removing?.let{key->
        AlertDialog(onDismissRequest={removing=null},title={Text(t("移除語言資源？","Remove language resource?"))},
            text={Text(t("將刪除已安裝的資源檔案，使用同一檔案的所有能力都會受影響。可重新匯入或下載。","Delete the installed resource file. All capabilities sharing this file will be affected. You can import or download it again."))},
            confirmButton={TextButton(onClick={removing=null;scope.launch{
                busy=true;message=null
                try{manager.removeLanguageResource(key);message=t("已移除","Removed")}
                catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
            }}){Text(t("移除","Remove"))}},dismissButton={TextButton(onClick={removing=null}){Text(t("取消","Cancel"))}})
    }
    pendingSyntax?.let{pack->
        AlertDialog(onDismissRequest={pendingSyntax=null},title={Text(t("UDPipe 模型授權","UDPipe model license"))},
            text={Text(pack.license+"\n"+pack.licenseUrl+"\n"+t("僅非商業用途，並須遵守來源語料授權。","Noncommercial use only; additional source treebank conditions may apply."))},
            confirmButton={TextButton(onClick={try{manager.acceptLanguageLicense(pack.id);syntaxRevision++;pendingSyntax=null}catch(e:Exception){message=e.message}}){Text(t("接受並繼續","Accept and continue"))}},
            dismissButton={TextButton(onClick={pendingSyntax=null}){Text(t("取消","Cancel"))}})
    }
    TextButton(enabled=!busy,onClick={picker.launch(arrayOf("*/*"))}){Text(t("匯入語言資源","Import language resource"))}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    message?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
}


/** Both the language sheet and resource detail use the same installer and picker.
 * Save only the stable catalog ID across Android file-picker recreation. */
@Composable
internal fun rememberPinnedArchiveImport(manager:ResourceManager,setBusy:(Boolean)->Unit,
                                         report:(String?)->Unit):(String)->Unit{
    var pending by androidx.compose.runtime.saveable.rememberSaveable{mutableStateOf<String?>(null)}
    val scope=rememberCoroutineScope()
    val zh=LocalContext.current.resources.configuration.locales[0].language=="zh"
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val id=pending
        pending=null
        if(uri!=null && id!=null)scope.launch{
            setBusy(true)
            report(null)
            try{
                withContext(Dispatchers.IO){manager.importPinnedLanguageResource(id,uri)}
                report(if(zh)"已驗證並安裝語言資源" else "Verified language resource installed")
            }catch(e:CancellationException){throw e}
            catch(e:Exception){report(e.message?:e.toString())}
            finally{setBusy(false)}
        }
    }
    return {id->pending=id;picker.launch(arrayOf("*/*"))}
}

@Composable
internal fun BundledLanguageInstall(manager:ResourceManager,id:String,busy:Boolean,
                                    setBusy:(Boolean)->Unit,report:(String?)->Unit){
    val filename=remember(manager,id){manager.bundledLanguageFile(id)}?:return
    val scope=rememberCoroutineScope()
    val zh=LocalContext.current.resources.configuration.locales[0].language=="zh"
    val uri=androidx.compose.ui.platform.LocalUriHandler.current
    var review by remember(id){mutableStateOf<com.sal7one.transiber.platform.android.resources.formats.ResourceLicenseReview?>(null)}
    var installing by remember(id){mutableStateOf(false)}
    fun install(accept:Boolean){
        if(installing || busy)return
        installing=true;setBusy(true);report(null)
        scope.launch(start=CoroutineStart.UNDISPATCHED){
            try{
                withContext(Dispatchers.IO){
                    if(accept)manager.acceptLanguageLicense(id)
                    manager.installBundledLanguageResource(id)
                }
                report(if(zh)"已安裝 $filename" else "Installed $filename")
            }catch(e:CancellationException){throw e}
            catch(e:Exception){report(e.message?:e.toString())}
            finally{installing=false;setBusy(false)}
        }
    }
    TextButton(enabled=!busy && !installing,onClick={
        review=manager.pendingLanguageLicense(id)
        if(review==null)install(false)
    }){Text(if(zh)"安裝內建資源" else "Install included resource")}
    if(installing)LinearProgressIndicator(Modifier.fillMaxWidth())
    review?.let{license->
        AlertDialog(onDismissRequest={review=null},title={Text(license.label)},text={
            Column{
                Text(license.license)
                TextButton(onClick={try{uri.openUri(license.url)}catch(e:Exception){report(e.message)}}){
                    Text(if(zh)"查看完整授權條件" else "Read license terms")
                }
            }
        },confirmButton={TextButton(onClick={review=null;install(true)}){
            Text(if(zh)"接受並安裝" else "Accept and install")
        }},dismissButton={TextButton(onClick={review=null}){Text(if(zh)"取消" else "Cancel")}})
    }
}
