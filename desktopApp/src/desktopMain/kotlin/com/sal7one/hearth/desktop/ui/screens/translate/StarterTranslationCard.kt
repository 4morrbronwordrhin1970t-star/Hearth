package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import com.sal7one.hearth.desktop.ui.components.Banner
import com.sal7one.hearth.desktop.ui.components.BannerTone
import com.sal7one.hearth.desktop.ui.components.HearthButton
import com.sal7one.hearth.desktop.ui.components.ButtonTone
import com.sal7one.hearth.desktop.ui.components.ButtonSize
import com.sal7one.hearth.desktop.ui.theme.HearthType
import com.sal7one.hearth.desktop.ui.theme.HearthTheme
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
    fun activate() {
        val selected=models.verifiedSelection(StarterModels.MULTILINGUAL) ?: return
        scope.launch {
            controller.updateConfig { current -> current.copy(translation=selected,sourceLanguage="en",
                targetLanguage=if(chinese)"zh" else "fr",translationCandidates=emptyList()) }.join()
            expanded=false
        }
    }
    fun importModels() {
        (com.sal7one.hearth.desktop.DesktopBundledModels.starter() ?: chooseFile(null,t("选择基础模型包","Choose starter models"),listOf("zip")))?.let { path ->
            running=true;progress=0;message=null
            job=scope.launch {
                try {
                    val selected=models.library.importStarterModels(path){count,name->progress=count;message=name}
                    controller.updateConfig { current -> current.copy(translation=selected,sourceLanguage="en",
                        targetLanguage=if(chinese)"zh" else "fr",translationCandidates=emptyList()) }.join()
                    check(controller.config.value.translation?.modelId==selected.modelId){"Model imported but not activated"}
                    message=null;expanded=false
                } catch(e:CancellationException){throw e}
                catch(e:Exception){message=e.message ?: e.toString()}
                finally {running=false;job=null}
            }
        }
    }
    val bundled=com.sal7one.hearth.desktop.DesktopBundledModels.starter()!=null
    if(required || expanded || running) {
        Banner(if(bundled)t("启用随程序提供的内置翻译模型。","Activate the included translation models.") else t("离线翻译需要模型。下载基础包后，直接导入 ZIP。", "Offline translation needs models. Download the starter pack, then import the ZIP."),
            tone=BannerTone.Neutral, action={
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    if(!bundled) HearthButton(t("下载 · 414 MB","Download · 414 MB"),{
                        runCatching { Desktop.getDesktop().browse(URI(StarterModels.DOWNLOAD)) }.onFailure {message=it.message}
                    },tone=ButtonTone.Secondary,size=ButtonSize.Small,enabled=!locked)
                    HearthButton(if(bundled)t("启用内置模型","Enable included models") else t("导入","Import"),::importModels,tone=ButtonTone.Primary,size=ButtonSize.Small,enabled=!locked)
                }
            })
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(models.verifiedSelection(StarterModels.MULTILINGUAL)!=null)
                HearthButton(t("使用已安装模型","Use installed models"),::activate,tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=!locked)
            HearthButton(t("模型管理","Model library"),onOpenModels,tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=!locked)
            if(!required) HearthButton(t("关闭","Close"),{expanded=false},tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=!locked)
            if(running) HearthButton(t("取消","Cancel"),{job?.cancel()},tone=ButtonTone.Ghost,size=ButtonSize.Small)
        }
        if(running) LinearProgressIndicator(progress={progress/3f},modifier=Modifier.fillMaxWidth())
        message?.let {Text(it,style=HearthType.small,color=HearthTheme.colors.muted)}
        Spacer(Modifier.height(12.dp))
    } else {
        HearthButton(t("更多语言与模型","More languages & models"),onOpenModels,tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=!locked)
    }
}
