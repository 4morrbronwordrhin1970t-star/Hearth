package com.sal7one.hearth.core.tasks

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class AnalyzedToken(
    val text:String,val start:Int,val end:Int,
    val morphology:List<MorphologyHit>,val entries:List<LexicalHit>
) {
    val known get()=morphology.isNotEmpty() || entries.isNotEmpty()
    val lemmas get()=(morphology.map{it.lemma}+entries.map{it.entry.word}).distinct()
}

/** Lexicon-based word segmentation and possible morphological analyses, not a dependency parser. */
object LexicalTextAnalysis {
    fun unmarkedLatin(value:String)=buildString{
        for(c in value)append(when(c){
            'ā'->'a';'ē'->'e';'ī'->'i';'ō'->'o';'ū'->'u';'ȳ'->'y';
            'Ā'->'A';'Ē'->'E';'Ī'->'I';'Ō'->'O';'Ū'->'U';'Ȳ'->'Y';'\u0304'->continue
            else->c
        })
    }
    fun variants(language:String,word:String)=if(language=="la")listOf(word,unmarkedLatin(word)).distinct()else listOf(word)
    fun sameLemma(language:String,a:String,b:String)=variants(language,a).any{x->variants(language,b).any{x.equals(it,true)}}
    private fun han(c:Char)=c in '\u3400'..'\u4dbf' || c in '\u4e00'..'\u9fff' || c in '\uf900'..'\ufaff'
    private fun joiner(c:Char)=c=='\'' || c=='’' || c=='-'
    suspend fun analyze(language:String,text:String,reader:LexiconReader,limit:Int=40):List<AnalyzedToken>{
        require(limit in 1..100 && text.length<=UnderstandingPrompt.MAX_INPUT)
        val result=mutableListOf<AnalyzedToken>()
        var cursor=0
        while(cursor<text.length && result.size<limit){
            currentCoroutineContext().ensureActive()
            val start=cursor
            val ch=text[cursor]
            if(language=="zh" && han(ch)){
                var end=start+1
                while(end<text.length && end-start<8 && han(text[end]))end++
                cursor=start+1
                for(candidate in end downTo start+2){
                    if(reader.hasWord(language,text.substring(start,candidate))){cursor=candidate;break}
                }
            }else if(ch.isLetterOrDigit()){
                cursor++
                while(cursor<text.length){
                    val c=text[cursor]
                    if(c.isLetterOrDigit() && !(language=="zh" && han(c)))cursor++
                    else if(joiner(c) && cursor+1<text.length && text[cursor+1].isLetterOrDigit())cursor++
                    else if(c=='\u0304' || c=='\u0301' || c=='\u0300' || c=='\u0308' || c=='\u0327')cursor++
                    else break
                }
            }else{cursor++;continue}
            val word=text.substring(start,cursor)
            if(word.length>80)continue
            val direct=variants(language,word).flatMap{reader.lookup(language,it)}.distinctBy{it.entry.id to it.entry.source}
            val analyses=(reader.analyze(language,word)+direct.flatMap{hit->
                val roots=hit.entry.senses.flatMap{it.formOf}.distinct()
                roots.map{lemma->MorphologyHit(word,lemma,hit.entry.senses.filter{lemma in it.formOf}.flatMap{it.tags}.distinct(),hit.entry.source)}
            }).distinct()
            result+=AnalyzedToken(word,start,cursor,analyses.take(20),direct.take(8))
        }
        return result
    }
}

