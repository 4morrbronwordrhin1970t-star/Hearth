package com.sal7one.hearth.core.tasks.syntax

import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.registry.LanguageResourceCatalog
import com.sal7one.hearth.core.registry.SyntaxResourceCatalog

fun interface SyntaxPort {
    suspend fun analyze(input:LanguageContent):SyntaxAnalysis?
}

object SyntaxTask {
    suspend fun execute(input:LanguageContent,port:SyntaxPort):SyntaxAnalysis {
        require(input.final && input.text.isNotBlank())
        val parsed=SyntaxAlignment.attach(input.text,checkNotNull(port.analyze(input)){"Syntax adapter returned no result"})
        return resolveLemmas(input,parsed)
    }

    /** Model-specific, source-backed disambiguation. No other capability is opened. */
    private fun resolveLemmas(input:LanguageContent,parsed:SyntaxAnalysis):SyntaxAnalysis {
        if(input.language!="en" || parsed.corrections.isNotEmpty())return parsed
        val model=SyntaxResourceCatalog.find(EwtPluralEvidence.modelId)?:return parsed
        if(model.url!=parsed.source.source || model.revision!=parsed.source.revision)return parsed
        val forms=LanguageResourceCatalog.find(EwtPluralEvidence.formsId)?:return parsed
        if(LanguageResourceCatalog.find(EwtPluralEvidence.wordsId)==null)return parsed
        val evidence=LexiconSource(forms.source,forms.revision,forms.license,forms.glossLanguage)
        val changes=mutableMapOf<SyntaxTextRange,SyntaxLemmaCorrection>()
        val sentences=parsed.sentences.map{sentence->
            sentence.copy(words=sentence.words.map wordLoop@{word->
                val range=word.range?:return@wordLoop word
                if(word.upos!="NOUN" || word.xpos!="NNS" || word.features["Number"]!="Plur")return@wordLoop word
                val (alternative,lemma)=EwtPluralEvidence.substitutions[word.form.lowercase()]?:return@wordLoop word
                if(word.lemma!=alternative)return@wordLoop word
                changes[range]=SyntaxLemmaCorrection(word.lemma,lemma,evidence)
                word.copy(lemma=lemma)
            })
        }
        return if(changes.isEmpty())parsed else parsed.copy(sentences=sentences,corrections=changes.toMap())
    }
}
