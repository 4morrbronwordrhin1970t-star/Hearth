package com.sal7one.hearth.core.tasks

/** Shared publisher-style context envelope, independent of platform and tokenizer. */
object HyMt2DocumentPrompt {
    fun create(text:String,targetName:String,context:TranslationContext,ordinary:String):String {
        if(context.previousSource.isBlank() && context.previousTranslation.isBlank() &&
            context.style==TranslationStyle.DEFAULT && context.terminology.isEmpty())return ordinary
        return buildString {
            if(context.previousSource.isNotBlank())append("[Background Information]\nPrevious source: ").append(context.previousSource)
                .append("\nPrevious translation: ").append(context.previousTranslation).append("\n\n")
            if(context.terminology.isNotEmpty()){
                append("Terminology:\n")
                context.terminology.forEach{(from,to)->append(from.take(80)).append(" = ").append(to.take(80)).append('\n')}
            }
            if(context.style!=TranslationStyle.DEFAULT)append("Use a ").append(context.style.name.lowercase()).append(" style.\n")
            append("Translate only the source text into ").append(targetName)
                .append(", using the background for consistency. Return only the translation.\n[Source Text]\n").append(text)
        }
    }

    /** Retry only on the native token/output limit, never unrelated engine errors. */
    fun budgetFailure(error:RuntimeException):RuntimeException {
        val message=error.message.orEmpty()
        if(Regex("Caption exceeds the local translation context \\([0-9]+ tokens\\)").matches(message) ||
            Regex("Local inference exceeded [0-9]+ output tokens; incomplete text was not published").matches(message))
            return DocumentTokenBudgetExceeded(message,error)
        return error
    }
}
