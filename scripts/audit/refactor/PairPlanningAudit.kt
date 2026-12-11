package com.sal7one.transiber.translation

import com.sal7one.hearth.core.routing.TranslationLanguagePlan
import com.sal7one.hearth.core.OfflineTranslationRoutes as R
fun main() {
  val models=listOf(R.Model("a-b",setOf("a"),setOf("b")),R.Model("b-a",setOf("b"),setOf("a")),R.Model("shared",setOf("a","b"),setOf("a","b")))
  val sizes=mapOf("a-b" to 6L,"b-a" to 6L,"shared" to 10L)
  val plan=TranslationLanguagePlan(models,emptyList()){sizes.getValue(it)}
  check(plan.missing("a","b")==listOf("a-b"))
  check(plan.missing("b","a")==listOf("b-a"))
  check(plan.missing(listOf("a" to "b","b" to "a"))==listOf("shared"))
  check(plan.missing(listOf("unknown" to "a","a" to "b"))==listOf("a-b"))
  val installed=TranslationLanguagePlan(models,listOf(models.last())){sizes.getValue(it)}
  check(installed.missing(listOf("a" to "b","b" to "a")).isEmpty())
  println("PASS: joint bidirectional transfer, independent routes, unsupported directions, installed assets")
}
