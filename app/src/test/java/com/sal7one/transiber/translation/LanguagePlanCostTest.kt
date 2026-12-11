package com.sal7one.transiber.translation

import com.sal7one.hearth.core.routing.TranslationLanguagePlan

import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import org.junit.Assert.*
import org.junit.Test

class LanguagePlanCostTest {
    private fun edge(id:String,from:String,to:String)=Routes.Model(id,setOf(from),setOf(to))
    @Test fun reusedModelCostsOneTransfer() {
        val multi=Routes.Model("multi",setOf("en","x"),setOf("x","fr"),
            setOf(Routes.Direction("en","x"),Routes.Direction("x","fr")))
        val plan=TranslationLanguagePlan(listOf(multi,edge("direct","en","fr")),emptyList()) { if(it=="multi")10L else 15L }
        assertEquals(listOf("multi"),plan.missing("en","fr"))
    }
    @Test fun differentPurchasedSetsAtSameLanguageRemainSearchable() {
        val multi=Routes.Model("multi",setOf("en","x"),setOf("x","fr"),
            setOf(Routes.Direction("en","x"),Routes.Direction("x","fr")))
        val plan=TranslationLanguagePlan(listOf(edge("cheap","en","x"),multi),emptyList()) { if(it=="cheap")4L else 10L }
        assertEquals(listOf("multi"),plan.missing("en","fr"))
    }
    @Test fun alreadyInstalledLegDoesNotRequireDownload() {
        val first=edge("installed","en","x")
        val second=edge("missing","x","fr")
        val plan=TranslationLanguagePlan(listOf(first,second),listOf(first)){10L}
        assertEquals(listOf("missing"),plan.missing("en","fr"))
        assertEquals(emptyList<String>(),plan.missing("en","x"))
        assertFalse(plan.canDownload("fr","en"))
    }
    @Test fun zeroCostCycleTerminates() {
        val forward=edge("f","en","x")
        val back=edge("b","x","en")
        val plan=TranslationLanguagePlan(listOf(forward,back,edge("missing","x","fr")),listOf(forward,back)){1L}
        assertEquals(listOf("missing"),plan.missing("en","fr"))
    }
    @Test fun oneMultilingualModelCanSatisfySeveralSelectedLanguages() {
        val model=Routes.Model("multi",setOf("en"),setOf("ja","fr","de"))
        val plan=TranslationLanguagePlan(listOf(model),emptyList()){10L}
        assertEquals(setOf("multi"),listOf("ja","fr","de").flatMap{plan.missing("en",it)}.toSet())
    }
    @Test fun bothDirectionsShareOneTransfer() {
        val shared=Routes.Model("shared",setOf("a","b"),setOf("a","b"))
        val models=listOf(edge("a-b","a","b"),edge("b-a","b","a"),shared)
        val plan=TranslationLanguagePlan(models,emptyList()){if(it=="shared")10L else 6L}
        assertEquals(listOf("a-b"),plan.missing("a","b"))
        assertEquals(listOf("b-a"),plan.missing("b","a"))
        assertEquals(listOf("shared"),plan.missing(listOf("a" to "b","b" to "a")))
    }
    @Test fun unsupportedReverseDoesNotBlockPreparation() {
        val plan=TranslationLanguagePlan(listOf(edge("one","a","b")),emptyList()){10L}
        assertEquals(listOf("one"),plan.missing(listOf("a" to "b","b" to "a")))
        assertFalse(plan.canDownload("b","a"))
    }
    @Test fun installedDirectionsDoNotGetDownloadedAgain() {
        val first=edge("first","a","b")
        val second=edge("second","b","a")
        val plan=TranslationLanguagePlan(listOf(first,second),listOf(first)){10L}
        assertEquals(listOf("second"),plan.missing(listOf("a" to "b","b" to "a")))
    }
    @Test fun jointRouteCostsEachSharedAssetOnce() {
        val sharedA=edge("shared-a","en","fr")
        val sharedB=edge("shared-b","en","de")
        val directA=edge("a","en","fr")
        val directB=edge("b","en","de")
        val plan=TranslationLanguagePlan.byAssets(listOf(sharedA,sharedB,directA,directB),emptyList()){id->
            when(id){
                "shared-a"->mapOf("weights" to 9L,"fr-head" to 1L)
                "shared-b"->mapOf("weights" to 9L,"de-head" to 1L)
                else->mapOf(id to 6L)
            }
        }
        assertEquals(listOf("a"),plan.missing("en","fr"))
        assertEquals(setOf("shared-a","shared-b"),plan.missing(listOf("en" to "fr","en" to "de")).toSet())
    }

    @Test fun explicitDirectionIsNotReplacedByAnInstalledAlternative() {
        val old=edge("old","en","la")
        val wanted=edge("wanted","en","la")
        val reverse=edge("reverse","la","en")
        val plan=TranslationLanguagePlan(listOf(old,wanted,reverse),listOf(old))
        val preferences=mapOf(("en" to "la") to "wanted")
        assertTrue(plan.canTranslate("en","la"))
        assertFalse(plan.canTranslate("en","la","wanted"))
        assertTrue(plan.canDownload("en","la","wanted"))
        assertEquals(setOf("wanted","reverse"),plan.missing(listOf("en" to "la","la" to "en"),preferences).toSet())
        assertTrue(plan.installedFor("en","la","wanted").isEmpty())
        assertFalse(plan.canDownload("la","en","wanted"))
    }
    @Test fun requiredBidirectionalModelIsDownloadedOnlyOnce() {
        val shared=Routes.Model("shared",setOf("en","la"),setOf("en","la"))
        val plan=TranslationLanguagePlan(listOf(shared),emptyList())
        val pairs=listOf("en" to "la","la" to "en")
        assertEquals(listOf("shared"),plan.missing(pairs,pairs.associateWith{"shared"}))
        val ready=TranslationLanguagePlan(listOf(shared),listOf(shared))
        assertTrue(ready.missing(pairs,pairs.associateWith{"shared"}).isEmpty())
        assertEquals(listOf(shared),ready.installedFor("en","la","shared"))
    }
}
