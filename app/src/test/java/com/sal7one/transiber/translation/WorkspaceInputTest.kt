package com.sal7one.transiber.translation

import com.sal7one.hearth.core.workspace.WorkspaceInput
import org.junit.Assert.*
import org.junit.Test

class WorkspaceInputTest {
    @Test fun editingEitherPanelOwnsTheNextRequest() {
        val first=WorkspaceInput().edit(0,"hello")
        val second=first.edit(1,"bonjour")
        assertEquals("bonjour",second.value(1,"hello"))
        assertEquals("hello",second.value(0,"hello"))
        assertEquals(1,second.activeSide)
        assertTrue(second.revision>first.revision)
    }
    @Test fun swappingWithoutAnOutputPreservesOriginal() {
        val input=WorkspaceInput().edit(0,"not yet translated")
        val swapped=input.swapPanels()
        assertEquals(0,swapped.activeSide)
        assertEquals(input.text,swapped.text)
        assertEquals(input.text,swapped.swapPanels().text)
    }
    @Test fun swapKeepsEitherEditedPanelAndInvalidatesOldResults() {
        for(side in 0..1){
            val input=WorkspaceInput().edit(side,"原始內容")
            val swapped=input.swapPanels()
            assertEquals(side,swapped.activeSide)
            assertEquals("原始內容",swapped.value(side,""))
            assertEquals("",swapped.value(1-side,""))
            assertTrue(swapped.revision>input.revision)
        }
    }
    @Test fun languageBrowserKeepsFavoritesFirstThenPopulationAndEveryOtherLanguage() {
        val order=com.sal7one.hearth.core.registry.LanguageBrowseOrder
        val languages=listOf("fr","yue","en","zh","ar","eo","ja","hi","auto","af","es")
        val sorted=order.sorted(languages,setOf("ja","eo"),{it},{it})
        assertEquals(listOf("auto","ja","eo","en","zh","hi","es","ar","fr","yue","af"),sorted)
        assertEquals(languages.toSet(),sorted.toSet())
        assertEquals(listOf("en","zh-TW","hi","es"),order.sorted(listOf("hi","es","zh-TW","en"),emptySet(),{it},{it}))
    }
    @Test fun clearingAndInputLimitAreConsistent() {
        assertEquals(3000,WorkspaceInput().edit(1,"x".repeat(3001)).text.length)
        assertEquals("",WorkspaceInput().edit(0,"hello").edit(1,"").text)
    }
}
