package com.sal7one.hearth.core.workspace

import com.sal7one.hearth.core.tasks.*

/** Logical input ownership is separate from physical panel order and generated output. */
data class WorkspaceInput(val activeSide: Int = 0, val text: String = "", val revision: Long = 0, val limit: Int = LIMIT, val captured: LanguageContent? = null) {
    init { require(activeSide in 0..1); require(limit in 1..MAX_LIMIT); require(text.length <= limit) }
    fun edit(side: Int, value: String): WorkspaceInput {
        require(side in 0..1)
        return copy(activeSide=side,text=value.take(limit),revision=revision+1,captured=null)
    }
    fun accept(side:Int,content:LanguageContent):WorkspaceInput =
        edit(side,content.text).copy(captured=content)
    fun content(language:String):LanguageContent =
        captured?.takeIf{it.text==text && it.language==language}
            ?:LanguageContent("workspace-$revision",text,language,captured?.origin ?: ContentOrigin.TYPED)
    /** A language swap changes labels, never the panel that owns the original text. */
    fun swapPanels() = copy(revision = revision + 1)
    fun value(side: Int, output: String): String {
        require(side in 0..1)
        return if(side == activeSide) text else output
    }
    companion object { const val LIMIT = 3000; const val MAX_LIMIT = 12000 }
}
