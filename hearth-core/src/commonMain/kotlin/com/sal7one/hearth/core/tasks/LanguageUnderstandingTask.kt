package com.sal7one.hearth.core.tasks

import com.sal7one.hearth.core.tasks.dictionary.DictionaryReader
import com.sal7one.hearth.core.tasks.dictionary.DictionaryTask
import com.sal7one.hearth.core.tasks.morphology.MorphologyParadigm
import com.sal7one.hearth.core.tasks.morphology.MorphologyReader
import com.sal7one.hearth.core.tasks.morphology.MorphologyTask
import com.sal7one.hearth.core.tasks.spelling.SpellingAssessment
import com.sal7one.hearth.core.tasks.spelling.SpellingReader
import com.sal7one.hearth.core.tasks.spelling.SpellingTask
import com.sal7one.hearth.core.tasks.syntax.SyntaxPort
import com.sal7one.hearth.core.tasks.syntax.SyntaxTask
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
/** Prefer attributed target translations while retaining original definitions. */
fun LexicalSense.definitionTexts(target:String):List<String> =
    (translations.filter{it.language==target}.map{it.text}+glosses).filter{it.isNotBlank()}.distinct()
fun LexicalHit.previewDefinition(target:String):String =
    entry.senses.asSequence().map{it.definitionTexts(target).joinToString("; ")}.firstOrNull{it.isNotBlank()}
        .orEmpty()
data class LexicalEntry(val id:String,val word:String,val language:String,val pos:String,
    val payload:String,val source:LexiconSource,val senses:List<LexicalSense> = emptyList(),
    val pronunciations:List<String> = emptyList(),val unassignedTranslations:List<LexicalTranslation> = emptyList(),
    val related:List<String> = emptyList(),val etymology:String?=null)
data class LexicalHit(val entry:LexicalEntry,val match:LexicalMatch,val surface:String,
    val morphology:List<String> = emptyList(),
    val lemmaEvidence:List<MorphologyHit> = emptyList(),val contextualLemma:ContextWord?=null){
    // A parser hypothesis is useful for finding a headword, but it does not
    // establish that the current written form occurs in a lexical resource.
    val attestedForm get()=contextualLemma==null && match!=LexicalMatch.SUGGESTED
}
data class SpellingCandidate(val word:String,val frequency:Long = 0)
data class MorphologyHit(val surface:String,val lemma:String,val features:List<String>,val source:LexiconSource)
/** An aligned word in a larger parse. Its head belongs to that sentence. */
data class ContextWord(val word:SyntaxWord,val headForm:String?,val source:LexiconSource,
    val correction:SyntaxLemmaCorrection?)
data class LanguageLookup(val original:LanguageContent,val kind:LanguageInputKind,
    val hits:List<LexicalHit> = emptyList(),val suggestions:List<SpellingCandidate> = emptyList(),
    val translation:LanguageContent? = null,val explanation:String? = null,
    val explanationSource:String? = null,val issues:Map<String,String> = emptyMap(),
    val morphology:List<MorphologyHit> = emptyList(),val structuredExplanation:LanguageExplanation?=null,
    val tokens:List<AnalyzedToken> = emptyList(),val syntax:SyntaxAnalysis?=null,
    val completedStages:Set<String> = emptySet(),val spelling:SpellingAssessment?=null,val paradigm:MorphologyParadigm?=null,
    val precedingText:String="",val followingText:String="",val contextWord:ContextWord?=null)
