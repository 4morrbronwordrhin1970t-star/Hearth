package com.sal7one.hearth.core.registry

/** A language exists because a capability declares it, not because a weight file exists. */
class LanguageRegistry(models: List<ModelDescriptor>) {
    data class Language(val code: String, val capabilities: Set<ModelCapability>)
    val entries: List<Language> = models.flatMap { model -> model.languages.map { it to model.capability } }
        .groupBy({it.first},{it.second}).toSortedMapCompat().map { (code,kinds)-> Language(code,kinds.toSet()) }
    fun codes(capability: ModelCapability): Set<String> =
        entries.filter { capability in it.capabilities }.map { it.code }.toSet()
    fun find(code: String) = entries.firstOrNull { it.code == code }
    private fun <V> Map<String,V>.toSortedMapCompat() = entries.sortedBy { it.key }.map { it.key to it.value }
}


/** Population ordering is presentation only. Never removes languages from the registry.
 * Ethnologue 2026 total L1 + L2 speakers, rounded millions; published 50M+ table.
 * https://www.ethnologue.com/insights/ethnologue200/
 * Unranked languages follow in localized alphabetical order; no invented estimates.
 * Regional spellings share the base language's rank, not an added population.
 */
object LanguageBrowseOrder {
    private val populationOrder="en zh hi es ar fr bn pt id ur ru de ja pcm arz mr vi te sw ha tr pnb fil ta yue wuu fa ko am th jv it gu kn apc apd yo bho"
        .split(" ").withIndex().associate{it.value to it.index}
    private fun rank(code:String):Int {
        val base=code.lowercase().substringBefore('-').substringBefore('_')
        val normalized=when(base){"cmn"->"zh";"pes"->"fa";"arb"->"ar";"tgl","tl"->"fil";"pa"->"pnb";else->base}
        return populationOrder[normalized] ?: Int.MAX_VALUE
    }
    fun group(code:String,starred:Set<String>):Int=when {
        code in setOf("auto","model")->0
        code in starred->1
        rank(code)!=Int.MAX_VALUE->2
        else->3
    }
    fun <T> sorted(items:Iterable<T>,starred:Set<String>,code:(T)->String,label:(T)->String):List<T> =
        items.sortedWith(compareBy<T>{group(code(it),starred)}.thenBy{rank(code(it))}.thenBy{label(it).lowercase()}.thenBy{code(it)})
}
