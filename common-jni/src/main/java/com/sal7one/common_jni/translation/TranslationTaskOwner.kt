package com.sal7one.common_jni.translation

import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.hearth.core.engines.EngineLifecycle
import com.sal7one.hearth.core.tasks.ContentOrigin
import com.sal7one.hearth.core.tasks.LanguageContent
import com.sal7one.hearth.core.tasks.TaskService
import kotlinx.coroutines.*

/** Android JNI translation port. The portable owner handles admission, cancellation and teardown. */
class TranslationTaskOwner(
    open: suspend () -> CancellableTextTranslator,
    io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val owner=EngineLifecycle<Unit,CancellableTextTranslator>({open()},
        CancellableTextTranslator::cancel,{it.close()},io)
    val id: String get() = owner.inspect { it?.id ?: "Translation" }
    val directions: Set<TranslationDirection> get() = owner.inspect { it?.directions.orEmpty() }
    val executionInfo: String? get() = owner.inspect { it?.executionInfo }
    suspend fun prepare()=owner.prepare(Unit)
    suspend fun translateContent(input:LanguageContent,target:String,maximumCharacters:Int?=320,
                          progress:(Int,Int)->Unit={_,_->}):LanguageContent = owner.use(Unit) { active ->
        val direction=TranslationDirection(input.language,target)
        require(direction in active.directions){"${active.id} does not support ${input.language} → $target"}
        require(input.text.length<=TextTranslationChunks.MAX_TEXT_CHARACTERS) { "Translation text exceeds the task limit" }
        if(input.text.isBlank())return@use input.translated("",target)
        val value=if(maximumCharacters==null)TaskService.translate(
            input,target,active.id,maximumInputCharacters=TextTranslationChunks.MAX_TEXT_CHARACTERS,
            progress={a,b->owner.checkActive();progress(a,b)}
        ){text,_,_->active.translate(text,direction)}.text
        else TranslationTaskSession.execute(active,input.text,direction,maximumCharacters){done,total->
            owner.checkActive();progress(done,total)
        }
        input.translated(value,target)
    }
    suspend fun translate(text:String,direction:TranslationDirection,maximumCharacters:Int?=320,
                          progress:(Int,Int)->Unit={_,_->}):String =
        TaskService.execute<Unit>(
            acquire={LanguageContent("text",text,direction.source,ContentOrigin.PROVIDER)},
            target=direction.target,
            translation={content,target->translateContent(content,target,maximumCharacters,progress)}
        ).text.text
    fun cancel()=owner.cancel()
    suspend fun release()=owner.release()
}
