package com.sal7one.transiber.platform.android.resources

import com.sal7one.transiber.platform.android.registry.TranslationModelRegistry
import com.sal7one.transiber.platform.android.tasks.translation.InstalledTranslationModels


import android.content.Context
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes

/** Facade shared by resource library, picker, preparation and runtime routing. */
internal object TranslationLanguageSetup {
    fun catalog(): List<Routes.Model> = TranslationModelRegistry.downloadable.map { it.route }
    fun installed(context: Context, preferred: String): List<Routes.Model> =
        InstalledTranslationModels.available(context,preferred)

    fun plan(catalog:List<Routes.Model>,installed:List<Routes.Model>,presentAssets:Set<String> = emptySet()) =
        com.sal7one.hearth.core.routing.TranslationLanguagePlan.byAssets(catalog,installed) { id ->
            transfers(listOf(id)).filter{it.asset.id !in presentAssets}.associate{it.asset.id to it.asset.bytes}
        }
    fun plan(snapshot:ResourceManager.Snapshot,preferred:String) =
        com.sal7one.hearth.core.routing.TranslationLanguagePlan.fromInventory(snapshot.inventory,preferred){id->
            transfers(listOf(id)).filter{it.asset.id !in snapshot.presentAssets}.associate{it.asset.id to it.asset.bytes}
        }
    fun enqueue(context: Context, ids: List<String>) = ResourceManager.get(context).enqueueTranslation(ids)
    private fun transfers(ids: List<String>) = ids.distinct().flatMap {
        TranslationModelRegistry.download(it)?.transfers.orEmpty()
    }.distinctBy { it.asset.id }
    fun downloadIds(ids: List<String>): Set<String> = transfers(ids).map { it.asset.id }.toSet()
    fun bytes(id: String): Long = TranslationModelRegistry.download(id)?.bytes ?: 0L
    fun bytes(ids: List<String>): Long = transfers(ids).sumOf { it.asset.bytes }
}
