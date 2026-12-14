package com.sal7one.hearth.core.tasks

import com.sal7one.hearth.core.tasks.dictionary.DictionaryTask
import com.sal7one.hearth.core.tasks.morphology.MorphologyTask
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
    fun unmarkedLatin(value:String)=TextNormalization.unmarkedLatin(value)
    fun variants(language:String,word:String)=TextNormalization.variants(language,word)
    fun sameLemma(language:String,a:String,b:String)=TextNormalization.sameLemma(language,a,b)
    private fun han(c:Char)=c in '\u3400'..'\u4dbf' || c in '\u4e00'..'\u9fff' || c in '\uf900'..'\ufaff'
    private fun joiner(c:Char)=c=='\'' || c=='’' || c=='-'
    suspend fun analyze(language:String,text:String,reader:LexiconReader,limit:Int=500):List<AnalyzedToken> =
        analyzeAvailable(language,text,reader,LexicalComponents(),limit)
    suspend fun analyzeAvailable(language:String,text:String,reader:LexiconReader,components:LexicalComponents,limit:Int=500):List<AnalyzedToken>{
        require(limit in 1..500 && text.length<=UnderstandingPrompt.MAX_INPUT)
        val result=mutableListOf<AnalyzedToken>()
        val cache=mutableMapOf<String,Pair<List<LexicalHit>,List<MorphologyHit>>>()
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
                    if(components.dictionary && reader.hasWord(language,text.substring(start,candidate))){cursor=candidate;break}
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
            val (hits,analyses)=cache[word]?:run{
                val direct=if(components.dictionary)DictionaryTask.direct(language,word,reader)else emptyList()
                val forms=if(components.morphology)MorphologyTask.execute(language,word,reader,direct)else emptyList()
                val evidence=(if(components.dictionary)DictionaryTask.withLemmas(language,word,reader,direct,forms)else direct) to forms
                cache[word]=evidence;evidence
            }
            // Retain all distinct attested readings, including later editions.
            val pronounced=hits.filter{it.entry.pronunciations.isNotEmpty()}
                .distinctBy{listOf(it.entry.word,it.entry.pos,it.entry.source,it.pronunciationFor(word))}
            val entries=(hits.take(8)+pronounced).distinctBy{it.entry.id to it.entry.source}
            result+=AnalyzedToken(word,start,cursor,analyses.take(20),entries)
        }
        return result
    }
}

