package com.sal7one.hearth.core.tasks

import com.sal7one.hearth.core.OfflineTranslationRoutes
import com.sal7one.hearth.core.TextChunks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * The language execution contract. Feature controllers own input acquisition and presentation;
 * adapters own native resources. This service owns direction, stage order, text bounds,
 * cancellation checks and all-or-error translation. It never chooses platform APIs.
 */
object TaskService {
    /** Shared bounded stream executor. Capture remains in adapters. Partials are presented
     * immediately, finals execute in order, and overflow is explicit instead of losing text. */
    suspend fun stream(
        capacity:Int=8, limit:Int=2000, realtime:Boolean,
        downstream:Boolean=true,
        produce:suspend (suspend (LanguageContent)->Unit)->Unit,
        observe:suspend (LanguageContent)->Unit,
        consume:suspend (LanguageContent)->Unit,
    )=coroutineScope {
        require(capacity in 1..64)
        val ledger=FinalContentLedger(limit)
        val lock=Mutex()
        val finals=TaskInbox.ordered<LanguageContent>(capacity)
        val worker=launch { for(content in finals)consume(content) }
        try{
            produce { content ->
                lock.withLock {
                    currentCoroutineContext().ensureActive()
                    if(ledger.accept(content)){
                        observe(content)
                        if(downstream && content.final && content.text.isNotBlank()){
                            if(realtime)check(finals.offer(content)){
                                "Translation/voice queue is full. Use faster models or disable a downstream stage."
                            }else finals.submit(content)
                        }
                    }
                }
            }
            finals.finish()
            worker.join()
        }finally{finals.cancel()}
    }

    enum class Stage { RECOGNITION, TRANSLATION, SPEECH_OUTPUT }
    data class Result<A : Any>(val original: LanguageContent, val translation: LanguageContent?, val audio: A?) {
        val text get() = translation ?: original
    }

    /**
     * The only composition rule for language tasks. Acquisition yields content, translation
     * preserves its identity/geometry, and speech consumes the selected original or translation.
     * Streaming controllers call this for each finalized segment. Region controllers call it
     * for each recognized region. File and microphone tasks supply their recognition operation.
     * No platform or model handle is owned here.
     */
    suspend fun <A : Any> execute(
        acquire: suspend () -> LanguageContent,
        recognition: Boolean = false,
        target: String? = null,
        translation: (suspend (LanguageContent, String) -> LanguageContent)? = null,
        speech: (suspend (LanguageContent) -> A)? = null,
        speakTranslation: Boolean = true,
        stage: suspend (Stage) -> Unit = {},
        acquired: suspend (LanguageContent) -> Unit = {},
        translated: suspend (LanguageContent) -> Unit = {},
        disposeAudio: (A) -> Unit = {},
    ): Result<A> {
        require((target == null) == (translation == null)) { "A translation stage needs a target and adapter" }
        currentCoroutineContext().ensureActive()
        if(recognition) stage(Stage.RECOGNITION)
        val original=acquire()
        currentCoroutineContext().ensureActive()
        require(original.final) { "A language task consumes finalized content" }
        acquired(original)
        var output:LanguageContent?=null
        if(target!=null && translation!=null){
            require(target.isNotBlank() && target.length<=32)
            stage(Stage.TRANSLATION)
            val next=if(original.language==target || original.text.isBlank())original.translated(original.text,target)
                else translation(original,target)
            currentCoroutineContext().ensureActive()
            check(next.id==original.id && next.language==target && (original.text.isBlank()||next.text.isNotBlank())){
                "Translation adapter returned inconsistent content"
            }
            output=original.translated(next.text,target)
            translated(output)
        }
        if(speech==null)return Result(original,output,null)
        val spoken=if(speakTranslation)output?:original else original
        stage(Stage.SPEECH_OUTPUT)
        val audio=synthesize(spoken,disposeAudio){_,_->speech(spoken)}
        return Result(original,output,audio)
    }

