package com.sal7one.transiber.ui.continuous.captions

import com.sal7one.transiber.ui.components.RemoteButton
import com.sal7one.transiber.features.captions.CaptionLanguageChoices
import com.sal7one.transiber.features.captions.CaptionLanguages
import com.sal7one.transiber.features.captions.TranslationTarget
import com.sal7one.transiber.platform.android.localization.languageLabel
import com.sal7one.transiber.platform.android.localization.languageName
import com.sal7one.transiber.platform.android.localization.note
import com.sal7one.transiber.platform.android.localization.title
import com.sal7one.transiber.ui.i18n.title
import com.sal7one.transiber.platform.android.localization.uiText
import com.sal7one.transiber.ui.continuous.captions.rememberCaptionLanguageModel
import com.sal7one.transiber.platform.android.resources.recognition.label
import com.sal7one.transiber.platform.android.localization.label
import com.sal7one.transiber.ui.i18n.label
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionLanguagePicker
import com.sal7one.transiber.platform.android.storage.captions.CaptionMode
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.runtime.TvControls
import com.sal7one.transiber.ui.i18n.rememberUiText

import com.sal7one.transiber.R as UiR

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import com.sal7one.hearth.core.registry.LanguageBrowseOrder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sal7one.common_jni.language.LanguageCatalog
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore

