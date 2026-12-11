import com.sal7one.hearth.core.tasks.*
import com.sal7one.common_jni.translation.UnderstandingModelCatalog
import com.sal7one.common_jni.translation.TranslationCatalog
import java.io.File
import kotlinx.coroutines.runBlocking

fun main(args:Array<String>)=runBlocking{
    val root=File(args.single())
    val source=LexiconSource("UDPipe pinned sample","2.5","CC BY-NC-SA 4.0","und")
    val expected=mapOf("en" to ("running" to "run"),"zh" to ("學習" to "學習"),
        "es" to ("corriendo" to "correr"),"fr" to ("chevaux" to "cheval"),
        "it" to ("correndo" to "correre"),"pt" to ("crianças" to "criança"),
        "de" to ("Kinder" to "Kind"),"ro" to ("Copiii" to "copil"),
        "ca" to ("corren" to "córrer"),"la" to ("Amamus" to "amo"))
    for((language,word) in expected){
        val parsed=ConlluReader.parse(File(root,"$language-sample.conllu").readText(),source)
        check(parsed.sentences.flatMap{it.words}.any{it.form==word.first && it.lemma==word.second}){language}
        check(parsed.sentences.all{it.words.count{w->w.head==0}==1})
        println("$language actual model output validated")
    }
    val malformed=listOf(
        "1\tx\tx\tNOUN\t_\t_\t2\tobj\t_\t_",
        "1\tx\tx\tNOUN\t_\t_\t0\troot\t_\t_\n2\ty\ty\tNOUN\t_\t_\t3\tobj\t_\t_\n3\tz\tz\tNOUN\t_\t_\t2\tobj\t_\t_",
        "1\tx\tx\tNOUN\t_\t_\t0\troot\t_\t_\n2\ty\ty\tNOUN\t_\t_\t0\troot\t_\t_"
    )
    for(row in malformed)check(runCatching{ConlluReader.parse(row,source)}.isFailure)
    val input=LanguageContent("syntax","The children are running.","en",ContentOrigin.TYPED)
    val result=LanguageUnderstandingTask.execute(input,"zh",analyzeSyntax={error("parser failed")},translate={c,t->c.translated("孩子們正在跑步。",t)})
    check(result.issues["syntax"]=="parser failed" && result.translation?.text=="孩子們正在跑步。")
    val parse=ConlluReader.parse(File(root,"en-sample.conllu").readText(),source)
    val prompt=UnderstandingPrompt.create(LanguageLookup(input,LanguageInputKind.SENTENCE,syntax=parse),"zh")
    check("running/run/VERB/root" in prompt)
    val q=UnderstandingModelCatalog.qwen
    check(q.promptMode==4 && q.directions.isEmpty() && q.id !in TranslationCatalog.models.map{it.id})
    check(q.bytes==2497280256L && q.license=="Apache-2.0")
    println("CoNLL-U validation, independent stages, syntax evidence, and separate Qwen capability passed")
}
