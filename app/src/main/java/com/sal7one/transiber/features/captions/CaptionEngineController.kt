package com.sal7one.transiber.features.captions
import com.sal7one.transiber.platform.android.storage.diagnostics.CaptionDiagnostics
import com.sal7one.transiber.platform.android.storage.captions.CaptionSource



import com.sal7one.transiber.inputs.audio.stripPromotedPrefix

import com.sal7one.transiber.inputs.audio.decidePromotion

import com.sal7one.transiber.inputs.audio.stableLiveText

import com.sal7one.transiber.inputs.audio.PromotionDecision

import com.sal7one.transiber.inputs.audio.STABLE_PARTIAL_MS

import com.sal7one.transiber.inputs.audio.SpeechInputSession
import com.sal7one.hearth.core.tasks.ContentOrigin
import com.sal7one.transiber.outputs.speech.CaptionSpeaker
import com.sal7one.transiber.outputs.speech.CaptionSpeakerFactory
import com.sal7one.transiber.platform.android.registry.recognition.captionLanguageModel
import com.sal7one.transiber.platform.android.resources.recognition.label
import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice
import com.sal7one.transiber.platform.android.storage.captions.CaptionMode
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.captions.CaptionSpeakerChoice

import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.hearth.core.tasks.TaskQueue
import android.content.Context
import android.util.Log
import com.sal7one.transiber.application.state.ScreenState
import com.sal7one.transiber.application.state.stateInScreen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

/** Attaches [translated] to the exact line identified by [lineId]. */
fun attachTranslationById(
    history: List<CaptionLine>,
    lineId: Long,
    translated: String,
): List<CaptionLine> = history.map { line ->
    if (line.id == lineId && line.translation == null) line.copy(translation = translated) else line
}

/**
 * Owns the streaming STT engine behind the live caption overlay.
 *
 * Audio arrives as 16-bit mono PCM from the capture service and is streamed
 * through the engine's zero-copy direct path. Ordering is guaranteed by a
 * single-consumer dispatcher: `scope.launch` on a parallel dispatcher would
 * race consecutive chunks and corrupt the transcript stream.
 *
 * Translation architecture:
 * - ENGLISH target: Whisper's built-in translate task does the work during
 *   transcription (one pass, no second model).
 * - Other targets (Arabic): the engine captions in the original language and
 *   finalized utterances are translated by the shared translation task on a background
 *   dispatcher. Until an MT model + runtime are active, translation fails
 *   closed with an actionable notice while original captions keep flowing.
 */
