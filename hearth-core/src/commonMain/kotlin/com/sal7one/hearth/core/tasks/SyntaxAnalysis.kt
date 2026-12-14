package com.sal7one.hearth.core.tasks

/** A dependency parse is model output, distinct from dictionary evidence or generated prose. */
data class SyntaxTextRange(val start:Int,val end:Int){init{require(start>=0 && end>start)}}
data class SyntaxSurfaceToken(val form:String,val wordIds:List<Int>,val range:SyntaxTextRange?=null)
data class SyntaxWord(val id:Int,val form:String,val lemma:String,val upos:String,val xpos:String,
    val features:Map<String,String>,val head:Int,val relation:String,val range:SyntaxTextRange?=null)
data class SyntaxSentence(val text:String?,val words:List<SyntaxWord>,
    val surfaceTokens:List<SyntaxSurfaceToken> = emptyList(),val range:SyntaxTextRange?=null)
/** A range always identifies one surface occurrence within the analyzed text. */
data class SyntaxLemmaCorrection(val modelLemma:String,val lemma:String,val evidence:LexiconSource)
data class SyntaxAnalysis(val sentences:List<SyntaxSentence>,val source:LexiconSource,
    val corrections:Map<SyntaxTextRange,SyntaxLemmaCorrection>){
    constructor(sentences:List<SyntaxSentence>,source:LexiconSource):this(sentences,source,emptyMap())
}

object ConlluReader {
    fun parse(output:String,source:LexiconSource):SyntaxAnalysis{
        require(output.length<=128_000){"Dependency result exceeds size limit"}
        val sentences=mutableListOf<SyntaxSentence>()
        var words=mutableListOf<SyntaxWord>()
        var text:String?=null
        val wrappers=mutableListOf<SyntaxSurfaceToken>()
        var count=0
        fun finish(){
            if(words.isEmpty()){require(wrappers.isEmpty());text=null;return}
            val ids=words.map{it.id}.toSet()
            require(words.map{it.id}==(1..words.size).toList()){"Invalid dependency word IDs"}
            require(words.count{it.head==0}==1){"Dependency sentence must contain one root"}
            for(w in words)require(w.head==0 || w.head in ids && w.head!=w.id){"Invalid dependency head"}
            for(w in words){
                val seen=mutableSetOf(w.id)
                var head=w.head
                while(head!=0){require(seen.add(head)){"Dependency cycle"};head=words[head-1].head}
            }
            val wrapped=wrappers.flatMap{it.wordIds}
            require(wrapped.distinct().size==wrapped.size && wrapped.all{it in ids}){"Invalid multiword token span"}
            val tokens=mutableListOf<SyntaxSurfaceToken>()
            for(word in words){
                val wrapper=wrappers.firstOrNull{word.id in it.wordIds}
                if(wrapper==null)tokens+=SyntaxSurfaceToken(word.form,listOf(word.id))
                else if(word.id==wrapper.wordIds.first())tokens+=wrapper
            }
            sentences+=SyntaxSentence(text,words.toList(),tokens)
            words=mutableListOf();wrappers.clear();text=null
        }
        for(line in output.lineSequence()){
            if(line.isBlank()){finish();continue}
            if(line.startsWith("# text = ")){text=line.removePrefix("# text = ");continue}
            if(line.startsWith("#"))continue
            val cols=line.split('\t')
            require(cols.size==10){"Invalid CoNLL-U row"}
            // Surface wrappers represent several syntactic words; retain the literal token.
            if(cols[0].matches(Regex("[1-9][0-9]*-[1-9][0-9]*"))){
                val (first,last)=cols[0].split('-').map(String::toInt)
                require(first==words.size+1 && last>first && last<=500 && cols[1].isNotBlank()){"Invalid multiword token"}
                wrappers+=SyntaxSurfaceToken(cols[1],(first..last).toList());continue
            }
            if(cols[0].matches(Regex("""[1-9][0-9]*\.[1-9][0-9]*""")))continue
            val id=cols[0].toIntOrNull()?:error("Invalid CoNLL-U ID")
            val head=cols[6].toIntOrNull()?:error("Missing basic dependency head")
            require(id>0 && head>=0 && cols[1].isNotBlank() && cols[3]!="_" && cols[7]!="_")
            val features=if(cols[5]=="_")emptyMap()else cols[5].split('|').associate{
                val pair=it.split('=',limit=2);require(pair.size==2 && pair.all(String::isNotBlank));pair[0] to pair[1]
            }
            require(++count<=500){"Dependency result exceeds 500 words"}
            words+=SyntaxWord(id,cols[1],cols[2].takeUnless{it=="_"}.orEmpty(),cols[3],cols[4].takeUnless{it=="_"}.orEmpty(),features,head,cols[7])
        }
        finish()
        check(sentences.isNotEmpty()){"No dependency sentences returned"}
        return SyntaxAnalysis(sentences,source)
    }
}

