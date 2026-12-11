package com.sal7one.transiber.translation

import com.sal7one.hearth.core.routing.TranslationLanguagePlan
import com.sal7one.hearth.core.workspace.WorkspaceDirection

import org.junit.Assert.*
import org.junit.Test
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import com.sal7one.hearth.core.TextChunks

class WorkspaceDirectionTest {
    @Test fun lastEditedPanelSelectsDirectionWithoutChangingLanguages(){
        val forward=WorkspaceDirection("zh","en",0)
        val reverse=forward.copy(activeSide=1)
        assertEquals("zh",forward.source);assertEquals("en",forward.target)
        assertEquals("en",reverse.source);assertEquals("zh",reverse.target)
        assertEquals(forward.language(0),reverse.language(0))
        assertEquals(forward.language(1),reverse.language(1))
        assertEquals(forward.directions,reverse.directions)
    }
    @Test fun prepareBothDirectionsForDirectionalModels(){
        val a=Routes.Model("forward",setOf("zh"),setOf("en"))
        val b=Routes.Model("backward",setOf("en"),setOf("zh"))
        val plan=TranslationLanguagePlan(listOf(a,b),listOf(a))
        val pair=WorkspaceDirection("zh","en",0)
        assertTrue(plan.canTranslate(pair.source,pair.target))
        assertEquals(listOf("backward"),pair.directions.flatMap{plan.missing(it.first,it.second)}.distinct())
    }
    @Test fun multilingualModelNeededOnlyOnce(){
        val a=Routes.Model("shared",setOf("zh","en"),setOf("zh","en"))
        val plan=TranslationLanguagePlan(listOf(a),emptyList())
        assertEquals(listOf("shared"),WorkspaceDirection("zh","en",1).directions.flatMap{plan.missing(it.first,it.second)}.distinct())
    }
    @Test fun longWorkspaceInputIsBoundedWithoutLosingUnicode(){
        val input="你好。Hello 😀 ".repeat(220).trim()
        assertTrue(input.length>2000)
        val chunks=TextChunks.split(input)
        assertTrue(chunks.all{it.length<=320 && !it.last().isHighSurrogate()})
        assertEquals(input,chunks.joinToString(""))
    }
}
