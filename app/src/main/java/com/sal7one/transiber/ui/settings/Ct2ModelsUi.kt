package com.sal7one.transiber.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.common_jni.translation.Ct2ModelSpec
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.resources.downloads.FileDownloads
import com.sal7one.transiber.ui.resources.ModelSearch
import com.sal7one.transiber.ui.resources.rememberModelBrowseString
import com.sal7one.transiber.ui.components.ModelFilterPicker
import com.sal7one.transiber.platform.android.resources.translation.Ct2Package
import com.sal7one.transiber.ui.components.ModelSourceLinks
import com.sal7one.transiber.ui.components.ModelLibraryDisclosure
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import kotlinx.coroutines.*

internal fun ct2BrowserMatches(spec: Ct2ModelSpec,query: String,source: String,target: String,kind: String,
    hardware: com.sal7one.transiber.ui.resources.ModelHardwareFilter = com.sal7one.transiber.ui.resources.ModelHardwareFilter.ALL): Boolean =
    hardware.matches(emptySet()) && kind!="text" && (source=="any" || source in spec.sources) && (target=="any" || target in spec.targets) &&
        (source=="any" || target=="any" || spec.supports(source,target)) &&
        ModelSearch.matches(query,spec.id,spec.label,spec.precisionLabel,"CTranslate2 CT2 CPU compact",spec.license,
            if (spec.tokenizerMode in 2..5) "Jisr Saudi Egyptian Moroccan Algerian Tunisian Libyan Lebanese Syrian Palestinian Gulf Sudanese Yemeni Iraqi السعودية مصري دارجة شامي خليجي" else "",
            ModelSearch.languageTerms(spec.sources+spec.targets))

