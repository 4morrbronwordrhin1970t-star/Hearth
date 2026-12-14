package com.sal7one.transiber.translation

import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.*
import com.sal7one.hearth.core.OfflineTranslationRoutes
import com.sal7one.hearth.core.tasks.*
import com.sal7one.transiber.platform.android.tasks.translation.InstalledOfflineTranslator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DocumentRouteAcceptanceTest {
    private val pair=TranslationDirection("en","zh")
    private val model=OfflineTranslationRoutes.Model("fixture",setOf("en"),setOf("zh"))
    private fun owner(failAt:Int?=null,parts:MutableList<String>):TranslationTaskOwner =
        TranslationTaskOwner({
            val graph=InstalledOfflineTranslator(listOf(model),documentMode=true){
                object:CancellableTextTranslator{
                    override val id=model.id
                    override val directions=setOf(pair)
                    override suspend fun translate(text:String,direction:TranslationDirection):String{
                        parts+=text
                        if(parts.size==failAt)error("fixture inference failure")
                        return text.uppercase()
                    }
                    override fun cancel()=Unit
                    override fun close()=Unit
                }
            }
            TranslationTaskSession(graph,graphOwnsChunks=true,documentMode=true)
        })
    @Test fun documentProgressReachesRealGraphOwnerAndPreservesWhitespace()=runBlocking{
        val parts=mutableListOf<String>()
        val progress=mutableListOf<Pair<Int,Int>>()
        val owner=owner(parts=parts)
        try{
            val text="  First paragraph.\r\n\r\nSecond paragraph.  "
            val input=LanguageContent("document",text,"en",ContentOrigin.TYPED)
            val out=owner.translateContent(input,"zh",progress={a,b->progress+=a to b})
            assertEquals(input.translated(text.uppercase(),"zh"),out)
            assertEquals(listOf("First paragraph.","Second paragraph."),parts)
            assertEquals(listOf(0 to 2,1 to 2,2 to 2),progress)
        }finally{owner.release()}
    }
    @Test fun laterFailedPartPreservesPositionAndNeverReturnsPartialSuccess()=runBlocking{
        val parts=mutableListOf<String>()
        val progress=mutableListOf<Pair<Int,Int>>()
        val owner=owner(2,parts)
        try{
            val input=LanguageContent("document","First.\nSecond.\nThird.","en",ContentOrigin.TYPED)
            val failure=runCatching{owner.translateContent(input,"zh",progress={a,b->progress+=a to b})}.exceptionOrNull()
            assertNotNull(failure)
            assertTrue(failure!!.message!!.contains("Document part 2/3: fixture inference failure"))
            assertEquals(listOf("First.","Second."),parts)
            assertEquals(listOf(0 to 3,1 to 3),progress)
        }finally{owner.release()}
    }
}
