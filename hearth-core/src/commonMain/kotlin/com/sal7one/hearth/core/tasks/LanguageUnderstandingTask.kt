package com.sal7one.hearth.core.tasks

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

enum class LanguageInputKind { WORD, PHRASE, SENTENCE, LONG_TEXT }
enum class LexicalMatch { EXACT, NORMALIZED, INFLECTED, SUGGESTED }
data class LexiconSource(val source:String,val revision:String,val license:String,val glossLanguage:String)
data class LexicalTranslation(val language:String,val text:String)
data class LexicalExample(val text:String,val translation:String?=null)
data class LexicalSense(val glosses:List<String>,val tags:List<String> = emptyList(),
    val translations:List<LexicalTranslation> = emptyList(),val examples:List<LexicalExample> = emptyList(),
    val synonyms:List<String> = emptyList(),val antonyms:List<String> = emptyList(),val formOf:List<String> = emptyList())
data class LexicalEntry(val id:String,val word:String,val language:String,val pos:String,
    val payload:String,val source:LexiconSource,val senses:List<LexicalSense> = emptyList(),
    val pronunciations:List<String> = emptyList())
data class LexicalHit(val entry:LexicalEntry,val match:LexicalMatch,val surface:String,
    val morphology:List<String> = emptyList())
data class SpellingCandidate(val word:String,val frequency:Long = 0)
data class MorphologyHit(val surface:String,val lemma:String,val features:List<String>,val source:LexiconSource)
data class LanguageLookup(val original:LanguageContent,val kind:LanguageInputKind,
    val hits:List<LexicalHit> = emptyList(),val suggestions:List<SpellingCandidate> = emptyList(),
    val translation:LanguageContent? = null,val explanation:String? = null,
    val explanationSource:String? = null,val issues:Map<String,String> = emptyMap(),
    val morphology:List<MorphologyHit> = emptyList(),val structuredExplanation:LanguageExplanation?=null,
    val tokens:List<AnalyzedToken> = emptyList(),val syntax:SyntaxAnalysis?=null,
    val completedStages:Set<String> = emptySet())
