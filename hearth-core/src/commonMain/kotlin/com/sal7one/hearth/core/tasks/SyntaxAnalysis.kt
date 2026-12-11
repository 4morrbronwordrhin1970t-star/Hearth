package com.sal7one.hearth.core.tasks

/** A dependency parse is model output, distinct from dictionary evidence or generated prose. */
data class SyntaxWord(val id:Int,val form:String,val lemma:String,val upos:String,val xpos:String,
    val features:Map<String,String>,val head:Int,val relation:String)
data class SyntaxSentence(val text:String?,val words:List<SyntaxWord>)
data class SyntaxAnalysis(val sentences:List<SyntaxSentence>,val source:LexiconSource)

object ConlluReader {
    fun parse(output:String,source:LexiconSource):SyntaxAnalysis{
        require(output.length<=128_000){"Dependency result exceeds size limit"}
        val sentences=mutableListOf<SyntaxSentence>()
        var words=mutableListOf<SyntaxWord>()
        var text:String?=null
        var count=0
        fun finish(){
            if(words.isEmpty()){text=null;return}
            val ids=words.map{it.id}.toSet()
            require(words.map{it.id}==(1..words.size).toList()){"Invalid dependency word IDs"}
            require(words.count{it.head==0}==1){"Dependency sentence must contain one root"}
            for(w in words)require(w.head==0 || w.head in ids && w.head!=w.id){"Invalid dependency head"}
            for(w in words){
                val seen=mutableSetOf(w.id)
                var head=w.head
                while(head!=0){require(seen.add(head)){"Dependency cycle"};head=words[head-1].head}
            }
            sentences+=SyntaxSentence(text,words.toList())
            words=mutableListOf();text=null
        }
        for(line in output.lineSequence()){
            if(line.isBlank()){finish();continue}
            if(line.startsWith("# text = ")){text=line.removePrefix("# text = ");continue}
            if(line.startsWith("#"))continue
            val cols=line.split('\t')
            require(cols.size==10){"Invalid CoNLL-U row"}
            // Multiword wrappers and enhanced-only empty nodes are not dependency words.
            if(cols[0].matches(Regex("[1-9][0-9]*-[1-9][0-9]*|[1-9][0-9]*\\.[1-9][0-9]*")))continue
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

