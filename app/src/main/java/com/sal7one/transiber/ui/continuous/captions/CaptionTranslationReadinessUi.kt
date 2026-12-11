package com.sal7one.transiber.ui.continuous.captions

import com.sal7one.transiber.features.captions.CaptionTranslationReadiness
import com.sal7one.transiber.features.captions.checkCaptionTranslationSetup
import com.sal7one.transiber.features.captions.readCaptionTranslationReadiness
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.storage.ModelSourceBindings
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import com.sal7one.transiber.platform.android.resources.translation.PlatformLanguagePacks
import com.sal7one.transiber.platform.android.registry.TranslationOptions
import com.sal7one.transiber.features.translation.checkTranslationSetup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun rememberCaptionSetupResumeRevision(): Int {
    val owner = LocalLifecycleOwner.current
    var resumed by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumed++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return resumed
}

/** Returning from model setup, repairing the same ID, and changing a connection all invalidate readiness. */
@Composable
internal fun rememberCaptionTranslationReadiness(
    config: CaptionOverlayConfig,
    cloudMode: CloudConfigStore.SttMode,
): CaptionTranslationReadiness {
    val context = LocalContext.current
    val resumed = rememberCaptionSetupResumeRevision()
    val registered by ModelRegistry.getInstance(context).registeredModels.collectAsStateWithLifecycle()
    val bindings by ModelSourceBindings.checks.collectAsStateWithLifecycle()
    val connectionRevision by ConversationTranslationSettings.revision.collectAsStateWithLifecycle()
    val packRevision by PlatformLanguagePacks.revision.collectAsStateWithLifecycle()
    // Overlay appearance and transient controls must not restart a filesystem check.
    val selection = listOf(config.engine, config.modelId, config.speechSelectionRevision, config.mode,
        config.localTranslationEnabled, config.localTranslationModelId, config.textTranslationProviderId,
        config.streamLanguage, config.target, cloudMode, CloudConfigStore.sttModel(context))
    val request = listOf(selection, registered, bindings, connectionRevision, packRevision, resumed)
    // A new selection is pending immediately; never expose the old model's ready state for one frame.
    var state by remember(request) {
        mutableStateOf(CaptionTranslationReadiness(checking = true, detail = "Checking translation setup…"))
    }
    LaunchedEffect(request) {
        state = withContext(Dispatchers.IO) {
            readCaptionTranslationReadiness { checkCaptionTranslationSetup(context, config, cloudMode) }
        }
    }
    return state
}
