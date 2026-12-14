package com.sal7one.hearth.core.tasks

/** Shared lexical normalization, independent of any resource reader or UI. */
object TextNormalization {
    fun unmarkedLatin(value:String)=buildString{
        for(c in value)append(when(c){
            'ā'->'a';'ē'->'e';'ī'->'i';'ō'->'o';'ū'->'u';'ȳ'->'y';
            'Ā'->'A';'Ē'->'E';'Ī'->'I';'Ō'->'O';'Ū'->'U';'Ȳ'->'Y';'\u0304'->continue
            else->c
        })
    }
    fun variants(language:String,word:String)=if(language=="la")listOf(word,unmarkedLatin(word)).distinct()else listOf(word)
    fun sameLemma(language:String,a:String,b:String)=variants(language,a).any{x->variants(language,b).any{x.equals(it,true)}}
}