    suspend fun translate(
        input: LanguageContent, target: String, label: String,
        maximumCharacters: Int? = null, separator: String = " ",
        maximumInputCharacters: Int = if (maximumCharacters == null) 100_000 else TextChunks.MAX_TEXT_CHARACTERS,
        progress: (Int, Int) -> Unit = { _, _ -> },
        execute: suspend (String, String, String) -> String,
    ): LanguageContent {
        currentCoroutineContext().ensureActive()
        require(input.final) { "Translate finalized content" }
        require(input.text.length <= maximumInputCharacters) { "Translation exceeds the task text limit" }
        require(target.isNotBlank() && target.length <= 32)
        if (input.text.isBlank() || input.language == target) return input.translated(input.text, target)
        val parts = if (maximumCharacters == null) listOf(input.text) else TextChunks.split(input.text, maximumCharacters).filter(String::isNotBlank)
        val results = ArrayList<String>(parts.size)
        progress(0, parts.size)
        for ((index, part) in parts.withIndex()) {
            currentCoroutineContext().ensureActive()
            val value = try {
                execute(part, input.language, target).also { check(it.isNotBlank()) { "$label returned empty translation (empty text)" } }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                if (maximumCharacters == null) throw failure
                throw IllegalStateException("Translation part ${index + 1}/${parts.size}: ${failure.message ?: failure}", failure)
            }
            currentCoroutineContext().ensureActive()
            results += if (maximumCharacters == null) value else value.trim()
            progress(index + 1, parts.size)
        }
        val result = results.joinToString(separator)
        check(result.length <= 100_000) { "Translation exceeds text limit" }
        return input.translated(result, target)
    }

    suspend fun translateRoute(
        input: LanguageContent, target: String, graph: OfflineTranslationRoutes.Graph,
        execute: suspend (OfflineTranslationRoutes.Step, LanguageContent) -> LanguageContent,
    ): LanguageContent {
        currentCoroutineContext().ensureActive()
        require(input.final && target.isNotBlank() && target.length<=32)
        if (input.text.isBlank() || input.language==target) return input.translated(input.text,target)
        val path = requireNotNull(graph.find(input.language, target)) {
            "No installed offline translation route: ${input.language} → $target"
        }
        return translatePath(input,target,path,execute)
    }

    suspend fun translatePath(input:LanguageContent,target:String,path:List<OfflineTranslationRoutes.Step>,
        execute:suspend (OfflineTranslationRoutes.Step,LanguageContent)->LanguageContent):LanguageContent {
        currentCoroutineContext().ensureActive()
        require(input.final && target.isNotBlank() && target.length<=32)
        if(input.text.isBlank() || input.language==target)return input.translated(input.text,target)
        require(path.isNotEmpty() && path.first().source==input.language && path.last().target==target &&
            path.zipWithNext().all{(a,b)->a.target==b.source}){"Invalid resolved translation route"}
        var content = input
        for (step in path) {
            currentCoroutineContext().ensureActive()
            val result = execute(step, content)
            check(result.id == input.id && result.language == step.target && result.text.isNotBlank()) {
                "Invalid translation output from ${step.modelId}"
            }
            content=content.translated(result.text,step.target)
        }
        return content
    }

    /** Image pixels are a platform-neutral input; preserve the engine's regions and confidence. */
    suspend fun <R> recognizeImage(pixels: IntArray, width: Int, height: Int, execute: suspend () -> R): R {
        require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong()) { "Invalid image dimensions" }
        currentCoroutineContext().ensureActive()
        return execute().also { currentCoroutineContext().ensureActive() }
    }

    /** A final recognition result can be used by files, microphone turns or caption streams. */
    suspend fun recognize(ledger: FinalContentLedger, content: LanguageContent, emit: suspend (LanguageContent) -> Unit) {
        currentCoroutineContext().ensureActive()
        if (ledger.accept(content)) emit(content)
    }

    /** Audio generation may return a file or feed a platform playback stream. */
    suspend fun <A> synthesize(input: LanguageContent, dispose: (A) -> Unit = {}, execute: suspend (String, String) -> A): A {
        require(input.final && input.text.isNotBlank()) { "Read aloud needs finalized text" }
        require(input.text.length <= 100_000) { "Speech text exceeds limit" }
        currentCoroutineContext().ensureActive()
        val result = execute(input.text, input.language)
        try { currentCoroutineContext().ensureActive() }
        catch (cancelled: CancellationException) { dispose(result); throw cancelled }
        return result
    }
}
