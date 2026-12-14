package com.sal7one.hearth.desktop.runtime

import com.sal7one.common_jni.desktop.DesktopBackendSpeechNative
import com.sal7one.common_jni.desktop.DesktopQwenNative
import com.sal7one.common_jni.desktop.DesktopWhisperNative
import com.sal7one.common_jni.translation.Ct2Native
import com.sal7one.common_jni.translation.LocalTranslationNative
import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.hearth.core.registry.UnderstandingResource
import com.sal7one.hearth.core.resources.UnderstandingOutput
import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.runBlocking
import com.sal7one.hearth.desktop.media.DesktopMediaDecoder
import com.sal7one.hearth.tts.chatterbox.ChatterboxCatalog
import com.sal7one.hearth.tts.chatterbox.ChatterboxGraph
import com.sal7one.hearth.tts.chatterbox.ChatterboxPerth
import com.sal7one.hearth.tts.chatterbox.ChatterboxSpeechEngine
import com.sal7one.hearth.tts.magpie.MagpieCatalog
import com.sal7one.hearth.tts.magpie.MagpieSpeechEngine
import com.sal7one.hearth.tts.moss.MossCatalog
import com.sal7one.hearth.tts.moss.MossSpeechEngine
import com.sal7one.hearth.tts.omnivoice.OmniVoiceCatalog
import com.sal7one.hearth.tts.omnivoice.OmniVoiceSpeechEngine
import com.sal7one.hearth.tts.supertonic.SupertonicCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class IncludedVoice(val languages:Set<String>,val synthesize:suspend (String,String)->GeneratedAudio)

