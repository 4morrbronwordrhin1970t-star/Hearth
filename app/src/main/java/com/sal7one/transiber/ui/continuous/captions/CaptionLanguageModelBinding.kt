package com.sal7one.transiber.ui.continuous.captions

import com.sal7one.transiber.features.captions.CaptionLanguageModel
import com.sal7one.transiber.features.captions.selectCaptionSpeechModel
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModels
import com.sal7one.transiber.platform.android.resources.recognition.label
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.ui.continuous.captions.rememberCaptionSetupResumeRevision
import android.content.Context
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import com.sal7one.transiber.platform.android.registry.ModelEngineType
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.sal7one.transiber.platform.android.registry.recognition.captionLanguageModel

/** File headers/manifests are read off Main; returning from model setup refreshes the capability view. */
@androidx.compose.runtime.Composable
internal fun rememberCaptionLanguageModel(config: CaptionOverlayConfig): CaptionLanguageModel {
    val context = androidx.compose.ui.platform.LocalContext.current
    val resumed = rememberCaptionSetupResumeRevision()
    val bindings = com.sal7one.transiber.platform.android.storage.ModelSourceBindings.checks.collectAsStateWithLifecycle().value
    val registered = ModelRegistry.getInstance(context).registeredModels.collectAsStateWithLifecycle().value
    val request = listOf(config.engine, config.modelId, config.speechSelectionRevision, resumed,
        bindings, registered, CloudConfigStore.sttModel(context))
    val state = androidx.compose.runtime.remember(request) {
        androidx.compose.runtime.mutableStateOf(CaptionLanguageModel(config.modelId))
    }
    androidx.compose.runtime.LaunchedEffect(request) {
        state.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { captionLanguageModel(context, config) }
    }
    return state.value
}
