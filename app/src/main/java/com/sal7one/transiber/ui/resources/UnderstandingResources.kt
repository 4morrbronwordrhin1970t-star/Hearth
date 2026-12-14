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
import kotlinx.coroutines.*

@Composable
internal fun UnderstandingResources(language:String,other:String?=null) {
    val context=LocalContext.current
    val uriHandler=androidx.compose.ui.platform.LocalUriHandler.current
    val manager=remember(context){ResourceManager.get(context)}
    val state by manager.state.collectAsState()
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var message by remember{mutableStateOf<String?>(null)}
    var busy by remember{mutableStateOf(false)}
    var importing by remember{mutableStateOf<String?>(null)}
    var removing by remember{mutableStateOf<ResourceManager.ModelKey?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val id=importing;importing=null
        if(uri!=null && id!=null)scope.launch {
            busy=true;message=null
            try{manager.importUnderstanding(uri,id);message=t("已匯入理解模型","Understanding model imported")}
            catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
        }
    }
    val inventory=state.snapshot?.inventory
    val models=inventory?.registry?.supporting(ModelCapability.LANGUAGE_UNDERSTANDING,language)
        .orEmpty().filter{other==null || other in it.languages}
    if(models.isEmpty())Text(t("目前沒有相容的理解模型","No compatible understanding model"),style=MaterialTheme.typography.bodySmall)
    for(model in models){
        Text(model.label,style=MaterialTheme.typography.titleSmall)
        val size=model.provenance.pins.distinctBy{it.sha256}.sumOf{it.bytes}
        val usage=if(model.adapter=="llama-instruct-qwen3")"CPU" else t("與翻譯共用","Shared with translation")
        Text(if(size>0)usage+" · "+java.lang.String.format(java.util.Locale.ROOT,"%.1f MiB",size/1048576.0) else usage,style=MaterialTheme.typography.bodySmall)
        if(!model.runtimeAvailable)Text(t("目前原生執行環境不相容","Native runtime unavailable"),style=MaterialTheme.typography.bodySmall)
        val installed=inventory?.ready(model)==true
        val dedicated=model.adapter=="llama-instruct-qwen3"
        if(installed){
            Text(t("已安裝","Installed"),style=MaterialTheme.typography.labelSmall)
            if(dedicated)TextButton(enabled=!busy,onClick={removing=ResourceManager.ModelKey(model.capability,model.id)}){Text(t("移除模型","Remove model"))}
            else Text(t("請在翻譯資源中管理共用權重","Manage shared weights in Translation resources"),style=MaterialTheme.typography.bodySmall)
        }
        else if(model.runtimeAvailable && com.sal7one.transiber.platform.android.runtime.ByokPolicy.FEATURE_BYOK)TextButton(enabled=!busy,onClick={
            scope.launch{
                busy=true;message=null
                try{withContext(Dispatchers.IO){manager.enqueueModels(listOf(ResourceManager.ModelKey(model.capability,model.id)))}
                    message=t("已加入下載佇列","Added to downloads")
                }catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
            }
        }){Text(t("準備理解模型","Prepare understanding model"))}
        if(dedicated && !installed)TextButton(enabled=!busy,onClick={importing=model.id;picker.launch(arrayOf("*/*"))}){Text(t("匯入固定版本 GGUF","Import pinned GGUF"))}
        if(dedicated && !installed){
            TextButton(enabled=!busy,onClick={
                try{uriHandler.openUri(com.sal7one.hearth.core.registry.UnderstandingResource.url)}
                catch(e:Exception){message=e.message?:e.toString()}
            }){Text(t("從官方來源下載","Download from publisher"))}
            Text(listOfNotNull(model.provenance.license,model.provenance.revision).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
        }
    }
    removing?.let{key->
        AlertDialog(onDismissRequest={removing=null},title={Text(t("移除理解模型？","Remove understanding model?"))},
            text={Text(t("只刪除專用理解權重，不影響翻譯模型。","Delete only the dedicated understanding weights, not translation models."))},
            confirmButton={TextButton(onClick={removing=null;scope.launch{
                busy=true;message=null
                try{manager.removeLanguageResource(key);message=t("已移除","Removed")}
                catch(e:CancellationException){throw e}catch(e:Exception){message=e.message?:e.toString()}finally{busy=false}
            }}){Text(t("移除","Remove"))}},dismissButton={TextButton(onClick={removing=null}){Text(t("取消","Cancel"))}})
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    message?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
}