/** Independent desktop adapters. Native handles are private to this owner, never shared with Android. */
class DesktopEngines(
    credentials: CredentialResolver,
    val appDataDirectory: Path = defaultDataDirectory(),
    /** Where verified native libraries are extracted. A service worker shares the app's copy while keeping its own outputs private. */
    nativeRuntimeDirectory: Path = appDataDirectory,
    private val includedVoice: IncludedVoice?,
) : PipelineEngines, AutoCloseable {
    constructor(
        credentials: CredentialResolver,
        appDataDirectory: Path = defaultDataDirectory(),
        nativeRuntimeDirectory: Path = appDataDirectory,
    ) : this(credentials, appDataDirectory, nativeRuntimeDirectory, null)

    private val cloud = DesktopCloud(credentials, appDataDirectory)
    private val voices = DesktopVoiceCache(appDataDirectory)
    private val mingVerification = Any()
    private var mingVerified: ComponentModelStamp? = null
    private val mingVoices = DesktopVoiceCache(
        appDataDirectory,
        engineId = "ming-local",
        sampleRate = 44_100,
        defaultVoice = "US_Emma",
        assetNames = MingLocalModel.assets,
        engineFactory = { path, threads -> MingLocalEngine(path.toFile(), threads) },
    )
    private val mossVoices = DesktopVoiceCache(
        appDataDirectory,
        engineId = "moss-tts-local",
        sampleRate = 48_000,
        defaultVoice = "Ava",
        assetNames = MossCatalog.assets.map { it.filename },
        engineFactory = { path, threads -> MossSpeechEngine(path.toFile(), threads) },
    )
    private val omnivoiceVoices = DesktopVoiceCache(
        appDataDirectory,
        engineId = "omnivoice-tts-local",
        sampleRate = 24_000,
        defaultVoice = "design-female",
        assetNames = OmniVoiceCatalog.assets.map { it.filename },
        engineFactory = { path, _ -> OmniVoiceSpeechEngine(path.toFile()) },
    )
    private val magpieVoices = DesktopVoiceCache(
        appDataDirectory,
        engineId = "magpie-tts-local",
        sampleRate = 22_050,
        defaultVoice = "Aria",
        assetNames = MagpieCatalog.weights.map { it.filename } + MagpieCatalog.tokenizer.map { "tokenizer/${it.filename}" },
        engineFactory = { path, threads -> MagpieSpeechEngine(path.toFile(), threads) },
    )
    /** Chatterbox fingerprints the derived graph and watermark, not the raw downloadable sources. */
    private val chatterboxVoices = DesktopVoiceCache(
        appDataDirectory,
        engineId = "chatterbox-tts-local",
        sampleRate = 24_000,
        defaultVoice = "default",
        assetNames = ChatterboxCatalog.assets.map { if (it.filename == ChatterboxGraph.SOURCE_FILENAME) ChatterboxGraph.FILENAME else it.filename } + ChatterboxPerth.FILENAME,
        engineFactory = { path, threads -> ChatterboxSpeechEngine(path.toFile(), threads) },
        prepare = ::prepareChatterbox,
    )
    private val closed=AtomicBoolean()
    private sealed interface TranslationKey {
        data class Gguf(val path:Path,val mode:Int,val compute:DesktopCompute,val threads:Int,
            val selection:EngineSelection,val bytes:Long,val modified:java.nio.file.attribute.FileTime):TranslationKey
        data class Ct2(val root:Path,val mode:Int,val stamp:ComponentModelStamp,val selection:EngineSelection):TranslationKey
    }
    private sealed interface TranslationEngine {
        fun cancel()
        fun close()
        data class Gguf(val handle:Long):TranslationEngine {
            override fun cancel()=LocalTranslationNative.cancel(handle)
            override fun close()=LocalTranslationNative.destroy(handle)
        }
        data class Ct2(val engine:DesktopCt2TranslationEngine):TranslationEngine {
            override fun cancel()=engine.cancel()
            override fun close()=engine.close()
        }
    }
    private val translationOwner=EngineLifecycle<TranslationKey,TranslationEngine>(
        open={ key ->
            check(!closed.get()){"Desktop engines are closed"}
            when(key){
                is TranslationKey.Gguf->{
                    verifiedModel(key.selection)
                    check(Files.size(key.path)==key.bytes && Files.getLastModifiedTime(key.path)==key.modified){"Translation model changed before loading"}
                    check(LocalTranslationNative.promptProtocolVersion()==LocalTranslationNative.PROTOCOL_VERSION){"Local translation native prompt protocol mismatch"}
                    val handle=LocalTranslationNative.createWithBackend(key.path.toString().toByteArray(),key.mode,key.threads,key.compute.backend,key.compute.gpuDevice)
                    check(handle!=0L){"Translation returned an invalid model handle"}
                    TranslationEngine.Gguf(handle)
                }
                is TranslationKey.Ct2->{
                    val context=currentCoroutineContext()
                    check(Ct2ModelIntegrity.verify(key.root,key.mode,key.selection){context.ensureActive()}==key.stamp){"CTranslate2 components changed before model loading"}
                    TranslationEngine.Ct2(DesktopCt2TranslationEngine.open(key.root,key.mode))
                }
            }
        },cancelEngine=TranslationEngine::cancel,closeEngine={it.close()})
    init { DesktopNativeLibraries.configure(nativeRuntimeDirectory) }

    /**
     * The NVIDIA devices the Nemotron CUDA backend can run on, asked once: loading that library
     * needs the NVIDIA driver, so on most computers this is a failure whose reason
     * [gpuDevices] reports when someone asks for CUDA.
     */
    private val nemotronCudaDevices: Result<List<DesktopGpuDevice>> by lazy {
        runCatching {
            DesktopNativeLibraries.readiness(NEMOTRON_CUDA_LIBRARY)?.let { error(it) }
            DesktopBackendSpeechEngine.gpuDevices(NEMOTRON_CUDA_LIBRARY, "cuda")
        }
    }

    override fun capabilities(): List<EngineDescriptor> {
        fun local(id: String, name: String, stage: PipelineStage, library: String, languages: Set<String> = emptySet(), streaming: Boolean = false): EngineDescriptor {
            var error = DesktopNativeLibraries.readiness(library)
            val backendLibrary = when (id) {
                "transcribepsy-local" -> "hearth_transcribepsy"
                "nemotron-asr-local" -> "hearth_nemotron"
                "moonshine-local", "omnilingual-local", "phonon-local" -> "hearth_desktop_qwen3_asr"
                else -> null
            }
            if (backendLibrary != null && error == null) error = DesktopNativeLibraries.readiness(backendLibrary)
            var acceleration = setOf("cpu")
            if (error == null) {
                runCatching {
                    var cuda = false
                    val metal = when (id) {
                        "whisper-local" -> {
                            check(DesktopWhisperNative.protocolVersion() == DesktopWhisperNative.PROTOCOL_VERSION) { "Desktop Whisper protocol mismatch; rebuild the native bundle" }
                            cuda = DesktopWhisperNative.gpuAvailable(DesktopCompute.CUDA, -1)
                            DesktopWhisperNative.metalAvailable()
                        }
                        "llama-translation-local" -> {
                            check(LocalTranslationNative.promptProtocolVersion() == LocalTranslationNative.PROTOCOL_VERSION) { "Desktop translation protocol mismatch; rebuild the native bundle" }
                            cuda = LocalTranslationNative.gpuAvailable(DesktopCompute.CUDA, -1)
                            LocalTranslationNative.metalAvailable()
                        }
                        QwenSpeechModel.ENGINE_ID -> {
                            check(DesktopQwenNative.protocolVersion() == QwenSpeechModel.PROTOCOL_VERSION) { "Desktop Qwen3-ASR protocol mismatch; rebuild the native bundle" }
                            false
                        }
                        "marian-local" -> {
                            check(Ct2Native.protocolVersion() == DesktopCt2TranslationEngine.PROTOCOL_VERSION) { "Desktop CTranslate2 protocol mismatch; rebuild the native bundle" }
                            false
                        }
                        "transcribepsy-local", "nemotron-asr-local", "moonshine-local", "omnilingual-local", "phonon-local", "vosk-local" -> {
                            check(DesktopBackendSpeechNative.protocolVersion() == DesktopBackendSpeechEngine.PROTOCOL_VERSION) { "Desktop speech backend protocol mismatch; rebuild the native bundle" }
                            // The CPU backend stays available whatever the GPU library says; CUDA is offered only where a device can run it.
                            cuda = id == "nemotron-asr-local" && nemotronCudaDevices.getOrNull()?.isNotEmpty() == true
                            false
                        }
                        else -> false
                    }
                    if (metal) acceleration = setOf("cpu", "metal")
                    if (cuda) acceleration = acceleration + "cuda"
                }.onFailure { error = it.message ?: it.javaClass.simpleName }
            }
            return EngineDescriptor(id, name, stage, EngineKind.LOCAL, languages, streaming,
                acceleration = acceleration, available = error == null, unavailableReason = error, requiresModel = true)
        }
        return listOf(
            local("whisper-local", "Whisper.cpp", PipelineStage.STT, "hearth_desktop_whisper", streaming = true),
            local(QwenSpeechModel.ENGINE_ID, "Qwen3-ASR 0.6B", PipelineStage.STT, QwenSpeechModel.LIBRARY, QwenSpeechModel.languages),
            local("transcribepsy-local", "TranscribePsy 250M", PipelineStage.STT, "hearth_desktop_backend_speech", TRANSCRIBEPSY_LANGUAGES),
            local("nemotron-asr-local", "Nemotron 3.5 ASR", PipelineStage.STT, "hearth_desktop_backend_speech", NEMOTRON_LANGUAGES),
            local(MoonshineSpeechModel.ENGINE_ID, "Moonshine", PipelineStage.STT, "hearth_desktop_backend_speech", MoonshineSpeechModel.languages),
            local("vosk-local", "Vosk (Kaldi)", PipelineStage.STT, "hearth_vosk", VOSK_LANGUAGES),
            local("omnilingual-local", "Omnilingual CTC 300M", PipelineStage.STT, "hearth_desktop_backend_speech", OMNILINGUAL_LANGUAGES),
            local("phonon-local", "Phonon", PipelineStage.STT, "hearth_desktop_backend_speech", PHONON_25_LANGUAGES),
            local("moss-tts-local", "MOSS-TTS Nano 100M", PipelineStage.TTS, "hearth_desktop_moss", setOf("ar", "en")),
            local("omnivoice-tts-local", "OmniVoice (voice design)", PipelineStage.TTS, "hearth_desktop_omnivoice", setOf("ar", "en")),
            local("magpie-tts-local", "MagpieTTS Multilingual 357M", PipelineStage.TTS, "hearth_desktop_magpie", MagpieCatalog.languages),
            local("chatterbox-tts-local", "Chatterbox Multilingual V3", PipelineStage.TTS, "hearth_desktop_chatterbox", setOf("ar", "en")),
            local("ming-local", "Ming-3.0 TTS 0.5B (local)", PipelineStage.TTS, "ming_jni", setOf("en", "zh")),
            local("llama-translation-local", "Local GGUF translation", PipelineStage.TRANSLATION, "transiber_translation"),
            local("marian-local", "CTranslate2 · Marian/OPUS", PipelineStage.TRANSLATION, "hearth_desktop_ct2"),
            local("supertonic-local", "Supertonic 3", PipelineStage.TTS, "hearth_supertonic_jni", SupertonicCatalog.languages),
            EngineDescriptor("openai-stt", "OpenAI-compatible transcription", PipelineStage.STT, EngineKind.CLOUD,
                streaming = true, requiresCredential = true, defaultEndpoint = "https://api.openai.com/v1/audio/transcriptions",
                defaultModel = DesktopCloud.DEFAULT_TRANSCRIPTION_MODEL),
            EngineDescriptor("openai-translation", "OpenAI-compatible translation", PipelineStage.TRANSLATION, EngineKind.CLOUD,
                requiresCredential = true, defaultEndpoint = "https://api.openai.com/v1/chat/completions", defaultModel = "gpt-4.1-mini"),
            EngineDescriptor("openai-tts", "OpenAI-compatible speech", PipelineStage.TTS, EngineKind.CLOUD,
                requiresCredential = true, defaultEndpoint = "https://api.openai.com/v1/audio/speech", defaultModel = "gpt-4o-mini-tts"),
            EngineDescriptor("ming-tts", "Ming-3.0 TTS (self-hosted)", PipelineStage.TTS, EngineKind.CLOUD,
                languages = MING_LANGUAGES, requiresCredential = true,
                defaultEndpoint = "http://127.0.0.1:8787/speech", defaultModel = "inclusionAI/Ming-3.0-tts-0.5B"),
            EngineDescriptor("system-tts", "Installed system voices", PipelineStage.TTS, EngineKind.SYSTEM,
                available = DesktopSystemSpeech.available, unavailableReason = if (DesktopSystemSpeech.available) null else "System speech is available on Windows and macOS"),
        ) + listOfNotNull(includedVoice?.let { EngineDescriptor("espeak-bundled","eSpeak NG (included)",PipelineStage.TTS,EngineKind.LOCAL,languages=it.languages) })
    }

    /** Platform-native speech handles are adapters of the same keyed engine owner used by MT/OCR/TTS. */
    private sealed interface SpeechEngine {
        fun cancel()
        fun close()
        fun transcribe(samples:FloatArray, live:Boolean):String
        fun language():String?
        data class Whisper(val handle:Long):SpeechEngine {
            override fun cancel()=DesktopWhisperNative.cancel(handle)
            override fun close()=DesktopWhisperNative.destroy(handle)
            override fun transcribe(samples:FloatArray,live:Boolean)=
                (if(live)DesktopWhisperNative.transcribeLive(handle,samples)else DesktopWhisperNative.transcribe(handle,samples))
                    .toString(Charsets.UTF_8).trim()
            override fun language()=DesktopWhisperNative.language(handle).toString(Charsets.UTF_8).ifBlank{null}
        }
        data class Qwen(val engine:DesktopQwenSpeechEngine):SpeechEngine {
            override fun cancel()=engine.cancel()
            override fun close()=engine.close()
            override fun transcribe(samples:FloatArray,live:Boolean)=engine.transcribe(samples)
            override fun language()=QwenSpeechModel.detected(engine.language())
        }
        data class Backend(val engine:DesktopBackendSpeechEngine):SpeechEngine {
            override fun cancel()=engine.cancel()
            override fun close()=engine.close()
            override fun transcribe(samples:FloatArray,live:Boolean)=engine.transcribe(samples)
            override fun language()=engine.language().ifBlank{null}
        }
    }

    private suspend fun openSpeech(selection:EngineSelection,sourceLanguage:String,nemotronCuda:Boolean):SpeechEngine {
            return if (selection.engineId == "whisper-local") {
                val path = verifiedModel(selection)
                check(DesktopWhisperNative.protocolVersion() == DesktopWhisperNative.PROTOCOL_VERSION) { "Desktop Whisper protocol mismatch" }
                val compute = desktopCompute(selection)
                val handle = DesktopWhisperNative.createWithBackend(path.toString().toByteArray(), sourceLanguage.toByteArray(), threads(selection), compute.backend, compute.gpuDevice)
                check(handle != 0L) { "Whisper returned an invalid model handle" }
                SpeechEngine.Whisper(handle)
            } else if (selection.engineId == QwenSpeechModel.ENGINE_ID) {
                val directory = verifiedQwenModel(selection)
                val language = QwenSpeechModel.language(sourceLanguage)
                val threadCount = threads(selection)
                val opened = DesktopQwenSpeechEngine.open(directory, language, threadCount)
                SpeechEngine.Qwen(opened)
            } else if (selection.engineId == MoonshineSpeechModel.ENGINE_ID) {
                // The selected card's language, not the app's source hint: Moonshine has
                // no language conditioning, so Auto resolves to the package's language.
                val language = MoonshineSpeechModel.language(selection.modelId, sourceLanguage)
                val root = verifiedMoonshineModel(selection)
                val opened = DesktopBackendSpeechEngine.open(
                    MoonshineSpeechModel.LIBRARY, MoonshineSpeechModel.BACKEND_ID, root.resolve("tokens.txt"),
                    language, threads(selection),
                    entrySymbol = MoonshineSpeechModel.ENTRY_SYMBOL,
                    encoder = root.resolve("encoder_model.ort"),
                    decoder = root.resolve("decoder_model_merged.ort"),
                )
                SpeechEngine.Backend(opened)
            } else if (selection.engineId == "omnilingual-local") {
                val root = verifiedSherpaPackage(selection, OMNILINGUAL_FILES, "Omnilingual CTC")
                val opened = DesktopBackendSpeechEngine.open(
                    "hearth_desktop_qwen3_asr", "omnilingual_ctc", root.resolve("model.int8.onnx"),
                    sourceLanguage, threads(selection),
                    entrySymbol = "hearth_omnilingual_backend_v1",
                    tokenizer = root.resolve("tokens.txt"),
                    maximumMs = 15000,
                )
                SpeechEngine.Backend(opened)
            } else if (selection.engineId == "phonon-local") {
                val multilingual = phononMultilingual(selection)
                val root = verifiedSherpaPackage(selection,
                    if (multilingual) PHONON_25_FILES else PHONON_FILES,
                    if (multilingual) "Phonon 2.5" else "Phonon 2")
                val language = phononSource(selection, sourceLanguage)
                val opened = DesktopBackendSpeechEngine.open(
                    "hearth_desktop_qwen3_asr", "phonon", root.resolve("tokens.txt"),
                    language, threads(selection),
                    entrySymbol = "hearth_phonon_backend_v1",
                    encoder = root.resolve("encoder.int8.onnx"),
                    decoder = root.resolve("decoder.int8.onnx"),
                    convFrontend = root.resolve("joiner.int8.onnx"),
                    maximumMs = 15000,
                )
                SpeechEngine.Backend(opened)
            } else if (selection.engineId == "transcribepsy-local" || selection.engineId == "nemotron-asr-local") {
                val path = verifiedModel(selection)
                val transcribepsy = selection.engineId == "transcribepsy-local"
                val opened = withSupportedSpeechLanguage(sourceLanguage,
                    if (transcribepsy) TRANSCRIBEPSY_LANGUAGES else NEMOTRON_LANGUAGES,
                    if (transcribepsy) "TranscribePsy" else "Nemotron ASR") { language -> DesktopBackendSpeechEngine.open(
                    if (transcribepsy) "hearth_transcribepsy" else if (nemotronCuda) NEMOTRON_CUDA_LIBRARY else "hearth_nemotron",
                    if (transcribepsy) "transcribepsy" else "nemotron_3_5",
                    path, language, threads(selection),
                    // The CUDA library runs on exactly this device or fails; it has no CPU path to fall back to.
                    acceleration = if (nemotronCuda) "cuda:${desktopCompute(selection).gpuDevice}" else "cpu",
                ) }
                SpeechEngine.Backend(opened)
            } else if (selection.engineId == "vosk-local") {
                val path = verifiedVoskModel(selection)
                // One engine id for all six models: the model directory chooses the
                // language and the adapter verifies its pinned tree digest.
                val opened = DesktopBackendSpeechEngine.open(
                    "hearth_vosk", "vosk", path, sourceLanguage, threads(selection),
                )
                SpeechEngine.Backend(opened)
            } else error("Unknown local speech engine: ${selection.engineId}")
    }

    override suspend fun recognize(input: PipelineInput, selection: EngineSelection, sourceLanguage: String, emit: suspend (SpeechSegment) -> Unit) {
        check(!closed.get()) { "Desktop engines are closed" }
        require(selection.engineId in setOf("whisper-local", QwenSpeechModel.ENGINE_ID, "transcribepsy-local", "nemotron-asr-local", "moonshine-local", "vosk-local", "omnilingual-local", "phonon-local", "openai-stt")) { "Unknown speech engine: ${selection.engineId}" }
        // Nemotron also has an NVIDIA CUDA backend on Windows; the other engines here run on the CPU only.
        val nemotronCuda = selection.engineId == "nemotron-asr-local" && desktopCompute(selection).backend == DesktopCompute.CUDA
        if (selection.engineId !in setOf("whisper-local", "openai-stt") && !nemotronCuda) requireCpuAcceleration(selection)
        var decoded: Path? = null
        val frames: Flow<PcmFrame> = when (input) {
            is PipelineInput.AudioStream -> input.frames
            is PipelineInput.AudioFile -> {
                val path = Path.of(input.path)
                if (!withContext(Dispatchers.IO) { DesktopAudioFiles.supports(path) }) {
                    decoded = DesktopMediaDecoder.decode(path, appDataDirectory.resolve("decoded-audio"))
                    DesktopAudioFiles.frames(decoded.toString())
                } else DesktopAudioFiles.frames(input.path)
            }
            is PipelineInput.Text -> error("Speech recognition needs an audio file or microphone")
        }
        val speechOwner=EngineLifecycle<Unit,SpeechEngine>(
            {openSpeech(selection,sourceLanguage,nemotronCuda)},SpeechEngine::cancel,{it.close()})
        var sequence = 0
        var recognized = false
        try {
            if(selection.engineId!="openai-stt")speechOwner.prepare(Unit)
            val live = input is PipelineInput.AudioStream
            val windows = DesktopSpeechWindows(live, desktopSpeechWindowMs(selection, live))
            suspend fun transcribe(window: DesktopSpeechWindow) {
                val bytes = window.bytes
                currentCoroutineContext().ensureActive()
                val text: String
                var language: String? = sourceLanguage.takeUnless { it == "auto" }
                val owner = currentCoroutineContext()
                if (selection.engineId == "openai-stt") {
                    text = cloud.recognize(bytes, selection, sourceLanguage)
                } else {
                    val pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val samples = FloatArray(pcm.remaining()) { pcm.get() / 32768f }
                    val decoded=speechOwner.use(Unit){engine->
                        val value=joinedBlocking({engine.cancel()}){owner.ensureActive();engine.transcribe(samples,live)}
                        value to engine.language()
                    }
                    text=decoded.first
                    language=decoded.second ?: language
                }
                if (text.isNotBlank()) {
                    emit(SpeechSegment("speech-${sequence++}", text, true, window.startSample / 16, window.endSample / 16, language))
                    recognized = true
                }
            }
            // Utterance-windowed recognition, not a claim of token-by-token streaming.
            frames.collect { frame ->
                currentCoroutineContext().ensureActive()
                windows.push(frame, ::transcribe)
            }
            windows.finish(::transcribe)
            check(recognized) { "No speech was recognized in the supplied audio" }
        } finally {
            try {
                speechOwner.release()
            } finally {
                decoded?.let { Files.deleteIfExists(it) }
            }
        }
    }

    val understandingAvailable:Boolean by lazy {
        runCatching{LocalTranslationNative.promptProtocolVersion()==LocalTranslationNative.PROTOCOL_VERSION &&
            LocalTranslationNative.understandingProtocolVersion()==1}.getOrDefault(false)
    }

    /** Use the existing GGUF lifecycle and cancellation lane, not a second resident
     * llama service. Mode 4 is never reachable via translate(). */
    suspend fun explain(selection:EngineSelection,lookup:LanguageLookup,target:String):LanguageExplanation {
        check(!closed.get() && understandingAvailable){"Qwen understanding runtime unavailable"}
        require(selection.engineId==UnderstandingResource.adapter && selection.modelId==UnderstandingResource.id &&
            selection.options["sha256"]==UnderstandingResource.sha256){"Select the pinned Qwen understanding model"}
        require(lookup.original.language in UnderstandingResource.languages && target in UnderstandingResource.languages)
        val key=withContext(Dispatchers.IO){
            val path=Path.of(selection.modelPath).toAbsolutePath().normalize()
            require(Files.isRegularFile(path,java.nio.file.LinkOption.NOFOLLOW_LINKS) && Files.size(path)==UnderstandingResource.bytes)
            TranslationKey.Gguf(path,4,DesktopCompute("cpu",0,0),threads(selection),selection,Files.size(path),Files.getLastModifiedTime(path))
        }
        return try{translationOwner.use(key,discardOnFailure=true){engine->
            val native=engine as TranslationEngine.Gguf
            val owner=currentCoroutineContext()
            val raw=joinedBlocking({native.cancel()}){
                owner.ensureActive()
                val source=lookup.original.text.toByteArray()
                val prompt=if(LocalTranslationNative.supportsDocumentBudget())UnderstandingPrompt.fit(lookup,target){candidate->
                    owner.ensureActive()
                    DocumentPromptBudget.fromNative(LocalTranslationNative.measurePrompt(native.handle,candidate.toByteArray(),source))
                }else UnderstandingPrompt.create(lookup,target)
                owner.ensureActive()
                LocalTranslationNative.translate(native.handle,prompt.toByteArray()).toString(Charsets.UTF_8)
            }
            UnderstandingOutput.parse(raw,UnderstandingResource.label)
        }}finally{translationOwner.discardIf(key)}
    }

    override suspend fun translate(text:String,selection:EngineSelection,sourceLanguage:String,targetLanguage:String):String =
        translateInternal(text,selection,sourceLanguage,targetLanguage,null)

    override suspend fun translateDocument(input:LanguageContent,selection:EngineSelection,target:String,options:DocumentTranslationOptions):LanguageContent {
        if(input.language==target || input.text.isBlank())return input.translated(input.text,target)
        return input.translated(translateInternal(input.text,selection,input.language,target,options),target)
    }
    private suspend fun translateInternal(text: String, selection: EngineSelection, sourceLanguage: String, targetLanguage: String,
        document:DocumentTranslationOptions?): String {
        check(!closed.get()) { "Desktop engines are closed" }
        require(selection.modelId!=UnderstandingResource.id && selection.engineId!=UnderstandingResource.adapter){"Understanding models cannot run translation tasks"}
        require(text.isNotBlank() && text.length <= TextChunks.MAX_TEXT_CHARACTERS) { "Translation accepts 1–32000 characters" }
        val hy=selection.engineId=="llama-translation-local" && selection.options["family"]=="hy-mt2"
        require(document?.customized!=true || hy){"Document style and glossary require a direct HY-MT2 route"}
        val input=LanguageContent("translation",text,sourceLanguage,ContentOrigin.PROVIDER)
        if(selection.engineId=="openai-translation"){
            if(document==null)return cloud.translate(text,selection,sourceLanguage,targetLanguage)
            return DocumentTranslation.translate(input,targetLanguage,maximumCharacters=4000,maximumUtf8Bytes=8000){part,_->cloud.translate(part,selection,sourceLanguage,targetLanguage)}.text
        }
        if (selection.engineId == "marian-local") requireCpuAcceleration(selection)
        else require(selection.engineId == "llama-translation-local") { "Unknown translation engine: ${selection.engineId}" }
        val key=withContext(Dispatchers.IO){
            if(selection.engineId=="marian-local"){
                val root=Path.of(selection.modelPath).toRealPath()
                require(Files.isDirectory(root)){"Select a complete CTranslate2 model directory"}
                val mode=selection.options["profile"]?.toIntOrNull() ?: error("CTranslate2 tokenizer mode is required")
                require(mode in 0..6){"Unsupported CTranslate2 tokenizer mode"}
                val context=currentCoroutineContext()
                TranslationKey.Ct2(root,mode,Ct2ModelIntegrity.stamp(root,mode,selection){context.ensureActive()},selection)
            }else{
                val path=Path.of(selection.modelPath).toAbsolutePath().normalize()
                val mode=when(selection.options["promptMode"] ?: "default"){"default"->0;"raw"->1;"euro"->2;"riva"->3;else->error("Unknown local translation prompt mode")}
                TranslationKey.Gguf(path,mode,desktopCompute(selection),threads(selection),selection,Files.size(path),Files.getLastModifiedTime(path))
            }
        }
        if(selection.modelId.startsWith("gguf-local-") || key is TranslationKey.Ct2){
            val model=OfflineTranslationRoutes.model(selection)
            require((model.sources.isEmpty()||sourceLanguage in model.sources) && (model.targets.isEmpty()||targetLanguage in model.targets)
                && (model.pairs==null||targetLanguage in model.outputs(sourceLanguage))){"Model does not declare $sourceLanguage → $targetLanguage"}
        }
        return translationOwner.use(key,discardOnFailure=true){engine->
            suspend fun infer(part:String,from:String,to:String,context:TranslationContext?=null):String =
                when(engine){
                    is TranslationEngine.Ct2->{
                        val owner=currentCoroutineContext()
                        joinedBlocking({engine.cancel()}){owner.ensureActive();engine.engine.translate(part,to)}
                    }
                    is TranslationEngine.Gguf->{
                        val mode=(key as TranslationKey.Gguf).mode
                        val family=selection.options["family"] ?: when(mode){1->"milmmt-46";2->"eurollm";3->"riva-translate";else->"hy-mt1.5"}
                        val instruction=if(context!=null)DesktopTranslationPrompts.contextual(part,from,to,family,context)
                            else DesktopTranslationPrompts.prompt(part,from,to,family)
                        val owner=currentCoroutineContext()
                        try{
                            joinedBlocking({engine.cancel()}){owner.ensureActive();LocalTranslationNative.translate(engine.handle,instruction.toByteArray()).toString(Charsets.UTF_8).trim()}
                        }catch(e:RuntimeException){
                            if(context!=null && hy)throw HyMt2DocumentPrompt.budgetFailure(e)
                            throw e
                        }
                    }
                }
            if(document!=null && hy && engine is TranslationEngine.Gguf && LocalTranslationNative.supportsDocumentBudget()){
                DocumentTranslation.translateMeasured(input,targetLanguage,style=document.style,terminology=document.terminology,
                    measure={part,context->
                        val instruction=DesktopTranslationPrompts.contextual(part,sourceLanguage,targetLanguage,"hy-mt2",context)
                        val bytes=instruction.toByteArray()
                        if(bytes.size>12000)throw DocumentTokenBudgetExceeded("Document prompt exceeds native UTF-8 transport limit")
                        val owner=currentCoroutineContext()
                        joinedBlocking({engine.cancel()}){
                            owner.ensureActive()
                            try{
                                DocumentPromptBudget.fromNative(LocalTranslationNative.measurePrompt(engine.handle,bytes,part.toByteArray()))
                            }catch(e:LinkageError){
                                throw IllegalStateException("Desktop translation runtime requires document token measurement support",e)
                            }
                        }
                    }){part,context->infer(part,sourceLanguage,targetLanguage,context)}.text
            }else if(document!=null)DocumentTranslation.translate(input,targetLanguage,style=document.style,terminology=document.terminology){part,context->
                infer(part,sourceLanguage,targetLanguage,context)
            }.text
            else TaskService.translate(input,targetLanguage,selection.modelId,maximumCharacters=500,separator="\n"){part,from,to->infer(part,from,to)}.text
        }
    }

    /** The selected catalog card chooses the variant; every component comes from its engine-owned pins. */
    private suspend fun verifiedMoonshineModel(selection: EngineSelection): Path = withContext(Dispatchers.IO) {
        val root = Path.of(selection.modelPath).toRealPath()
        val context = currentCoroutineContext()
        MoonshineSpeechModel.verify(root, selection.modelId) { context.ensureActive() }
        root
    }

    /** Every sherpa family package is a directory whose components carry individual pins. */
    private suspend fun verifiedSherpaPackage(selection: EngineSelection, pins: Map<String, String>, label: String): Path = withContext(Dispatchers.IO) {
        val root = Path.of(selection.modelPath).toRealPath()
        require(Files.isDirectory(root)) { "Select a complete $label model directory" }
        for ((name, expected) in pins) {
            val file = root.resolve(name).normalize()
            require(file.startsWith(root)) { "$label component escapes its directory: $name" }
            check(Files.isRegularFile(file)) { "Missing $label component: $name" }
            currentCoroutineContext().ensureActive()
            check(sha256(file) == expected) { "$label component checksum mismatch: $name" }
        }
        root
    }

    override suspend fun synthesize(text: String, selection: EngineSelection, language: String, voiceId: String): GeneratedAudio {
        check(!closed.get()) { "Desktop engines are closed" }
        require(text.isNotBlank()) { "Read aloud needs text" }
        if (selection.engineId == "openai-tts") return cloud.synthesize(text, selection, voiceId)
        if (selection.engineId == "ming-tts") return cloud.synthesizeMing(text, selection, language, voiceId)
        if (selection.engineId == "espeak-bundled") return requireNotNull(includedVoice).synthesize(text,language)
        if (selection.engineId == "system-tts") return DesktopSystemSpeech.synthesize(text, language, voiceId, appDataDirectory)
        if (selection.engineId == "moss-tts-local") {
            requireCpuAcceleration(selection)
            return mossVoices.read(text, selection, language, voiceId)
        }
        if (selection.engineId == "omnivoice-tts-local") {
            requireCpuAcceleration(selection)
            return omnivoiceVoices.read(text, selection, language, voiceId)
        }
        if (selection.engineId == "magpie-tts-local") {
            requireCpuAcceleration(selection)
            return magpieVoices.read(text, selection, language, voiceId)
        }
        if (selection.engineId == "chatterbox-tts-local") {
            requireCpuAcceleration(selection)
            return chatterboxVoices.read(text, selection, language, voiceId)
        }
        if (selection.engineId == "ming-local") {
            requireCpuAcceleration(selection)
            withContext(Dispatchers.IO) {
                val context = currentCoroutineContext()
                synchronized(mingVerification) {
                    val key = MingLocalModel.stamp(selection) { context.ensureActive() }
                    if (mingVerified != key) {
                        MingLocalModel.verify(selection) { context.ensureActive() }
                        check(MingLocalModel.stamp(selection) { context.ensureActive() } == key) { "Ming components changed before model loading" }
                        mingVerified = key
                    }
                }
            }
            return mingVoices.read(text, selection, language, voiceId)
        }
        require(selection.engineId == "supertonic-local") { "Unknown voice engine: ${selection.engineId}" }
        requireCpuAcceleration(selection)
        return voices.read(text, selection, language, voiceId)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) closeOwners(
            { runBlocking {translationOwner.release()} }, { synchronized(mingVerification) { mingVerified = null } },
            { voices.close() }, { mossVoices.close() }, { omnivoiceVoices.close() },
            { magpieVoices.close() }, { chatterboxVoices.close() }, { mingVoices.close() },
        )
    }
