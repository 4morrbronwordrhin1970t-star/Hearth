import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.runBlocking

fun main()=runBlocking {
    check(LanguageInputPolicy.distance("recieve","receive")==1)
    check(LanguageInputPolicy.rank("recieve",listOf(SpellingCandidate("receipt"),SpellingCandidate("receive"))).first().word=="receive")
    check(LanguageInputPolicy.classify("avocat")==LanguageInputKind.WORD)
    check(LanguageInputPolicy.classify("kick the bucket")==LanguageInputKind.PHRASE)
    check(LanguageInputPolicy.classify("Bonjour !")==LanguageInputKind.SENTENCE)
    val input=LanguageContent("1","recieve","en",ContentOrigin.TYPED)
    val reader=object:LexiconReader {
        override suspend fun lookup(language:String,word:String)=emptyList<LexicalHit>()
        override suspend fun candidates(language:String,word:String)=listOf(SpellingCandidate("receive"))
        override fun close(){}
    }
    val stages=mutableListOf<LanguageLookup>()
    val result=LanguageUnderstandingTask.execute(input,"zh",reader,
        translate={c,t->c.translated("接收",t)},explain={error("offline")},observe={stages.add(it)})
    check(result.original==input && result.suggestions.single().word=="receive")
    check(result.translation?.text=="接收" && result.issues.containsKey("understanding"))
    check(stages.size==3 && stages.first().translation==null)
    for(sample in listOf("  Hello.  World!\r\n\r\n  第二段\t ","😃 emoji 😃", "中文".repeat(800),"a", "  \n", "one two three four five six seven", "a😃b😃c")) {
        val spans=DocumentTranslation.plan(sample,12,24)
        check(spans.joinToString(""){it.text}==sample) { "Source formatting lost" }
        check(spans.filter{it.translate}.all{it.text.encodeToByteArray().size<=24 && it.text.length<=12})
    }
    val ctx=mutableListOf<TranslationContext>()
    val document=LanguageContent("doc","  Hello.\r\nWorld!  ","en",ContentOrigin.TYPED)
    val translated=DocumentTranslation.translate(document,"zh"){part,hints->ctx.add(hints);if(part=="Hello.")"你好。" else "世界！"}
    check(translated.text=="  你好。\r\n世界！  ")
    check(ctx.size==2 && ctx[1].previousSource=="Hello." && ctx[1].previousTranslation=="你好。")
    val evidence=LexiconSource("fixture","1","fixture","zh")
    val fixture=object:LexiconReader{
        override suspend fun lookup(language:String,word:String):List<LexicalHit>{
            if(word !in listOf("中文","詞典","cheval","chevaux"))return emptyList()
            val senses=if(word=="chevaux")listOf(LexicalSense(listOf("horses"),formOf=listOf("cheval")))else listOf(LexicalSense(listOf(word)))
            return listOf(LexicalHit(LexicalEntry(word,word,language,"noun","{}",evidence,senses),LexicalMatch.EXACT,word))
        }
        override suspend fun candidates(language:String,word:String)=emptyList<SpellingCandidate>()
        override fun close(){}
    }
    val sentence="中文詞典！"
    val tokens=LexicalTextAnalysis.analyze("zh",sentence,fixture)
    check(tokens.map{it.text}==listOf("中文","詞典"))
    check(tokens.all{sentence.substring(it.start,it.end)==it.text})
    check(LexicalTextAnalysis.sameLemma("la","amō","amo"))
    val french=LanguageUnderstandingTask.execute(LanguageContent("fr","chevaux","fr",ContentOrigin.TYPED),"zh",fixture)
    check(french.hits.any{it.entry.word=="cheval" && it.match==LexicalMatch.INFLECTED})
    check(LanguageInputPolicy.rank("catt",listOf(SpellingCandidate("cats",1),SpellingCandidate("cat",0),SpellingCandidate("cat",10))).first().frequency==10L)
    val options=DocumentTranslationOptions.parse(TranslationStyle.FORMAL,"horse=馬")
    check(options.customized && options.terminology["horse"]=="馬")
    check(runCatching{DocumentTranslationOptions.parse(TranslationStyle.DEFAULT,"bad entry")}.isFailure)
    val hints=mutableListOf<TranslationContext>()
    DocumentTranslation.translate(LanguageContent("terms","horse.\nhello.","en",ContentOrigin.TYPED),"zh",style=options.style,terminology=options.terminology){_,c->hints.add(c);"譯文"}
    check(hints[0].terminology["horse"]=="馬" && hints[1].terminology.isEmpty() && hints.all{it.style==TranslationStyle.FORMAL})
    val retryProgress=mutableListOf<Pair<Int,Int>>()
    val retryContext=mutableListOf<TranslationContext>()
    val retried=DocumentTranslation.translate(
        LanguageContent("retry","  one two three four\r\nlast  ","en",ContentOrigin.TYPED),"zh",
        progress={done,total->retryProgress.add(done to total)}
    ){part,context->
        if(part.length>6)throw DocumentTokenBudgetExceeded("fixture tokenizer budget")
        retryContext.add(context)
        part.uppercase()
    }
    check(retried.text=="  ONE TWO THREE FOUR\r\nLAST  ")
    check(retryContext.drop(1).all{it.previousSource.isNotBlank() && it.previousTranslation.isNotBlank()})
    check(retryProgress.last().first==retryProgress.last().second && retryProgress.last().second>2)
    var attempts=0
    val fatal=runCatching{DocumentTranslation.translate(document,"zh"){_,_->attempts++;error("engine unavailable")}}
    check(fatal.isFailure && attempts==1)
    println("Tokenizer budget retry, context continuity, and fatal-error propagation passed")
    println("Lexical segmentation, inflected entries, Latin variants, ranking and glossary checks passed")
    println("Document translation formatting, budgets and context checks passed")
    println("Language understanding contract checks passed")
}

