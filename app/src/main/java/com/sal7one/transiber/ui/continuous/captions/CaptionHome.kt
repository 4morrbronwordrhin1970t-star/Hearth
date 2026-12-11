package com.sal7one.transiber.ui.continuous.captions

import com.sal7one.transiber.platform.android.runtime.CaptionSessionPort
import com.sal7one.transiber.features.captions.CaptionLanguages
import com.sal7one.transiber.platform.android.runtime.cloudSpeechKeyRequired
import com.sal7one.transiber.platform.android.localization.message
import com.sal7one.transiber.platform.android.localization.title
import com.sal7one.transiber.ui.i18n.title
import com.sal7one.transiber.platform.android.localization.uiText
import com.sal7one.transiber.platform.android.registry.ModelEngineType
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModel
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModels
import com.sal7one.transiber.platform.android.resources.recognition.label
import com.sal7one.transiber.platform.android.localization.label
import com.sal7one.transiber.ui.i18n.label
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.storage.ModelSourceBindings
import com.sal7one.transiber.platform.android.storage.SetupMode
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionMode
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.captions.CaptionSource
import com.sal7one.transiber.platform.android.storage.cloud.ApiKeyStore
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.transiber.ui.settings.rememberSetupMode

import com.sal7one.transiber.R as UiR

import androidx.compose.foundation.layout.*
import com.sal7one.transiber.ui.theme.glassPanel
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.saveable.rememberSaveable
import com.sal7one.transiber.ui.components.FeatureAction
import com.sal7one.transiber.ui.components.FeatureOptionsSheet
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.semantics.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle



import com.sal7one.transiber.ui.settings.setup.AdvancedSetupLink
import kotlinx.coroutines.*
import java.io.File

