package com.sal7one.transiber.translation

import com.sal7one.hearth.core.routing.TranslationLanguagePlan

import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes

/** Regression target: download cost must count each distinct model once per plan. */
fun main() {
    val modelA = Routes.Model("multi", setOf("en", "x"), setOf("x", "fr"),
        setOf(Routes.Direction("en", "x"), Routes.Direction("x", "fr")))
    val modelB = Routes.Model("direct", setOf("en"), setOf("fr"))
    val plan = TranslationLanguagePlan(listOf(modelA, modelB), emptyList()) { if (it == "multi") 10L else 15L }
    val actual = plan.missing("en", "fr")
    println("Expected: [multi] (10 bytes once); actual: $actual")
    check(actual == listOf("multi")) { "Repeated model transfer charged once per edge, not once per download" }
}
