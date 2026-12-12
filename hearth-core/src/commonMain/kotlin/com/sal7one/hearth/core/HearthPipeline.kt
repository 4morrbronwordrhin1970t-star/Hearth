package com.sal7one.hearth.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random
import com.sal7one.hearth.core.tasks.*

/** Shared execution policy. Platform engines continue to own their handles, transports and playback. */
class HearthPipeline(
    private val engines: PipelineEngines,
    private val scope: CoroutineScope,
    private val maxQueuedJobs: Int = 4,
    private val resolveConfig: (PipelineConfig) -> PipelineConfig = { it },
) : PipelineService {
    private val queue = TaskQueue(maxQueuedJobs)
    override fun capabilities(): List<EngineDescriptor> = engines.capabilities()

    override fun start(request: PipelineRequest): PipelineSession {
        val config = resolveConfig(request.config).snapshot()
        require(config.sourceLanguage.length in 2..32 && config.targetLanguage.length in 2..32) { "Invalid language code" }
        when (val input = request.input) {
            is PipelineInput.Text -> require(input.text.isNotBlank() && input.text.length <= MAX_TEXT) { "Text must contain 1..$MAX_TEXT characters" }
            is PipelineInput.AudioFile -> require(input.path.isNotBlank() && config.speech != null) { "Choose a speech engine for audio input" }
            is PipelineInput.AudioStream -> require(config.speech != null) { "Choose a speech engine for audio input" }
        }
        listOf(PipelineStage.STT to config.speech, PipelineStage.TRANSLATION to config.translation, PipelineStage.TTS to config.voice)
            .filter { it.second != null && (it.first != PipelineStage.STT || request.input !is PipelineInput.Text) }
            .forEach { (stage, route) ->
                val engine = capabilities().singleOrNull { it.id == route!!.engineId && it.stage == stage }
                    ?: throw IllegalArgumentException("Unknown $stage engine: ${route!!.engineId}")
                require(engine.available) { engine.unavailableReason ?: "${engine.name} is unavailable" }
            }
        require(config.translationCandidates.size <= 128) { "Too many translation candidates" }
        if (config.translationCandidates.isNotEmpty()) {
            require(config.translation != null)
            val available = capabilities().filter { it.stage == PipelineStage.TRANSLATION && it.kind == EngineKind.LOCAL && it.available }.map { it.id }.toSet()
            require(config.translationCandidates.all { it.engineId in available && it.modelId.isNotBlank() }) { "Invalid local translation candidates" }
            require(config.translationCandidates.map { it.modelId }.distinct().size == config.translationCandidates.size)
        }
        val models=config.translationCandidates.map(OfflineTranslationRoutes::model)
        val graph=OfflineTranslationRoutes.Graph(models)
        val frozenRoutes=if(models.isEmpty())emptyMap() else {
            val sources=if(config.sourceLanguage=="auto")graph.languages else setOf(config.sourceLanguage)
            sources.mapNotNull{source->graph.find(source,config.targetLanguage)?.let{source to it.toList()}}.toMap().also{
                require(it.isNotEmpty()){"No installed translation route for ${config.sourceLanguage} → ${config.targetLanguage}"}
            }
        }
        val frozenInput=when(val input=request.input){
            is PipelineInput.Text->input.copy(documentOptions=input.documentOptions?.let{it.copy(terminology=it.terminology.toMap())})
            else->input
        }
        val session = OwnedSession("job-${Random.nextLong().toULong().toString(16)}")
        session.job = queue.create(scope,session::cancelledIfNotTerminal) {
            try {
                session.update { it.copy(status = PipelineStatus.RUNNING) }
                execute(frozenInput, config, session,frozenRoutes)
                session.update { it.copy(status = PipelineStatus.COMPLETED, stage = null) }
            } catch (cancelled: CancellationException) {
                session.update { it.copy(status = PipelineStatus.CANCELLED, stage = null) }
                throw cancelled
            } catch (failure: Throwable) {
                session.update { it.copy(status = PipelineStatus.FAILED, error = failure.message ?: failure::class.simpleName ?: "Pipeline failed") }
            }
        }
        session.job.start()
        return session
    }

    private suspend fun execute(input: PipelineInput, config: PipelineConfig, session: OwnedSession,frozenRoutes:Map<String,List<OfflineTranslationRoutes.Step>>) = coroutineScope {
        val candidates = config.translationCandidates.associateBy { it.modelId }

        val origin=when(input){
            is PipelineInput.Text->input.content?.origin ?: ContentOrigin.TYPED
            is PipelineInput.AudioFile->ContentOrigin.AUDIO_FILE
            is PipelineInput.AudioStream->ContentOrigin.MICROPHONE
        }
        TaskService.stream(capacity=8,limit=MAX_SEGMENTS,realtime=input is PipelineInput.AudioStream,
            downstream=config.translation!=null || config.voice!=null,
            produce={accept->
                if(input is PipelineInput.Text){
                    val content=input.content ?: LanguageContent("text-1",input.text.trim(),config.sourceLanguage,origin)
                    require(content.language==config.sourceLanguage){"Text input language differs from the task route"}
                    accept(content)
                }
                else{
                    session.update{it.copy(stage=PipelineStage.STT)}
                    engines.recognize(input,requireNotNull(config.speech),config.sourceLanguage){segment->
                        accept(LanguageContent(segment.id,segment.text,segment.language ?: config.sourceLanguage,origin,
                            segment.final,segment.startMs,segment.endMs))
                    }
                    check(session.state.value.segments.all{it.final}){"Speech engine ended with unfinished text"}
                }
            },observe={content->
                require(content.text.length<=MAX_TEXT){"Speech segment exceeds text limit"}
                session.update{current->
                    val captions=current.segments.toMutableList()
                    val index=captions.indexOfFirst{it.id==content.id}
                    val caption=CaptionSegment(content.id,content.text,final=content.final,startMs=content.startMs ?: 0,endMs=content.endMs ?: 0)
                    if(index>=0)captions[index]=caption else{
                        check(captions.size<MAX_SEGMENTS){"Caption limit reached. Start a new session."}
                        captions.add(caption)
                    }
                    check(captions.sumOf{it.original.length+(it.translation?.length ?: 0)}<=MAX_SESSION_TEXT){"Session text limit reached"}
                    current.copy(segments=captions.toList())
                }
            },consume={content->
                val result=TaskService.execute<GeneratedAudio>(
                    acquire={content},
                    target=config.targetLanguage.takeIf{config.translation!=null},
                    translation=config.translation?.let { route ->
                        val translate:suspend (LanguageContent,String)->LanguageContent={ part,target ->
                            val document=(input as? PipelineInput.Text)?.documentOptions
                            suspend fun leg(value:LanguageContent,selection:EngineSelection,to:String):LanguageContent =
                                if(document!=null)engines.translateDocument(value,selection,to,document)
                                else TaskService.translate(value,to,selection.modelId.ifBlank{selection.engineId}){text,from,language->
                                    engines.translate(text,selection,from,language)
                                }
                            if(candidates.isEmpty()){
                                if(document?.customized==true)require(route.options["family"]=="hy-mt2" && route.engineId=="llama-translation-local"){
                                    "Document style and glossary require a direct HY-MT2 route"
                                }
                                leg(part,route,target)
                            }else{
                                val path=if(part.language==target)emptyList() else checkNotNull(frozenRoutes[part.language]){"No frozen route for ${part.language} → $target"}
                                if(document?.customized==true)require(path.size==1 && candidates.getValue(path.single().modelId).let{
                                    it.options["family"]=="hy-mt2" && it.engineId=="llama-translation-local"
                                }){"Document style and glossary require a direct HY-MT2 route"}
                                TaskService.translatePath(part,target,path){step,value->leg(value,candidates.getValue(step.modelId),step.target)}
                            }
                        }
                        translate
                    },
                    speech=config.voice?.let { route ->
                        val speak:suspend (LanguageContent)->GeneratedAudio={part->
                            engines.synthesize(part.text,route,part.language,config.voiceId)
                                .also{check(it.path.isNotBlank()){"Voice engine returned no audio artifact"}}
                                .copy(text=part.text)
                        }
                        speak
                    },
                    speakTranslation=config.speakTranslatedText,
                    stage={stage->
                        session.update{it.copy(stage=when(stage){
                            TaskService.Stage.RECOGNITION->PipelineStage.STT
                            TaskService.Stage.TRANSLATION->PipelineStage.TRANSLATION
                            TaskService.Stage.SPEECH_OUTPUT->PipelineStage.TTS
                        })}
                    },
                    translated={translated->
                        check(translated.text.length<=MAX_TEXT){"Translation exceeds text limit"}
                        session.update{current->
                            val updated=current.segments.map{if(it.id==content.id)it.copy(translation=translated.text)else it}
                            check(updated.sumOf{it.original.length+(it.translation?.length ?: 0)}<=MAX_SESSION_TEXT){"Session text limit reached"}
                            current.copy(segments=updated)
                        }
                    })
                result.audio?.let{audio->session.update{it.copy(audio=it.audio+audio)}}
                if(input !is PipelineInput.Text)session.update{it.copy(stage=PipelineStage.STT)}
            })
    }

    private class OwnedSession(override val id: String) : PipelineSession {
        private val mutableState = MutableStateFlow(PipelineSnapshot(id))
        private val mutableEvents = MutableSharedFlow<PipelineEvent>(replay = 1, extraBufferCapacity = 31,
            onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST)
        override val state = mutableState.asStateFlow()
        override val events = mutableEvents.asSharedFlow()
        lateinit var job: Job
        private val updates = Mutex()
        suspend fun update(transform: (PipelineSnapshot) -> PipelineSnapshot) = updates.withLock {
            val next = transform(mutableState.value)
            mutableState.value = next
            mutableEvents.tryEmit(PipelineEvent.Changed(next))
            Unit
        }
        // Job completion runs after every child/native/transport owner joined; no concurrent writer remains.
        fun cancelledIfNotTerminal() {
            val current = mutableState.value
            if (!current.terminal) {
                val next = current.copy(status = PipelineStatus.CANCELLED, stage = null)
                mutableState.value = next; mutableEvents.tryEmit(PipelineEvent.Changed(next))
            }
        }
        override suspend fun cancel() { job.cancelAndJoin() }
    }
    companion object {
        const val MAX_TEXT = 100_000
        const val MAX_SESSION_TEXT = 1_000_000
        const val MAX_SEGMENTS = 2_000
    }
}

private fun PipelineConfig.snapshot() = copy(
    speech = speech?.copy(options = speech.options.toMap()),
    translation = translation?.copy(options = translation.options.toMap()),
    voice = voice?.copy(options = voice.options.toMap()),
    translationCandidates = translationCandidates.map { it.copy(options = it.options.toMap()) },
)
