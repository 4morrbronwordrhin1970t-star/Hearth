import com.sal7one.common_jni.syntax.DesktopUdpipe
import com.sal7one.hearth.core.registry.SyntaxResourceCatalog
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.syntax.*
import kotlinx.coroutines.runBlocking
import java.nio.file.Path

fun main(args:Array<String>)=runBlocking{
    System.setProperty("hearth.native.dir",args[1])
    check(DesktopUdpipe.available)
    val texts=mapOf(
        "en" to "The children are running. I can't stop.",
        "zh" to "我們正在學習中文。",
        "es" to "Los niños están corriendo.",
        "fr" to "Les chevaux courent. Il va au marché.",
        "it" to "I bambini stanno correndo.",
        "pt" to "As crianças correm.",
        "de" to "Die Kinder laufen.",
        "ro" to "Copiii aleargă.",
        "ca" to "Els nens corren.",
        "la" to "Amamus linguam Latinam."
    )
    for(pack in SyntaxResourceCatalog.packs){
        val text=texts.getValue(pack.language)
        val input=LanguageContent("syntax-"+pack.language,text,pack.language,ContentOrigin.TYPED)
        val path=Path.of(args[0]).resolve(pack.filename)
        val result=SyntaxTask.execute(input,SyntaxPort{DesktopUdpipe.analyze(pack,path,it)})
        check(result.sentences.isNotEmpty())
        for(sentence in result.sentences){
            check(sentence.words.count{it.head==0}==1)
            check(sentence.surfaceTokens.flatMap{it.wordIds}==sentence.words.map{it.id})
            check(sentence.surfaceTokens.all{token->token.range?.let{text.substring(it.start,it.end)==token.form}==true}){"Unaligned: "+pack.language+" "+sentence}
        }
        println("PASS "+pack.language+" "+result.sentences.sumOf{it.words.size}+" words, "+result.sentences.sumOf{it.surfaceTokens.size}+" exact surface ranges; roots "+result.sentences.map{it.words.single{w->w.head==0}.lemma})
    }
    println("10 actual UDPipe models: source alignment / dependency validation PASS")
}
