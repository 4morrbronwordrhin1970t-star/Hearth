package com.sal7one.hearth.core.workspace

/** The two panel languages are stable; the last edited/captured panel determines the request. */
data class WorkspaceDirection(val first:String,val second:String,val activeSide:Int) {
    init { require(activeSide in 0..1) }
    fun language(side:Int):String=when(side){0->first;1->second;else->error("Invalid panel")}
    val source get()=language(activeSide)
    val target get()=language(1-activeSide)
    val directions get()=listOf(first to second,second to first).distinct()
}


/** Workspace preferences are keyed by capability and language, not by panel position. */
fun workspaceModelKey(capability:String,language:String,other:String=""):String =
    "workspace-model-$capability-$language"+if(capability=="TRANSLATION")"-$other"else ""
