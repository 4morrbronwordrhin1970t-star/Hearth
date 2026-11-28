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

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
internal fun TypedTranslateScreen(onModels: ()->Unit,onConnections: ()->Unit,onVoices: ()->Unit,sharedText: String?=null,translateSharedTextImmediately: Boolean=false,onShareConsumed: ()->Unit={}, quickWorkspace:Boolean=false, onSpeak:(String,String)->Unit={_,_->}, onFace:(String,String)->Unit={_,_->}, onCamera:()->Unit={}, onLive:()->Unit={}) {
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
    val label=remember(connectionRevision,localModelId){ConversationTranslationSettings.label(context,localModelId)}
    var resumeRevision by remember {mutableIntStateOf(0)}
    var retryRequest by remember {mutableIntStateOf(0)}
    val requestPolicy=remember {TypedTranslationRequestPolicy()}
    val controller=remember {TypedTranslationController(context)};val state by controller.state.collectAsState()
    val voice=remember {VoicePlayer(context){active,error->speaking=active;if(error!=null)voiceError=error}}
    val localGraph=remember(connectionRevision,localModelId,resumeRevision){ConversationTranslationSettings.localGraph(context,localModelId)}
    val languages=remember(connectionRevision,localModelId,resumeRevision){localGraph?.languages ?: ConversationTranslationSettings.languages(context,localModelId)}
    val selectableSources=remember(localGraph,languages,connectionRevision,localModelId){
        if(localGraph!=null) languages.filter { localGraph.targets(it).isNotEmpty() }.toSet()
        else languages.filter { a->languages.any { b->ConversationTranslationSettings.supports(context,localModelId,a,b) } }.toSet()
    }
    val selectableTargets=remember(localGraph,languages,source,connectionRevision,localModelId){
        localGraph?.targets(source) ?: languages.filter { ConversationTranslationSettings.supports(context,localModelId,source,it) }.toSet()
    }
    val isLocal=ConversationTranslationSettings.provider(ConversationTranslationSettings.selected(context))==null
    val installed=remember(connectionRevision,localModelId,resumeRevision){TranslationOptions.installed(context,localModelId)}
    val needsSetup=isLocal && !installed && localGraph==null
    val pairReady=!needsSetup && source!=target && target in selectableTargets
    val starterMissing=remember(connectionRevision,resumeRevision){com.sal7one.hearth.core.modules.StarterModels.parts.any { part ->
        com.sal7one.common_jni.translation.Ct2Catalog.find(part.id)?.let { Ct2Package.installed(context,it) } != true
    }}
    var showStarter by remember {mutableStateOf(false)}
    var showOfflineTasks by remember {mutableStateOf(false)}
    val chinese=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(chinese)cn else en
    fun update(immediate: Boolean=false) {
        if(!pairReady){controller.clear();return}
        voice.stop();voiceError=null
        try {controller.update(text,source,target,if(text.isBlank())null else ConversationTranslationSettings.snapshot(context,localModelId),immediate)}catch(e: Exception){controller.clear();controller.error(e)}
    }
    LaunchedEffect(text,source,target,automatic,connectionRevision,localModelId,resumeRevision,retryRequest,sharedText,pairReady) {
        // Consume incoming shared input and its temporary send policy before
        // scheduling any request; an old automatic preference cannot send it.
        if (sharedText != null || !pairReady) return@LaunchedEffect
        when(requestPolicy.takeAction(automatic,connectionRevision)) {
            TypedTranslationRequestPolicy.Action.IMMEDIATE -> update(true)
            TypedTranslationRequestPolicy.Action.DEBOUNCED -> update()
            TypedTranslationRequestPolicy.Action.CLEAR -> controller.clear()
            TypedTranslationRequestPolicy.Action.KEEP -> Unit
        }
    }
    DisposableEffect(lifecycle){val observer=LifecycleEventObserver {_,event->if(event==Lifecycle.Event.ON_STOP){voice.stop();controller.pause()};if(event==Lifecycle.Event.ON_START)resumeRevision++};lifecycle.lifecycle.addObserver(observer);onDispose {lifecycle.lifecycle.removeObserver(observer);voice.close();controller.close()}}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            InputChip(false,{picker="source"},label={Text(LanguageCatalog.option(source).nativeName)},modifier=Modifier.semantics {contentDescription=uiText(UiR.string.ui_source_language_1_s_a8c77, uiText.languageName(source))})
            IconButton(onClick={TypedTranslationSettings.swap(context);text=state.output.takeIf(String::isNotBlank) ?: text}) {Icon(Icons.AutoMirrored.Filled.CompareArrows,uiText(UiR.string.ui_swap_languages_efa6c))}
            InputChip(false,{picker="target"},label={Text(LanguageCatalog.option(target).nativeName)},modifier=Modifier.semantics {contentDescription=uiText(UiR.string.ui_translation_language_1_s_3ac30, uiText.languageName(target))})
        }
        if(needsSetup) {
            Text(t("需要先准备离线翻译模型。","Offline translation needs a model."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick={showStarter=true}){Text(t("准备翻译模型","Set up translation"))}
        }
        if(ConversationTranslationSettings.provider(ConversationTranslationSettings.selected(context))!=null)
            Text(if(automatic)uiText(UiR.string.ui_text_is_sent_to_1_s_after_you_pause_typing_4e428, label) else uiText(UiR.string.ui_text_is_sent_to_1_s_when_you_tap_translate_b5f12, label),style=MaterialTheme.typography.bodySmall)
        TextField(text,{ value -> text=value.take(3000);inputOrigin=inputOrigin.edited(text)},label={Text(uiText(UiR.string.ui_enter_text_9c05f))},minLines=4,maxLines=10,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth().padding(top=2.dp).glassPanel(),
            colors=TextFieldDefaults.colors(focusedContainerColor=Color.Transparent,unfocusedContainerColor=Color.Transparent,
                focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent),
            trailingIcon={if(text.isNotBlank())IconButton(onClick={text="";inputOrigin=TypedInputOrigin.TYPED;controller.clear();voice.stop()}){Icon(Icons.Default.Clear,uiText(UiR.string.ui_clear_text_19135))}},
            supportingText={if(text.length>2700)Text("${text.length}/3000")})
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Button(onClick={update(true)},enabled=text.isNotBlank() && pairReady,modifier=Modifier.heightIn(min=52.dp)){Text(uiText(UiR.string.ui_translate_2be17))}
            if(quickWorkspace) {
                IconButton(onClick={if(needsSetup)showStarter=true else onSpeak(source,target)},enabled=needsSetup || pairReady) {Icon(Icons.Default.Mic,t("语音翻译","Speak to translate"))}
                IconButton(onClick=onCamera) {Icon(Icons.Default.CameraAlt,t("相机翻译","Camera translation"))}
                IconButton(onClick={if(needsSetup)showStarter=true else onFace(source,target)},enabled=needsSetup || pairReady) {Icon(Icons.Default.Forum,uiText(UiR.string.ui_face_to_face_c104d))}
            }
            ReadAloudButtons(uiText(UiR.string.ui_original_c0a80),text.isNotBlank(),{system->voiceError=null;voice.speak(text,source,if(system)com.sal7one.transiber.voice.VoicePlaybackMode.SYSTEM else com.sal7one.transiber.voice.VoicePlaybackMode.CUSTOM)},onVoices)
        }
        Card(Modifier.fillMaxWidth().glassPanel(), colors=CardDefaults.cardColors(containerColor=Color.Transparent,contentColor=MaterialTheme.colorScheme.onSurface)) {Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(uiText(UiR.string.ui_translation_ac26a),style=MaterialTheme.typography.titleMedium)
            if(!pairReady)Text(t("请选择可用的翻译语言。","Choose a supported language pair."))
            if(state.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if (advanced) state.executionInfo?.let { Text(it, style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant) }
            SelectionContainer {Text(state.output.ifBlank {if(state.busy)uiText(UiR.string.ui_translating_ae47b) else uiText(UiR.string.ui_your_translation_appears_here_aa064)},style=MaterialTheme.typography.headlineSmall)}
            if(state.output.isNotBlank())FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                ReadAloudButtons(uiText(UiR.string.ui_translation_ac26a),onPlay={system->voiceError=null;voice.speak(state.output,target,if(system)com.sal7one.transiber.voice.VoicePlaybackMode.SYSTEM else com.sal7one.transiber.voice.VoicePlaybackMode.CUSTOM)},onSetup=onVoices)
                TextButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(uiText(UiR.string.ui_translation_ac26a),state.output))}){Text(uiText(UiR.string.ui_copy_af74f))}
            }
        }}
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
            choices=CaptionLanguageChoices(if(which=="source")selectableSources else selectableTargets,uiText(UiR.string.ui_1_s_choose_an_explicit_supported_language_eea04, label)),
            onSelect={if(which=="source")TypedTranslationSettings.source(context,it) else TypedTranslationSettings.target(context,it);picker=null},onDismiss={picker=null})}
    }}
    if(showStarter) FeatureOptionsSheet(t("准备翻译模型","Set up translation"),{showStarter=false}) {
        StarterTranslationCard(onModels={showStarter=false;onModels()}){showStarter=false;resumeRevision++}
    }
    if(showOfflineTasks) FeatureOptionsSheet(t("图片与语音任务","Image and voice tasks"),{showOfflineTasks=false}) {
        com.sal7one.transiber.extensions.OfflineExtensionsPanel()
    }
    if(options)FeatureOptionsSheet(uiText(UiR.string.ui_translation_settings_2aee9), {options=false}, optionsScroll) {
        if(quickWorkspace) {
            FeatureAction(t("实时字幕","Live captions"), Icons.Default.ClosedCaption, {options=false;onLive()})
            FeatureAction(t("图片与语音文件","Image and audio files"), Icons.Default.CameraAlt, {options=false;showOfflineTasks=true})
        }
        TextButton(onClick={options=false;onModels()}){Text(t("更多语言与模型","More languages & models"))}
        if(starterMissing && isLocal) TextButton(onClick={options=false;showStarter=true}){Text(t("准备常用语言和拉丁语模型","Prepare common languages and Latin"))}
        if (!advanced) {
            Text(label, style=MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick=onModels,modifier=Modifier.fillMaxWidth()) {
                Text(uiText(UiR.string.progressive_change_bundle))
            }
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
