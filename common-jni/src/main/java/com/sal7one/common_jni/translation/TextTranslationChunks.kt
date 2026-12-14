package com.sal7one.common_jni.translation

import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.hearth.core.TextChunks
import com.sal7one.hearth.core.tasks.*

/** Native compatibility port. All chunking, validation and execution policy is in the core. */
object TextTranslationChunks {
    const val MAX_TEXT_CHARACTERS = TextChunks.MAX_TEXT_CHARACTERS
    fun split(text:String, maximumCharacters:Int=320)=TextChunks.split(text,maximumCharacters)
    suspend fun translateDocument(translator:CancellableTextTranslator,text:String,direction:TranslationDirection,
        options:DocumentTranslationOptions=DocumentTranslationOptions(),progress:(Int,Int)->Unit={_,_->}):String {
        val input=LanguageContent("document",text,direction.source,ContentOrigin.TYPED)
        if(translator is LocalTranslationSession && translator.supportsDocumentTokenMeasurement)
            return DocumentTranslation.translateMeasured(input,direction.target,style=options.style,terminology=options.terminology,progress=progress,
                measure={part,hints->translator.measureDocumentPrompt(part,direction,hints)}){part,hints->
                translator.translateWithContext(part,direction,hints)
            }.text
        return DocumentTranslation.translate(input,
            direction.target,style=options.style,terminology=options.terminology,progress=progress){part,hints->
            if(translator is LocalTranslationSession)translator.translateWithContext(part,direction,hints)
            else translator.translate(part,direction)
        }.text
    }
    suspend fun translate(translator:CancellableTextTranslator,text:String,direction:TranslationDirection,
        maximumCharacters:Int=320,progress:(Int,Int)->Unit={_,_->}):String =
        TaskService.translate(LanguageContent("text",text,direction.source,ContentOrigin.PROVIDER),
            direction.target,translator.id,maximumCharacters,progress=progress){part,_,_->translator.translate(part,direction)}.text
}
