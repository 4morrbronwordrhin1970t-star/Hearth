package com.sal7one.hearth.core.tasks

import com.sal7one.hearth.core.TextChunks
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class TranslationStyle { DEFAULT, NATURAL, FORMAL, CONVERSATIONAL }
data class DocumentTranslationOptions(val style:TranslationStyle=TranslationStyle.DEFAULT,val terminology:Map<String,String> = emptyMap()){
    val customized get()=style!=TranslationStyle.DEFAULT || terminology.isNotEmpty()
    companion object {
        fun parse(style:TranslationStyle,text:String):DocumentTranslationOptions {
            val terms=linkedMapOf<String,String>()
            require(text.length<=1600){"Glossary exceeds 1600 characters"}
            for(line in text.lines().filter{it.isNotBlank()}){
                val p=line.split("=",limit=2).map{it.trim()}
                require(p.size==2 && p.all{it.isNotBlank() && it.length<=80}){"Use one source=translation pair per line (80 characters each)"}
                require(p[0] !in terms){"Duplicate glossary term: ${p[0]}"}
                terms[p[0]]=p[1]
            }
            require(terms.size<=10){"At most 10 glossary terms"}
            return DocumentTranslationOptions(style,terms.toMap())
        }
    }
}
data class TranslationContext(val previousSource:String="",val previousTranslation:String="",
    val style:TranslationStyle=TranslationStyle.DEFAULT,val terminology:Map<String,String> = emptyMap())

class DocumentTokenBudgetExceeded(message:String,cause:Throwable?=null):IllegalStateException(message,cause)

/** Bounded UTF-8 estimate leaves room for the actual native prompt and generated tokens.
 * Native validation remains authoritative. Unlike realtime caption chunks, document spans
 * preserve paragraph/line separators and whitespace at the edges. */
object DocumentTranslation {
    data class Span(val text:String,val translate:Boolean)
    fun plan(text:String,maximumCharacters:Int=320,maximumUtf8Bytes:Int=720):List<Span> {
        require(text.length<=TextChunks.MAX_TEXT_CHARACTERS && maximumCharacters in 2..5000 && maximumUtf8Bytes>=4)
        val result=mutableListOf<Span>()
        val lines=Regex("\r\n|\r|\n").findAll(text)
        fun line(value:String){
            if(value.isBlank()){if(value.isNotEmpty())result+=Span(value,false);return}
            val leading=value.takeWhile(Char::isWhitespace)
            val trailing=value.takeLastWhile(Char::isWhitespace)
            if(leading.isNotEmpty())result+=Span(leading,false)
            var rest=value.substring(leading.length,value.length-trailing.length)
            while(rest.isNotEmpty()){
                var size=minOf(maximumCharacters,rest.length)
                if(size<rest.length && rest[size-1].isHighSurrogate() && rest[size].isLowSurrogate())size--
                while(rest.substring(0,size).encodeToByteArray().size>maximumUtf8Bytes){
                    size--
                    if(size>0 && rest[size-1].isHighSurrogate())size--
                }
                check(size>0)
                // Select a boundary inside the verified byte and UTF-16 budget.
                // Do not run the caption splitter over the remaining paragraph: it
                // trims input and repeatedly scans the entire suffix.
                val cut=if(size<rest.length){
                    val minimum=size/2
                    var word=0;var sentence=0
                    for(i in 0 until size){
                        val c=rest[i]
                        if(i>=minimum && c.isWhitespace())word=i+1
                        if(c in "。！？؟" || (c in ".!?" && rest.getOrNull(i+1)?.isWhitespace()==true))sentence=i+1
                    }
                    when{sentence>0->sentence;word>0->word;else->size}
                }else size
                val actual=rest.substring(0,cut)
                val body=actual.trimEnd()
                if(body.isNotEmpty())result+=Span(body,true)
                if(actual.length>body.length)result+=Span(actual.substring(body.length),false)
                rest=rest.substring(actual.length)
                val spaces=rest.takeWhile(Char::isWhitespace)
                if(spaces.isNotEmpty()){result+=Span(spaces,false);rest=rest.substring(spaces.length)}
            }
            if(trailing.isNotEmpty())result+=Span(trailing,false)
        }
        var start=0
        for(separator in lines){line(text.substring(start,separator.range.first));result+=Span(separator.value,false);start=separator.range.last+1}
        line(text.substring(start))
        return result
    }
    suspend fun translate(input:LanguageContent,target:String,maximumCharacters:Int=320,
        maximumUtf8Bytes:Int=720,style:TranslationStyle=TranslationStyle.DEFAULT,
        terminology:Map<String,String> = emptyMap(),progress:(Int,Int)->Unit={_,_->},
        execute:suspend (String,TranslationContext)->String):LanguageContent {
        require(input.final && target.isNotBlank())
        if(input.text.isBlank() || input.language==target)return input.translated(input.text,target)
        val spans=plan(input.text,maximumCharacters,maximumUtf8Bytes).toMutableList()
        var total=spans.count{it.translate};var completed=0
        var index=0
        var previousSource="";var previousTranslation=""
        val out=StringBuilder()
        progress(0,total)
        while(index<spans.size){
            currentCoroutineContext().ensureActive()
            val span=spans[index]
            if(!span.translate){out.append(span.text);index++;continue}
            val hints=TranslationContext(previousSource,previousTranslation,style,terminology.filterKeys{span.text.contains(it,true)}.entries.take(8).associate{it.key to it.value})
            val translated=try{execute(span.text,hints).trim()}catch(e:DocumentTokenBudgetExceeded){
                // Only explicit tokenizer/output-budget errors are retriable.
                // The native runtime discards incomplete output before throwing.
                if(span.text.length<=2)throw e
                val smaller=plan(span.text,maxOf(2,span.text.length/2),maximumUtf8Bytes)
                if(smaller.count{it.translate}<2)throw e
                spans.removeAt(index)
                spans.addAll(index,smaller)
                total+=smaller.count{it.translate}-1
                progress(completed,total)
                continue
            }
            check(translated.isNotBlank()){"Document translation returned empty text"}
            out.append(translated)
            previousSource=span.text.takeLast(120);previousTranslation=translated.takeLast(120)
            index++
            progress(++completed,total)
            check(out.length<=100_000){"Document translation exceeds output limit"}
        }
        return input.translated(out.toString(),target)
    }
}

