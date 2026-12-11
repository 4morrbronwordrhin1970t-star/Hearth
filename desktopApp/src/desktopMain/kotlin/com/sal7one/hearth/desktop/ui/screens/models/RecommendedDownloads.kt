package com.sal7one.hearth.desktop.ui.screens.models

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.EngineSelection
import com.sal7one.hearth.desktop.resources.DesktopModelController
import com.sal7one.hearth.desktop.features.workspace.DesktopWorkspaceController
import com.sal7one.hearth.desktop.data.DesktopSetupPackages
import com.sal7one.hearth.desktop.ui.components.*
import com.sal7one.hearth.desktop.ui.theme.HearthTheme
import com.sal7one.hearth.desktop.ui.theme.HearthType
import java.util.Locale
import kotlinx.coroutines.launch

/** A single selection list backed by the original model download controller and journal. */
@Composable
internal fun RecommendedDownloads(models:DesktopModelController,controller:DesktopWorkspaceController,onQueue:()->Unit) {
    val zh=Locale.getDefault().language=="zh"
    fun t(cn:String,en:String)=if(zh)cn else en
    val colors=HearthTheme.colors
    val state by models.state.collectAsState()
    val installed by models.library.installations.collectAsState()
    val config by controller.config.collectAsState()
    val workspace by controller.state.collectAsState()
    val scope=rememberCoroutineScope()
    val ids=DesktopSetupPackages.ids.filter {id->models.library.catalog.any {it.id==id}}
    var chosen by remember {mutableStateOf(ids.toSet())}
    // Installation flow changes re-evaluate both runtime model inventory and downloaded providers.
    val ready=remember(installed,state.transfers,ids){ids.filter {DesktopSetupPackages.ready(models.library,it)}.toSet()}
    val available=ids.filter {it !in ready && (state.transfers[it]==null || state.transfers[it]?.paused==true)}.toSet()
    val selected=chosen intersect available
    val bytes=selected.sumOf {models.library.find(it).bytes}
    HearthCard(Modifier.fillMaxWidth(),padding=16.dp) {
        Text(t("常用离线模型","Recommended offline models"),style=HearthType.h3,color=colors.text)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            HearthButton(if(available.isNotEmpty() && selected==available)t("取消全选","Clear selection") else t("全选","Select all"),
                {chosen=if(selected==available)emptySet() else available},tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=available.isNotEmpty())
            Text(t("已选 ${selected.size} 项 · ${(bytes+1048575)/1048576} MiB","${selected.size} selected · ${(bytes+1048575)/1048576} MiB"),style=HearthType.small,color=colors.muted)
        }
        for(id in ids) {
            val card=models.library.find(id)
            val transfer=state.transfers[id]
            val label=when(id){
                "ct2-small100-int8"->t("多语言文字翻译 · SMaLL-100","Multilingual text translation · SMaLL-100")
                "whisper-base-q5_1"->t("多语言语音识别 · Whisper base","Multilingual speech recognition · Whisper base")
                "setup-ct2-local-opus-latin-en-int8"->t("拉丁语 → 英语","Latin → English")
                "setup-ct2-local-opus-en-latin-int8"->t("英语 → 拉丁语","English → Latin")
                "setup-tesseract"->t("图片文字识别 · Tesseract","Image text recognition · Tesseract")
                "setup-espeak-ng"->t("离线朗读 · eSpeak NG","Offline read aloud · eSpeak NG")
                else->card.name
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Checkbox(checked=id in selected,enabled=id in available,onCheckedChange={checked->chosen=if(checked)chosen+id else chosen-id})
                Column(Modifier.weight(1f)) {
                    Text(label,style=HearthType.rowTitle,color=colors.text)
                    Text(when {
                        id in ready -> t("已安装","Installed")
                        transfer?.paused==true -> t("已暂停","Paused")
                        transfer!=null -> "${transfer.downloaded/1048576}/${transfer.total.coerceAtLeast(0)/1048576} MiB"
                        state.issues[id]!=null -> t("失败，可重试","Failed, retry available")
                        else -> "${(card.bytes+1048575)/1048576} MiB"
                    },style=HearthType.small,color=colors.muted)
                    if(transfer!=null && transfer.total>0) Meter(fraction=(transfer.downloaded.toFloat()/transfer.total).coerceIn(0f,1f))
                }
            }
        }
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            HearthButton(t("下载所选模型","Download selected models"),{models.downloadAll(selected);onQueue()},tone=ButtonTone.Primary,enabled=selected.isNotEmpty())
            HearthButton(t("下载队列","Downloads"),onQueue,tone=ButtonTone.Secondary)
            if("setup-espeak-ng" in ready && config.voice?.engineId!="espeak-bundled") HearthButton(t("启用离线朗读","Enable offline voice"),{
                scope.launch {controller.updateConfig {it.copy(voice=EngineSelection("espeak-bundled"))}.join()}
            },tone=ButtonTone.Ghost,enabled=!workspace.active)
        }
        Spacer(Modifier.height(8.dp))
        Text(t("下载后可断网使用；更多模型在下方原有模型库中选择。","Use offline after downloading. Additional models are in the original library below."),style=HearthType.small,color=colors.muted)
    }
}
