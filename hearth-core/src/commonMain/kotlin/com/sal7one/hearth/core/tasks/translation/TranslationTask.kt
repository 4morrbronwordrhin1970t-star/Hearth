package com.sal7one.hearth.core.tasks.translation

import com.sal7one.hearth.core.tasks.LanguageContent
import com.sal7one.hearth.core.tasks.TaskService

fun interface TranslationPort {
    suspend fun translate(input:LanguageContent,target:String):LanguageContent
}

/** Delegates identity, cancellation and execution policy to the existing task service. */
object TranslationTask {
    suspend fun execute(input:LanguageContent,target:String,port:TranslationPort?):LanguageContent =
        TaskService.execute<Unit>(acquire={input},target=target,translation={content,to->
            checkNotNull(port){"Translation unavailable"}.translate(content,to)
        }).text
}
