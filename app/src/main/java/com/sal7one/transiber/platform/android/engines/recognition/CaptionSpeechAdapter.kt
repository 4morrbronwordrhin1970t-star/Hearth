package com.sal7one.transiber.platform.android.engines.recognition

import android.content.Context
import com.sal7one.common_jni.engine.SttEngine
import com.sal7one.common_jni.engine.CancellableSttEngine
import com.sal7one.common_jni.engine.vosk.VoskEngine
import com.sal7one.common_jni.engine.whisper.WhisperEngine
import com.sal7one.common_jni.model.LanguageConfig
import com.sal7one.common_jni.model.SttConfig
import com.sal7one.transiber.platform.android.engines.cloud.RemoteWhisperEngine
import com.sal7one.transiber.platform.android.resources.recognition.*
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.registry.ModelEngineType
import com.sal7one.transiber.platform.android.storage.captions.*
import com.sal7one.transiber.platform.android.storage.cloud.ApiKeyStore
import com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import kotlinx.coroutines.*

/** Native streaming handles; their lifetime is owned by the shared EngineLifecycle. */
internal data class LoadedCaptionEngine(
    val legacy:SttEngine?=null,
    val speech:com.sal7one.common_jni.speech.LiveSpeechProcessor?=null,
    val modelName:String,
    val engineLabel:String,
    val availableModels:List<Pair<String,String>> = emptyList(),
    val translatesToTarget:Boolean=false,
) {
    fun cancel(){ (legacy as? CancellableSttEngine)?.cancel() }
    suspend fun release(){try{legacy?.release()}finally{speech?.close()}}
}

