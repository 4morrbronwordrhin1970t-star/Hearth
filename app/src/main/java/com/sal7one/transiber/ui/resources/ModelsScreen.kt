package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.platform.android.localization.message
import com.sal7one.transiber.platform.android.localization.modelSection
import com.sal7one.transiber.platform.android.registry.ModelEngineType
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifactCatalog
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModels
import com.sal7one.transiber.platform.android.resources.recognition.captionEngine
import com.sal7one.transiber.platform.android.storage.SetupMode
import com.sal7one.transiber.platform.android.storage.UserPreferences
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.transiber.ui.settings.rememberSetupMode
import com.sal7one.transiber.ui.settings.setup.ManagedModelSourcesUi
import com.sal7one.transiber.ui.settings.setup.PortableSetupUi

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.platform.android.runtime.ByokPolicy




import kotlinx.coroutines.*

/** One library: bundles are the simple entry, the same model cards serve both setup modes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(onDownloads: () -> Unit = {}, onVoices: () -> Unit = {}, initialSection: String = "Speech", entryRevision: Int = 0,
    openIntegrity: Boolean = false, onIntegrityOpened: () -> Unit = {},
    scopedTranslationModelId: String? = null, onTranslationSelected: ((String)->Unit)? = null,
    scopedTranslationSource:String? = null,scopedTranslationTarget:String? = null,
    onBenchmark: (() -> Unit)? = null, onFiles: (() -> Unit)? = null, compact: Boolean = false,forceExpert:Boolean=false) {
    var expertLibrary by rememberSaveable {mutableStateOf(false)}
    androidx.activity.compose.BackHandler(compact && expertLibrary){expertLibrary=false}
    if(compact && !expertLibrary && !forceExpert && !openIntegrity) {
        CompactResourceLibrary(onExpert={expertLibrary=true},onDownloads=onDownloads)
        return
    }
    val text = rememberUiText()
    val context = LocalContext.current
    if (!com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context)) {
        TvCloudModelsUi(initialSection)
        return
    }
    val setupMode = rememberSetupMode()
    val scope = rememberCoroutineScope()
    val registry = remember { ModelRegistry.getInstance(context) }
    var repairRevision by rememberSaveable { mutableIntStateOf(0) }
    var repairEngine by rememberSaveable { mutableStateOf<CaptionEngineChoice?>(null) }
    var repairModelId by rememberSaveable { mutableStateOf<String?>(null) }
    var config by remember { mutableStateOf(CaptionOverlayConfig()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    val sections = if (onTranslationSelected != null) listOf("Translation") else listOf("Recommended", "Translation", "Speech", "Camera", "Voices")
    var section by rememberSaveable(initialSection, entryRevision) { mutableStateOf(initialSection.takeIf { it in sections } ?: sections.first()) }
    var browseAll by rememberModelBrowseBoolean("browse-all", false)
    var tools by remember { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(onTranslationSelected != null) {
        if (section !in sections) section = sections.first()
        if (sheet == "bundles") sheet = ""
    }
    LaunchedEffect(openIntegrity) {
        if (openIntegrity) { expertLibrary=true;sheet = "integrity"; onIntegrityOpened() }
    }
    LaunchedEffect(Unit) {
        try { CaptionConfigStore.config(context).collect { config = it; loaded = true } }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: e.toString() }
    }
    val update: ((CaptionOverlayConfig) -> CaptionOverlayConfig) -> Unit = { transform -> scope.launch {
        try { CaptionConfigStore.update(context, transform); error = null }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: e.toString() }
    } }
    LaunchedEffect(Unit) {
        val browse = UserPreferences.store(context, "translation-browser")
        if (browse.getBoolean("open", false)) {
            section = "Translation"; browseAll = true; browse.edit().remove("open").apply()
        }
    }
    val pages = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        if(compact && !forceExpert) TextButton(onClick={expertLibrary=false}){Text(if(context.resources.configuration.locales[0].language=="zh")"返回語言資源" else "Back to language resources")}
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDownloads) { Text(text(UiR.string.model_download_queue)) }
            Box {
                IconButton(onClick = { tools = true }) { Icon(Icons.Default.MoreVert, text(UiR.string.library_tools)) }
                DropdownMenu(tools, onDismissRequest = { tools = false }) {
                    DropdownMenuItem(text = { Text(text(UiR.string.library_portable)) }, onClick = { tools = false; sheet = "portable" })
                    DropdownMenuItem(text = { Text(text(UiR.string.library_integrity)) }, onClick = { tools = false; sheet = "integrity" })
                    if (onFiles != null) DropdownMenuItem(text = { Text(text(UiR.string.v12_file_tasks)) }, onClick = { tools = false; onFiles() })
                }
            }
        }
        ScrollableTabRow(sections.indexOf(section).coerceAtLeast(0), edgePadding = 12.dp) {
            sections.forEach { name -> Tab(section == name, onClick = { section = name }, text = { Text(if(name=="Recommended") (if(context.resources.configuration.locales[0].language=="zh") "常用模型" else "Recommended") else text.modelSection(name)) }) }
        }
        pages.SaveableStateProvider(section) {
            if (section == "Voices") {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    com.sal7one.transiber.ui.resources.VoiceSetup(onDownloads = onDownloads)
                }
            } else {
            val scroll = rememberScrollState()
            LaunchedEffect(repairRevision) { if (repairRevision > 0) scroll.scrollTo(0) }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if(section=="Recommended") { RecommendedDownloadsUi(onDownloads); return@Column }
                if (!loaded) { if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth()); return@Column }
                if (setupMode == SetupMode.ADVANCED || browseAll) {
                    TextButton(onClick = { sheet = "speed" }) { Text(text(UiR.string.model_speed_title)) }
                }
                when (section) {
                    "Speech" -> com.sal7one.transiber.ui.settings.SettingsSpeechLocalUi(config, repairRevision, repairEngine, showFullLibrary = true, update = update)
                    "Translation" -> com.sal7one.transiber.ui.settings.SettingsTranslateLocalUi(config.copy(localTranslationModelId=scopedTranslationModelId ?: config.localTranslationModelId),
                        { change -> update { current -> change(current).copy(mode = current.mode, localTranslationEnabled = current.localTranslationEnabled) } },
                        includeLegacy = true, showCaptionControls = false, repairRevision = repairRevision, repairModelId = repairModelId, showFullLibrary = true,onLocalModelSelected=onTranslationSelected,selectionSource=scopedTranslationSource,selectionTarget=scopedTranslationTarget)
                    "Camera" -> com.sal7one.transiber.ui.settings.SettingsOcrLocalUi(onDownloads)
                }
            }
            }
        }
    }
    if (sheet.isNotEmpty()) ModalBottomSheet(onDismissRequest = { sheet = "" }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (sheet) {
                "speed" -> ModelSpeedPanel(section, onBenchmark?.let { open -> { sheet = ""; open() } })
                "portable" -> PortableSetupUi(
                    onSpeechModels = { browseAll = true; section = "Speech"; sheet = "" },
                    onTranslationModels = { browseAll = true; section = "Translation"; sheet = "" },
                    onVoices = { sheet = ""; section = "Voices" }, onDownloads = { sheet = ""; onDownloads() })
                "integrity" -> ManagedModelSourcesUi(initialExpanded = true, onImport = { id -> scope.launch {
                    try {
                    if (com.sal7one.transiber.platform.android.registry.speech.VoiceCatalog.find(id) != null || id.startsWith("voice-magpie-tokenizer")) {
                        sheet = ""; section = "Voices"; return@launch
                    }
                    if (com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog.find(id) != null) {
                        section = "Camera"; sheet = ""; repairRevision++; return@launch
                    }
                    val registered = registry.getModel(id)
                    val translator = com.sal7one.common_jni.translation.TranslationCatalog.models.firstOrNull { it.id == id }
                    val ct2 = com.sal7one.common_jni.translation.Ct2Catalog.find(id)
                    val pair = com.sal7one.transiber.platform.android.resources.translation.MarianPackage.pairs.firstOrNull { it.id == id || it.treeSha256 == registered?.digest?.hex }
                    if (translator != null || ct2 != null || pair != null || registered?.engineType == ModelEngineType.TRANSLATE) {
                        section = "Translation"; repairModelId = translator?.id ?: ct2?.id ?: pair?.id ?: id
                    } else {
                        section = "Speech"
                        repairEngine = when (registered?.engineType) {
                            ModelEngineType.WHISPER -> CaptionEngineChoice.WHISPER
                            ModelEngineType.VOSK -> CaptionEngineChoice.VOSK
                            else -> SpeechArtifactCatalog.find(id)?.engine ?: withContext(Dispatchers.IO) {
                                LocalSpeechModels(java.io.File(context.filesDir, "speech-models")).inspect().models.firstOrNull { it.id == id }?.profile?.captionEngine
                            } ?: config.engine.takeIf { config.modelId == id }
                        }
                        if (repairEngine == null) error = "Choose the model family for $id, then import a verified replacement."
                    }
                    browseAll = true; sheet = ""; repairRevision++
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.message ?: e.toString(); sheet = "" }
                } })
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}
