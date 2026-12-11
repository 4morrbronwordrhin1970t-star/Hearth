package com.sal7one.transiber.ui.continuous.captions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sal7one.transiber.features.captions.CaptionDisplay
import com.sal7one.transiber.features.captions.CaptionTextRole
import com.sal7one.transiber.platform.android.runtime.CaptionSessionPort
import com.sal7one.transiber.platform.android.runtime.CaptionSessionState
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import kotlinx.coroutines.launch

/** The app and floating window show the same live engine state. Closing either is not Stop. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CaptionRunningPage(config:CaptionOverlayConfig,session:CaptionSessionState,onHistory:()->Unit,onSettings:()->Unit){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val transcript by CaptionSessionPort.transcript.collectAsStateWithLifecycle()
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    var follow by remember{mutableStateOf(true)}
    var scrollingByApp by remember{mutableStateOf(false)}
    val displayMode=if(config.mode==com.sal7one.transiber.platform.android.storage.captions.CaptionMode.CAPTIONS)CaptionDisplay.ORIGINAL else config.display
    val lines=transcript.history
    val partial=transcript.partial
    val hasPartial=partial.isNotBlank() || !transcript.partialTranslation.isNullOrBlank()
    LaunchedEffect(list){snapshotFlow{Triple(list.isScrollInProgress,list.canScrollForward,scrollingByApp)}.collect{(scrolling,more,automatic)->
        if(scrolling && !automatic)follow=!more
    }}
    LaunchedEffect(lines.lastOrNull(),partial,transcript.partialTranslation,follow){
        if(follow && (lines.isNotEmpty() || hasPartial)){
            scrollingByApp=true
            try{list.scrollToItem((lines.size+(if(hasPartial)1 else 0)-1).coerceAtLeast(0))}
            finally{scrollingByApp=false}
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(if(session.paused)t("已暫停","Paused")else t("字幕處理中","Captions active"),style=MaterialTheme.typography.titleMedium)
        session.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        if(config.mode!=com.sal7one.transiber.platform.android.storage.captions.CaptionMode.CAPTIONS)FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            CaptionDisplay.entries.forEach{display->
                val label=when(display){CaptionDisplay.ORIGINAL->t("原文","Original");CaptionDisplay.TRANSLATED->t("譯文","Translation");CaptionDisplay.BOTH->t("雙語","Both")}
                FilterChip(config.display==display,{scope.launch{CaptionConfigStore.update(context){it.copy(display=display)}}},label={Text(label)})
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(vertical=12.dp)){
            items(lines,key={it.id}){line->
                val original=line.original.takeIf{line.primaryRole==CaptionTextRole.SOURCE}.orEmpty()
                val translation=line.translation ?: line.original.takeIf{line.primaryRole==CaptionTextRole.TARGET}.orEmpty()
                SelectionContainer{Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                    if(displayMode!=CaptionDisplay.TRANSLATED && original.isNotBlank())Text(original,style=MaterialTheme.typography.bodyLarge)
                    if(displayMode!=CaptionDisplay.ORIGINAL && translation.isNotBlank())Text(translation,style=MaterialTheme.typography.titleMedium)
                    if(displayMode==CaptionDisplay.TRANSLATED && translation.isBlank() && original.isNotBlank())Text(t("等待翻譯","Awaiting translation"),style=MaterialTheme.typography.labelSmall)
                }}
            }
            if(hasPartial)item{
                Column{
                    if(displayMode!=CaptionDisplay.TRANSLATED && transcript.partialRole==CaptionTextRole.SOURCE)Text(partial,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(displayMode!=CaptionDisplay.ORIGINAL)Text(transcript.partialTranslation ?: partial.takeIf{transcript.partialRole==CaptionTextRole.TARGET}.orEmpty(),color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if(lines.isEmpty() && !hasPartial)item{Text(t("等待語音","Waiting for speech"),color=MaterialTheme.colorScheme.onSurfaceVariant)}
        }
        transcript.translationNotice?.let{Text(it,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
        if(!follow)TextButton(onClick={follow=true}){Text(t("回到最新字幕","Latest captions"))}
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Button(onClick={CaptionSessionPort.togglePause(context)},modifier=Modifier.weight(1f)){Text(if(session.paused)t("繼續","Resume")else t("暫停","Pause"))}
            OutlinedButton(onClick={CaptionSessionPort.toggleVisibility(context)},modifier=Modifier.weight(1f)){Text(if(session.overlayVisible)t("隱藏浮窗","Hide overlay")else t("顯示浮窗","Show overlay"))}
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            TextButton(onClick=onHistory){Text(t("記錄","History"))}
            TextButton(onClick=onSettings){Text(t("設定","Settings"))}
            TextButton(onClick={CaptionSessionPort.stop(context)}){Text(t("停止字幕","Stop captions"),color=MaterialTheme.colorScheme.error)}
        }
    }
}
