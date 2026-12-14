package com.sal7one.hearth.core.workspace

/** Immutable provenance of a job: a late result can never become a different panel's result. */
enum class WorkspaceTaskKind { TRANSLATION, RECOGNITION, VOICE, LEXICAL_LOOKUP, TEXT_ANALYSIS, LANGUAGE_UNDERSTANDING, DICTIONARY, SPELLING, MORPHOLOGY, SYNTAX }
data class WorkspaceTask(val revision:Long,val direction:WorkspaceDirection,val kind:WorkspaceTaskKind) {
    fun matches(input:WorkspaceInput,first:String,second:String):Boolean =
        input.revision==revision && direction.first==first && direction.second==second &&
            (kind in setOf(WorkspaceTaskKind.RECOGNITION,WorkspaceTaskKind.VOICE) || direction.activeSide==input.activeSide)

    /** A capture can change the edited side, never the language of either panel. */
    fun acceptInput(input:WorkspaceInput,first:String,second:String,
                    content:com.sal7one.hearth.core.tasks.LanguageContent):WorkspaceInput? {
        if(kind!=WorkspaceTaskKind.RECOGNITION || !matches(input,first,second))return null
        require(content.final && content.language==direction.source){"Input result language differs from the selected panel"}
        require(content.text.length<=input.limit){"Input exceeds the workspace limit"}
        return input.accept(direction.activeSide,content)
    }
}