interface LexiconReader : AutoCloseable {
    suspend fun lookup(language:String,word:String):List<LexicalHit>
    suspend fun candidates(language:String,word:String):List<SpellingCandidate>
    suspend fun analyze(language:String,word:String):List<MorphologyHit> = emptyList()
    suspend fun hasWord(language:String,word:String):Boolean=lookup(language,word).isNotEmpty()
}
object LanguageInputPolicy {
    fun classify(text:String):LanguageInputKind {
        val t=text.trim()
        if(t.length>500 || t.count{it=='\n'}>2)return LanguageInputKind.LONG_TEXT
        if(t.any{it in ".!?。！？؟"} || t.contains('\n'))return LanguageInputKind.SENTENCE
        if(t.none{it.isWhitespace()} && t.length<=80)return LanguageInputKind.WORD
        return LanguageInputKind.PHRASE
    }
    // Optimal string alignment distance includes adjacent transposition (recieve → receive).
    fun distance(a:String,b:String):Int {
        require(a.length<=80 && b.length<=80)
        val d=Array(a.length+1){IntArray(b.length+1)}
        for(i in 0..a.length)d[i][0]=i
        for(j in 0..b.length)d[0][j]=j
        for(i in 1..a.length)for(j in 1..b.length){
            d[i][j]=minOf(d[i-1][j]+1,d[i][j-1]+1,d[i-1][j-1]+if(a[i-1]==b[j-1])0 else 1)
            if(i>1 && j>1 && a[i-1]==b[j-2] && a[i-2]==b[j-1])d[i][j]=minOf(d[i][j],d[i-2][j-2]+1)
        }
        return d[a.length][b.length]
    }
    fun rank(word:String,candidates:List<SpellingCandidate>):List<SpellingCandidate> =
        candidates.groupBy{it.word}.values.map{it.maxBy{c->c.frequency}}.filter{it.word.length<=80 && !it.word.equals(word,true)}
            .map{it to distance(word.lowercase(),it.word.lowercase())}
            .filter{it.second<=if(word.length<5)1 else 2}
            .sortedWith(compareBy<Pair<SpellingCandidate,Int>>{it.second}.thenByDescending{it.first.frequency}.thenBy{it.first.word})
            .take(8).map{it.first}
}
/** Optional enrichment is independent of translation; adapters own resource leases. */
object LanguageUnderstandingTask {
    suspend fun execute(input:LanguageContent,target:String,lexicon:LexiconReader?=null,
        translate:(suspend (LanguageContent,String)->LanguageContent)?=null,
        explain:(suspend (LanguageLookup)->Pair<String,String>)?=null,
        observe:suspend (LanguageLookup)->Unit={},
        explainStructured:(suspend (LanguageLookup)->LanguageExplanation)?=null,includeTextAnalysis:Boolean=false,analyzeSyntax:(suspend (LanguageContent)->SyntaxAnalysis?)?=null):LanguageLookup {
        require(input.final && input.text.isNotBlank() && input.text.length<=100_000)
        require(target.isNotBlank())
        var result=LanguageLookup(input,LanguageInputPolicy.classify(input.text))
        suspend fun stage(name:String,run:suspend ()->Unit){
            currentCoroutineContext().ensureActive()
            try {run();result=result.copy(completedStages=result.completedStages+name)} catch(e:CancellationException){throw e} catch(e:Exception){
                result=result.copy(issues=result.issues+(name to (e.message?:name)))
            }
            currentCoroutineContext().ensureActive()
            observe(result)
        }
        if(lexicon!=null && result.kind in setOf(LanguageInputKind.WORD,LanguageInputKind.PHRASE)){
            stage("dictionary"){
                val direct=LexicalTextAnalysis.variants(input.language,input.text).flatMap{lexicon.lookup(input.language,it)}
                val analyses=if(result.kind==LanguageInputKind.WORD)(
                    lexicon.analyze(input.language,input.text)+direct.flatMap{hit->
                        hit.entry.senses.flatMap{sense->sense.formOf.map{lemma->MorphologyHit(input.text,lemma,sense.tags,hit.entry.source)}}+
                            listOfNotNull(hit.takeIf{it.match==LexicalMatch.INFLECTED}?.let{MorphologyHit(input.text,it.entry.word,it.morphology,it.entry.source)})
                    }).distinct() else emptyList()
                val lemmas=analyses.filter{!it.lemma.equals(input.text,true)}.distinctBy{it.lemma}.take(12)
                val inferred=lemmas.flatMap{form->
                    LexicalTextAnalysis.variants(input.language,form.lemma).flatMap{lexicon.lookup(input.language,it)}
                        .filter{LexicalTextAnalysis.sameLemma(input.language,it.entry.word,form.lemma)}
                        .map{it.copy(match=LexicalMatch.INFLECTED,surface=input.text,morphology=form.features)}
                }
                val hits=(direct+inferred).distinctBy{it.entry.id to it.entry.source}
                result=result.copy(hits=hits,morphology=analyses)
                if(hits.isEmpty() && analyses.isEmpty() && result.kind==LanguageInputKind.WORD && input.text.length<=40){
                    val suggestions=LanguageInputPolicy.rank(input.text,lexicon.candidates(input.language,input.text))
                    result=result.copy(suggestions=suggestions)
                }
            }
        }
        if(lexicon!=null && (includeTextAnalysis || explainStructured!=null) && result.kind in setOf(LanguageInputKind.PHRASE,LanguageInputKind.SENTENCE)){
            stage("text-analysis"){result=result.copy(tokens=LexicalTextAnalysis.analyze(input.language,input.text,lexicon))}
        }
        if(analyzeSyntax!=null && result.kind!=LanguageInputKind.LONG_TEXT)stage("syntax"){result=result.copy(syntax=checkNotNull(analyzeSyntax(input)){"Syntax adapter returned no result"})}
        if(translate!=null)stage("translation"){
            val value=translate(input,target)
            check(value.id==input.id && value.language==target && value.text.isNotBlank())
            result=result.copy(translation=value)
        }
        if(explain!=null && result.kind!=LanguageInputKind.LONG_TEXT)stage("understanding"){
            val (text,source)=explain(result)
            require(text.isNotBlank() && source.isNotBlank())
            result=result.copy(explanation=text,explanationSource=source)
        }
        if(explainStructured!=null && result.kind!=LanguageInputKind.LONG_TEXT)stage("understanding"){
            val explanation=explainStructured(result)
            result=result.copy(explanation=explanation.meaning,explanationSource=explanation.source,structuredExplanation=explanation)
        }
        return result
    }
}