/** Shared app entry points; overlay supplies its own in-window presentation callback. */
@Composable
fun CaptionLanguageFields(
    config: CaptionOverlayConfig,
    onChange: ((CaptionOverlayConfig) -> CaptionOverlayConfig) -> Unit,
    enabled: Boolean = true,
    showSource: Boolean = true,
    targetChoices: CaptionLanguageChoices? = null,
    onOpenOverlay: ((CaptionLanguagePicker) -> Unit)? = null,
    showTarget: Boolean = true,
    compact: Boolean = false,
    onDownloads:()->Unit={},
) {
    val uiText = rememberUiText()

    val context = LocalContext.current
    val cloudMode = CloudConfigStore.sttMode(context)
    var picker by rememberSaveable { mutableStateOf<CaptionLanguagePicker?>(null) }
    val model = rememberCaptionLanguageModel(config)
    val source = CaptionLanguages.source(config, cloudMode, model)
    val localBrowse=compact && config.engine!=CaptionEngineChoice.CLOUD &&
        com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context) && onOpenOverlay==null
    val resources=remember(context){com.sal7one.transiber.platform.android.resources.ResourceManager.get(context)}
    val snapshot=if(localBrowse)resources.state.collectAsState().value.snapshot else null
    val browseCodes=snapshot?.inventory?.registry?.languages(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION).orEmpty()
    val zh=context.resources.configuration.locales[0].language=="zh"
    var needsSpeechLanguage by rememberSaveable{mutableStateOf<String?>(null)}
    fun useSpeechModel(code:String,id:String){
        val binding=snapshot?.speechBindings?.get(id) ?: return
        onChange{it.copy(engine=binding.engine,modelId=binding.installedId,streamLanguage=code,speechSelectionRevision=it.speechSelectionRevision+1)}
        picker=null;needsSpeechLanguage=null
    }
    fun selectSource(code:String){
        if(source.accepts(code)){
            onChange{it.copy(streamLanguage=if(code=="model")"auto" else code)};picker=null;return
        }
        val inv=snapshot?.inventory ?: return
        val candidates=com.sal7one.hearth.core.routing.CapabilityRouter(inv).candidates(com.sal7one.hearth.core.registry.ModelCapability.SPEECH_RECOGNITION,code)
        val ready=candidates.firstOrNull{inv.ready(it) && snapshot.speechBindings.containsKey(it.id)}
        if(ready!=null)useSpeechModel(code,ready.id)
        else{onChange{it.copy(streamLanguage=code)};picker=null}
    }
    val target = targetChoices ?: com.sal7one.transiber.ui.resources.captionTranslationChoices(config, cloudMode)
    fun open(which: CaptionLanguagePicker) { if (onOpenOverlay != null) onOpenOverlay(which) else picker = which }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showSource) {
            val sourceCode = if(localBrowse && config.streamLanguage !in setOf("auto","model","und","mul",""))config.streamLanguage else if (source.codes == setOf("model")) "model" else CaptionLanguages.effectiveSource(config, cloudMode, model)
            LanguageField(uiText(UiR.string.ui_spoken_language_cc_c652a), sourceCode, enabled && (source.allowsSelection || browseCodes.isNotEmpty())) { open(CaptionLanguagePicker.SOURCE) }
            Text(if (compact && model.id == com.sal7one.common_jni.speech.SpeechProfile.PHONON_2_5.id && sourceCode == "auto")
                uiText(UiR.string.phonon_25_auto_source_note)
            else if (compact && config.engine == CaptionEngineChoice.CLOUD && cloudMode != CloudConfigStore.SttMode.BATCH) uiText.label(cloudMode) else if (compact) model.label else uiText.note(source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (config.streamLanguage != sourceCode && config.streamLanguage != "auto") Text(
                uiText(UiR.string.ui_saved_hint_1_s_is_not_used_by_this_mode_09131, uiText.languageName(config.streamLanguage)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (showTarget && (config.mode == CaptionMode.TRANSLATE || targetChoices != null)) {
            LanguageField(uiText(UiR.string.ui_translate_to_a1ba6), config.target.languageTag, enabled) { open(CaptionLanguagePicker.TARGET) }
            if (!target.accepts(config.target.languageTag)) Text(uiText(UiR.string.ui_choose_an_output_language_supported_by_this_setup_96051), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    picker?.let { which ->
        Dialog(onDismissRequest = { picker = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding(), color = MaterialTheme.colorScheme.surface) {
                LanguagePickerContent(
                    title = if (which == CaptionLanguagePicker.SOURCE) uiText(UiR.string.ui_spoken_language_cc_c652a) else uiText(UiR.string.ui_translate_to_a1ba6),
                    choices = if (which == CaptionLanguagePicker.SOURCE && localBrowse) CaptionLanguageChoices(source.codes+browseCodes,if(zh)"選擇語言，展開可查看相容的辨識模型" else "Choose a language; expand to see compatible recognition models") else if(which==CaptionLanguagePicker.SOURCE)source else target,
                    selected = if (which == CaptionLanguagePicker.SOURCE) {
                        if(localBrowse && config.streamLanguage !in setOf("auto","model","und","mul",""))config.streamLanguage else if (source.codes == setOf("model")) "model" else CaptionLanguages.effectiveSource(config, cloudMode, model)
                    } else config.target.languageTag,
                    onSelect = { code ->
                        if(which==CaptionLanguagePicker.SOURCE)selectSource(code)
                        else{onChange{it.copy(target=TranslationTarget.of(code))};picker=null}
                    }, onDismiss = { picker = null },
                    languageDetails=if(which==CaptionLanguagePicker.SOURCE && localBrowse){{code->
                        com.sal7one.transiber.ui.resources.CompactSpeechResources(code,config,onDownloads,captionSelection=true,onCaptionModel={id->useSpeechModel(code,id)})
                    }}else null,
                )
            }
        }
    }
    needsSpeechLanguage?.let{code->com.sal7one.transiber.ui.components.FeatureOptionsSheet(uiText.languageName(code),{needsSpeechLanguage=null}){
        Text(if(zh)"準備此語言的語音辨識資源" else "Prepare speech recognition for this language")
        com.sal7one.transiber.ui.resources.CompactSpeechResources(code,config,onDownloads,captionSelection=true,onCaptionModel={id->useSpeechModel(code,id)})
    }}
}

@Composable
private fun LanguageField(title: String, code: String, enabled: Boolean, onClick: () -> Unit) {
    val uiText = rememberUiText()
    val language = LanguageCatalog.option(code)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!enabled) {
            Text(uiText.languageLabel(language), Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics {
                contentDescription = "$title, ${uiText.languageName(language.code)}"
            }, style = MaterialTheme.typography.bodyLarge)
        } else OutlinedButton(onClick = onClick, enabled = true,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics {
                contentDescription = "$title, ${uiText.languageName(language.code)}"
            }, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            Text(language.flag, Modifier.padding(end = 12.dp).clearAndSetSemantics { })
            Text(uiText.languageLabel(language), Modifier.weight(1f), textAlign = TextAlign.Start)
            if (enabled) Icon(Icons.Default.ExpandMore, null, Modifier.padding(start = 8.dp))
        }
    }
}

internal class LanguageFavorites(private val store:android.content.SharedPreferences){
    var codes by mutableStateOf(store.getStringSet("starred",emptySet()).orEmpty().toSet())
        private set
    fun toggle(code:String){
        codes=if(code in codes)codes-code else codes+code
        store.edit().putStringSet("starred",codes).apply()
    }
}
private val favoriteStores=mutableMapOf<String,LanguageFavorites>()
@Composable
internal fun rememberLanguageFavorites():LanguageFavorites{
    val app=LocalContext.current.applicationContext
    return remember(app){
        synchronized(favoriteStores){
            favoriteStores.getOrPut(app.filesDir.absolutePath){
                LanguageFavorites(com.sal7one.transiber.platform.android.storage.UserPreferences.store(app,"language-browser"))
            }
        }
    }
}
@Composable
internal fun LanguageFavoriteButton(code:String,favorites:LanguageFavorites){
    if(code in setOf("auto","model"))return
    val zh=LocalContext.current.resources.configuration.locales[0].language=="zh"
    IconButton(onClick={favorites.toggle(code)},modifier=Modifier.size(40.dp)){
        Icon(if(code in favorites.codes)Icons.Filled.Star else Icons.Outlined.StarBorder,
            if(code in favorites.codes)if(zh)"取消收藏" else "Remove favorite" else if(zh)"收藏語言" else "Favorite language",
            tint=if(code in favorites.codes)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A vertical list provides normal TalkBack scroll/select actions; flags never replace labels. */
@Composable
fun LanguagePickerContent(
    title: String,
    choices: CaptionLanguageChoices,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    searchable: Boolean = true,
    status: ((String) -> String)? = null,
    languageDetails: (@Composable (String) -> Unit)? = null,
) {
    val uiText = rememberUiText()
    val television = TvControls.isTvDevice(LocalContext.current)
    val zh=LocalContext.current.resources.configuration.locales[0].language=="zh"
    val favorites=rememberLanguageFavorites()
    var expandedLanguage by rememberSaveable {mutableStateOf<String?>(null)}

    var query by rememberSaveable { mutableStateOf("") }
    val pickerCodes = choices.pickerCodes(selected)
    val rows = remember(pickerCodes, query, uiText, favorites.codes) {
        val regular = LanguageCatalog.choices(pickerCodes, query).map { it.code }.toSet()
        LanguageBrowseOrder.sorted(LanguageCatalog.choices(pickerCodes).filter { it.code in regular || uiText.languageName(it.code).contains(query.trim(), ignoreCase = true) },favorites.codes,{it.code},{uiText.languageName(it.code)})
    }
    val customCode = choices.customCode(query)
    val listState = rememberLazyListState()
    LaunchedEffect(query,choices.codes){listState.scrollToItem(0)}
    Column(modifier.fillMaxSize().semantics { paneTitle = title }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, uiText(UiR.string.ui_back_without_changing_language_4e429))
            }
            Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        }
        if (searchable) OutlinedTextField(value = query, onValueChange = { query = it },
            label = { Text(uiText(UiR.string.ui_search_languages_ea93e)) }, placeholder = { Text(uiText(UiR.string.ui_native_name_english_name_or_code_18590)) },
            singleLine = true, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth().selectableGroup(), state = listState, contentPadding = PaddingValues(bottom = 16.dp)) {
            if(uiText.note(choices).isNotBlank())item(key = "note") { Text(uiText.note(choices), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (customCode != null) item(key = "custom-code") {
                TextButton(onClick = { onSelect(customCode) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(uiText(UiR.string.ui_use_language_code_1_s_checked_by_provider_283e3, customCode))
                }
            }
            if (rows.isEmpty() && customCode == null) item(key = "empty") { Text(uiText(UiR.string.ui_no_matching_languages_e9531), Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }) }
            items(rows, key = { it.code }) { language ->
                val group=LanguageBrowseOrder.group(language.code,favorites.codes)
                val index=rows.indexOf(language)
                if(group!=0 && (index==0 || LanguageBrowseOrder.group(rows[index-1].code,favorites.codes)!=group)){
                    Text(when(group){1->if(zh)"收藏" else "Favorites";2->if(zh)"常用語言（按使用人數）" else "Widely spoken";else->if(zh)"其他語言" else "Other languages"},
                        Modifier.padding(horizontal=16.dp,vertical=8.dp),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                }
                Column {
                if (television) Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically){
                    RemoteButton(
                    label = if (language.nativeName == uiText.languageName(language.code)) language.nativeName
                        else "${language.nativeName} · ${uiText.languageName(language.code)}",
                    selected = language.code == selected,
                    modifier = Modifier.weight(1f).heightIn(min = 64.dp).padding(vertical = 4.dp),
                    onClick = { onSelect(language.code) },
                )
                    LanguageFavoriteButton(language.code,favorites)
                    if(languageDetails!=null && language.code !in setOf("auto","model"))IconButton(onClick={expandedLanguage=if(expandedLanguage==language.code)null else language.code}){
                        Icon(if(expandedLanguage==language.code)Icons.Default.ExpandLess else Icons.Default.ExpandMore,if(zh)"語言模型" else "Language models")
                    }
                } else Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
                    .selectable(selected = language.code == selected, role = Role.RadioButton, onClick = { onSelect(language.code) })
                    .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(language.flag, Modifier.padding(end = 16.dp).clearAndSetSemantics { })
                    Column(Modifier.weight(1f)) {
                        Text(if (language.code in setOf("auto", "model")) uiText.languageName(language.code) else language.nativeName, style = MaterialTheme.typography.bodyLarge)
                        if (language.nativeName != uiText.languageName(language.code)) Text(uiText.languageName(language.code),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        status?.invoke(language.code)?.let { detail ->
                            Text(detail,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    LanguageFavoriteButton(language.code,favorites)
                    if(languageDetails!=null && language.code !in setOf("auto","model")){
                        IconButton(onClick={expandedLanguage=if(expandedLanguage==language.code)null else language.code},modifier=Modifier.size(40.dp)){
                            Icon(if(expandedLanguage==language.code)Icons.Default.ExpandLess else Icons.Default.ExpandMore,if(zh)"語言模型" else "Language models")
                        }
                    }
                    RadioButton(selected = language.code == selected, onClick = null, modifier = Modifier.padding(start = 4.dp))
                }
                if(expandedLanguage==language.code && languageDetails!=null){
                    Column(Modifier.fillMaxWidth().padding(start=16.dp,end=16.dp,bottom=12.dp)){languageDetails(language.code)}
                    HorizontalDivider()
                }
                }
            }

        }
    }
}
