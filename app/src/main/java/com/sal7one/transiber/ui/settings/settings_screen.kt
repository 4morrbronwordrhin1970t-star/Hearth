package com.sal7one.transiber.ui.settings

import com.sal7one.transiber.platform.android.storage.settings.SettingsDirectoryPreferences

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.transiber.platform.android.storage.SetupMode
import com.sal7one.transiber.ui.settings.rememberSetupMode
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy
import com.sal7one.transiber.ui.settings.setup.AdvancedSetupLink
import com.sal7one.transiber.ui.components.FeatureAction

/** The single global settings directory. It does not render model or pipeline editors. */
@Composable
internal fun SettingsScreen(
    initialConfig: CaptionOverlayConfig? = null,
    onEasySetup: () -> Unit,
    onModelLibrary: () -> Unit = onEasySetup,
    onAppearance: () -> Unit,
    onShortcuts: () -> Unit,
    onFeature: (SettingsLocation, SettingsFeature) -> Unit,
    onDownloads: () -> Unit,
    onBenchmark: () -> Unit,
    onAdvanced: () -> Unit,
    onHelp: () -> Unit,
    onHistory: () -> Unit,
    compact: Boolean = false,
    onFileTasks: () -> Unit = onModelLibrary,
    onConversations: () -> Unit = onHistory,
    onUsage:()->Unit=onAdvanced,onAllHistory:()->Unit=onHistory,onStorage:()->Unit=onDownloads,
    onExpert:()->Unit=onAdvanced,onScreenSettings:()->Unit=onAdvanced,onInterfaceLanguage:()->Unit=onAppearance,
) {
    val text = rememberUiText()
    val context = LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val advanced = rememberSetupMode() == SetupMode.ADVANCED
    val localAllowed = LocalModelPolicy.allowed(context)
    var query by rememberSaveable { mutableStateOf("") }
    fun setQuery(value: String) {
        query = value.take(SettingsDirectoryPreferences.MAX_QUERY_LENGTH)
    }
    // Searching must not destroy the position in the settings directory.
    val directoryScroll = rememberScrollState()
    val searchScroll = rememberScrollState()
    val searching = query.isNotBlank()
    val entries = settingsDirectoryEntries(ByokPolicy.FEATURE_BYOK, localAllowed, advanced)
    fun openFeature(feature: SettingsFeature) {
        val preferred = when (feature) {
            SettingsFeature.SPEECH -> if (initialConfig?.effectiveEngine == CaptionEngineChoice.CLOUD) SettingsLocation.CLOUD else SettingsLocation.LOCAL
            SettingsFeature.TRANSLATION -> if (initialConfig?.textTranslationProviderId.orEmpty() in setOf("", "local")) SettingsLocation.LOCAL else SettingsLocation.CLOUD
            SettingsFeature.VOICES -> if (when (initialConfig?.speakerChoice) {
                CaptionSpeakerChoice.CLOUD -> true
                CaptionSpeakerChoice.CUSTOM -> com.sal7one.transiber.platform.android.storage.voice.VoiceSettings.customBackend(context) == "remote"
                CaptionSpeakerChoice.SHARED -> com.sal7one.transiber.platform.android.storage.voice.VoiceSettings.choice(context).backend == "remote"
                else -> false
            }) SettingsLocation.CLOUD else SettingsLocation.LOCAL
            SettingsFeature.CAMERA -> SettingsLocation.LOCAL
        }
        settingsStageDestination(preferred, feature, ByokPolicy.FEATURE_BYOK, localAllowed)?.let { onFeature(it, feature) }
    }
    fun open(entry: SettingsDirectoryEntry) = when (entry) {
        SettingsDirectoryEntry.BENCHMARK -> onBenchmark()
        SettingsDirectoryEntry.MODEL_LIBRARY -> onModelLibrary()
        SettingsDirectoryEntry.DOWNLOADS -> onDownloads()
        SettingsDirectoryEntry.BUNDLES -> onEasySetup()
        SettingsDirectoryEntry.SPEECH -> openFeature(SettingsFeature.SPEECH)
        SettingsDirectoryEntry.TRANSLATION -> openFeature(SettingsFeature.TRANSLATION)
        SettingsDirectoryEntry.VOICES -> openFeature(SettingsFeature.VOICES)
        SettingsDirectoryEntry.CAMERA -> openFeature(SettingsFeature.CAMERA)
        SettingsDirectoryEntry.APPEARANCE -> onAppearance()
        SettingsDirectoryEntry.SHORTCUTS -> onShortcuts()
        SettingsDirectoryEntry.OVERLAY -> onAdvanced()
        SettingsDirectoryEntry.HISTORY -> onAllHistory()
        SettingsDirectoryEntry.HELP -> onHelp()
        SettingsDirectoryEntry.LANGUAGE -> Unit // An inline language picker, never a dead-end page.
    }
    SettingsPageContent(scroll = if (searching) searchScroll else directoryScroll) {
        OutlinedTextField(
            value = query, onValueChange = ::setQuery,
            label = { Text(text(UiR.string.settings_directory_search)) },
            placeholder = { Text(text(UiR.string.settings_directory_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { setQuery("") }) {
                Icon(Icons.Default.Close, text(UiR.string.settings_directory_clear_search))
            } },
            singleLine = true, modifier = Modifier.fillMaxWidth().testTag("settings-search"),
        )
        if (searching) {
            var matches = 0
            entries.forEach { entry ->
                val (title, detail) = settingsDirectoryLabels(entry)
                if (settingsSearchMatches(entry, query, title, detail)) {
                    matches++
                    if (entry == SettingsDirectoryEntry.LANGUAGE && compact) SettingsLink(title,detail,onInterfaceLanguage)
                    else if (entry == SettingsDirectoryEntry.LANGUAGE) com.sal7one.transiber.ui.i18n.AppLanguageSettings()
                    else SettingsLink(title, detail) { open(entry) }
                }
            }
            if(compact && listOf("檔案","文件","擴充","file","extension","offline task").any{it.contains(query.trim(),true)}){
                matches++;SettingsLink(t("檔案任務與擴充","File tasks and extensions"),t("處理檔案與管理擴充提供者","Process files and manage extensions"),onFileTasks)
            }
            if(compact && listOf("對話","会话","conversation","talk").any{it.contains(query.trim(),true)}){
                matches++;SettingsLink(t("已儲存對話","Saved conversations"),"",onConversations)
            }
            if(compact){
                listOf(
                    Triple(t("使用偏好","Usage preferences"),"使用 翻譯 朗讀 自動 對話 preferences automatic voice",onUsage),
                    Triple(t("資料與儲存空間","Data and storage"),"資料 儲存 存儲 匯入 匯出 storage data import export",onStorage),
                    Triple(t("螢幕翻譯設定","Screen translation settings"),"屏幕 螢幕 翻譯 screen overlay",onScreenSettings),
                    Triple(t("進階設定","Advanced settings"),"進階 高级 advanced engine",onExpert)
                ).forEach{(name,keywords,action)->if((name+" "+keywords).contains(query,true)){matches++;SettingsLink(name,"",action)}}
            }
            if (matches == 0) Text(text(UiR.string.settings_directory_no_results),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if(compact){
            if(localAllowed){
                val manager=remember(context){com.sal7one.transiber.platform.android.resources.ResourceManager.get(context)}
                val state by manager.state.collectAsState()
                val snapshot=state.snapshot
                val ready=remember(snapshot?.inventory){snapshot?.inventory?.let{inventory->
                    inventory.registry.models.filter(inventory::ready).map{it.id}.distinct().size
                }}
                val queue=remember(snapshot?.downloads){snapshot?.downloads?.let{com.sal7one.transiber.platform.android.resources.downloads.downloadQueueGroups(it)}}
                SettingsSection{
                    SettingsHeading(t("語言與模型","Languages and models"),"")
                    SettingsLink(t("語言資源庫","Language resources"),ready?.let{
                        t("已安裝 ","Installed ")+it+t(" 項 · 按語言管理"," · Browse by language")
                    }?:t("詞典、翻譯、語音與圖片辨識","Dictionaries, translation, speech and OCR"),onModelLibrary)
                    if(ByokPolicy.FEATURE_BYOK)entries.filter{it in setOf(SettingsDirectoryEntry.SPEECH,SettingsDirectoryEntry.TRANSLATION,SettingsDirectoryEntry.VOICES)}
                        .forEach{entry->val (title,detail)=settingsDirectoryLabels(entry);SettingsLink(title,detail){open(entry)}}
                }
                SettingsSection{
                    SettingsHeading(t("下載","Downloads"),"")
                    val active=queue.orEmpty().count{it.active}
                    val attention=queue.orEmpty().count{it.priority==1}
                    SettingsLink(t("下載管理","Download queue"),when{
                        queue==null->""
                        queue.isEmpty()->t("尚無下載","No downloads")
                        else->active.toString()+t(" 進行中 · "," active · ")+attention+t(" 待處理"," need attention")
                    },onDownloads)
                    val transferring=queue.orEmpty().filter{it.stage==com.sal7one.transiber.platform.android.resources.downloads.DownloadStage.TRANSFERRING}
                    if(transferring.isNotEmpty()){
                        val total=transferring.sumOf{it.total}
                        val done=transferring.sumOf{it.transferred}
                        if(total>0 && transferring.all{it.representatives.all{row->row.total>0}})
                            LinearProgressIndicator(progress={(done.toFloat()/total).coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    state.error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)}
                }
            }else if(ByokPolicy.FEATURE_BYOK)SettingsSection{
                entries.filter{it in setOf(SettingsDirectoryEntry.SPEECH,SettingsDirectoryEntry.TRANSLATION,SettingsDirectoryEntry.VOICES)}
                    .forEach{entry->val (title,detail)=settingsDirectoryLabels(entry);SettingsLink(title,detail){open(entry)}}
            }
            SettingsSection{
                SettingsHeading(t("應用程式","Application"),"")
                SettingsLink(t("介面語言","Interface language"),"",onInterfaceLanguage)
                SettingsLink(t("外觀","Appearance"),"",onAppearance)
                SettingsLink(t("使用偏好","Usage preferences"),t("自動翻譯、朗讀與對話","Automatic translation, speech and conversation"),onUsage)
                SettingsLink(t("即時字幕設定","Live captions"),"",onAdvanced)
                SettingsLink(t("螢幕翻譯設定","Screen translation"),"",onScreenSettings)
                SettingsLink(t("歷史記錄","History"),"",onAllHistory)
                SettingsLink(t("資料與儲存空間","Data and storage"),"",onStorage)
                SettingsLink(t("進階設定","Advanced settings"),"",onExpert)
                SettingsLink(t("說明與診斷","Help and diagnostics"),"",onHelp)
            }
        } else {
            SettingsSection {
                SettingsHeading(text(UiR.string.ui_app_fc4a6), text(UiR.string.v12_app_preferences_detail))
                SettingsAppPreferences(onAppearance, onShortcuts)
            }
            SettingsSection {
                SettingsHeading(text(UiR.string.v12_offline_models), text(UiR.string.v12_offline_models_detail))
                if (localAllowed) {
                    SettingsLink(text(UiR.string.model_library_title), text(UiR.string.v12_model_library_detail), onModelLibrary)
                    SettingsLink(text(UiR.string.model_download_queue), text(UiR.string.v9_settings_queue_detail), onDownloads)
                }
            }
            if(ByokPolicy.FEATURE_BYOK)SettingsSection {
                SettingsHeading(t("服務連線","Service connections"),t("管理雲端語音、翻譯與朗讀","Manage cloud speech, translation and voice"))
                entries.filter { it in setOf(SettingsDirectoryEntry.SPEECH,SettingsDirectoryEntry.TRANSLATION,SettingsDirectoryEntry.VOICES,SettingsDirectoryEntry.CAMERA) }
                    .forEach { entry -> val (title,detail)=settingsDirectoryLabels(entry);SettingsLink(title,detail){open(entry)} }
            }
            SettingsSection {
                SettingsHeading(text(UiR.string.v11_settings_management), text(UiR.string.v11_settings_management_detail))
                SettingsLink(text(UiR.string.v11_caption_settings), text(UiR.string.v11_caption_settings_detail), onAdvanced)
                if(compact)SettingsLink(t("已儲存對話","Saved conversations"),t("查看與繼續對話","View or continue a conversation"),onConversations)
                SettingsLink(text(UiR.string.caption_history_title), text(UiR.string.settings_flow_history_detail), onHistory)
                if(compact)SettingsLink(t("檔案任務與擴充","File tasks and extensions"),t("處理檔案與管理擴充提供者","Process files and manage extensions"),onFileTasks)
            }
            var expert by rememberSaveable { mutableStateOf(false) }
            com.sal7one.transiber.ui.components.ModelLibraryDisclosure(text(UiR.string.v11_tools), expert, { expert = !expert }) {
                com.sal7one.transiber.ui.settings.setup.SetupModePicker()
                if (localAllowed || ByokPolicy.FEATURE_BYOK)
                    SettingsLink(text(UiR.string.v11_first_setup), text(UiR.string.settings_directory_bundles_detail), onEasySetup)
                if (localAllowed) FeatureAction(text(UiR.string.settings_directory_benchmark), Icons.Default.Speed, onBenchmark,
                    detail = text(UiR.string.settings_directory_benchmark_detail), modifier = Modifier.testTag("settings-benchmark"))
                SettingsLink(text(UiR.string.ui_help_diagnostics_68022), text(UiR.string.ui_setup_guidance_and_actual_engine_errors_30852), onHelp)
            }
        }
    }
}

@Composable
private fun settingsDirectoryLabels(entry: SettingsDirectoryEntry): Pair<String, String> {
    val text = rememberUiText()
    val (title, detail) = when (entry) {
        SettingsDirectoryEntry.BENCHMARK -> UiR.string.settings_directory_benchmark to UiR.string.settings_directory_benchmark_detail
        SettingsDirectoryEntry.MODEL_LIBRARY -> UiR.string.model_library_title to UiR.string.v12_model_library_detail
        SettingsDirectoryEntry.DOWNLOADS -> UiR.string.model_download_queue to UiR.string.v9_settings_queue_detail
        SettingsDirectoryEntry.BUNDLES -> UiR.string.v11_first_setup to UiR.string.settings_directory_bundles_detail
        SettingsDirectoryEntry.SPEECH -> UiR.string.v9_group_speech to UiR.string.settings_directory_speech_detail
        SettingsDirectoryEntry.TRANSLATION -> UiR.string.v9_group_translation to UiR.string.settings_directory_translation_detail
        SettingsDirectoryEntry.VOICES -> UiR.string.v9_group_voice to UiR.string.settings_directory_voices_detail
        SettingsDirectoryEntry.CAMERA -> UiR.string.v9_group_camera to UiR.string.settings_directory_camera_detail
        SettingsDirectoryEntry.LANGUAGE -> UiR.string.settings_directory_language to UiR.string.settings_directory_language_detail
        SettingsDirectoryEntry.APPEARANCE -> UiR.string.ui_appearance_navigation_433af to UiR.string.ui_themes_light_or_dark_simple_home_or_classic_tabs_24bee
        SettingsDirectoryEntry.SHORTCUTS -> UiR.string.overlay_shortcuts_title to UiR.string.overlay_shortcuts_detail
        SettingsDirectoryEntry.OVERLAY -> UiR.string.v11_caption_settings to UiR.string.v11_caption_settings_detail
        SettingsDirectoryEntry.HISTORY -> UiR.string.caption_history_title to UiR.string.settings_flow_history_detail
        SettingsDirectoryEntry.HELP -> UiR.string.ui_help_diagnostics_68022 to UiR.string.ui_setup_guidance_and_actual_engine_errors_30852
    }
    return text(title) to text(detail)
}
