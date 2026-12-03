package com.sal7one.transiber.translation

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
}
