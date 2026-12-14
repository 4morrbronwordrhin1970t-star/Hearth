package com.sal7one.common_jni.translation

import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

/** A graph adapter owns physical document spans and can report the current route leg's progress. */
interface ProgressTextTranslator : CancellableTextTranslator {
    suspend fun translateWithProgress(text:String,direction:TranslationDirection,progress:(Int,Int)->Unit):String
}

/**
 * One immutable engine/route for a feature session. The caller owns the workload lease
 * and must await its worker before closing; this session owns engine cancellation and
 * guarantees serialized, bounded, all-or-error translation across input features.
 */
class TranslationTaskSession(
    private val engine: CancellableTextTranslator,
    private val maximumCharacters: Int = 320,
    private val graphOwnsChunks: Boolean = false,
    private val documentMode: Boolean = false,
) : CancellableTextTranslator {
    private val calls = Mutex()
    private val cancelled = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    override val id get() = engine.id
    override val directions get() = engine.directions
    override val executionInfo get() = engine.executionInfo
    override suspend fun translate(text:String,direction:TranslationDirection):String =
        translateWithProgress(text,direction) { _,_ -> }
    suspend fun translateWithProgress(text:String,direction:TranslationDirection,progress:(Int,Int)->Unit):String =
        calls.withLock {
            val owner=currentCoroutineContext()
            fun checkActive() { owner.ensureActive(); check(!closed.get() && !cancelled.get()) { "Translation session retired" } }
            checkActive()
            require(direction in directions) { "$id does not support ${direction.source} → ${direction.target}" }
            require(text.length <= TextTranslationChunks.MAX_TEXT_CHARACTERS) { "Translation text exceeds the task limit" }
            if(text.isBlank()) return@withLock ""
            val output=if(graphOwnsChunks && engine is ProgressTextTranslator) {
                engine.translateWithProgress(text,direction){a,b->checkActive();progress(a,b)}
                    .also{check(it.isNotBlank()){"$id returned empty translation"}}
            } else if(graphOwnsChunks) {
                TaskService.translate(LanguageContent("text",text,direction.source,ContentOrigin.PROVIDER),
                    direction.target,id,maximumInputCharacters=TextTranslationChunks.MAX_TEXT_CHARACTERS,
                    progress={a,b->checkActive();progress(a,b)}){part,_,_->engine.translate(part,direction)}.text
            } else if(documentMode) {
                DocumentTranslation.translate(LanguageContent("document",text,direction.source,ContentOrigin.TYPED),
                    direction.target,maximumCharacters=maximumCharacters,maximumUtf8Bytes=maximumCharacters*4,
                    progress={a,b->checkActive();progress(a,b)}){part,_->
                    checkActive()
                    engine.translate(part,direction)
                }.text
            } else TextTranslationChunks.translate(engine,text,direction,maximumCharacters) { completed,total ->
                checkActive(); progress(completed,total)
            }
            checkActive()
            output
        }
    override fun cancel() {
        if(!closed.get() && cancelled.compareAndSet(false,true)) engine.cancel()
    }
    override fun close() {
        if(closed.compareAndSet(false,true)) { cancelled.set(true); engine.close() }
    }
    companion object {
        /** Supports injected test engines and older explicit provider adapters too. */
        suspend fun execute(engine:CancellableTextTranslator,text:String,direction:TranslationDirection,
                            maximumCharacters:Int=320,progress:(Int,Int)->Unit={_,_->}):String =
            if(engine is TranslationTaskSession) engine.translateWithProgress(text,direction,progress)
            else TextTranslationChunks.translate(engine,text,direction,maximumCharacters,progress)
    }
}
