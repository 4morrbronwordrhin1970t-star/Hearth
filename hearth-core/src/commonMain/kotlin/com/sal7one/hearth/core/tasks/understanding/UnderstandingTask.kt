package com.sal7one.hearth.core.tasks.understanding

import com.sal7one.hearth.core.tasks.LanguageExplanation
import com.sal7one.hearth.core.tasks.LanguageLookup

fun interface UnderstandingPort {
    suspend fun explain(evidence:LanguageLookup):LanguageExplanation
}

/** Consumes evidence, never schedules a dictionary, syntax or translation task. */
object UnderstandingTask {
    suspend fun execute(evidence:LanguageLookup,port:UnderstandingPort):LanguageExplanation {
        require(evidence.original.final && evidence.original.text.isNotBlank())
        return port.explain(evidence)
    }
}
