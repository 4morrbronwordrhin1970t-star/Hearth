package com.sal7one.hearth.core.tasks.spelling

import com.sal7one.hearth.core.tasks.SpellingCandidate

fun interface SpellingReader {
    suspend fun candidates(language:String,word:String):List<SpellingCandidate>
    /** Null means this reader cannot establish wordlist membership. */
    suspend fun contains(language:String,word:String):Boolean?=null
    fun comparisonForm(word:String):String=word.lowercase()
    fun accentKey(word:String):String=comparisonForm(word)
}

enum class SpellingStatus { ATTESTED, NOT_ATTESTED, UNKNOWN }
data class SpellingAssessment(val word:String,val status:SpellingStatus,val suggestions:List<SpellingCandidate>)

/** Attestation is evidence, not an assertion that every unknown word is incorrect. */

/** Deterministic spelling; does not open a dictionary or run morphology. */
object SpellingTask {
    suspend fun execute(language:String,word:String,reader:SpellingReader):List<SpellingCandidate> {
        return assess(language,word,reader).suggestions
    }
    suspend fun assess(language:String,word:String,reader:SpellingReader,attested:Boolean=false):SpellingAssessment{
        require(language.isNotBlank() && word.isNotBlank() && word.length<=80)
        val known=if(attested)true else reader.contains(language,word)
        if(known==true)return SpellingAssessment(word,SpellingStatus.ATTESTED,emptyList())
        return SpellingAssessment(word,if(known==false)SpellingStatus.NOT_ATTESTED else SpellingStatus.UNKNOWN,
            rank(word,reader.candidates(language,word),reader::comparisonForm,reader::accentKey))
    }
    // Optimal string alignment distance includes adjacent transposition (recieve → receive).
    fun distance(a:String,b:String):Int {
        require(a.length<=80 && b.length<=80)
        // Iterate Unicode scalars so supplementary letters are not two edits.
        fun points(s:String):List<Int>{
            val out=mutableListOf<Int>();var i=0
            while(i<s.length){
                val c=s[i++]
                out+=if(c.isHighSurrogate() && i<s.length && s[i].isLowSurrogate())
                    0x10000+((c.code-0xd800) shl 10)+(s[i++].code-0xdc00) else c.code
            }
            return out
        }
        val x=points(a);val y=points(b)
        val d=Array(x.size+1){IntArray(y.size+1)}
        for(i in 0..x.size)d[i][0]=i
        for(j in 0..y.size)d[0][j]=j
        for(i in 1..x.size)for(j in 1..y.size){
            d[i][j]=minOf(d[i-1][j]+1,d[i][j-1]+1,d[i-1][j-1]+if(x[i-1]==y[j-1])0 else 1)
            if(i>1 && j>1 && x[i-1]==y[j-2] && x[i-2]==y[j-1])d[i][j]=minOf(d[i][j],d[i-2][j-2]+1)
        }
        return d[x.size][y.size]
    }
    fun rank(word:String,candidates:List<SpellingCandidate>):List<SpellingCandidate> =
        rank(word,candidates,{it.lowercase()},{it.lowercase()})
    fun rank(word:String,candidates:List<SpellingCandidate>,normalize:(String)->String,accentKey:(String)->String):List<SpellingCandidate>{
        val normalized=normalize(word)
        val accent=accentKey(word)
        fun shape(value:String):Int{
            val letters=value.filter{it.isLetter()}
            return when{
                letters.isEmpty()->0
                letters.all{it.isLowerCase()}->1
                letters.all{it.isUpperCase()}->2
                letters.first().isUpperCase() && letters.drop(1).all{it.isLowerCase()}->3
                else->0
            }
        }
        return candidates.groupBy{normalize(it.word)}.values.map{group->
            group.sortedWith(compareByDescending<SpellingCandidate>{shape(it.word)==shape(word)}
                .thenByDescending{it.frequency}.thenBy{it.word}).first()
        }
            .filter{it.word.length<=80 && normalize(it.word).length<=80 && normalize(it.word)!=normalized}
            .map{it to distance(normalized,normalize(it.word))}
            .filter{it.second<=if(normalized.length<5)1 else 2}
            .sortedWith(compareBy<Pair<SpellingCandidate,Int>>{it.second}
                .thenBy{accentKey(it.first.word)!=accent}
                .thenByDescending{it.first.frequency}
                .thenBy{kotlin.math.abs(normalize(it.first.word).length-normalized.length)}
                .thenBy{it.first.word})
            .take(8).map{it.first}
    }
}