/** Vosk models are extracted directories whose model-tree-sha256-v1 digest is the pin.
 *  The desktop library verifies it on install/refresh and the adapter re-derives and
 *  verifies the same digest immediately before loading the model. */
private suspend fun verifiedVoskModel(selection: EngineSelection): Path = withContext(Dispatchers.IO) {
    val context = currentCoroutineContext()
    ModelTreeIntegrity.verify(Path.of(selection.modelPath), selection.options["treeSha256"].orEmpty()) { context.ensureActive() }
}

private suspend fun verifiedModel(selection: EngineSelection): Path = withContext(Dispatchers.IO) {
        val path = Path.of(selection.modelPath).toRealPath()
        require(Files.isRegularFile(path) && Files.size(path) > 0) { "Select a complete model file" }
        val expected = selection.options["sha256"].orEmpty().lowercase()
        require(expected.matches(Regex("[0-9a-f]{64}"))) { "A pinned SHA-256 is required for this local model" }
        currentCoroutineContext().ensureActive()
        check(sha256(path) == expected) { "Local model checksum mismatch: ${path.fileName}" }
        currentCoroutineContext().ensureActive()
        path
    }

    /** Qwen3-ASR ships as a directory; the engine owns the six reviewed file pins. */
    private suspend fun verifiedQwenModel(selection: EngineSelection): Path = withContext(Dispatchers.IO) {
        val root = Path.of(selection.modelPath).toRealPath()
        val context = currentCoroutineContext()
        QwenSpeechModel.verify(root) { context.ensureActive() }
        root
    }

    private fun threads(selection: EngineSelection) = (selection.options["threads"]?.toIntOrNull() ?: minOf(4, Runtime.getRuntime().availableProcessors())).also { require(it in 1..32) { "Threads must be 1–32" } }
    /** Call off the UI thread: CUDA inventory validates the installed driver and device contexts. */
    fun gpuDevices(engineId: String, acceleration: String): List<DesktopGpuDevice> {
        val compute = desktopCompute(EngineSelection(engineId, options = mapOf("acceleration" to acceleration)))
        if (compute.backend == DesktopCompute.CPU) return emptyList()
        if (engineId == "nemotron-asr-local") {
            require(compute.backend == DesktopCompute.CUDA) { "Nemotron ASR runs on the CPU or NVIDIA CUDA" }
            return nemotronCudaDevices.getOrThrow()
        }
        val bytes = when (engineId) {
            "whisper-local" -> {
                check(DesktopWhisperNative.protocolVersion() == DesktopWhisperNative.PROTOCOL_VERSION) { "Desktop Whisper protocol mismatch" }
                DesktopWhisperNative.gpuDevices(compute.backend)
            }
            "llama-translation-local" -> {
                check(LocalTranslationNative.promptProtocolVersion() == LocalTranslationNative.PROTOCOL_VERSION) { "Desktop translation protocol mismatch" }
                LocalTranslationNative.gpuDevices(compute.backend)
            }
            else -> error("$engineId currently supports CPU acceleration only")
        }
        return decodeGpuDevices(acceleration, bytes)
    }
}