interface LexiconReader : AutoCloseable, DictionaryReader, SpellingReader, MorphologyReader {
    override suspend fun lookup(language:String,word:String):List<LexicalHit>
    override suspend fun candidates(language:String,word:String):List<SpellingCandidate>
    override suspend fun analyze(language:String,word:String):List<MorphologyHit> = emptyList()
    suspend fun hasWord(language:String,word:String):Boolean=lookup(language,word).isNotEmpty()
}
object LanguageInputPolicy {
    fun classify(text:String):LanguageInputKind {
        val t=text.trim()
        if(t.length>500 || t.lineSequence().count{it.isNotBlank()}>1 || Regex("[.!?]\\s+\\S|[。！？؟]\\s*\\S").containsMatchIn(t))return LanguageInputKind.LONG_TEXT
        if(t.any{it in ".!?。！？؟"} || t.contains('\n'))return LanguageInputKind.SENTENCE
        if(t.none{it.isWhitespace()} && t.length<=80)return LanguageInputKind.WORD
        return LanguageInputKind.PHRASE
    }
    fun distance(a:String,b:String):Int=SpellingTask.distance(a,b)
    fun rank(word:String,candidates:List<SpellingCandidate>):List<SpellingCandidate> =
        SpellingTask.rank(word,candidates)
}
/** Actual installed independent capabilities available to a combined operation. */
data class LexicalComponents(val dictionary:Boolean=true,val morphology:Boolean=true,val spelling:Boolean=true)

/** Optional enrichment is independent of translation; adapters own resource leases. */
object LanguageUnderstandingTask {
    suspend fun execute(input:LanguageContent,target:String,lexicon:LexiconReader?=null,
        translate:(suspend (LanguageContent,String)->LanguageContent)?=null,
        explain:(suspend (LanguageLookup)->Pair<String,String>)?=null,
        observe:suspend (LanguageLookup)->Unit={},
        explainStructured:(suspend (LanguageLookup)->LanguageExplanation)?=null,includeTextAnalysis:Boolean=false,analyzeSyntax:(suspend (LanguageContent)->SyntaxAnalysis?)?=null):LanguageLookup =
        executeAvailable(input,target,lexicon,translate,explain,observe,explainStructured,includeTextAnalysis,analyzeSyntax,LexicalComponents())

    suspend fun executeAvailable(input:LanguageContent,target:String,lexicon:LexiconReader?=null,
        translate:(suspend (LanguageContent,String)->LanguageContent)?=null,
        explain:(suspend (LanguageLookup)->Pair<String,String>)?=null,
        observe:suspend (LanguageLookup)->Unit={},
        explainStructured:(suspend (LanguageLookup)->LanguageExplanation)?=null,includeTextAnalysis:Boolean=false,
        analyzeSyntax:(suspend (LanguageContent)->SyntaxAnalysis?)?=null,components:LexicalComponents):LanguageLookup {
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
            if(components.dictionary)stage("dictionary"){
                result=result.copy(hits=DictionaryTask.direct(input.language,input.text,lexicon))
            }
            if(result.kind==LanguageInputKind.WORD){
                if(components.morphology)stage("morphology"){
                    result=result.copy(morphology=MorphologyTask.execute(input.language,input.text,lexicon,result.hits))
                }
                if(components.dictionary && result.morphology.isNotEmpty() && "dictionary" in result.completedStages)stage("dictionary-lemmas"){
                    result=result.copy(hits=DictionaryTask.withLemmas(input.language,input.text,lexicon,result.hits,result.morphology))
                }
                if(components.spelling && input.text.length<=80)stage("spelling"){
                    val spelling=SpellingTask.assess(input.language,input.text,lexicon,result.hits.any{it.attestedForm} || result.morphology.isNotEmpty())
                    result=result.copy(suggestions=spelling.suggestions,spelling=spelling)
                }
            }
        }
        if(lexicon!=null && (components.dictionary || components.morphology) &&
            (includeTextAnalysis || explainStructured!=null) && input.text.length<=UnderstandingPrompt.MAX_INPUT){
            stage("text-analysis"){result=result.copy(tokens=LexicalTextAnalysis.analyzeAvailable(input.language,input.text,lexicon,components))}
        }
        if(analyzeSyntax!=null && input.text.length<=UnderstandingPrompt.MAX_INPUT)stage("syntax"){result=result.copy(syntax=SyntaxTask.execute(input,SyntaxPort { analyzeSyntax(it) }))}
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

