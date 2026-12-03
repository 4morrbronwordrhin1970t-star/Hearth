package com.sal7one.transiber.translation

import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.i18n.rememberUiText
import com.sal7one.transiber.i18n.languageName

import com.sal7one.transiber.ui.theme.glassPanel
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ClosedCaption
import com.sal7one.transiber.ui.components.FeatureAction
import com.sal7one.transiber.ui.components.FeatureOptionsSheet
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sal7one.common_jni.language.LanguageCatalog
import com.sal7one.transiber.caption.*
import com.sal7one.transiber.voice.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
internal fun TypedTranslateScreen(onModels: ()->Unit,onConnections: ()->Unit,onVoices: ()->Unit,onDownloads: ()->Unit = {},onFiles: ()->Unit = {},sharedText: String?=null,translateSharedTextImmediately: Boolean=false,onShareConsumed: ()->Unit={}, quickWorkspace:Boolean=false, onSpeak:(String,String)->Unit={_,_->}, onFace:(String,String)->Unit={_,_->}, onCamera:()->Unit={}, onLive:()->Unit={}) {
    val uiText = rememberUiText()

    val scope=rememberCoroutineScope()
    val advanced = com.sal7one.transiber.preferences.rememberSetupMode() == com.sal7one.transiber.preferences.SetupMode.ADVANCED
    val context=LocalContext.current;val lifecycle=LocalLifecycleOwner.current
    val preferences = rememberTypedTranslationPreferences()
    val source = preferences.source
    val target = preferences.target
    var text by rememberSaveable { mutableStateOf("") }
    var inputOrigin by rememberSaveable { mutableStateOf(TypedInputOrigin.TYPED) }
    val automatic = inputOrigin.automatic(preferences.automatic)
    LaunchedEffect(sharedText, translateSharedTextImmediately) {
        sharedText?.let {
            text = it
            inputOrigin = TypedInputOrigin.shared(translateSharedTextImmediately)
            onShareConsumed()
        }
    }
    var picker by remember {mutableStateOf<String?>(null)};var options by rememberSaveable {mutableStateOf(false)}
    val optionsScroll=rememberScrollState()
    var voiceError by remember {mutableStateOf<String?>(null)};var speaking by remember {mutableStateOf(false)}
    val config by remember {CaptionConfigStore.config(context)}.collectAsState(initial=CaptionOverlayConfig())
    val connectionRevision by ConversationTranslationSettings.revision.collectAsState()
    val localModelId = remember(connectionRevision, config.localTranslationModelId) { ConversationTranslationSettings.localModel(context, config.localTranslationModelId) }
    var resumeRevision by remember {mutableIntStateOf(0)}
    val label=remember(connectionRevision,localModelId,resumeRevision){ConversationTranslationSettings.label(context,localModelId)}
    var retryRequest by remember {mutableIntStateOf(0)}
    val requestPolicy=remember {TypedTranslationRequestPolicy()}
    val controller=remember {TypedTranslationController(context)};val state by controller.state.collectAsState()
    val voice=remember {VoicePlayer(context){active,error->speaking=active;if(error!=null)voiceError=error}}
    val isLocal=ConversationTranslationSettings.provider(ConversationTranslationSettings.selected(context))==null
    val localAllowed=com.sal7one.transiber.runtime.LocalModelPolicy.allowed(context)
    val inventory=rememberLanguageInventory(localModelId,isLocal && localAllowed)
    val plan=inventory.plan
    val installedModels=plan.installed
    val checked=inventory.checked
    var setupError by remember { mutableStateOf<String?>(null) }
    var queueBusy by remember { mutableStateOf(false) }
    var queuedPair by rememberSaveable { mutableStateOf("") }
    val cloudLanguages=remember(connectionRevision,localModelId) { ConversationTranslationSettings.languages(context,localModelId) }
    val languages=if(isLocal) plan.languages else cloudLanguages
    val selectableSources=languages+source
    val selectableTargets=languages+target
    val pairReady=source!=target && if(isLocal) localAllowed && checked && plan.canTranslate(source,target)
        else ConversationTranslationSettings.supports(context,localModelId,source,target)
    val missing=remember(plan,source,target,isLocal) { if(isLocal)plan.missing(source,target) else emptyList() }
    val canDownload=isLocal && localAllowed && checked && missing.isNotEmpty()
    val needsSetup=isLocal && checked && !pairReady
    val pairKey="$source/$target"
    var showStarter by remember {mutableStateOf(false)}
    var showOfflineTasks by remember {mutableStateOf(false)}
    val chinese=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(chinese)cn else en
    fun update(immediate: Boolean=false) {
        if(!pairReady){controller.clear();return}
        voice.stop();voiceError=null
        try {controller.update(text,source,target,if(text.isBlank())null else if(isLocal) ConversationTranslatorSnapshot(localModelId, installedModels=installedModels, jisrDialect=ConversationTranslationSettings.jisrDialect(context), acceleration=ConversationTranslationSettings.acceleration(context)) else ConversationTranslationSettings.snapshot(context,localModelId),immediate)}catch(e: Exception){controller.clear();controller.error(e)}
    }
    LaunchedEffect(text,source,target,automatic,connectionRevision,localModelId,resumeRevision,retryRequest,sharedText,pairReady,installedModels) {
        // Consume incoming shared input and its temporary send policy before
        // scheduling any request; an old automatic preference cannot send it.
        if (sharedText != null) return@LaunchedEffect
        if (!pairReady) { controller.clear(); return@LaunchedEffect }
        when(requestPolicy.takeAction(automatic,connectionRevision)) {
            TypedTranslationRequestPolicy.Action.IMMEDIATE -> update(true)
            TypedTranslationRequestPolicy.Action.DEBOUNCED -> update()
            TypedTranslationRequestPolicy.Action.CLEAR -> controller.clear()
            TypedTranslationRequestPolicy.Action.KEEP -> Unit
        }
    }
    DisposableEffect(lifecycle){val observer=LifecycleEventObserver {_,event->if(event==Lifecycle.Event.ON_STOP){voice.stop();controller.pause()};if(event==Lifecycle.Event.ON_START)resumeRevision++};lifecycle.lifecycle.addObserver(observer);onDispose {lifecycle.lifecycle.removeObserver(observer);voice.close();controller.close()}}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick={picker="source"},modifier=Modifier.weight(1f).heightIn(min=52.dp).testTag("source-language")) {
                Text(uiText.languageName(source), maxLines=2)
            }
            IconButton(onClick={TypedTranslationSettings.swap(context);text=state.output.takeIf(String::isNotBlank) ?: text}) {Icon(Icons.AutoMirrored.Filled.CompareArrows,uiText(UiR.string.ui_swap_languages_efa6c))}
            OutlinedButton(onClick={picker="target"},modifier=Modifier.weight(1f).heightIn(min=52.dp).testTag("target-language")) {
                Text(uiText.languageName(target), maxLines=2)
            }
        }
        if(ConversationTranslationSettings.provider(ConversationTranslationSettings.selected(context))!=null)
            Text(if(automatic)uiText(UiR.string.ui_text_is_sent_to_1_s_after_you_pause_typing_4e428, label) else uiText(UiR.string.ui_text_is_sent_to_1_s_when_you_tap_translate_b5f12, label),style=MaterialTheme.typography.bodySmall)
        TextField(text,{ value -> text=value.take(3000);inputOrigin=inputOrigin.edited(text)},label={Text(uiText(UiR.string.ui_enter_text_9c05f))},minLines=4,maxLines=10,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth().padding(top=2.dp).glassPanel(),
            colors=TextFieldDefaults.colors(focusedContainerColor=Color.Transparent,unfocusedContainerColor=Color.Transparent,
                focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent),
            trailingIcon={if(text.isNotBlank())IconButton(onClick={text="";inputOrigin=TypedInputOrigin.TYPED;controller.clear();voice.stop()}){Icon(Icons.Default.Clear,uiText(UiR.string.ui_clear_text_19135))}},
            supportingText={if(text.length>2700)Text("${text.length}/3000")})
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick={
                if(pairReady) update(true)
                else if(canDownload) scope.launch {
                    queueBusy=true;setupError=null
                    try {
                        withContext(Dispatchers.IO) { TranslationLanguageSetup.enqueue(context,missing) }
                        queuedPair=pairKey
                        onDownloads()
                    } catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(e:Exception){setupError=e.message ?: e.toString()}
                    finally{queueBusy=false}
                } else showStarter=true
            },enabled=!queueBusy && (if(pairReady)text.isNotBlank() else canDownload || (isLocal && checked && source!=target)),
                modifier=Modifier.heightIn(min=52.dp).testTag("translate-or-prepare")){
                Text(if(pairReady)uiText(UiR.string.ui_translate_2be17)
                    else if(!checked && isLocal)t("檢查模型中","Checking models")
                    else if(canDownload)t("下載語言 · ${(TranslationLanguageSetup.bytes(missing)+1048575)/1048576} MB","Download languages · ${(TranslationLanguageSetup.bytes(missing)+1048575)/1048576} MB")
                    else t("選擇模型","Choose model"))
            }
            ReadAloudButtons(uiText(UiR.string.ui_original_c0a80),text.isNotBlank(),{system->voiceError=null;voice.speak(text,source,if(system)com.sal7one.transiber.voice.VoicePlaybackMode.SYSTEM else com.sal7one.transiber.voice.VoicePlaybackMode.CUSTOM)},onVoices)
        }
        Card(Modifier.fillMaxWidth().glassPanel(), colors=CardDefaults.cardColors(containerColor=Color.Transparent,contentColor=MaterialTheme.colorScheme.onSurface)) {Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(uiText(UiR.string.ui_translation_ac26a),style=MaterialTheme.typography.titleMedium)
            if(!pairReady && isLocal)Text(when {
                !checked -> t("正在檢查已安裝語言","Checking installed languages")
                source==target -> t("請選擇不同的目標語言","Choose a different target language")
                queuedPair==pairKey -> t("已加入下載佇列，安裝後可直接翻譯。","Queued. Translation becomes available after installation.")
                canDownload -> t("此語言尚未下載，選擇上方下載即可。","This language is not downloaded yet. Download above.")
                else -> t("目前沒有可下載的翻譯路線。","No downloadable route is available.")
            },style=MaterialTheme.typography.bodyMedium)
            if(state.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if (advanced) state.executionInfo?.let { Text(it, style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant) }
            SelectionContainer {Text(state.output.ifBlank {if(state.busy)uiText(UiR.string.ui_translating_ae47b) else uiText(UiR.string.ui_your_translation_appears_here_aa064)},style=MaterialTheme.typography.headlineSmall)}
            if(state.output.isNotBlank())FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ReadAloudButtons(uiText(UiR.string.ui_translation_ac26a),onPlay={system->voiceError=null;voice.speak(state.output,target,if(system)com.sal7one.transiber.voice.VoicePlaybackMode.SYSTEM else com.sal7one.transiber.voice.VoicePlaybackMode.CUSTOM)},onSetup=onVoices)
                TextButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(uiText(UiR.string.ui_translation_ac26a),state.output))}){Text(uiText(UiR.string.ui_copy_af74f))}
            }
        }}
        (setupError ?: inventory.error)?.let {Text(it,color=MaterialTheme.colorScheme.error)}
        if(queuedPair==pairKey && !pairReady) TextButton(onClick=onDownloads){Text(uiText(UiR.string.model_download_queue))}
        TextButton(onClick=onFiles){Text(uiText(UiR.string.v12_file_tasks))}
        if(advanced && !quickWorkspace) FeatureAction(uiText(UiR.string.ui_translation_settings_2aee9), Icons.Default.Tune, { options=true }, detail=label)
        else TextButton(onClick={options=true}){Text(t("翻译设置","Translation settings"))}
        if(speaking)OutlinedButton(onClick=voice::stop){Text(uiText(UiR.string.ui_stop_speech_3f0d2))}
        (voiceError ?: state.error)?.let {Text(it,color=MaterialTheme.colorScheme.error,modifier=Modifier.semantics {liveRegion=LiveRegionMode.Polite})}
        if(state.canRetryOnCpu)OutlinedButton(onClick={
            try {
                ConversationTranslationSettings.setAcceleration(context,com.sal7one.common_jni.translation.TranslationAcceleration.CPU)
                requestPolicy.requestImmediateAfter(ConversationTranslationSettings.revision.value)
                retryRequest++
            }
            catch(e: Exception){controller.error(e)}
        }){Text(uiText(UiR.string.translation_acceleration_retry_cpu))}
    }
    picker?.let {which->Dialog(onDismissRequest={picker=null},properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {LanguagePickerContent(
            title=if(which=="source")uiText(UiR.string.ui_source_language_c951f) else uiText(UiR.string.ui_translate_to_a1ba6),selected=if(which=="source")source else target,
            choices=CaptionLanguageChoices(if(which=="source")selectableSources else selectableTargets,t("先選語言，需要時再下載。","Choose a language first; download only when needed.")),
            status={code ->
                val from=if(which=="source")code else source
                val to=if(which=="target")code else target
                when {
                    from==to -> t("相同語言","Same language")
                    isLocal && plan.canTranslate(from,to) -> t("已下載","Downloaded")
                    isLocal && plan.canDownload(from,to) -> t("可下載","Available to download")
                    !isLocal && ConversationTranslationSettings.supports(context,localModelId,from,to) -> t("可用","Available")
                    else -> t("此方向暫不支援","Direction unavailable")
                }
            },
            onSelect={if(which=="source")TypedTranslationSettings.source(context,it) else TypedTranslationSettings.target(context,it);picker=null},onDismiss={picker=null})}
    }}
    if(showStarter) FeatureOptionsSheet(t("准备翻译模型","Set up translation"),{showStarter=false}) {
        StarterTranslationCard(onModels={showStarter=false;onModels()}){showStarter=false;resumeRevision++}
    }
    if(showOfflineTasks) FeatureOptionsSheet(t("图片与语音任务","Image and voice tasks"),{showOfflineTasks=false}) {
        com.sal7one.transiber.extensions.OfflineExtensionsPanel()
    }
    if(options)FeatureOptionsSheet(uiText(UiR.string.ui_translation_settings_2aee9), {options=false}, optionsScroll) {
        TextButton(onClick={options=false;onModels()}){Text(t("管理翻譯模型","Manage translation models"))}
        if (!advanced) {
            Text(label, style=MaterialTheme.typography.titleMedium)
        }
        if (advanced) TranslatorChooser(ConversationTranslationSettings.selected(context),localModelId,
            uiText(UiR.string.ui_used_by_typed_text_conversation_and_face_to_face_a208e),source,target,onModels=onModels,
            onSelect={provider,model->scope.launch {
                try { ConversationTranslationSettings.select(context,provider,model) }
                catch(e: kotlinx.coroutines.CancellationException){throw e}
                catch(e: Exception){controller.error(e)}
            }})
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            Text(uiText(UiR.string.ui_translate_as_i_type_e7304),Modifier.weight(1f))
            Switch(automatic,{ enabled -> TypedTranslationSettings.automatic(context,enabled);inputOrigin=TypedInputOrigin.TYPED},modifier=Modifier.semantics {contentDescription=uiText(UiR.string.ui_translate_as_i_type_e7304)})
        }
        OutlinedButton(onClick=onVoices,modifier=Modifier.fillMaxWidth()){Text(uiText(UiR.string.ui_voices_read_aloud_64e95))}
        if(com.sal7one.transiber.byok.ByokPolicy.FEATURE_BYOK)TextButton(onClick=onConnections){Text(uiText(UiR.string.ui_manage_cloud_connections_376a5))}
    }
}
