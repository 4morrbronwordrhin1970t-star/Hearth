package com.sal7one.transiber.ui.workspace

import com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks

import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings

import com.sal7one.transiber.features.workspace.TypedTranslationController

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sal7one.common_jni.language.LanguageCatalog
import com.sal7one.transiber.R
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.ui.i18n.rememberUiText

/** Compact translator shown over the app that supplied selected/shared text. */
@Composable
internal fun QuickTranslateContent(
    selectedText: String,
    canReplace: Boolean,
    onDismiss: () -> Unit,
    onCopy: (String) -> Unit,
    onReplace: (String) -> Unit,
    onOpenFull: (String,String,String) -> Unit,
) {
    val advanced = com.sal7one.transiber.ui.settings.rememberSetupMode() == com.sal7one.transiber.platform.android.storage.SetupMode.ADVANCED
    val context = LocalContext.current
    val uiText = rememberUiText()
    val preferences = rememberTypedTranslationPreferences()
    var source by rememberSaveable{mutableStateOf(preferences.source)}
    var target by rememberSaveable{mutableStateOf(preferences.target)}
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var picking by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var resumed by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current
    val config by remember(context) { CaptionConfigStore.config(context) }
        .collectAsState(initial = CaptionOverlayConfig())
    val connectionRevision by ConversationTranslationSettings.revision.collectAsState()
    val localModelId = remember(connectionRevision, config.localTranslationModelId) {
        ConversationTranslationSettings.localModel(context, config.localTranslationModelId)
    }
    val label = remember(connectionRevision, localModelId) {
        ConversationTranslationSettings.label(context, localModelId)
    }
    val languages = remember(connectionRevision, localModelId) {
        ConversationTranslationSettings.languages(context, localModelId)
    }
    val inventory=com.sal7one.transiber.ui.resources.rememberLanguageInventory(localModelId,com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context))
    val sourceChoices=inventory.plan.languages+languages+source+target
    val targetChoices=sourceChoices
    val explicit=preferences.model("TRANSLATION",source,target)
    val local=explicit!=null || ConversationTranslationSettings.provider(ConversationTranslationSettings.selected(context))==null
    val ready=source==target || if(local)inventory.checked && inventory.plan.canTranslate(source,target,explicit)
        else ConversationTranslationSettings.supports(context,localModelId,source,target)
    var prepare by rememberSaveable{mutableStateOf(false)}
    val controller = remember(context) { TypedTranslationController(context) }
    val state by controller.state.collectAsState()
    fun changePair(from:String,to:String){
        if(from==source && to==target)return
        controller.invalidateInput()
        source=from;target=to
    }
    val output=state.output.takeUnless{state.busy || !ready}.orEmpty()

    DisposableEffect(lifecycle, controller) {
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                stopped = true
                controller.pause()
            } else if (event == Lifecycle.Event.ON_START && stopped) {
                stopped = false
                resumed++
            }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose {
            lifecycle.lifecycle.removeObserver(observer)
            controller.close()
        }
    }
    LaunchedEffect(selectedText, source, target, connectionRevision, localModelId, retry, resumed,ready,explicit) {
        if(!ready){controller.clear();return@LaunchedEffect}
        try {
            controller.submit(
                com.sal7one.hearth.core.tasks.LanguageContent("quick-translation",selectedText,source,com.sal7one.hearth.core.tasks.ContentOrigin.TYPED),
                target,localModelId,explicit,immediate=true
            )
        } catch (error: Exception) {
            controller.error(error)
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).heightIn(max = 620.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
        shadowElevation = 12.dp,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(uiText(R.string.action_hearth_translate), style = MaterialTheme.typography.titleLarge)
                    Text(label, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, uiText(R.string.ui_close_bbfa7))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { picking = "source" }, modifier = Modifier.weight(1f),
                    enabled = sourceChoices.isNotEmpty()) {
                    Text(LanguageCatalog.option(source).nativeName, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics {
                            contentDescription = uiText(R.string.ui_source_language_c951f) + ": " +
                                LanguageCatalog.option(source).label
                        })
                }
                IconButton(onClick = { changePair(target,source) }) {
                    Icon(Icons.AutoMirrored.Filled.CompareArrows, uiText(R.string.ui_swap_languages_efa6c))
                }
                OutlinedButton(onClick = { picking = "target" }, modifier = Modifier.weight(1f),
                    enabled = targetChoices.isNotEmpty()) {
                    Text(LanguageCatalog.option(target).nativeName, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics {
                            contentDescription = uiText(R.string.ui_translate_to_a1ba6) + ": " +
                                LanguageCatalog.option(target).label
                        })
                }
            }
            Text(uiText(R.string.ui_original_c0a80), style = MaterialTheme.typography.labelLarge)
            SelectionContainer {
                Text(selectedText, modifier = Modifier.heightIn(max = 130.dp)
                    .verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyMedium)
            }
            HorizontalDivider()
            Text(uiText(R.string.ui_translation_ac26a), style = MaterialTheme.typography.labelLarge)
            if (state.busy) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(modifier = Modifier.heightIn(max = 22.dp))
                Text(uiText(R.string.ui_translating_ae47b))
            }
            if (output.isNotBlank()) SelectionContainer {
                Text(output, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (advanced) state.executionInfo?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant) }
            state.error?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.canRetryOnCpu) TextButton(onClick = {
                        try { ConversationTranslationSettings.setAcceleration(context,
                            com.sal7one.common_jni.translation.TranslationAcceleration.CPU); retry++ }
                        catch (e: Exception) { controller.error(e) }
                    }) { Text(uiText(R.string.translation_acceleration_retry_cpu)) }
                    TextButton(onClick = { retry++ }) { Text(uiText(R.string.ui_retry_9f5cd)) }
                    TextButton(onClick = {onOpenFull(source,target,output)}) {
                        Text(uiText(R.string.action_hearth_translate_open_full))
                    }
                }
            }
            if(!ready){
                Text(t("尚未準備此語言方向的翻譯資源","Translation resources are not ready for this pair"))
                Button(onClick={prepare=true},modifier=Modifier.fillMaxWidth()){Text(t("準備資源","Prepare resources"))}
            }
            if (output.isNotBlank()) Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { onCopy(output) }) { Text(uiText(R.string.ui_copy_af74f)) }
                if (canReplace) OutlinedButton(onClick = { onReplace(output) }) {
                    Text(uiText(R.string.action_hearth_translate_replace))
                }
            }
            TextButton(onClick={onOpenFull(source,target,output)}){Text(t("在 Hearth 中使用","Use in Hearth"))}
        }
    }
    if(prepare)com.sal7one.transiber.ui.components.FeatureOptionsSheet(t("準備翻譯資源","Prepare translation resources"),{prepare=false}){
        com.sal7one.transiber.ui.resources.PrepareLanguages(inventory,listOf(source to target),{
            context.startActivity(com.sal7one.transiber.platform.android.runtime.AppEntryPort.intent(context).putExtra("page",2).putExtra("returnToReading",true))
        },preferences=explicit?.let{mapOf((source to target) to it)}.orEmpty())
        if(ready)Button(onClick={prepare=false;retry++}){Text(t("繼續翻譯","Continue translating"))}
    }

    picking?.let { which ->
        QuickLanguageDialog(
            title = uiText(if (which == "source") R.string.ui_source_language_c951f
                else R.string.ui_translate_to_a1ba6),
            selected = if (which == "source") source else target,
            codes = if (which == "source") sourceChoices else targetChoices,
            onSelect = { code ->
                if (which == "source") changePair(code,target) else changePair(source,code)
                picking = null
            },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun QuickLanguageDialog(
    title: String,
    selected: String,
    codes: Set<String>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest=onDismiss,properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(),color=MaterialTheme.colorScheme.surface){
            com.sal7one.transiber.ui.continuous.captions.LanguagePickerContent(
                title=title,choices=com.sal7one.transiber.features.captions.CaptionLanguageChoices(codes,""),
                selected=selected,onSelect=onSelect,onDismiss=onDismiss)
        }
    }
}
