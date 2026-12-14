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

/** Counts from the live tokenizer, including the actual chat template. */
data class DocumentPromptBudget(val promptTokens:Int,val sourceTokens:Int,val contextTokens:Int,val outputTokens:Int){
    init{require(promptTokens>0 && sourceTokens>0 && contextTokens>outputTokens && outputTokens>0)}
    val fitsContext get()=promptTokens.toLong()+outputTokens<=contextTokens.toLong()
    // Source token count is a conservative generation-size planning hint, not
    // a prediction of target tokens. Native EOS/output-limit validation is final.
    val fitsSource get()=sourceTokens<=outputTokens
    companion object{
        fun fromNative(values:IntArray):DocumentPromptBudget{
            require(values.size==4){"Invalid native prompt budget"}
            return DocumentPromptBudget(values[0],values[1],values[2],values[3])
        }
    }
}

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
        execute:suspend (String,TranslationContext)->String):LanguageContent = translateInternal(input,target,maximumCharacters,maximumUtf8Bytes,style,terminology,progress,null,execute)

    /** HY-MT2 uses this entry point with the resident native session's tokenizer.
     * Initial character/byte limits are transport guards only; token admission
     * and semantic subdivision choose the actual inference spans. */
    suspend fun translateMeasured(input:LanguageContent,target:String,
        style:TranslationStyle=TranslationStyle.DEFAULT,terminology:Map<String,String> = emptyMap(),
        progress:(Int,Int)->Unit={_,_->},
        measure:suspend (String,TranslationContext)->DocumentPromptBudget,
        execute:suspend (String,TranslationContext)->String):LanguageContent =
        translateInternal(input,target,2000,8000,style,terminology,progress,measure,execute)

    private fun tail(text:String,limit:Int):String{
        var start=(text.length-limit).coerceAtLeast(0)
        if(start>0 && start<text.length && text[start].isLowSurrogate() && text[start-1].isHighSurrogate())start++
        return text.substring(start)
    }
    private suspend fun translateInternal(input:LanguageContent,target:String,maximumCharacters:Int,
        maximumUtf8Bytes:Int,style:TranslationStyle,terminology:Map<String,String>,progress:(Int,Int)->Unit,
        measure:(suspend (String,TranslationContext)->DocumentPromptBudget)?,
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
            val terms=if(measure==null)terminology.filterKeys{span.text.contains(it,true)}.entries.take(8).associate{it.key to it.value}
                else terminology.entries.sortedByDescending{span.text.contains(it.key,true)}
                    .filter{span.text.contains(it.key,true)||previousSource.contains(it.key,true)}.associate{it.key to it.value}
            var hints=TranslationContext(previousSource,previousTranslation,style,terms)
            fun partFailure(error:Throwable)=IllegalStateException("Document part ${completed+1}/$total: ${error.message ?: error}",error)
            val translated=try{
                if(measure!=null){
                    // Keep context whenever it fits. Shrink background before
                    // subdividing the source; never drop requested matching terms.
                    suspend fun measured():DocumentPromptBudget? =
                        try{measure(span.text,hints)}catch(_:DocumentTokenBudgetExceeded){null}
                    var budget=measured()
                    for(limit in listOf(240,120,0)){
                        if(budget?.fitsContext==true || (hints.previousSource.isEmpty() && hints.previousTranslation.isEmpty()))break
                        hints=hints.copy(previousSource=tail(previousSource,limit),previousTranslation=tail(previousTranslation,limit))
                        budget=measured()
                    }
                    if(budget==null || !budget.fitsContext || !budget.fitsSource)
                        throw DocumentTokenBudgetExceeded("Measured document prompt/source exceeds native budget")
                }
                execute(span.text,hints).trim()
            }catch(e:DocumentTokenBudgetExceeded){
                // Only explicit tokenizer/output-budget errors are retriable.
                // The native runtime discards incomplete output before throwing.
                if(span.text.length<=2)throw partFailure(e)
                val smaller=plan(span.text,maxOf(2,span.text.length/2),maximumUtf8Bytes)
                if(smaller.count{it.translate}<2)throw partFailure(e)
                spans.removeAt(index)
                spans.addAll(index,smaller)
                total+=smaller.count{it.translate}-1
                progress(completed,total)
                continue
            }catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(e:Exception){throw partFailure(e)}
            catch(e:LinkageError){throw partFailure(e)}
            if(translated.isBlank())throw partFailure(IllegalStateException("Document translation returned empty text"))
            out.append(translated)
            if(measure==null){
                previousSource=tail(span.text,120);previousTranslation=tail(translated,120)
            }else{
                // Maintain a rolling bilingual window across successive spans.
                previousSource=tail(listOf(previousSource,span.text).filter{it.isNotEmpty()}.joinToString("\n"),480)
                previousTranslation=tail(listOf(previousTranslation,translated).filter{it.isNotEmpty()}.joinToString("\n"),480)
            }
            index++
            progress(++completed,total)
            check(out.length<=100_000){"Document translation exceeds output limit"}
        }
        return input.translated(out.toString(),target)
    }
}