class CaptionEngineController(
    private val context: Context,
    private val externalScope: CoroutineScope? = null,
) {
    enum class Status { IDLE, LOADING_MODEL, RUNNING, CAPTURE_SILENT, STOPPED, ERROR }

    /** A selectable speech model of the running engine type. */
    data class ModelOption(val id: String, val name: String)

    data class State(
        val status: Status = Status.IDLE,
        val history: List<CaptionLine> = emptyList(),
        val partial: String = "",
        val partialTranslation: String? = null,
        val translationNotice: String? = null,
        val historyError: String? = null,
        val error: String? = null,
        val modelName: String? = null,
        val engineLabel: String = "",
        val localSpeechMetrics: String? = null,
        val localTranslationMetrics: String? = null,
        // All valid imported models of the running engine type (for the
        // picker: Arabic vs English Vosk, tiny vs base Whisper, ...).
        val availableModels: List<ModelOption> = emptyList(),
        val partialRole: CaptionTextRole = CaptionTextRole.SOURCE,
    )

    private val scope = externalScope ?: CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Single-consumer dispatcher: chunk order in, chunk order out. */
    private val audioDispatcher: CoroutineDispatcher =
        Dispatchers.Default.limitedParallelism(1)
    private val translationDispatcher: CoroutineDispatcher =
        Dispatchers.Default.limitedParallelism(1)

    internal var historyRecorder: com.sal7one.transiber.platform.android.storage.history.CaptionHistoryRecorder? = null
    internal fun reportHistoryError(message: String) { _state.update { it.copy(historyError = message) } }

    private val cloudCaptionIds = linkedMapOf<Long, Pair<Long, Long>>()
    private var localTranslationBridge: com.sal7one.common_jni.translation.CaptionTranslationBridge? = null
    private var translationCleanup: Job? = null
    private var translationGeneration = 0L

    private var translationScope = CoroutineScope(SupervisorJob() + translationDispatcher)
    private var legacyQueue=TaskQueue(4)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * Derived live-session shell state ([ScreenState] via [stateInScreen]),
     * folded purely by [captionScreenState]. Additive view of [state] — the
     * engine loop, poller and window logic are untouched.
     */
    val screenState: StateFlow<ScreenState<CaptionSessionContent>> =
        _state.map { captionScreenState(it) }
            .stateInScreen(scope)

    /** Live config source so the poller respects runtime setting changes. */
    @Volatile
    var currentConfig: CaptionOverlayConfig = CaptionOverlayConfig()
        private set

    @Volatile private var legacyTranslationTask: com.sal7one.common_jni.translation.TranslationTaskOwner? = null

    private suspend fun translateLegacy(text:String,target:TranslationTarget):TranslationResult {
        val task=legacyTranslationTask ?: return TranslationResult.Unavailable("Install the required translation languages.")
        return try {
            TranslationResult.Translated(task.translate(text,com.sal7one.common_jni.speech.TranslationDirection("en",target.languageTag)))
        }catch(e:CancellationException){throw e}
        catch(e:Exception){TranslationResult.Unavailable(e.message ?: e.toString())}
        catch(e:LinkageError){TranslationResult.Unavailable(e.message ?: e.toString())}
    }

    @Volatile private var recognition:SpeechInputSession?=null
    private var engineCleanup: Job? = null

    /** Timestamp of the last visible caption activity (final promoted or
     * interim shown) — the source-stop drain waits for this to go quiet. */
    @Volatile private var lastActivityMs = 0L
    @Volatile private var stopping = false
    @Volatile private var clearingTranscript = false
    private var clearJob: Job? = null
    @Volatile private var sessionGeneration = 0L
    private val loadMutex = Mutex()
    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** True when the STT engine itself emits TARGET-language text (the
     * OpenAI realtime translation session) — the second-stage Marian
     * translator must stay out of the way, or it would translate the
     * already-translated output a second time. */
    @Volatile private var engineTranslatesToTarget = false

    @Volatile private var resolvedSpokenLanguage = "auto"
    @Volatile private var activeRoute = CaptionTranslationRoute.ORIGINAL

    private fun primaryTextRole() = captionPrimaryRole(activeRoute, engineTranslatesToTarget)

    private fun needsSecondStage(config: CaptionOverlayConfig): Boolean =
        config.mode == CaptionMode.TRANSLATE && activeRoute.secondStage

    private var pollJob: Job? = null

    private var lastPartial: String = ""
    /** Text currently shown as the live line (stable-display anchor). */
    private var displayedPartial: String = ""
    private var lastPartialAtMs: Long = 0L

    /** When the partial first went empty after having text (voice-end clock). */
    private var emptySinceMs: Long? = null

    /** When the current partial first appeared (stability clock). */
    private var partialSinceMs: Long? = null

    /** Stable identity for promoted lines, safe across threads. */
    private val nextLineId = AtomicLong(0L)

    /** Last partial we opportunistically translated, plus its result. */
    @Volatile
    private var opportunisticText: String? = null

    @Volatile
    private var opportunisticTranslation: String? = null

    @Volatile private var shutDown = false

    fun start(config: CaptionOverlayConfig, onComplete: (Boolean) -> Unit) {
        if (shutDown) { onComplete(false); return }
        scope.launch {
            clearJob?.cancel()
            clearingTranscript = false
            currentConfig = config
            historyRecorder?.setEnabled(config.saveCaptionHistory)
            historyRecorder?.boundary()
            stopping = false
            val generation = ++sessionGeneration
            lastActivityMs = System.currentTimeMillis()
            stopInternal(promotePending = false)
            translationScope = CoroutineScope(SupervisorJob() + translationDispatcher)
            legacyQueue=TaskQueue(4)
            cloudCaptionIds.clear()
            _state.value = State(status = Status.LOADING_MODEL, historyError = historyRecorder?.error)
            if (config.paused) return@launch
            loadMutex.withLock {
                // Don't load another large model while the previous native inference is releasing.
                engineCleanup?.join()
                if (generation != sessionGeneration) return@withLock
                try {
                    // Initialization owns native handles until it can hand them back;
                    // cancellation must not discard a newly allocated engine.
                    val owner=createRecognition(config)
                    try { owner.prepare() } catch(e:Throwable) {
                        owner.release()
                        throw e
                    }
                    if (generation != sessionGeneration || !isActive) {
                        owner.release()
                        return@withLock
                    }
                    recognition=owner
                    val loaded=checkNotNull(owner.loaded)
                    engineTranslatesToTarget=loaded.translatesToTarget
                    _state.update{it.copy(modelName=loaded.modelName,engineLabel=loaded.engineLabel,
                        availableModels=loaded.availableModels.map{(id,name)->ModelOption(id,name)})}
                    val notice = withContext(Dispatchers.IO) { translationNoticeFor(config) }
                    if (generation != sessionGeneration) return@withLock
                    _state.update { it.copy(status = Status.RUNNING, translationNotice = notice) }
                    configureLocalTranslation(config)
                    startAudioConsumer()
                    startPolling()
                    onComplete(true)
                } catch (e: CancellationException) { throw e }
                catch (e: LinkageError) {
                    if (generation == sessionGeneration) {
                        reportError(e.toString())
                        onComplete(false)
                    }
                }
                catch (e: Exception) {
                    if (generation == sessionGeneration) {
                        reportError(e.message ?: e.javaClass.simpleName)
                        onComplete(false)
                    }
                }
            }
        }
    }

    fun reportError(message: String) {
        _state.update { it.copy(status = Status.ERROR, error = message) }
    }

    /** Stop processing immediately; the service retains consent for Resume. */
    fun pauseProcessing() {
        ++sessionGeneration
        stopping = true
        recognition?.stopInput()
        stopInternal(promotePending = false)
    }

    /** Config mutations that do not need an engine restart apply live. */
    fun updateRuntimeConfig(config: CaptionOverlayConfig) {
        historyRecorder?.setEnabled(config.saveCaptionHistory)
        if (!config.saveCaptionHistory) _state.update { it.copy(historyError = null) }
        // A failed capture has released projection/recorder. Only a fresh
        // service start can reacquire them; styling must not restart STT alone.
        if (_state.value.status == Status.ERROR) return
        val previous = currentConfig
        currentConfig = config
        if (!config.speakCaptions || previous.speakerChoice != config.speakerChoice) releaseSpeaker()
        val localOnlyChange = previous.effectiveEngine.speechBackend != null &&
            previous.speechSelectionRevision == config.speechSelectionRevision &&
            previous.effectiveEngine == config.effectiveEngine && previous.modelId == config.modelId &&
            previous.streamLanguage == config.streamLanguage && previous.paused == config.paused
        if (localOnlyChange && !config.paused && recognition?.local == true) {
            if (previous.mode != config.mode || previous.target != config.target ||
                previous.localTranslationEnabled != config.localTranslationEnabled || previous.textTranslationProviderId != config.textTranslationProviderId || previous.localTranslationModelId != config.localTranslationModelId) {
                activeRoute = captionTranslationRoute(config, com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.SttMode.BATCH)
                configureLocalTranslation(config)
            }
            return
        }
        val engineRelevant =
            previous.speechSelectionRevision != config.speechSelectionRevision ||
            previous.mode != config.mode ||
                previous.target != config.target ||
                previous.effectiveEngine != config.effectiveEngine ||
                previous.modelId != config.modelId ||
                previous.localTranslationEnabled != config.localTranslationEnabled ||
                previous.textTranslationProviderId != config.textTranslationProviderId || previous.localTranslationModelId != config.localTranslationModelId ||
                // A newly pinned stream language only takes effect at engine
                // initialize — without this the overlay's language chips are
                // inert mid-session.
                previous.streamLanguage != config.streamLanguage
        if (config.paused) {
            pauseProcessing()
        } else if (previous.paused || engineRelevant) {
            start(config) { }
        }
    }

    private fun configureLocalTranslation(config: CaptionOverlayConfig) {
        val previous = localTranslationBridge
        localTranslationBridge = null
        previous?.close()
        val cleanup = translationCleanup
        translationCleanup = cleanupScope.launch { cleanup?.join(); previous?.awaitClosed() }
        val generation = ++translationGeneration
        _state.update { it.copy(translationNotice = null, localTranslationMetrics = null) }
        val oldTask=legacyTranslationTask
        legacyTranslationTask=null
        oldTask?.cancel()
        val bridgeCleanup=translationCleanup
        translationCleanup=cleanupScope.launch { bridgeCleanup?.join();oldTask?.release() }
        val pendingCleanup=translationCleanup
        if(activeRoute.secondStage){
            legacyTranslationTask=com.sal7one.common_jni.translation.TranslationTaskOwner({
                pendingCleanup?.join()
                checkNotNull(com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks.resolveTask(
                    context,"en",config.target.languageTag,
                    com.sal7one.transiber.platform.android.registry.TranslationOptions.MARIAN_EN_AR,"local")).open(context)
            })
            return
        }
        if (activeRoute != CaptionTranslationRoute.TEXT_TRANSLATOR) return
        // Freeze provider, credentials and language capabilities for this bridge generation.
        // Snapshot language, provider and preferences for this generation.
        val source=resolvedSpokenLanguage
        val provider=config.textTranslationProviderId.ifBlank{"local"}
        val preferred=config.localTranslationModelId
        var routeLabel=preferred.ifBlank{"Translation"}
        fun translationLabel() = routeLabel
        localTranslationBridge = com.sal7one.common_jni.translation.CaptionTranslationBridge(
            scope = scope, target = config.target.languageTag,
            open = {
                pendingCleanup?.join()
                // The IO worker owns resolution, never the overlay thread.
                val snapshot=if(source==config.target.languageTag)
                    com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks.snapshot(context,preferred,provider)
                    else checkNotNull(com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks.resolveTask(
                        context,source,config.target.languageTag,preferred,provider))
                routeLabel=snapshot.label
                CaptionDiagnostics.record(context, "${snapshot.label}: preparing text translation")
                snapshot.open(context).also { opened ->
                    opened.executionInfo?.let { CaptionDiagnostics.record(context, "${snapshot.label}: $it") }
                }
            },
            result = { id, text, latency ->
                scope.launch {
                    if (generation == translationGeneration && activeRoute == CaptionTranslationRoute.TEXT_TRANSLATOR) {
                        historyRecorder?.translation(id, text, config.target.languageTag)
                    }
                    if (generation == translationGeneration && activeRoute == CaptionTranslationRoute.TEXT_TRANSLATOR && _state.value.history.any { it.id == id }) {
                        lastActivityMs = System.currentTimeMillis()
                        _state.update { it.copy(history = attachTranslationById(it.history, id, text), localTranslationMetrics = "${translationLabel()} · ${latency} ms") }
                        speakLine(currentConfig, text)
                    }
                }
            },
            timing = { id, stages -> scope.launch {
                if (generation == translationGeneration && _state.value.history.any { it.id == id }) {
                    _state.update { it.copy(localTranslationMetrics =
                        "${translationLabel()} · load ${stages.preparationMs} ms · queue ${stages.queueMs} ms · infer ${stages.inferenceMs} ms") }
                }
            } },
            progress = { message -> scope.launch {
                if (generation == translationGeneration) _state.update { it.copy(localTranslationMetrics = message) }
            } },
            notice = { message -> scope.launch {
                if (generation == translationGeneration) _state.update { it.copy(translationNotice = message) }
            } },
        )
    }

    private fun enqueueLocalTranslation(lineId: Long, text: String, sourceLanguage: String?) {
        if (activeRoute != CaptionTranslationRoute.TEXT_TRANSLATOR) return
        // Explicit user source overrides uncertain/mixed recognition metadata; never use target as source.
        val source = captionTranslationSource(resolvedSpokenLanguage, sourceLanguage)
        localTranslationBridge?.offer(lineId, text, source)
    }

    private suspend fun translationNoticeFor(config: CaptionOverlayConfig): String? = when (activeRoute) {
        CaptionTranslationRoute.UNSUPPORTED -> "Translation is unavailable for this setup. Enable text translation and select a translation model to translate this speech."
        CaptionTranslationRoute.ENGLISH_PIVOT,CaptionTranslationRoute.ENGLISH_TEXT -> {
            try{
                com.sal7one.transiber.features.translation.checkTranslationSetup(context,
                    com.sal7one.transiber.platform.android.registry.TranslationOptions.MARIAN_EN_AR,"local","en",config.target.languageTag)
                null
            }catch(e:CancellationException){throw e}
            catch(e:Exception){e.message ?: e.toString()}
            catch(e:LinkageError){e.message ?: e.toString()}
        }
        else -> null
    }

    private suspend fun createRecognition(config: CaptionOverlayConfig): SpeechInputSession = withContext(Dispatchers.IO) {
        if (config.effectiveEngine != CaptionEngineChoice.CLOUD)
            com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.requireAllowed(context, "speech recognition")
        engineTranslatesToTarget = false
        val cloudMode = com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.sttMode(context)
        activeRoute = captionTranslationRoute(config, cloudMode)
        if (activeRoute in setOf(CaptionTranslationRoute.ENGLISH_PIVOT, CaptionTranslationRoute.ENGLISH_TEXT))
            com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.requireAllowed(context, "translation")
        val resolved=if(config.effectiveEngine==CaptionEngineChoice.CLOUD)config else
            checkNotNull(com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.resolveContinuous(
                context,config,com.sal7one.transiber.platform.android.resources.ResourceManager.get(context).read())){
                "Prepare the selected speech recognition model for continuous capture."
            }
        val spokenLanguage = CaptionLanguages.effectiveSource(resolved, cloudMode, captionLanguageModel(context, resolved))
        resolvedSpokenLanguage = spokenLanguage
        SpeechInputSession(context,resolved,cloudMode,spokenLanguage,activeRoute.sttToEnglish,
            activeRoute==CaptionTranslationRoute.LIVE_TARGET)
    }

    /**
     * Single ordered consumer: pulls staged buffers from the channel in the
     * exact order the capture thread produced them.
     */
    private fun startAudioConsumer() {
        val generation=sessionGeneration
        recognition?.startInput(scope,{generation==sessionGeneration && !currentConfig.paused}){
            if(generation==sessionGeneration)reportError("Audio engine: $it")
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        lastPartial = ""
        displayedPartial = ""
        lastPartialAtMs = System.currentTimeMillis()
        emptySinceMs = null
        partialSinceMs = null
        resetOpportunistic()
        pollJob = scope.launch {
            while (isActive) {
                val config = currentConfig
                val session=recognition ?: break
                val update=try{session.poll(if(config.source==CaptionSource.MIC)ContentOrigin.MICROPHONE else ContentOrigin.PROVIDER)}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){reportError(e.message ?: e.toString());break}
                val local=update.local
                if (local != null) {
                    update.finals.forEach { promoteFinal(it.text,it.language) }
                    val failure = local.state as? com.sal7one.common_jni.speech.SpeechProcessorState.Failed
                    if (failure != null) {
                        reportError(failure.error.message ?: failure.error.toString())
                        break
                    }
                    val text = local.partial?.text.orEmpty()
                    if (text.isNotBlank() || local.finals.isNotEmpty()) lastActivityMs = System.currentTimeMillis()
                    val metrics = String.format(java.util.Locale.ROOT, "Audio queue %.1fs · compute/audio %s",
                        local.pendingSamples / 16000.0,
                        local.realTimeFactor?.let { String.format(java.util.Locale.ROOT, "%.2f×", it) } ?: "measuring…")
                    _state.update { it.copy(partial = if (config.showPartial) text else "", partialTranslation = null,
                        partialRole = primaryTextRole(),
                        localSpeechMetrics = metrics) }
                    continue
                }
                val partial=update.partial
                val now=System.currentTimeMillis()
                if(partial.isNotEmpty())lastActivityMs=now
                update.error?.let{if(update.fatal)reportError(it) else _state.update{s->s.copy(translationNotice=it)}}
                update.notice?.let{_state.update{s->s.copy(translationNotice=it)}}
                if(_state.value.status==Status.ERROR)break
                update.cloudCaptions.forEach(::updateCloudCaption)
                update.finals.forEach{promoteFinal(it.text,it.language)}
                if(update.settled){
                    lastPartial = partial
                    lastPartialAtMs = now
                    displayedPartial = partial
                    _state.update { current ->
                        current.copy(
                            partial = if (config.showPartial && !config.paused) partial else "",
                            partialTranslation = update.translatedPartial?.takeIf { it.isNotBlank() && config.showPartial },
                            partialRole = primaryTextRole(),
                        )
                    }
                    continue
                }

                if (partial.isNotEmpty() && partial != lastPartial) {
                    Log.i(
                        TAG,
                        "Partial (${partial.length} chars, +${now - lastPartialAtMs}ms)",
                    )
                }

                // The first empty observation after text is the voice-end
                // signal for Whisper; freeze its timestamp for the grace clock.
                if (partial.isEmpty()) {
                    if (lastPartial.isNotEmpty() && emptySinceMs == null) emptySinceMs = now
                } else {
                    emptySinceMs = null
                    if (partial != lastPartial) partialSinceMs = now
                }

                when (
                    val decision = decidePromotion(
                        partial = partial,
                        lastPartial = lastPartial,
                        lastPartialAtMs = lastPartialAtMs,
                        emptySinceMs = emptySinceMs,
                        now = now,
                        trustVoiceEnd = config.effectiveEngine == CaptionEngineChoice.WHISPER,
                    )
                ) {
                    is PromotionDecision.Promote -> promotePartial()

                    is PromotionDecision.PromoteAndTrack -> {
                        // ATOMIC promote + track: the old flow promoted
                        // (clearing the partial) and published the new
                        // partial as two state updates, blanking the live
                        // line for a frame — the visible 'whole text
                        // flickers and comes back' during speech.
                        lastPartial = decision.promote
                        lastPartialAtMs = now
                        partialSinceMs = now
                        promoteAndTrackAtomic(decision.track, config)
                        lastPartial = decision.track
                        maybeTranslateStablePartial(decision.track, config, now)
                    }

                    is PromotionDecision.Track -> {
                        lastPartial = decision.text
                        lastPartialAtMs = now
                        publishPartial(decision.text, config)
                        maybeTranslateStablePartial(decision.text, config, now)
                    }

                    is PromotionDecision.TrackStable -> {
                        // In-window rewrite: update the tracked hypothesis,
                        // publish NOTHING (the stable-display lock holds the
                        // shown line until a strict extension arrives).
                        lastPartial = decision.text
                        lastPartialAtMs = now
                        partialSinceMs = now
                    }

                    PromotionDecision.Hold -> Unit
                }
            }
        }
    }

    private fun recordHistoryText(id: Long, text: String, created: Long, detected: String? = null) {
        historyRecorder?.observe(captionHistoryText(id, text, created, activeRoute, engineTranslatesToTarget,
            currentConfig.target.languageTag, detected ?: resolvedSpokenLanguage,
            _state.value.modelName ?: _state.value.engineLabel, currentConfig.source.name))
    }

    private fun promotePartial() {
        val confirmed = lastPartial
        lastPartial = ""
        displayedPartial = ""  // promotion boundary: fresh utterance window
        emptySinceMs = null
        partialSinceMs = null
        if (confirmed.isEmpty()) return
        // The whisper tail-window partial can re-emit the just-promoted line
        // verbatim (publishPartial's live-feedback fallback shows it); promote
        // must never turn that echo into a duplicate history line.
        val lastLine = _state.value.history.lastOrNull()?.original
        if (confirmed == lastLine) {
            Log.i(TAG, "Promotion skipped: echo of the last history line")
            return
        }
        Log.i(TAG, "Caption committed (${confirmed.length} chars)")
        val config = currentConfig

        val lineId = nextLineId.getAndIncrement()
        val promotedAtMs = System.currentTimeMillis()

        _state.update { current ->
            current.copy(
                history = (current.history + CaptionLine(original = confirmed, id = lineId, primaryRole = primaryTextRole()))
                    .takeLast(MAX_HISTORY),
                partial = "",
                partialTranslation = null,
                partialRole = CaptionTextRole.SOURCE,
            )
        }

        recordHistoryText(lineId, confirmed, promotedAtMs)

        // Speak the finalized line: in translate mode with a Marian-stage
        // target the TRANSLATION is the speakable output (it lands via
        // attachTranslation below); everything else speaks now.
        enqueueLocalTranslation(lineId, confirmed, null)
        val marianPending = needsSecondStage(config) || activeRoute == CaptionTranslationRoute.TEXT_TRANSLATOR
        if (!marianPending) {
            speakLine(config, confirmed)
        }

        // Second-stage translation for non-English targets.
        if (needsSecondStage(config)) {
            // Reuse an already-completed opportunistic translation of the same
            // text so the native model is not run twice for one utterance.
            val cached = if (confirmed == opportunisticText) opportunisticTranslation else null
            if (cached != null) {
                opportunisticText = null
                opportunisticTranslation = null
                attachTranslation(lineId, cached, promotedAtMs)
            } else {
                val target = config.target
                enqueueLegacy {
                    translateAndAttach(lineId, confirmed, target, promotedAtMs)
                }
            }
        }
    }

    /**
     * Promotes a SETTLED final from a streaming engine straight into
     * history (the streaming path has no promote/partial cycle — finals ARE
     * the utterance boundaries). Echo guard + speak + Marian kick-off
     * mirror promotePartial.
     */
    private fun updateCloudCaption(update: com.sal7one.transiber.platform.android.engines.cloud.CloudCaptionUpdate) {
        val known = cloudCaptionIds[update.id]
        if (known != null && update.revision <= known.second) return
        val lineId = known?.first ?: nextLineId.getAndIncrement()
        cloudCaptionIds[update.id] = lineId to update.revision
        while (cloudCaptionIds.size > MAX_HISTORY) cloudCaptionIds.remove(cloudCaptionIds.keys.first())
        _state.update { state ->
            val old = state.history.firstOrNull { it.id == lineId }
            val line = if (update.translated) CaptionLine(original = old?.original.orEmpty(), translation = update.text, id = lineId,
                primaryRole = old?.primaryRole ?: CaptionTextRole.SOURCE)
                else CaptionLine(original = update.text, translation = old?.translation, id = lineId, primaryRole = CaptionTextRole.SOURCE)
            state.copy(history = if (old == null) (state.history + line).takeLast(MAX_HISTORY)
                else state.history.map { if (it.id == lineId) line else it })
        }
        historyRecorder?.observe(com.sal7one.transiber.platform.android.storage.history.SavedCaption(
            lineId, System.currentTimeMillis(), original = if (update.translated) "" else update.text,
            translation = if (update.translated) update.text else "",
            sourceLanguage = if (update.translated) null else knownCaptionHistoryLanguage(update.language ?: resolvedSpokenLanguage),
            translationLanguage = if (update.translated) knownCaptionHistoryLanguage(update.language) ?: currentConfig.target.languageTag else null,
            engine = _state.value.modelName ?: _state.value.engineLabel, source = currentConfig.source.name), update.complete)
        lastActivityMs = System.currentTimeMillis()
        if (update.complete) {
            if (!update.translated) enqueueLocalTranslation(lineId, update.text, update.language)
            if (update.translated || activeRoute == CaptionTranslationRoute.ORIGINAL) speakLine(currentConfig, update.text, update.language)
        }
    }

    private fun promoteFinal(finalText: String, sourceLanguage: String? = null) {
        val text = finalText.trim()
        if (text.isEmpty()) return
        Log.i(TAG, "Streaming caption committed (${text.length} chars)")
        lastActivityMs = System.currentTimeMillis()
        val config = currentConfig
        val lineId = nextLineId.getAndIncrement()
        val promotedAtMs = System.currentTimeMillis()
        _state.update { current ->
            current.copy(
                history = (current.history + CaptionLine(original = text, id = lineId, primaryRole = primaryTextRole()))
                    .takeLast(MAX_HISTORY),
            )
        }
        recordHistoryText(lineId, text, promotedAtMs, sourceLanguage)
        enqueueLocalTranslation(lineId, text, sourceLanguage)
        val marianPending = needsSecondStage(config) || activeRoute == CaptionTranslationRoute.TEXT_TRANSLATOR
        if (!marianPending) speakLine(config, text, sourceLanguage)
        if (needsSecondStage(config)) {
            val target = config.target
            enqueueLegacy {
                translateAndAttach(lineId, text, target, promotedAtMs)
            }
        }
    }

    /**
     * Single-state promote + new-partial publish: history gains the
     * confirmed line and the live partial becomes [newPartial] in ONE
     * update, so the live line never blanks between the two (the flicker
     * users saw while text was being typed). Mirrors promotePartial's
     * echo guard and translation kick-off.
     */
    private fun promoteAndTrackAtomic(newPartial: String, config: CaptionOverlayConfig) {
        val confirmed = lastPartial
        if (confirmed.isEmpty()) {
            publishPartial(newPartial, config)
            return
        }
        val lastLine = _state.value.history.lastOrNull()?.original
        val effectiveHistory = if (confirmed == lastLine) {
            _state.value.history  // echo guard: no duplicate line
        } else {
            (_state.value.history + CaptionLine(
                original = confirmed,
                id = nextLineId.getAndIncrement(),
                primaryRole = primaryTextRole(),
            )).takeLast(MAX_HISTORY)
        }
        val promoted = confirmed != lastLine
        Log.i(TAG, if (promoted) "Caption committed and tracked" else "Caption tracked (echo guarded)")
        val promotedAtMs = System.currentTimeMillis()
        // With history HIDDEN the promoted portion is invisible, so stripping
        // it from the live line would leave only a lone-word tail on screen.
        // Keep the full growing utterance instead; strip only when the faded
        // history actually shows the promoted line.
        val stripped = if (config.historyLines > 0) {
            stripPromotedPrefix(newPartial, confirmed)
        } else {
            newPartial
        }
        val echoFallback = stripped.isBlank() && newPartial.isNotBlank()
        displayedPartial = ""  // promote+track is a window boundary
        val display = stableLiveText(if (echoFallback) newPartial else stripped, displayedPartial)
        displayedPartial = display

        _state.update { current ->
            current.copy(
                history = effectiveHistory,
                partial = if (config.showPartial && !config.paused) display else "",
                partialTranslation = null,
                partialRole = primaryTextRole(),
            )
        }

        if (promoted) {
            recordHistoryText(effectiveHistory.last().id, confirmed, promotedAtMs)
            enqueueLocalTranslation(effectiveHistory.last().id, confirmed, null)
            val marianPending = needsSecondStage(config) || activeRoute == CaptionTranslationRoute.TEXT_TRANSLATOR
            if (!marianPending) speakLine(config, confirmed)
            if (needsSecondStage(config)) {
                val lineId = (effectiveHistory.lastOrNull() ?: return).id
                val cached = if (confirmed == opportunisticText) opportunisticTranslation else null
                if (cached != null) {
                    opportunisticText = null
                    opportunisticTranslation = null
                    attachTranslation(lineId, cached, promotedAtMs)
                } else {
                    val target = config.target
                    enqueueLegacy {
                        translateAndAttach(lineId, confirmed, target, promotedAtMs)
                    }
                }
            }
        }
    }

    private suspend fun translateAndAttach(
        lineId: Long,
        text: String,
        target: TranslationTarget,
        promotedAtMs: Long,
    ) {
        val generation = sessionGeneration
        val result = translateLegacy(text, target)
        if (generation != sessionGeneration) return
        when (result) {
            is TranslationResult.Translated -> attachTranslation(lineId, result.text, promotedAtMs)

            is TranslationResult.Unavailable -> {
                Log.w(TAG, "Translation unavailable; details available in UI")
                _state.update { it.copy(translationNotice = result.reason) }
            }
        }
    }

    private fun attachTranslation(lineId: Long, translated: String, promotedAtMs: Long) {
        historyRecorder?.translation(lineId, translated, currentConfig.target.languageTag)
        if (_state.value.history.none { it.id == lineId }) return
        val elapsedMs = System.currentTimeMillis() - promotedAtMs
        Log.i(TAG, "Translation attached in ${elapsedMs} ms for line #$lineId")
        _state.update { current ->
            current.copy(
                history = attachTranslationById(current.history, lineId, translated),
                translationNotice = null,
            )
        }
        if (currentConfig.speakCaptions) {
            speakLine(currentConfig, translated)
        }
    }

    /**
     * Voice output for finalized lines (device / on-device neural / BYOK
     * cloud — see CaptionSpeaker). The speaker is rebuilt when the choice
     * changes; CLOUD and NATIVE are availability-gated at construction.
     */
    private var speaker: EngineLifecycle<CaptionSpeakerChoice,CaptionSpeaker>? = null
    private val speechQueue=TaskQueue(4)
    private var speakerEpoch=0L

    private fun speakLine(config: CaptionOverlayConfig, text: String, detectedLanguage: String? = null) {
        if (!config.speakCaptions || text.isBlank()) return
        val generation = sessionGeneration
        val epoch=speakerEpoch
        val job=speechQueue.tryCreate(scope,run=work@{
            if (epoch!=speakerEpoch || generation != sessionGeneration || !currentConfig.speakCaptions || currentConfig.paused || stopping) return@work
            val choice = config.speakerChoice
            if (choice != CaptionSpeakerChoice.CLOUD && !CaptionSpeakerFactory.isAvailable(context, choice, config.speakerGender)) {
                _state.update {
                    it.copy(translationNotice = "Voice unavailable (${choice.label}) — pick another in settings")
                }
                return@work
            }
            try {
                val owner=speaker?.takeUnless{it.isRetired} ?: EngineLifecycle<CaptionSpeakerChoice,CaptionSpeaker>(
                    {choice->CaptionSpeakerFactory.create(context,choice){message->_state.update{it.copy(translationNotice=message)}}},
                    CaptionSpeaker::stop,{it.release()},Dispatchers.Main.immediate).also{speaker=it}
                val languageTag = if (config.mode == CaptionMode.TRANSLATE && activeRoute !in setOf(CaptionTranslationRoute.ORIGINAL, CaptionTranslationRoute.UNSUPPORTED)) {
                    config.target.languageTag
                } else {
                    detectedLanguage?.takeUnless {it == "auto" || it.isBlank()}
                        ?: CaptionLanguages.effectiveSource(config, com.sal7one.transiber.platform.android.storage.cloud.CloudConfigStore.sttMode(context), captionLanguageModel(context,config)).takeUnless {it == "auto"}
                        ?: if (choice == CaptionSpeakerChoice.CLOUD) "und" else run {_state.update {it.copy(translationNotice="Read aloud needs a recognized language. Choose a spoken language supported by this model.")};return@work}
                }
                Log.i(TAG, "Speaking line via ${choice.label} ($languageTag)")
                owner.use(choice,Dispatchers.Main.immediate){current->
                    if(epoch==speakerEpoch && generation==sessionGeneration && currentConfig.speakerChoice==choice && currentConfig.speakCaptions && !currentConfig.paused && !stopping)
                        current.speak(text,languageTag,config.speakerGender,config.speakerVolume)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { _state.update { it.copy(translationNotice = e.message ?: e.toString()) } }
        })
        if(job==null)_state.update{it.copy(translationNotice="Read-aloud queue is full; captions are retained.")}
        else job.start()
    }

    /** Stop the current utterance immediately (remote "silence voice"). */
    fun silenceSpeaker() {
        releaseSpeaker()
    }

    private fun releaseSpeaker() {
        speakerEpoch++
        val previous=speaker ?: return
        speaker=null
        previous.cancel()
        cleanupScope.launch{previous.release()}
    }

    private fun publishPartial(text: String, config: CaptionOverlayConfig) {
        if (config.showPartial && !config.paused) {
            // Never re-show words that already made it into history: the
            // whisper tail-window partial re-decodes the promoted region. If
            // stripping would blank the line entirely, keep the raw partial —
            // live feedback beats a momentary repetition (the engine-level
            // dedupe already prevents most overlaps).
            val promoted = _state.value.history.lastOrNull()?.original
            val stripped = stripPromotedPrefix(text, promoted)
            val echoFallback = stripped.isBlank() && text.isNotBlank()
            if (echoFallback) displayedPartial = ""  // tail echo re-opens the window
            val candidate = if (echoFallback) text else stripped
            // STABLE-DISPLAY LOCK: the visible line may only grow within one
            // utterance window. Held candidates emit NOTHING — no flicker.
            val display = stableLiveText(candidate, displayedPartial)
            if (display == displayedPartial && display.isNotEmpty() && candidate != display) {
                return
            }
            displayedPartial = display
            _state.update { it.copy(partial = display, partialTranslation = null, partialRole = primaryTextRole()) }
        }
    }

    /**
     * Opportunistically translate a partial that has stabilized (unchanged for
     * [STABLE_PARTIAL_MS]) so a translation can appear before the utterance is
     * promoted. Runs on the single-thread [translationDispatcher], so it never
     * blocks the poller and never races the native engine; history is only
     * ever written by [promotePartial], which reuses a matching result.
     */
    private fun maybeTranslateStablePartial(text: String, config: CaptionOverlayConfig, now: Long) {
        if (config.mode != CaptionMode.TRANSLATE) return
        if (!needsSecondStage(config)) return
        if (!config.showPartial || config.paused) return
        val since = partialSinceMs ?: return
        if (now - since < STABLE_PARTIAL_MS) return
        if (text == opportunisticText) return
        opportunisticText = text
        opportunisticTranslation = null
        val target = config.target
        val generation = sessionGeneration
        enqueueLegacy {
            val result = translateLegacy(text, target)
            if (generation != sessionGeneration) return@enqueueLegacy
            when (result) {
                is TranslationResult.Translated -> {
                    opportunisticTranslation = result.text
                    _state.update { current ->
                        if (current.partial == text) current.copy(partialTranslation = result.text) else current
                    }
                }

                is TranslationResult.Unavailable -> {
                    Log.w(TAG, "Partial translation unavailable; details available in UI")
                }
            }
        }
    }

    private fun resetOpportunistic() {
        opportunisticText = null
        opportunisticTranslation = null
    }

    /**
     * Stage captured PCM for the ordered consumer. Called from the capture
     * thread; never blocks on inference. Every accepted sample stays ordered;
     * overload fails visibly rather than omitting words or accumulating lag.
     */
    fun pushAudio(pcm: ShortArray, sampleCount: Int) {
        if (sampleCount <= 0 || sampleCount > pcm.size || stopping || clearingTranscript || currentConfig.paused ||
            _state.value.status == Status.ERROR) return
        val session=recognition ?: return
        if(!session.offer(pcm,sampleCount))session.error?.let{reportError(it)}

    }

    fun markCaptureSilent(silent: Boolean) {
        val status = when {
            silent && _state.value.status == Status.RUNNING -> Status.CAPTURE_SILENT
            !silent && _state.value.status == Status.CAPTURE_SILENT -> Status.RUNNING
            else -> _state.value.status
        }
        _state.update { current ->
            if (current.status == Status.ERROR) current else current.copy(status = status)
        }
    }

    /** Playback pauses belong to the same audio session and must never reconnect it. */
    fun onCaptureResumed() { markCaptureSilent(false) }

    fun clearTranscript() {
        if (clearingTranscript) return
        historyRecorder?.boundary()
        displayedPartial = ""
        lastPartial = ""
        emptySinceMs = null
        partialSinceMs = null
        resetOpportunistic()
        releaseSpeaker()
        _state.update { it.copy(history = emptyList(), partial = "", partialTranslation = null,
            partialRole = CaptionTextRole.SOURCE, translationNotice = null, localTranslationMetrics = null) }
        // Cloud reset() only clears its UI queue: old server audio can still return.
        // A new connection/request worker is the reliable boundary between videos.
        if (!currentConfig.paused && !stopping && _state.value.status != Status.ERROR &&
            (_state.value.status == Status.LOADING_MODEL || recognition?.remote==true)) {
            start(currentConfig) { }
            return
        }
        if (stopping) {
            pollJob?.cancel()
            translationScope.cancel()
            ++translationGeneration
            localTranslationBridge?.close()
            return // Preserve the generation awaited by the service's Stop drain.
        }
        val generation = ++sessionGeneration
        translationScope.cancel()
        translationScope = CoroutineScope(SupervisorJob() + translationDispatcher)
        legacyQueue=TaskQueue(4)
        if (activeRoute == CaptionTranslationRoute.TEXT_TRANSLATOR) localTranslationBridge?.reset()
        if (currentConfig.paused || stopping || _state.value.status == Status.ERROR) return
        val session=recognition ?: return
        clearingTranscript=true
        val oldPoll=pollJob.also{it?.cancel()}
        session.stopInput()
        _state.update { it.copy(status = Status.LOADING_MODEL) }
        clearJob = scope.launch {
            try {
                oldPoll?.join()
                session.reset()
                if(generation!=sessionGeneration)return@launch
                _state.update { it.copy(status = Status.RUNNING) }
                startAudioConsumer()
                startPolling()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (generation == sessionGeneration) reportError("Clear captions: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                if (generation == sessionGeneration) clearingTranscript = false
            }
        }
    }

    fun stop(onDrained: (() -> Unit)? = null) {
        if (stopping) return
        stopping = true
        // DRAIN, don't drop: the audio source has ended, but the provider is
        // still processing the buffered tail. Keep the poller alive so the
        // trailing words keep landing, tell the engine the capture ended
        // (OpenAI commits its buffer, Deepgram sends CloseStream), and only
        // tear down once arrivals go quiet (or the hard cap hits).
        val gen = sessionGeneration
        val session=recognition
        scope.launch {
            try{session?.finishInput()}
            catch(e:CancellationException){throw e}
            catch(e:Exception){reportError(e.message ?: e.toString())}
            if(gen!=sessionGeneration)return@launch
            val started = System.currentTimeMillis()
            while (CaptionDrainPolicy.shouldWait(System.currentTimeMillis(), started, lastActivityMs,
                session?.pending==true,
                translationPending(), DRAIN_QUIET_MS, DRAIN_MAX_MS)
            ) {
                delay(400)
            }
            if (gen != sessionGeneration) return@launch  // a new session took over
            if (session?.pending==true) reportError("Cloud speech timed out while finishing the last caption")
            // Promote before retiring the shared translation owner; the final
            // utterance must still enter the bounded second-stage queue.
            pollJob?.cancel()
            promotePartial()
            while(gen==sessionGeneration && translationPending() && System.currentTimeMillis()-started<DRAIN_MAX_MS)delay(100)
            if(gen!=sessionGeneration)return@launch
            if(translationPending())_state.update{it.copy(translationNotice="Translation did not finish before capture stopped; original captions are retained.")}
            stopInternal(promotePending = false)
            _state.update { if (it.status == Status.ERROR) it else it.copy(status = Status.STOPPED) }
            onDrained?.invoke()
        }
    }

    private fun enqueueLegacy(work:suspend ()->Unit) {
        val job=legacyQueue.tryCreate(translationScope,run=work)
        if(job==null) {
            _state.update{it.copy(translationNotice="Translation queue is full; original captions are retained.")}
        }else job.start()
    }

    private fun translationPending()=localTranslationBridge?.hasPendingWork==true ||
        translationScope.coroutineContext[Job]?.children?.any{it.isActive}==true

    private fun stopInternal(promotePending: Boolean) {
        clearJob?.cancel()
        clearingTranscript = false
        ++translationGeneration
        val oldBridge = localTranslationBridge
        localTranslationBridge = null
        oldBridge?.close()
        val pendingCleanup = translationCleanup
        val oldTask=legacyTranslationTask.also{legacyTranslationTask=null}
        oldTask?.cancel()
        val oldScope=translationScope
        oldScope.cancel()
        translationCleanup = cleanupScope.launch {
            pendingCleanup?.join()
            try{oldBridge?.awaitClosed()}finally{
                oldScope.coroutineContext[Job]?.join()
                oldTask?.release()
            }
        }
        val oldPoll=pollJob
        oldPoll?.cancel()
        pollJob=null
        val stale=recognition
        recognition=null
        if(promotePending)promotePartial()
        if(stale!=null){
            stale.cancel()
            val previous=engineCleanup
            engineCleanup=cleanupScope.launch{
                previous?.join()
                oldPoll?.join()
                stale.release()
            }
        }
        // Release the ~120 MB translation engine when the session stops.
        // Off the caller thread (stop()/teardown can arrive on Main) and the
        // native side keeps the engine alive until an in-flight translate
        // finishes (shared_ptr registry), so this never blocks on a decode.

        releaseSpeaker()
    }

    fun shutdown() {
        shutDown = true
        ++sessionGeneration
        stopInternal(promotePending = false)
        recognition?.stopInput()
        if (externalScope == null) scope.cancel()
    }

    /** Wait after shutdown before another page loads a large model. Includes canceled initialization. */
    suspend fun awaitReleased() = withContext(NonCancellable) {
        loadMutex.withLock { }
        engineCleanup?.join()
        translationCleanup?.join()
        cleanupScope.coroutineContext[Job]?.children?.toList()?.forEach { it.join() }
    }

    companion object {
        private const val TAG = "CaptionEngine"
        const val SAMPLE_RATE = 16_000
        private const val MAX_HISTORY = CAPTION_MAX_HISTORY
        // Source-stop drain: keep the session alive until caption arrivals
        // are quiet for DRAIN_QUIET_MS (or the hard cap) so trailing
        // in-flight words from the provider are never dropped.
        private const val DRAIN_QUIET_MS = 3_000L
        private const val DRAIN_MAX_MS = 15_000L
    }
}

/**
 * The caption content a session shell renders once it has something to show:
 * finalized utterances plus the live partial. Status/error/engine plumbing
 * stays on [CaptionEngineController.State].
 */
data class CaptionSessionContent(
    val history: List<CaptionLine> = emptyList(),
    val partial: String = "",
)

/**
 * The one derived shell state (utils-bible: one convention) for the live
 * caption overlay session. Pure fold of [CaptionEngineController.State],
 * mapped conservatively, precedence:
 *
 * 1. Error: non-blank error field wins over everything (Status.ERROR always
 *    sets one at engine load failure; a blank/null message on an ERROR status
 *    still must not render as content — fallback reason supplied).
 * 2. Loading while actively listening/recording — RUNNING and CAPTURE_SILENT
 *    are one live session — plus LOADING_MODEL. The "Listening…" wording is
 *    label-available-separately (engineLabel/partial on State), since
 *    ScreenState.Loading carries none.
 * 3. Empty only when idle/stopped AND no transcript content remains.
 * 4. Ready otherwise: any residual content after STOPPED (drained tail)
 *    stays viewable instead of being hidden behind Loading/Empty.
 */
fun captionScreenState(state: CaptionEngineController.State): ScreenState<CaptionSessionContent> = when {
    state.status == CaptionEngineController.Status.ERROR || !state.error.isNullOrBlank() ->
        ScreenState.Error(
            state.error?.trim()?.takeIf { it.isNotEmpty() } ?: "Caption engine failed",
        )
    state.status == CaptionEngineController.Status.LOADING_MODEL ||
        state.status == CaptionEngineController.Status.RUNNING ||
        state.status == CaptionEngineController.Status.CAPTURE_SILENT -> ScreenState.Loading
    state.history.isEmpty() && state.partial.isBlank() -> ScreenState.Empty
    else -> ScreenState.Ready(
        CaptionSessionContent(history = state.history, partial = state.partial),
    )
}
