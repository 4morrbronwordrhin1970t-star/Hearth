package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.registry.LanguageResourceCatalog
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.dictionary.DictionaryTask
import com.sal7one.hearth.core.tasks.morphology.MorphologyTask
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path

/** Regression using the immutable, actually published Simple English dictionary. */
fun main(args:Array<String>)=runBlocking{
    val pack=LanguageResourceCatalog.packs.single{it.filename=="en-simple-20261102.sqlite.gz"}
    val card=DesktopLanguageResourceFormats.cards().single{it.id==pack.id}
    val root=Files.createTempDirectory(Path.of(args[1]),"legacy-paradigm-")
    try{
        val library=DesktopModelLibrary(root,listOf(card))
        val selection=library.importLanguageArchive(pack.id,Path.of(args[0]))
        checkNotNull(library.openLanguageResources("en",listOf(selection))).use{reader->
            val singular=DictionaryTask.direct("en","house",reader)
            val plural=DictionaryTask.direct("en","houses",reader)
            println("house: "+singular.map{Triple(it.entry.word,it.match,it.entry.pronunciations)})
            println("houses: "+plural.map{Triple(it.entry.word,it.match,it.entry.pronunciations)})
            check(singular.none{it.entry.word.equals("houses",true)}){"Reverse plural index incorrectly identifies houses as a lemma of house"}
            check(singular.any{it.entry.pronunciations.any{p->p.contains("/haʊs/")}})
            check(plural.any{it.entry.word=="houses" && it.match==LexicalMatch.EXACT && it.entry.pronunciations.any{p->p.contains("/haʊzɪz/")}})
            check(plural.any{it.entry.word=="house" && it.pronunciationFor("houses").headwordOnly})
            val forms=MorphologyTask.paradigm("en","house",reader)
            check(forms.forms.any{it.surface=="houses" && it.lemma=="house"})
            val reverse=MorphologyTask.paradigm("en","houses",reader)
            check(reverse.forms.none{it.surface=="house" && it.lemma=="houses"})
            val verb=DictionaryTask.direct("en","housed",reader)
            check(verb.any{it.entry.word=="house" && it.entry.pos=="verb"})
            println("PASS actual legacy data: direct forms, correct base, IPA ownership, paradigm direction, legitimate verb inflection")
        }
    }finally{root.toFile().deleteRecursively()}
}
