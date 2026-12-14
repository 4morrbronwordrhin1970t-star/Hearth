package com.sal7one.hearth.core.tasks

/** Pronunciations belong to the source entry's written word, not to a
 * guessed pronunciation of an inflected surface form. */
data class LexicalPronunciation(val word:String,val lines:List<String>,val headwordOnly:Boolean)
fun LexicalHit.pronunciationFor(surfaceText:String):LexicalPronunciation =
    LexicalPronunciation(entry.word,entry.pronunciations,
        match==LexicalMatch.INFLECTED && !TextNormalization.sameLemma(entry.language,entry.word,surfaceText))

/** Use actual surface readings when available; retain explicitly labelled
 * headword readings when no surface pronunciation is supplied. */
fun AnalyzedToken.pronunciationGroups():List<LexicalPronunciation> {
    val groups=entries.map{it.pronunciationFor(text)}.filter{it.lines.isNotEmpty()}
    val direct=groups.filterNot{it.headwordOnly}
    return (direct.ifEmpty{groups}).groupBy{it.word to it.headwordOnly}.map{(key,items)->
        LexicalPronunciation(key.first,items.flatMap{it.lines}.distinct(),key.second)
    }
}

/** A fallback reading keeps its own provenance and cannot turn a lemma into a surface reading. */
data class DictionaryReading(val reading:LexicalPronunciation,val sources:List<LexiconSource>)

fun LanguageLookup.dictionaryReading(hit:LexicalHit):DictionaryReading {
    val own=hit.pronunciationFor(original.text)
    // Missing POS is compatible only when the entire spelling has one known
    // class. Include silent entries in this check to avoid crossing homographs.
    fun LexicalHit.posKey()=entry.pos.trim().lowercase().takeUnless{it.isEmpty() || it=="unknown" || it=="_"}
    val spelling=hits.filter{other->
        other.entry.language==hit.entry.language && other.entry.word==hit.entry.word &&
            other.pronunciationFor(original.text).headwordOnly==own.headwordOnly
    }
    val known=spelling.mapNotNull{it.posKey()}.distinct()
    val matches=spelling.filter{other->
        other.entry.pronunciations.isNotEmpty() && (other==hit ||
            (hit.posKey()!=null && hit.posKey()==other.posKey()) || known.size==1)
    }
    return DictionaryReading(own.copy(lines=matches.flatMap{it.entry.pronunciations}.distinct()),
        matches.map{it.entry.source}.distinct())
}

fun LanguageLookup.dictionaryEntries(target:String):List<LexicalHit> =
    hits.sortedWith(compareBy<LexicalHit>{!it.attestedForm}
        .thenBy{it.match==LexicalMatch.INFLECTED}
        .thenBy{it.previewDefinition(target).isBlank()}
        .thenBy{it.entry.source.glossLanguage!=target})
