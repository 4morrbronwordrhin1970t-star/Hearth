package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.modules.StarterModels
import com.sal7one.hearth.desktop.DesktopModelController
import com.sal7one.hearth.desktop.DesktopWorkspaceController
import com.sal7one.hearth.desktop.chooseFile
import kotlinx.coroutines.*
import java.awt.Desktop
import java.net.URI
import java.util.Locale

/** A short first-run path; advanced model management remains available separately. */
@Composable
internal fun StarterTranslationCard(
    controller: DesktopWorkspaceController,
    models: DesktopModelController,
    required: Boolean,
    missing: Boolean,
    onOpenModels: () -> Unit,
    onOpenTasks: () -> Unit,
) {
    val scope=rememberCoroutineScope()
    val chinese=Locale.getDefault().language=="zh"
    fun t(cn:String,en:String)=if(chinese)cn else en
    var expanded by remember {mutableStateOf(false)}
    var running by remember {mutableStateOf(false)}
    var progress by remember {mutableIntStateOf(0)}
    var message by remember {mutableStateOf<String?>(null)}
    var job by remember {mutableStateOf<Job?>(null)}
    val workspace by controller.state.collectAsState()
    val locked=workspace.active || running
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(required || expanded || running) {
                Text(t("开始离线翻译","Start translating offline"),style=MaterialTheme.typography.titleLarge)
                Text(t("一次准备常用语言和双向拉丁语。无需账号、API 密钥或额外配置。","Prepare common languages and bidirectional Latin once. No account, API key or engine selection needed."))
                val alreadyReady = models.verifiedSelection(StarterModels.MULTILINGUAL)
                if (alreadyReady != null) Button(enabled=!locked,onClick={
                    scope.launch {
                        controller.updateConfig { current -> current.copy(translation=alreadyReady,sourceLanguage="en",targetLanguage=if(chinese)"zh" else "fr",translationCandidates=emptyList()) }.join()
                        expanded=false
                    }
                }) {Text(t("使用已安装模型","Use installed models"))}
                Text(t("1. 下载基础模型包（约 414 MB）","1. Download starter models (about 414 MB)"))
                Button(enabled=!locked,onClick={
                    runCatching { Desktop.getDesktop().browse(URI(StarterModels.DOWNLOAD)) }
                        .onFailure { message=it.message ?: it.toString() }
                }){Text(t("下载基础模型包","Download starter models"))}
                Text(t("2. 选择下载好的 ZIP，不需要解压","2. Select the downloaded ZIP; do not unzip"))
                OutlinedButton(enabled=!locked,onClick={
                    chooseFile(null,t("选择基础模型包","Choose starter models"),listOf("zip"))?.let {path->
                        running=true;progress=0;message=null
                        job=scope.launch {
                            try {
                                val selected=models.library.importStarterModels(path){count,name->progress=count;message=name}
                                controller.updateConfig { current ->
                                    current.copy(translation=selected,sourceLanguage="en",targetLanguage=if(chinese)"zh" else "fr",
                                        translationCandidates=emptyList())
                                }.join()
                                check(controller.config.value.translation?.modelId==selected.modelId){"Model was imported but could not be activated"}
                                message=t("模型已就绪，可以离线翻译。","Models ready. Translate offline.")
                                expanded=false
                            } catch(e:CancellationException){throw e}
                            catch(e:Exception){message=t("导入未完成：","Import not completed: ")+(e.message ?: e.toString())}
                            finally {running=false;job=null}
                        }
                    }
                }){Text(t("导入并启用","Import and activate"))}
                if(running){LinearProgressIndicator(progress={progress/3f},modifier=Modifier.fillMaxWidth());Text("$progress / 3");TextButton(onClick={job?.cancel()}){Text(t("取消","Cancel"))}}
            } else {
                Text(t("可以直接翻译文字。","Ready to translate text."),style=MaterialTheme.typography.titleMedium)
                if(missing) TextButton(enabled=!locked,onClick={expanded=true}){Text(t("补齐常用语言和拉丁语模型","Add common languages and Latin"))}
            }
            message?.let {Text(it,style=MaterialTheme.typography.bodySmall)}
            Text(t("图片识别、语音识别和朗读是独立的可选功能，不影响文字翻译。","Image recognition, transcription and read aloud are optional. Text translation does not require them."))
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TextButton(enabled=!locked,onClick=onOpenTasks){Text(t("图片与语音任务","Image and voice tasks"))}
                TextButton(enabled=!locked,onClick=onOpenModels){Text(t("高级模型管理","Advanced models"))}
            }
        }
    }
}
