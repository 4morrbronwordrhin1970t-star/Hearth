package com.sal7one.hearth.core.workspace

import com.sal7one.hearth.core.tasks.LanguageContent
import com.sal7one.hearth.core.tasks.DocumentTranslationOptions

/** Immutable semantic execution choices; never store a credential or platform handle here. */
data class WorkspaceOperationOptions(val document:DocumentTranslationOptions=DocumentTranslationOptions(),
    val providerId:String?=null,val modelId:String?=null,val inflectionLemma:String?=null,val inflectionPage:Int=0){
    init{require(inflectionPage==0 || inflectionPage>0 && inflectionLemma!=null);require(inflectionLemma==null || inflectionLemma.isNotBlank() && inflectionLemma.length<=160)}
    fun frozen()=copy(document=document.copy(terminology=document.terminology.toMap()))
}

/** Null range means full document; a non-null range identifies the exact original occurrence. */
data class WorkspaceOperationKey(val contentVersion:Long,val range:WorkspacePassage?,val kind:WorkspaceTaskKind,val options:WorkspaceOperationOptions=WorkspaceOperationOptions()) {
    init { require(contentVersion>=0) }
}

internal fun WorkspaceSubject.scoped(range:WorkspacePassage?):WorkspaceSubject =
    if(range==null)this else copy(original=original.copy(
        text=range.text(original.text),startMs=null,endMs=null,region=null))
