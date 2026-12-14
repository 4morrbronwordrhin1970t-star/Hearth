package com.sal7one.hearth.core.tasks.dictionary

import com.sal7one.hearth.core.tasks.LexicalHit
import com.sal7one.hearth.core.tasks.ContextWord
import com.sal7one.hearth.core.tasks.LexicalMatch
import com.sal7one.hearth.core.tasks.MorphologyHit
import com.sal7one.hearth.core.tasks.TextNormalization

fun interface DictionaryReader {
    suspend fun lookup(language:String,word:String):List<LexicalHit>
}

/** Lookup may consume existing lemma evidence; it never invokes morphology itself. */
object DictionaryTask {
    suspend fun direct(language:String,text:String,reader:DictionaryReader):List<LexicalHit> =
        TextNormalization.variants(language,text).flatMap{reader.lookup(language,it)}
            .distinctBy{it.entry.id to it.entry.source}

    suspend fun withLemmas(language:String,text:String,reader:DictionaryReader,
        direct:List<LexicalHit>,evidence:List<MorphologyHit>):List<LexicalHit> {
        val lemmas=evidence.filter{!TextNormalization.sameLemma(language,it.lemma,text)}.groupBy{it.lemma}.entries.take(12)
        val inferred=lemmas.flatMap{form->
            TextNormalization.variants(language,form.key).flatMap{reader.lookup(language,it)}
                .filter{TextNormalization.sameLemma(language,it.entry.word,form.key)}
                .map{it.copy(match=LexicalMatch.INFLECTED,surface=text,morphology=form.value.map{row->row.features}.distinct().singleOrNull().orEmpty(),
                    lemmaEvidence=form.value.distinct())}
        }
        return (direct+inferred).distinctBy{it.entry.id to it.entry.source}
    }

    suspend fun withContextLemma(language:String,text:String,reader:DictionaryReader,
        attested:List<LexicalHit>,context:ContextWord?):List<LexicalHit>{
        val lemma=context?.word?.lemma?.takeIf{it.isNotBlank() && it!="_" && !TextNormalization.sameLemma(language,it,text)}
            ?:return attested
        val contextual=TextNormalization.variants(language,lemma).flatMap{reader.lookup(language,it)}
            .filter{TextNormalization.sameLemma(language,it.entry.word,lemma)}
            .map{it.copy(match=LexicalMatch.INFLECTED,surface=text,morphology=emptyList(),
                lemmaEvidence=emptyList(),contextualLemma=context)}
        return (attested+contextual).distinctBy{it.entry.id to it.entry.source}
    }
}