/** Platform recognition adapter: receives resolved policy, not UI or caption state. */
internal object CaptionSpeechAdapter {
    suspend fun open(context:Context,config:CaptionOverlayConfig,cloudMode:CloudConfigStore.SttMode,
        spokenLanguage:String,translateToEnglish:Boolean,integratedTarget:Boolean,
        loadTuning:suspend (String)->Pair<Int,Int>,diagnostic:(String)->Unit):LoadedCaptionEngine = withContext(Dispatchers.IO) {
        if (config.effectiveEngine.speechBackend != null) {
            val models = LocalSpeechModels(java.io.File(context.filesDir, "speech-models"))
            val model = models.select(config.effectiveEngine, config.modelId)
            val modelOptions = models.list().filter { it.profile.backend == model.profile.backend }
                .map { it.id to it.profile.label }
            val runtime = com.sal7one.common_jni.speech.SpeechRuntime()
            diagnostic("${model.profile.label}: probing runtime")
            val availability = runtime.availability(model.profile.backend)
            check(availability.available) { availability.error ?: "${model.profile.label} runtime unavailable" }
            val tuning = loadTuning(model.profile.id)
            val acceleration = SpeechAccelerationStore.current(context, config.effectiveEngine)
            val session = runtime.open(
                model.root,
                com.sal7one.common_jni.speech.SpeechOptions(
                    sourceLanguage = spokenLanguage,
                    maxUtteranceMs = tuning.first,
                    silenceMs = tuning.second,
                    acceleration = com.sal7one.common_jni.speech.SpeechAcceleration.entries.first {
                        it.id == acceleration
                    },
                    gpuCacheDirectory = java.io.File(context.cacheDir, "speech-opencl"),
                ),
                onStage = { stage -> diagnostic("${model.profile.label}: $stage") },
            )
            diagnostic("${model.profile.label}: ${session.executionInfo}")
            val processor = try {
                check(session.profile == model.profile) { "Speech package profile changed during load" }
                com.sal7one.common_jni.speech.LiveSpeechProcessor(session, maxQueuedSamples = 48000)
            } catch (e: Throwable) { session.close(); throw e }
            return@withContext LoadedCaptionEngine(speech=processor,modelName=model.profile.label,
                engineLabel=model.profile.label + when(acceleration){"vulkan"->" · Vulkan";"opencl"->" · OpenCL";else->""},
                availableModels=modelOptions)
        }
        // ── NETWORK PATH (BYOK) ──────────────────────────────────────────
        // Cloud whisper with the user's own key — play distribution only.
        // In the FOSS build ByokPolicy.FEATURE_BYOK is false and we fall
        // through to the on-device engines (see byok/ByokPolicy.kt for the
        // offline-first contract).
        if (config.effectiveEngine == CaptionEngineChoice.CLOUD) {
            if (!ByokPolicy.cloudEngineAvailable()) {
                throw IllegalStateException(
                    "Cloud engine needs the play distribution and an API key — " +
                        "paste it on the Live captions screen under " +
                        "'Cloud engine · your API key'. Or pick Whisper/Vosk.",
                )
            }
            val cloudStore = com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore
            val sttMode = cloudMode
            if (sttMode != com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.BATCH) {
                // TRUE STREAMING: WebSocket interim results per provider.
                val client: com.sal7one.transiber.platform.android.engines.cloud.StreamingSttClient = when (sttMode) {
                    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_SONIOX ->
                        com.sal7one.transiber.platform.android.engines.cloud.SonioxStreamingClient(
                            ApiKeyStore.getSonioxKey(context).ifBlank { error("Soniox API key missing — add it in cloud settings") },
                            spokenLanguage, config.target.languageTag.takeIf { integratedTarget })
                    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_ELEVENLABS ->
                        com.sal7one.transiber.platform.android.engines.cloud.ElevenLabsStreamingClient(
                            ApiKeyStore.getElevenLabsKey(context).ifBlank { error("ElevenLabs API key missing — add it in cloud settings") }, spokenLanguage)
                    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_DEEPGRAM ->
                        com.sal7one.transiber.platform.android.engines.cloud.DeepgramStreamingClient(
                            language = if (spokenLanguage == "auto") "multi" else spokenLanguage,
                            apiKey = ApiKeyStore.getDeepgramKey(context).ifBlank {
                                throw IllegalStateException(
                                    "Deepgram API key missing — add it in the cloud settings",
                                )
                            },
                        )
                    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_OPENAI ->
                        if (integratedTarget) {
                            // Native live translation: ANY source language →
                            // target, from OpenAI's realtime translation
                            // session (live-verified 2026-08-24 — English
                            // audio streamed as Arabic deltas). The STT
                            // output IS the target language, so the Marian
                            // second stage stays off.

                            com.sal7one.transiber.platform.android.engines.cloud.OpenAiTranslateClient(
                                apiKey = ApiKeyStore.getOpenAiKey(context).ifBlank {
                                    throw IllegalStateException(
                                        "OpenAI API key missing — add it in the cloud settings",
                                    )
                                },
                                targetLanguage = config.target.languageTag,
                            )
                        } else {
                            com.sal7one.transiber.platform.android.engines.cloud.OpenAiRealtimeClient(
                                sourceLanguage = spokenLanguage,
                                apiKey = ApiKeyStore.getOpenAiKey(context).ifBlank {
                                    throw IllegalStateException(
                                        "OpenAI API key missing — add it in the cloud settings",
                                    )
                                },
                            )
                        }
                    com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.STREAMING_ASSEMBLYAI ->
                        com.sal7one.transiber.platform.android.engines.cloud.AssemblyAiStreamingClient(
                            apiKey = ApiKeyStore.getAssemblyAiKey(context).ifBlank {
                                throw IllegalStateException(
                                    "AssemblyAI API key missing — add it in the cloud settings",
                                )
                            },
                        )
                    else -> throw IllegalStateException("Unsupported streaming mode $sttMode")
                }
                val translatesToTarget=integratedTarget && sttMode==CloudConfigStore.SttMode.STREAMING_OPENAI
                val providerLabel = if (translatesToTarget) {
                    "Streaming · OpenAI Translate"
                } else {
                    sttMode.label
                }
                val streaming = com.sal7one.transiber.platform.android.engines.cloud.StreamingCloudEngine(
                    client = client,
                    providerLabel = providerLabel,
                )
                streaming.initialize("", SttConfig.forStreaming()).getOrThrow()
                return@withContext LoadedCaptionEngine(legacy=streaming,modelName="stream:"+providerLabel,
                    engineLabel=providerLabel,translatesToTarget=translatesToTarget)
            }

            check(!com.sal7one.transiber.platform.android.runtime.cloudSpeechKeyRequired(sttMode,cloudStore.provider(context)) || ApiKeyStore.hasOpenAiKey(context)) { "Cloud STT: API key missing" }
            val remote = RemoteWhisperEngine(
                apiKey = ApiKeyStore.getOpenAiKey(context),
                baseUrl = cloudStore.baseUrl(context),
                model = cloudStore.sttModel(context),
            )
            remote.initialize(
                "",
                SttConfig.forStreaming().copy(
                    language = if (spokenLanguage.isNotBlank() &&
                        spokenLanguage != "auto"
                    ) {
                        LanguageConfig.Specific(spokenLanguage)
                    } else {
                        LanguageConfig.Auto
                    },
                    translateToEnglish = translateToEnglish,
                ),
            ).getOrThrow()
            return@withContext LoadedCaptionEngine(legacy=remote,modelName="cloud:"+remote.activeModelId,
                engineLabel="Cloud speech · batch")
        }

        val registry = ModelRegistry.getInstance(context)
        val engineType = when (config.effectiveEngine) {
            CaptionEngineChoice.VOSK -> ModelEngineType.VOSK
            else -> ModelEngineType.WHISPER
        }
        val candidates = registry.getModelsForEngine(engineType)
        val model = (if (config.modelId.isBlank()) candidates.firstOrNull() else candidates.firstOrNull { it.id == config.modelId })
            ?: throw IllegalStateException(
                if (config.modelId.isBlank()) "No ${engineType.displayName} model imported. Import one from the model catalogue first."
                else "Selected ${engineType.displayName} model is missing: ${config.modelId}. Import or select it in Models.",
            )

        val provider = registry.getProvider(model.id)
            ?: throw IllegalStateException("Model provider missing for ${model.id}")
        if (provider is VoskAssetModelProvider && !provider.prepareModel()) {
            throw IllegalStateException("Failed to prepare Vosk model ${model.id}")
        }
        val path = provider.getModelPath()
        val digest = provider.getModelDigest()
            ?: throw IllegalStateException("Model provider published no digest for ${model.id}")

        val isWhisper = engineType == ModelEngineType.WHISPER
        val sttConfig = SttConfig.forStreaming().copy(
            // Matrix-driven default (docs/benchmarks.md → "Matrix-driven defaults",
            // benchmarks/matrix-whisper.md): the leading live-caption model is
            // ggml-base-q5_1 (under-budget fallback ggml-tiny-q8_0), run at 8 threads.
            // Whisper's encoder scales across all 8 cores of the S22; the streaming
            // worker decouples inference from the audio path, so the extra threads make
            // partials faster without blocking captures (tuning log: push_max −81 % for
            // only ~17 % batch throughput).
            numThreads = if (isWhisper) 8 else 2,
            streamingChunkDurationMs = if (isWhisper) 200 else 50,
            // Pinned stream language skips detection (faster + more accurate;
            // auto detection is unreliable on short windows, whisper.cpp #445).
            language = if (spokenLanguage.isNotBlank() &&
                spokenLanguage != "auto"
            ) {
                LanguageConfig.Specific(spokenLanguage)
            } else {
                LanguageConfig.Auto
            },
            modelSha256 = digest.hex,
            // Arabic's local Marian model accepts English: Whisper supplies
            // the English pivot even when the source is Russian or Chinese.
            translateToEnglish = translateToEnglish,
            whisperAcceleration = if (isWhisper && SpeechAccelerationStore.current(context, CaptionEngineChoice.WHISPER) == "vulkan")
                com.sal7one.common_jni.engine.whisper.WhisperAcceleration.VULKAN
            else com.sal7one.common_jni.engine.whisper.WhisperAcceleration.CPU,
        )

        val created: SttEngine = if (isWhisper) WhisperEngine() else VoskEngine()
        val initialization = created.initialize(path, sttConfig)
        if (initialization.isFailure) {
            created.release()
            initialization.getOrThrow()
        }
        val executionInfo = (created as? WhisperEngine)?.runtimeDescription ?: created.engineType.displayName
        diagnostic("${model.name}: $executionInfo")
        LoadedCaptionEngine(legacy=created,modelName=model.name,
            engineLabel=created.engineType.displayName + if (isWhisper && sttConfig.whisperAcceleration.id=="vulkan") " · Vulkan" else "",
            availableModels=candidates.map{it.id to it.name})
    }

}
