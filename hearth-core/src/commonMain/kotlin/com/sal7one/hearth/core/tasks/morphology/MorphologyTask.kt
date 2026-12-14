package com.sal7one.hearth.core.tasks.morphology

import kotlinx.coroutines.flow.*
import com.sal7one.hearth.core.tasks.LexicalHit
import com.sal7one.hearth.core.tasks.LexicalMatch
import com.sal7one.hearth.core.tasks.MorphologyHit
import com.sal7one.hearth.core.tasks.TextNormalization

fun interface MorphologyReader {
    suspend fun analyze(language:String,word:String):List<MorphologyHit>
    /** Lookup existing forms, never synthesize a conjugation from guessed rules. */
    suspend fun forms(language:String,lemma:String,limit:Int):List<MorphologyHit> = emptyList()
    fun allForms(language:String,lemma:String):Flow<MorphologyHit> = flow {
        for(row in forms(language,lemma,201))emit(row)
    }
}
data class MorphologyParadigm(val lemma:String,val forms:List<MorphologyHit>,val truncated:Boolean)

/** Standalone morphology with optional already-resolved dictionary evidence. */
object MorphologyTask {
    suspend fun paradigm(language:String,lemma:String,reader:MorphologyReader,limit:Int=120,page:Int=0):MorphologyParadigm{
        require(language.isNotBlank() && lemma.isNotBlank() && lemma.length<=160 && limit in 1..200)
        require(page in 0..Int.MAX_VALUE/limit)
        // Each page draws from the same ordered sources. Deduplicate before
        // skipping so Latin spelling variants cannot shift a page boundary.
        val forms=flow {
            for(key in TextNormalization.variants(language,lemma))emitAll(reader.allForms(language,key))
        }.let{rows->
            val seen=mutableSetOf<MorphologyHit>()
            rows.filter{seen.add(it)}.drop(page*limit).take(limit+1).toList()
        }
        return MorphologyParadigm(lemma,forms.take(limit),forms.size>limit)
    }
    suspend fun execute(language:String,word:String,reader:MorphologyReader,
        evidence:List<LexicalHit> = emptyList()):List<MorphologyHit> =
        (TextNormalization.variants(language,word).flatMap{reader.analyze(language,it)}.map{it.copy(surface=word)}+evidence.filter{it.attestedForm}.flatMap{hit->
            if(hit.lemmaEvidence.isNotEmpty())return@flatMap hit.lemmaEvidence.map{it.copy(surface=word)}
            hit.entry.senses.flatMap{sense->sense.formOf.map{lemma->MorphologyHit(word,lemma,sense.tags,hit.entry.source)}}+
                listOfNotNull(hit.takeIf{it.match==LexicalMatch.INFLECTED}?.let{MorphologyHit(word,it.entry.word,it.morphology,it.entry.source)})
        }).distinct()
}