/** Everyday controls only. Installation and provider configuration belong to Setup. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CaptionHome(
    onModels: () -> Unit,
    onCloud: () -> Unit,
    onHistory: () -> Unit,
    onPresets: () -> Unit = onModels,
    onSettings: () -> Unit = onModels,
    onTranslationModels: () -> Unit = onModels,
    onDownloads:()->Unit=onModels,
) {
    val uiText = rememberUiText()

    val context = LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val basic = rememberSetupMode() == SetupMode.BASIC
    val scope = rememberCoroutineScope()
    var options by rememberSaveable { mutableStateOf(false) }
    var preparation by rememberSaveable{mutableStateOf<String?>(null)}
    var replaceReading by rememberSaveable{mutableStateOf(false)}
    val optionsScroll = rememberScrollState()
    val registry = remember { ModelRegistry.getInstance(context) }
    val registered by registry.registeredModels.collectAsStateWithLifecycle()
    val running by CaptionSessionPort.running.collectAsStateWithLifecycle()
    var config by remember { mutableStateOf<CaptionOverlayConfig?>(null) }
    var speech by remember { mutableStateOf<List<LocalSpeechModel>?>(null) }
    var speechLoadError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saveFailed by remember { mutableStateOf(false) }
    var pendingWrite by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(Unit) {
        CaptionConfigStore.config(context).collect { config = it }
    }
    val bindings by ModelSourceBindings.checks.collectAsStateWithLifecycle()
    val resumed = rememberCaptionSetupResumeRevision()
    val cfg = config
    if (cfg == null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
    val usesSpeechPackage = cfg.effectiveEngine.speechBackend != null
    if (usesSpeechPackage) LaunchedEffect(registered, bindings, resumed) {
        try {
            speech = withContext(Dispatchers.IO) {
                LocalSpeechModels(File(context.filesDir, "speech-models")).list()
            }
            speechLoadError = null
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { speechLoadError = e.message ?: e.toString() }
    }
    val engineChecking = usesSpeechPackage && speech == null && speechLoadError == null
    fun update(transform: (CaptionOverlayConfig) -> CaptionOverlayConfig) {
        config = transform(config ?: cfg)
        saveFailed = false
        val previous = pendingWrite
        pendingWrite = scope.launch {
            previous?.join()
            try { CaptionConfigStore.update(context, transform); saveFailed = false }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { saveFailed = true; error = e.message ?: e.toString() }
        }
    }
    val isCloud = cfg.effectiveEngine == CaptionEngineChoice.CLOUD
    val keyReady = if (!ByokPolicy.FEATURE_BYOK) false else when (CloudConfigStore.sttMode(context)) {
        CloudConfigStore.SttMode.STREAMING_SONIOX -> ApiKeyStore.getSonioxKey(context).isNotBlank()
        CloudConfigStore.SttMode.STREAMING_ELEVENLABS -> ApiKeyStore.getElevenLabsKey(context).isNotBlank()
        CloudConfigStore.SttMode.STREAMING_DEEPGRAM -> ApiKeyStore.getDeepgramKey(context).isNotBlank()
        CloudConfigStore.SttMode.STREAMING_ASSEMBLYAI -> ApiKeyStore.getAssemblyAiKey(context).isNotBlank()
        else -> !com.sal7one.transiber.platform.android.runtime.cloudSpeechKeyRequired(CloudConfigStore.sttMode(context),CloudConfigStore.provider(context)) || ApiKeyStore.hasOpenAiKey(context)
    }
    val requested=cfg.streamLanguage
    val actualSource=CaptionLanguages.source(cfg,CloudConfigStore.sttMode(context),rememberCaptionLanguageModel(cfg))
    val sourceReady=requested in setOf("auto","model","und","mul","") || actualSource.accepts(requested)
    val engineReady = sourceReady && when {
        isCloud -> keyReady
        usesSpeechPackage -> speech.orEmpty().any {
            it.profile.backend == cfg.effectiveEngine.speechBackend && (cfg.modelId.isBlank() || cfg.modelId == it.id)
        }
        else -> registered.any { it.isValid && (cfg.modelId.isBlank() || cfg.modelId == it.id) &&
            it.engineType == if (cfg.effectiveEngine == CaptionEngineChoice.VOSK) ModelEngineType.VOSK else ModelEngineType.WHISPER }
    }
    val translationReadiness = rememberCaptionTranslationReadiness(cfg, CloudConfigStore.sttMode(context))
    val needsTranslator = !translationReadiness.ready
    val localModelId=com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings.localModel(context,cfg.localTranslationModelId)
    val inventory=com.sal7one.transiber.ui.resources.rememberLanguageInventory(localModelId,com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context))
    val session by CaptionSessionPort.session.collectAsStateWithLifecycle()
    if(running){
        CaptionRunningPage(cfg,session,onHistory,onSettings)
        return
    }
    suspend fun startSession(){
        pendingWrite?.join()
        if(!saveFailed && engineReady)com.sal7one.transiber.platform.android.runtime.AppEntryPort.startCaptions(context,config!!.source)
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(uiText(UiR.string.ui_what_would_you_like_to_hear_dba27),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Column(Modifier.fillMaxWidth().glassPanel().padding(20.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
            HomeChips(uiText(UiR.string.ui_audio_acdac), if (cfg.source == CaptionSource.MIC) uiText(UiR.string.ui_microphone_24280) else uiText(UiR.string.ui_device_audio_c5702),
                listOf(uiText(UiR.string.ui_device_audio_c5702) to CaptionSource.PLAYBACK_CAPTURE, uiText(UiR.string.ui_microphone_24280) to CaptionSource.MIC), enabled = !running) {
                update { c -> c.copy(source = it) }
            }
            HomeChips(uiText(UiR.string.ui_show_d97d1), if (cfg.mode == CaptionMode.CAPTIONS) uiText(UiR.string.ui_original_captions_9d268) else uiText(UiR.string.ui_translation_ac26a),
                listOf(uiText(UiR.string.ui_original_captions_9d268) to CaptionMode.CAPTIONS, uiText(UiR.string.ui_translation_ac26a) to CaptionMode.TRANSLATE), enabled = !running) { mode ->
                update { it.withCaptionMode(mode) }
            }
            }
            Column(Modifier.fillMaxWidth().glassPanel().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CaptionLanguageFields(cfg, ::update, enabled = !running, compact = true,onDownloads=onDownloads)
                if(cfg.mode==CaptionMode.TRANSLATE){
                val displays=com.sal7one.transiber.features.captions.CaptionDisplay.entries
                val labels=listOf(t("原文","Original"),t("譯文","Translation"),t("原文及譯文","Both"))
                HomeChips(t("字幕顯示","Caption display"),labels[cfg.display.ordinal],displays.zip(labels).map{(d,l)->l to d},!running){display->update{it.copy(display=display)}}
            }
            }
            FeatureAction(t("字幕記錄","Caption history"),Icons.Default.History,onHistory)
            FeatureAction(uiText(UiR.string.v11_caption_settings), Icons.Default.Tune, onSettings, detail = if (isCloud) uiText(UiR.string.ui_1_s_audio_sent_to_your_provider_db1f9, uiText.label(cfg.effectiveEngine)) else uiText(UiR.string.ui_1_s_on_this_phone_0832f, uiText.label(cfg.effectiveEngine)))
            if (engineChecking) Text(uiText(UiR.string.setup_bundle_preparing), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else if (!engineReady && speechLoadError == null) Text(if (isCloud) uiText(UiR.string.ui_connect_your_cloud_provider_to_start_14c5d) else uiText(UiR.string.ui_choose_a_speech_model_to_start_53e5a))
            if (!engineChecking && needsTranslator) Text(translationReadiness.detail,
                color = if (translationReadiness.checking) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (!engineChecking && needsTranslator && !translationReadiness.checking) TextButton(onClick = { preparation="translation" }) { Text(uiText(UiR.string.ui_set_up_translation_1d214)) }
            (error ?: speechLoadError.takeIf { usesSpeechPackage })?.let { Text(it, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }

        }
        Surface(color=MaterialTheme.colorScheme.surface.copy(alpha=.65f),shadowElevation = 8.dp) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Button(modifier = Modifier.weight(1f).heightIn(min = 52.dp), enabled = running || (!engineChecking && (!engineReady || !translationReadiness.checking)), onClick = {
                    when {
                        running -> CaptionSessionPort.show(context)
                        !engineReady -> if (isCloud) onCloud() else preparation="speech"
                        needsTranslator -> preparation="translation"
                        com.sal7one.transiber.platform.android.runtime.ReadingSessionPort.running.value -> replaceReading=true
                        else -> scope.launch {startSession()}
                    }
                }) { Text(when { running -> uiText(UiR.string.ui_show_captions_78946); engineChecking -> uiText(UiR.string.setup_bundle_preparing); !engineReady && isCloud -> uiText(UiR.string.ui_connect_cloud_663c4); !engineReady -> uiText(UiR.string.ui_choose_a_model_fefb3); translationReadiness.checking -> translationReadiness.detail; needsTranslator -> uiText(UiR.string.ui_set_up_translation_1d214); else -> uiText(UiR.string.ui_start_captions_68e1c) }) }
                if (running) IconButton(onClick = { CaptionSessionPort.stop(context) }, modifier = Modifier.size(52.dp)) {
                    Icon(Icons.Default.Stop, uiText(UiR.string.ui_stop_captions_58b64))
                }
            }
        }
    }
    if(replaceReading)AlertDialog(onDismissRequest={replaceReading=false},title={Text(t("停止螢幕翻譯並開始字幕？","Stop screen translation and start captions?"))},
        text={Text(t("目前螢幕擷取會停止，已儲存的任務結果仍保留。","Current screen capture will stop. Saved task results remain."))},
        confirmButton={TextButton(onClick={replaceReading=false;scope.launch{startSession()}}){Text(t("繼續","Continue"))}},dismissButton={TextButton(onClick={replaceReading=false}){Text(t("取消","Cancel"))}})
    preparation?.let{kind->FeatureOptionsSheet(t("準備資源","Prepare resources"),{preparation=null}){
        if(kind=="speech"){
            val resourceManager=remember(context){com.sal7one.transiber.platform.android.resources.ResourceManager.get(context)}
            val resources by resourceManager.state.collectAsState()
            val code=cfg.streamLanguage
            com.sal7one.transiber.ui.resources.CompactSpeechResources(code,cfg,onDownloads,captionSelection=true,onCaptionModel={id->
                resources.snapshot?.speechBindings?.get(id)?.let{binding->
                    update{it.copy(engine=binding.engine,modelId=binding.installedId,speechSelectionRevision=it.speechSelectionRevision+1)}
                }
            })
            TextButton(onClick=onModels){Text(t("其他語音辨識模型","Other recognition models"))}
        }else{
            if(cfg.streamLanguage !in setOf("auto","model","und","")){
                com.sal7one.transiber.ui.resources.PrepareLanguages(inventory,listOf(cfg.streamLanguage to cfg.target.languageTag),onDownloads)
            }
            TextButton(onClick=onTranslationModels){Text(t("其他翻譯方式","Other translation methods"))}
        }
        TextButton(onClick=onDownloads){Text(t("下載管理","Downloads"))}
        Button(enabled=if(kind=="speech")engineReady else translationReadiness.ready,onClick={preparation=null},modifier=Modifier.fillMaxWidth()){Text(t("返回字幕設定","Return to caption setup"))}
    }}
}

@Composable
private fun <T> HomeChoice(label: String, value: String, choices: List<Pair<String, T>>, enabled: Boolean = true, onSelect: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(value, modifier = Modifier.weight(1f))
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                choices.forEach { (title, choice) -> DropdownMenuItem(
                    text = { Text(title) },
                    modifier = Modifier.semantics { selected = title == value },
                    onClick = { expanded = false; onSelect(choice) }) }
            }
        }
    }
}

/** Short choices stay visible, with standard selected-state and touch-target semantics. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> HomeChips(label: String, value: String, choices: List<Pair<String, T>>, enabled: Boolean, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            choices.forEach { (title, choice) ->
                FilterChip(selected = title == value, onClick = { onSelect(choice) },
                    enabled = enabled, label = { Text(title) })
            }
        }
    }
}
