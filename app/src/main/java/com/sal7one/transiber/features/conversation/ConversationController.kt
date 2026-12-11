package com.sal7one.transiber.features.conversation

import com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks

import com.sal7one.transiber.platform.android.runtime.CaptionSessionPort
import com.sal7one.transiber.inputs.audio.MicrophoneInput
import com.sal7one.transiber.platform.android.resources.recognition.label
import com.sal7one.transiber.platform.android.storage.captions.CaptionMode
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.captions.CaptionSource
import com.sal7one.transiber.platform.android.storage.history.ConversationStore
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings

import android.annotation.SuppressLint
import android.content.Context
import com.sal7one.hearth.core.tasks.*
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.TranslationTaskOwner
import com.sal7one.common_jni.translation.LocalTranslationSession
import com.sal7one.common_jni.translation.TranslationCatalog
import com.sal7one.common_jni.translation.TextTranslationChunks

import com.sal7one.transiber.platform.android.runtime.LocalWorkGate

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File
import kotlin.coroutines.resume

internal enum class ConversationStatus { READY, PREPARING, LISTENING, FINISHING, TRANSLATING, SPEAKING }

internal data class ConversationState(
    val session: ConversationSession = ConversationSession(),
    val history: List<ConversationSession> = emptyList(),
    val status: ConversationStatus = ConversationStatus.READY,
    val activeSpeaker: Int? = null,
    val partial: String = "",
    val busy: Boolean = false,
    val listening: Boolean = false,
    val error: String? = null,
    val saveHistory: Boolean = true,
    val translatedParts: Int = 0,
    val translationParts: Int = 0,
)

