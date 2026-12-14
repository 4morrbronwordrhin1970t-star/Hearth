package com.sal7one.hearth.core.workspace

import com.sal7one.hearth.core.tasks.UnderstandingPrompt

/** Bounded excerpt of the original document, not a new workspace or translation. */
data class WorkspacePassage(val start:Int,val end:Int) {
    init { require(start>=0 && end>start) }
    fun text(original:String):String {
        require(end<=original.length)
        require(start==0 || !(original[start].isLowSurrogate() && original[start-1].isHighSurrogate())){"Selection splits a Unicode character"}
        require(end==original.length || !(original[end].isLowSurrogate() && original[end-1].isHighSurrogate())){"Selection splits a Unicode character"}
        return original.substring(start,end)
    }
}
object WorkspacePassages {
    fun split(text:String):List<WorkspacePassage> {
        val result=mutableListOf<WorkspacePassage>()
        var start=0
        while(start<text.length){
            while(start<text.length && text[start].isWhitespace())start++
            if(start==text.length)break
            val limit=minOf(text.length,start+UnderstandingPrompt.MAX_INPUT)
            var end=start+1
            while(end<limit){
                val previous=text[end-1]
                if(previous=='\n' || previous in "。！？؟" || previous in ".!?" && text[end].isWhitespace())break
                end++
            }
            if(end==limit && end<text.length && !text[end].isWhitespace()){
                val boundary=(end-1 downTo start+1).firstOrNull{text[it].isWhitespace()}
                if(boundary!=null)end=boundary
                else if(text[end].isLowSurrogate() && text[end-1].isHighSurrogate())end--
            }
            var trimmed=end
            while(trimmed>start && text[trimmed-1].isWhitespace())trimmed--
            if(trimmed>start)result+=WorkspacePassage(start,trimmed)
            start=end
        }
        return result
    }
}