internal fun outputFile(directory: Path): Path = directory.resolve("generated-audio").also { Files.createDirectories(it) }.resolve("${UUID.randomUUID()}.wav")


// Exactly the six models pinned in the Android catalog; Vosk has no code-switching or detection.
private val TRANSCRIBEPSY_LANGUAGES = setOf("en", "nl", "fr", "de", "it", "pl", "pt", "es")
private val VOSK_LANGUAGES = setOf("en", "de", "fr", "es", "ru", "zh")
// Mirrors Android SpeechProfile.OMNILINGUAL_CTC_300M_V2 capabilities; the checkpoint
// covers more languages, but only this reviewed subset may be declared to the user.
private val OMNILINGUAL_LANGUAGES = setOf("en", "ar", "ru", "zh")
private val OMNILINGUAL_FILES = mapOf(
    "model.int8.onnx" to "e3042b2f3b3ef0af2211bf99d2b4bf94a21f5ac0e9898827e7dd6d003a860e91",
    "tokens.txt" to "7d99997ef207ff14c2cfe825f2aa037528ea250113cc3c6392bfe49326884ba6",
)
private val PHONON_FILES = mapOf(
    "tokens.txt" to "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d",
    "encoder.int8.onnx" to "953ae3bd0b635e4d0929e53cdc1d4757629099b99dee9b88e0812cb6ee6f670a",
    "decoder.int8.onnx" to "d92e2d8fc9c99ef9faf0a2cf1728af4ec08c0a83b99ece29a46037c4a5a757bf",
    "joiner.int8.onnx" to "b848103db33b89be7167d218587ea59e772e40ba6ba1cd787230e7e754839633",
)
private val PHONON_25_FILES = mapOf(
    "tokens.txt" to "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d",
    "encoder.int8.onnx" to "2e644946846e0027c1c8973ab88675643e17720ac6fdb15320365e040519d63a",
    "decoder.int8.onnx" to "9759e3eff1ccb5b79c694f218377a780a327ffc693a0fb21db812bd2754ceaac",
    "joiner.int8.onnx" to "b848103db33b89be7167d218587ea59e772e40ba6ba1cd787230e7e754839633",
)
private val NEMOTRON_LANGUAGES = setOf(
    "en", "es", "fr", "it", "pt", "nl", "de", "tr", "ru", "ar", "hi", "ja", "ko", "vi", "uk",
    "pl", "sv", "cs", "nb", "da", "bg", "fi", "hr", "sk", "zh", "hu", "ro", "et",
)
