package com.sal7one.transiber.translation

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.hearth.core.modules.StarterModels
import com.sal7one.transiber.runtime.LocalWorkGate
import kotlinx.coroutines.*

/** First-run preparation uses the same model import and settings paths as the advanced library. */
@Composable
internal fun StarterTranslationCard(onModels:()->Unit,onReady:()->Unit) {
    val context=androidx.compose.ui.platform.LocalContext.current
    val scope=rememberCoroutineScope()
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(zh)cn else en
    var running by remember {mutableStateOf(false)}
    var progress by remember {mutableIntStateOf(0)}
    var status by remember {mutableStateOf<String?>(null)}
    var job by remember {mutableStateOf<Job?>(null)}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {uri->
        if(uri!=null && !running) {
            running=true;progress=0;status=null
            job=scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        LocalWorkGate.acquire("Starter model import").use {
                            Ct2Package.requireRuntime(context)
                            val owner=currentCoroutineContext()
                            val input=context.contentResolver.openInputStream(uri) ?: error("Cannot open model pack")
                            input.use {
                                StarterModels.install(it,context.cacheDir,{count,name->progress=count;status=name}) {part,file->
                                    val spec=Ct2Catalog.find(part.id)
                                    if(spec!=null && Ct2Package.installed(context,spec)) spec.verify(Ct2Package.directory(context,spec))
                                    else {
                                        val installed=file.inputStream().use {stream->Ct2Package.importZip(context,stream){owner.ensureActive()}}
                                        check(installed.first.id==part.id)
                                    }
                                }
                            }
                        }
                    }
                    com.sal7one.transiber.preferences.ModelSourceBindings.recheck(context)
                    ConversationTranslationSettings.useEverywhere(context,ConversationTranslationSettings.LOCAL,StarterModels.MULTILINGUAL)
                    if(zh) {TypedTranslationSettings.source(context,"en");TypedTranslationSettings.target(context,"zh")}
                    else {TypedTranslationSettings.source(context,"en");TypedTranslationSettings.target(context,"fr")}
                    status=t("模型已准备好，可以开始离线翻译。","Models ready. You can translate offline.")
                    onReady()
                } catch(e:CancellationException){throw e}
                catch(e:Exception){status=t("导入未完成：","Import not completed: ")+(e.message ?: e.toString())}
                finally {running=false;job=null}
            }
        }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(t("只需要准备一次基础模型。包含中、英、韩、法等常用语言和双向拉丁语。无需账号或 API 密钥。",
                "Prepare the starter models once. Includes common languages and bidirectional Latin. No account or API key."))
            val alreadyReady=Ct2Catalog.find(StarterModels.MULTILINGUAL)?.let {Ct2Package.installed(context,it)}==true
            if(alreadyReady) Button(enabled=!running,onClick={
                running=true
                job=scope.launch {
                    try {
                        ConversationTranslationSettings.useEverywhere(context,ConversationTranslationSettings.LOCAL,StarterModels.MULTILINGUAL)
                        TypedTranslationSettings.source(context,"en");TypedTranslationSettings.target(context,if(zh)"zh" else "fr")
                        onReady()
                    } catch(e:CancellationException){throw e}
                    catch(e:Exception){status=e.message ?: e.toString()}
                    finally {running=false;job=null}
                }
            },modifier=Modifier.fillMaxWidth()){Text(t("使用已安装模型","Use installed models"))}

            if(com.sal7one.transiber.models.BundledModels.present(context)) Button(enabled=!running,onClick={
                running=true;job=scope.launch {
                    try {com.sal7one.transiber.models.BundledModels.prepare(context,true){status=it};ConversationTranslationSettings.useEverywhere(context,ConversationTranslationSettings.LOCAL,StarterModels.MULTILINGUAL);onReady()}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){status=e.message ?: e.toString()}
                    finally {running=false;job=null}
                }
            },modifier=Modifier.fillMaxWidth()){Text(t("启用内置模型","Enable included models"))}
            else Button(enabled=!running,onClick={
                try{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(StarterModels.DOWNLOAD)))}
                catch(e:Exception){status=e.message}
            },modifier=Modifier.fillMaxWidth()){Text(t("下载模型包 · 414 MB","Download models · 414 MB"))}
            Text(t("选择下载的 ZIP，无需解压。","Select the downloaded ZIP without extracting it."),style=MaterialTheme.typography.bodySmall)
            OutlinedButton(enabled=!running,onClick={picker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))},
                modifier=Modifier.fillMaxWidth()){Text(t("导入并启用","Import and activate"))}
            if(running){LinearProgressIndicator(progress={progress/3f},modifier=Modifier.fillMaxWidth());Text("$progress / 3");TextButton(onClick={job?.cancel()}){Text(t("取消","Cancel"))}}
            status?.let{Text(it,style=MaterialTheme.typography.bodySmall)}
            Text(t("仅文字翻译不需要语音或图片识别模型。其他模型可稍后添加。","Voice and image recognition are optional. Add them later."))
            TextButton(enabled=!running,onClick=onModels){Text(t("高级模型管理","Advanced model library"))}
    }
}