/** Screen-owned microphone sessions; never creates an overlay or changes caption preferences. */
internal class ConversationController(private val context: Context, initialLanguages: Pair<String,String>? = null, private val transient: Boolean = false) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val store = ConversationStore(context)
    private val prefs = com.sal7one.transiber.platform.android.storage.UserPreferences.store(context, "conversation-options")
    private val _state = MutableStateFlow(ConversationState(session = initialLanguages?.let {ConversationSession(first=it.first,second=it.second)} ?: ConversationSession(), saveHistory = !transient && prefs.getBoolean("save", true)))
    val state: StateFlow<ConversationState> = _state.asStateFlow()
    private val microphone=MicrophoneInput(context)
    private var operation: Job? = null
    @Volatile private var translator: TranslationTaskOwner? = null
    private var finish = CompletableDeferred<Unit>()
    private var generation = 0L
    var onTranslation: ((ConversationTurn) -> Unit)? = null

    init {
        if(!transient)scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { store.list() }
                if (initialLanguages != null) _state.update { it.copy(history=saved) }
                else if (!_state.value.busy && _state.value.session.turns.isEmpty()) _state.update { it.copy(
                    history = saved, session = saved.firstOrNull() ?: it.session.copy(
                        first = prefs.getString("first", "ar") ?: "ar", second = prefs.getString("second", "en") ?: "en")) }
            } catch (e: Exception) { _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) } }
        }
    }

    fun languages(first: String, second: String) {
        if (_state.value.busy) return
        if(!transient)prefs.edit().putString("first", first).putString("second", second).apply()
        _state.update { it.copy(session = it.session.copy(first = first, second = second)) }; persist()
    }
    fun rename(title: String) { _state.update { it.copy(session = it.session.copy(title = title.trim().ifBlank { "Conversation" })) }; persist() }
    fun saveHistory(enabled: Boolean) {
        prefs.edit().putBoolean("save", enabled).apply()
        // Turning saving off starts a separate temporary conversation: later turns must never leak
        // into an already saved session. Previously saved sessions remain available in History.
        _state.update { it.copy(saveHistory = enabled, session = if (enabled) it.session else ConversationSession(first = it.session.first, second = it.session.second)) }
        if (enabled) persist()
    }
    fun newSession() { if (!_state.value.busy) _state.update { it.copy(session = ConversationSession(first = it.session.first, second = it.session.second), error = null) } }
    fun openSession(session: ConversationSession) { if (!_state.value.busy) _state.update { it.copy(session = session, error = null) } }
    fun deleteSession(id: String) {
        if (_state.value.busy) return
        _state.update { it.copy(history = it.history.filterNot { s -> s.id == id }, session = if (it.session.id == id) ConversationSession(first = it.session.first, second = it.session.second) else it.session) }
        disk.launch { store.delete(id) }
    }
    fun reportError(text: String) { _state.update { it.copy(error = text) } }

    private fun persist() {
        val current = _state.value
        if (!current.saveHistory || current.session.turns.isEmpty()) return
        val snapshot = current.session
        _state.update { it.copy(history = (it.history.filterNot { s -> s.id == snapshot.id } + snapshot).sortedByDescending { s -> s.created }) }
        disk.launch {
            try { store.save(snapshot) }
            catch (e: Exception) { _state.update { it.copy(error = "History: ${e.message ?: e.javaClass.simpleName}") } }
        }
    }

    fun speak(speaker: Int, config: CaptionOverlayConfig) = begin(speaker, config, null)
    fun recognize(speaker: Int, config: CaptionOverlayConfig) = begin(speaker, config, null, recognitionOnly = true)
    fun type(speaker: Int, text: String, config: CaptionOverlayConfig) { if (text.isNotBlank()) begin(speaker, config, text.trim()) }
    fun finish() { finish.complete(Unit); _state.update { it.copy(status = ConversationStatus.FINISHING, listening = false) } }
    fun cancel() {
        translator?.cancel()
        operation?.cancel()
    }
    fun retry(turn: ConversationTurn, config: CaptionOverlayConfig) {
        if (!_state.value.busy && turn.original.isNotBlank()) begin(turn.speaker, config, turn.original, turn)
    }

    private fun begin(speaker: Int, config: CaptionOverlayConfig, typed: String?, retry: ConversationTurn? = null, recognitionOnly: Boolean = false) {
        if (_state.value.busy) return
        if (CaptionSessionPort.running.value) { reportError("Stop live captions before starting a conversation."); return }
        val session = _state.value.session
        val source = retry?.source ?: if (speaker == 0) session.first else session.second
        val target = retry?.target ?: if (speaker == 0) session.second else session.first
        val route = "Preparing $source → $target"
        val turn = retry?.copy(status = TurnStatus.TRANSLATING, error = null, route = route) ?: ConversationTurn(speaker = speaker, source = source, target = target, route = route,
            original = typed.orEmpty(), status = if (typed == null) TurnStatus.LISTENING else TurnStatus.TRANSLATING)
        _state.update { it.copy(session = if (retry == null) it.session.copy(turns = it.session.turns + turn) else it.session.updateTurn(session.id, turn),
            busy = true, activeSpeaker = speaker, status = ConversationStatus.PREPARING, error = null, partial = "",
            translatedParts = 0, translationParts = 0) }
        persist()
        val gen = ++generation
        finish = CompletableDeferred()
        operation = scope.launch {
            var lease: AutoCloseable? = null
            var currentTurn = turn
            try {
                // Snapshot language-scoped selections before opening either recognizer or translator.
                // The full conversation and two-panel workspace share the same resource resolver.
                val (recognizer,translationRoute)=withContext(Dispatchers.IO){
                    val selectedConfig=if(typed!=null || recognitionOnly)config else
                        checkNotNull(com.sal7one.transiber.platform.android.registry.recognition.WorkspaceSpeechRoutes.resolve(
                            context,source,config,com.sal7one.transiber.platform.android.resources.ResourceManager.get(context).read()
                        )){"Prepare a speech recognizer for $source in the language resources."}
                    val selectedRoute=if(recognitionOnly || source==target)null else {
                        val settings=com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings.current(context)
                        val explicit=settings.model("TRANSLATION",source,target)
                        val localId=explicit ?: ConversationTranslationSettings.localModel(context,config.localTranslationModelId)
                        AndroidTranslationTasks.resolveTask(context,source,target,localId,explicit=explicit)
                    }
                    selectedConfig to selectedRoute
                }
                currentTurn=currentTurn.copy(route="${recognizer.engine.label} / ${recognizer.modelId} → ${translationRoute?.label ?: if(recognitionOnly)"Recognition" else "Same language"}")
                _state.update{it.copy(session=it.session.updateTurn(session.id,currentTurn))};persist()
                lease = LocalWorkGate.acquire("Conversation")
                val result=TaskService.execute<Unit>(
                    recognition=typed==null,
                    acquire={
                    if (typed == null) {
                    val captured=microphone.capture(recognizer,source,finish,{listening->
                        _state.update{it.copy(status=if(listening)ConversationStatus.LISTENING else ConversationStatus.FINISHING,listening=listening)}
                    },{original,partial->
                        if(original!=currentTurn.original){
                            currentTurn=currentTurn.copy(original=original)
                            _state.update{it.copy(session=it.session.updateTurn(session.id,currentTurn))};persist()
                        }
                        _state.update{it.copy(partial=partial)}
                    })
                    currentTurn=currentTurn.copy(original=captured.text)
                    _state.update{it.copy(session=it.session.updateTurn(session.id,currentTurn),partial="")};persist()
                }
                    check(currentTurn.original.isNotBlank()) { "No speech was recognized. Try speaking closer to the microphone." }
                    LanguageContent(turn.id.toString(),currentTurn.original,source,
                        if(typed==null)ContentOrigin.MICROPHONE else ContentOrigin.TYPED)
                    },
                    target=if(recognitionOnly)null else target,
                    translation=if(recognitionOnly)null else { content,to->
                        // TaskService bypasses this callback for the same-language identity route.
                        val activeRoute=checkNotNull(translationRoute)
                        withContext(Dispatchers.IO){
                            val task=TranslationTaskOwner({activeRoute.open(context)})
                            translator=task
                            try{
                                task.translateContent(content,to,if(activeRoute.cloud==null)320 else 4000){completed,total->
                                    _state.update{it.copy(translatedParts=completed,translationParts=total)}
                                }
                            }finally{try{task.release()}finally{translator=null}}
                        }
                    },
                    stage={stage->if(stage==TaskService.Stage.TRANSLATION){
                        currentTurn=currentTurn.copy(status=TurnStatus.TRANSLATING)
                        _state.update{it.copy(session=it.session.updateTurn(session.id,currentTurn),status=ConversationStatus.TRANSLATING,partial="")}
                        persist()
                    }}
                )
                currentTurn=currentTurn.copy(original=result.original.text,
                    translation=result.translation?.text.orEmpty(),status=TurnStatus.COMPLETE,error=null)
                _state.update{it.copy(session=it.session.updateTurn(session.id,currentTurn))};persist()
                onTranslation?.invoke(currentTurn)
            } catch (e: CancellationException) {
                val partial = _state.value.partial
                currentTurn = currentTurn.copy(original = listOf(currentTurn.original, partial).filter { it.isNotBlank() }.joinToString(" "), status = TurnStatus.INTERRUPTED, error = "Interrupted. Review the original text before retrying translation.")
                _state.update { it.copy(session = it.session.updateTurn(session.id, currentTurn)) }; persist()
            } catch (e: Throwable) {
                if (e !is Exception && e !is LinkageError) throw e
                val message = e.message ?: e.javaClass.simpleName
                currentTurn = currentTurn.copy(status = TurnStatus.ERROR, error = message)
                _state.update { it.copy(session = it.session.updateTurn(session.id, currentTurn), error = message) }; persist()
            } finally {
                try { withContext(NonCancellable) {
                    try{translator?.release()}finally{translator=null;lease?.close()}
                } } catch(e:Exception){reportError(e.message ?: e.toString())}
                catch(e:LinkageError){reportError(e.message ?: e.toString())}
                finally {
                if (generation == gen) _state.update { it.copy(status = ConversationStatus.READY, busy = false, activeSpeaker = null, listening = false, partial = "", translatedParts = 0, translationParts = 0) }
                }
            }
        }
    }

    override fun close() {
        onTranslation = null
        cancel()
        scope.launch {
            operation?.join()
            scope.cancel()
            disk.launch { store.close(); disk.cancel() }
        }
    }
}
