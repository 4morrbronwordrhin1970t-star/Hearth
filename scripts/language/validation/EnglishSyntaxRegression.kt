import com.sal7one.common_jni.syntax.DesktopUdpipe
import com.sal7one.hearth.core.registry.SyntaxResourceCatalog
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.syntax.*
import kotlinx.coroutines.runBlocking
import java.nio.file.Path

fun main(args:Array<String>)=runBlocking{
    System.setProperty("hearth.native.dir",args[1])
    val pack=SyntaxResourceCatalog.packs.single{it.language=="en"}
    val path=Path.of(args[0]).resolve(pack.filename)
    val examples=listOf("The houses are near the other houses.","We live in houses.","I like the houses.",
        "His houses are huge.","The company houses five families.","The horses are near the other horses.",
        "The cases are near the other cases.","The analyses are near the other analyses.",
        "The children live in these houses.","The bases of these analyses are different.",
        "They saw the saw.","The axes split the wood.","The houses are new. We visited those houses.")
    for((index,text) in examples.withIndex()){
        val input=LanguageContent("sample-"+index,text,"en",ContentOrigin.TYPED)
        val analysis=DesktopUdpipe.analyze(pack,path,input)
        val result=SyntaxTask.execute(input,SyntaxPort{analysis})
        val words=result.sentences.flatMap{it.words}
        for(w in words){
            if(w.form=="houses")check(w.lemma=="house")
            if(w.form=="analyses" && w.upos=="NOUN")check(w.lemma=="analysis")
        }
        if(text=="They saw the saw.")check(words.filter{it.form=="saw"}.map{it.lemma}==listOf("see","saw"))
        val aligned=SyntaxAlignment.attach(text,analysis)
        check(aligned.sentences.flatMap{it.words}.zip(words).all{(raw,word)->
            raw==word || (raw.copy(lemma=word.lemma)==word && result.corrections[word.range]?.modelLemma==raw.lemma)
        })
        val rawWords=aligned.sentences.flatMap{it.words}
        check(rawWords.size==words.size && result.source==analysis.source)
        val changes=rawWords.zip(words).filter{it.first!=it.second}
        check(changes.size==result.corrections.size)
        check(changes.all{(raw,w)->raw.form in setOf("houses","analyses") && raw.upos=="NOUN" &&
            raw.xpos=="NNS" && raw.features["Number"]=="Plur" && result.corrections[w.range]?.lemma==w.lemma})
        if(index==0){
            check(changes.single().first.lemma=="housis")
            val wrong=analysis.copy(source=analysis.source.copy(revision="other"))
            check(SyntaxTask.execute(input,SyntaxPort{wrong})==SyntaxAlignment.attach(text,wrong))
            val noun=analysis.sentences.single().words.single{it.lemma=="housis"}
            for(other in listOf(noun.copy(upos="VERB"),noun.copy(xpos="NN"),noun.copy(features=emptyMap()),noun.copy(lemma="other"))){
                val variant=analysis.copy(sentences=analysis.sentences.map{sentence->
                    sentence.copy(words=sentence.words.map{if(it==noun)other else it})})
                check(SyntaxTask.execute(input,SyntaxPort{variant})==SyntaxAlignment.attach(text,variant))
            }
        }
        println("RESOLVED "+words.map{it.lemma})
        println(text+" "+analysis.sentences.flatMap{it.words}.filter{it.upos in listOf("NOUN","VERB","PROPN")}.map{it.form+"/"+it.lemma+"/"+it.upos+"/"+it.xpos+"/"+it.features})
    }
}