/** Compact packages use one card per directional model, independent of GGUF backend settings. */
@Composable
internal fun Ct2ModelsUi(query: String,source: String,target: String,kind: String,installedOnly: Boolean,
    selectedId: String,onSelect: (String) -> Unit,onError: (String) -> Unit, measuredOnly: Boolean = false, showImport: Boolean = false) {
    val context=LocalContext.current;val scope=rememberCoroutineScope();val text=rememberUiText()
    val downloads=remember { FileDownloads(context) }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var records by remember { mutableStateOf(emptyList<com.sal7one.transiber.platform.android.resources.downloads.FileDownload>()) }
    var importedVariant by remember { mutableStateOf<Ct2ModelSpec?>(null) }
    val importBatches by com.sal7one.transiber.platform.android.resources.ModelImportQueue.state.collectAsState()
    val importBatch = importBatches["translation-ct2"]
    val importer=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) try {
            val app = context.applicationContext
            com.sal7one.transiber.platform.android.resources.ModelImportQueue.submit(app, "translation-ct2", uris) { source ->
                val result = source.open().use { Ct2Package.importZip(app, it, source::checkActive) }
                com.sal7one.transiber.platform.android.storage.ModelSourceBindings.recordImported(app, result.first.id, source.uri, listOf(result.second))
                result.first.id
            }
        } catch (e: Exception) { onError(e.message ?: e.toString()) }
    }
    LaunchedEffect(importBatch?.revision) {
        importBatch?.outcomes?.lastOrNull { it.error.isBlank() }?.let { importedVariant = Ct2Catalog.find(it.result) }
        revision++
    }
    com.sal7one.transiber.ui.resources.ModelImportStatus("translation-ct2")
    if (showImport) OutlinedButton(
        enabled = Ct2Package.runtimeSupported() && !busy && importBatch?.active != true,
        onClick = { importer.launch(arrayOf("application/zip", "application/octet-stream")) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Import local translation module (ZIP)") }
    LaunchedEffect(Unit) {
        var lastError: String? = null
        while(isActive) {
            try {
                records=withContext(Dispatchers.IO) { if(ByokPolicy.FEATURE_BYOK)downloads.list() else emptyList() }
                lastError=null
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                val message=e.message ?: e.toString()
                if(message!=lastError)onError(message)
                lastError=message
            }
            revision++;delay(1500)
        }
    }
    Ct2Catalog.models.filter { ct2BrowserMatches(it,query,source,target,kind) &&
        (!measuredOnly || com.sal7one.transiber.ui.resources.modelSpeedReferences(it.id, source, target).isNotEmpty()) }
        .groupBy { it.groupId }.forEach { (groupId, allVariants) ->
        val variants=remember(revision,allVariants,installedOnly) { allVariants.filter { !installedOnly || Ct2Package.installed(context,it) } }
        if(variants.isEmpty()) return@forEach
        val initialVariant=selectedId.takeIf { selected -> variants.any { it.id==selected } }
            ?: variants.filter { Ct2Package.installed(context,it) }.minByOrNull { it.bytes }?.id
            ?: variants.minBy { it.bytes }.id
        var variantId by rememberModelBrowseString("ct2-variant-$groupId", initialVariant)
        LaunchedEffect(importedVariant?.id, groupId) {
            importedVariant?.takeIf { it.groupId==groupId }?.let { variantId=it.id }
        }
        val spec=variants.firstOrNull { it.id==variantId } ?: variants.first()
        val ready=remember(revision,spec) { Ct2Package.installed(context,spec) }
        if(!installedOnly || ready) {
            val parts=Ct2Package.parts(spec)
            val status=translationDownloadState(parts.map { it.id }.toSet(),records)
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(SettingsLayout.cardPadding),verticalArrangement=Arrangement.spacedBy(SettingsLayout.contentGap)) {
                    Text(if (spec.sources.size == 1 && spec.targets.size == 1) com.sal7one.common_jni.translation.TranslationLanguages.label(spec.sources.single()) + " → " + com.sal7one.common_jni.translation.TranslationLanguages.label(spec.targets.single()) else spec.label,style=MaterialTheme.typography.titleMedium)
                    if (spec.sources.size == 1 && spec.targets.size == 1) Text(spec.label.substringBefore(" · "), style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(android.text.format.Formatter.formatShortFileSize(context,spec.bytes) + " · CPU" + spec.precisionLabel.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
                    if(!Ct2Package.runtimeSupported()) Text(text(UiR.string.ct2_runtime_hint),style=MaterialTheme.typography.bodySmall)
                    if (!ready && !spec.downloadEnabled) Text(text(UiR.string.jisr_import_hint),style=MaterialTheme.typography.bodySmall)
                    if(ready) Text(text(if(selectedId==spec.id) UiR.string.model_browser_selected else UiR.string.model_download_installed))
                    else if(status.total>0 && status.completed>0) Text(text(UiR.string.model_files_downloaded,status.completed,status.total))
                    status.failure?.let { Text(it.error, color=MaterialTheme.colorScheme.error) }
                    if(status.active) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (!ready || selectedId!=spec.id) Button(modifier=Modifier.heightIn(min=SettingsLayout.touchTarget),enabled=Ct2Package.runtimeSupported() && !busy && !status.active && (ready || importBatch?.active != true),onClick={
                        if(!ready && (!ByokPolicy.FEATURE_BYOK || !spec.downloadEnabled)) importer.launch(arrayOf("application/zip","application/octet-stream"))
                        else scope.launch {
                            busy=true
                            try {
                                withContext(Dispatchers.IO) {
                                    if(ready) spec.verify(Ct2Package.directory(context,spec))
                                    else Ct2Package.enqueue(context,downloads,spec)
                                }
                                if(ready)onSelect(spec.id)
                            } catch(e: CancellationException) { throw e } catch(e: Exception) { onError(generateSequence<Throwable>(e) { it.cause }.joinToString("\n") { it.message ?: it.toString() }) }
                            finally { busy=false }
                        }
                    }) { Text(text(if(ready) UiR.string.translation_browser_use else if(ByokPolicy.FEATURE_BYOK && spec.downloadEnabled) UiR.string.model_browser_download_install else UiR.string.translation_browser_import)) }
                    var details by rememberSaveable(spec.groupId) { mutableStateOf(false) }
                    ModelLibraryDisclosure(text(UiR.string.model_browser_details),details,{details=!details}) {
                        com.sal7one.transiber.ui.resources.ModelSpeedLine(spec.id, source, target)
                        Text(text(UiR.string.ct2_experimental),style=MaterialTheme.typography.bodySmall)
                        if (variants.size>1) ModelFilterPicker(text(UiR.string.model_browser_precision),spec.id,
                            variants.map { it.id to it.precisionLabel },{variantId=it},enabled=!busy)
                        if (spec.localModule != null) {
                            Text("Local module · user-provided model and SHA-256 pins", style=MaterialTheme.typography.bodySmall)
                            Text(spec.modelCard, style=MaterialTheme.typography.bodySmall)
                        } else ModelSourceLinks(spec.modelCard,"https://huggingface.co/${spec.files.first().repo}/tree/${spec.files.first().revision}",spec.modelCard,onError=onError)
                        Text(text(UiR.string.ct2_files_details,spec.license,spec.files.size),style=MaterialTheme.typography.bodySmall)
                        if(spec.tokenizerMode==0)Text(text(UiR.string.ct2_promoted_weights),style=MaterialTheme.typography.bodySmall)
                        Text(text(UiR.string.ct2_package_details,spec.id),style=MaterialTheme.typography.bodySmall)
                        if (spec.tokenizerMode==2 || spec.tokenizerMode==4) {
                            var dialect by remember { mutableStateOf(ConversationTranslationSettings.jisrDialect(context)) }
                            JisrDialectPicker(dialect, !busy) { value ->
                                try { ConversationTranslationSettings.setJisrDialect(context,value);dialect=value }
                                catch (e: Exception) { onError(e.message ?: e.toString()) }
                            }
                        }
                        if(ready || (ByokPolicy.FEATURE_BYOK && spec.downloadEnabled)) {
                            OutlinedButton(enabled=Ct2Package.runtimeSupported() && !busy,onClick={importer.launch(arrayOf("application/zip","application/octet-stream"))}) { Text(text(UiR.string.translation_browser_import)) }
                        }
                    }
                }
            }
        }
    }
}
