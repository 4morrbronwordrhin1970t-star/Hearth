package com.sal7one.hearth.core.tasks.syntax

import com.sal7one.hearth.core.tasks.*

/** Ordered exact alignment. Never guess offsets if the parser changed the surface text. */
object SyntaxAlignment {
    fun attach(input:String,analysis:SyntaxAnalysis):SyntaxAnalysis{
        var cursor=0
        var aligned=true
        val sentences=analysis.sentences.map{sentence->
            val tokens=sentence.surfaceTokens.ifEmpty{sentence.words.map{SyntaxSurfaceToken(it.form,listOf(it.id))}}
            val attached=tokens.map{token->
                if(!aligned)token.copy(range=null) else {
                    while(cursor<input.length && input[cursor].isWhitespace())cursor++
                    if(token.form.isNotEmpty() && input.startsWith(token.form,cursor)){
                        val range=SyntaxTextRange(cursor,cursor+token.form.length);cursor=range.end
                        token.copy(range=range)
                    }else{aligned=false;token.copy(range=null)}
                }
            }
            val wordRanges=attached.filter{it.wordIds.size==1 && it.range!=null}.associate{it.wordIds.single() to it.range}
            val words=sentence.words.map{it.copy(range=wordRanges[it.id])}
            val range=if(attached.isNotEmpty() && attached.all{it.range!=null})
                SyntaxTextRange(attached.first().range!!.start,attached.last().range!!.end) else null
            sentence.copy(words=words,surfaceTokens=attached,range=range)
        }
        return analysis.copy(sentences=sentences)
    }
}
