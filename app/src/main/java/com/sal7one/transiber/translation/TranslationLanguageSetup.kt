package com.sal7one.transiber.translation

import android.content.Context
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.common_jni.translation.TranslationCatalog
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import com.sal7one.hearth.core.modules.StarterModels
import com.sal7one.transiber.downloads.*
import java.io.File

/** The ordinary language picker uses this adapter, not the expert model browser. */
internal object TranslationLanguageSetup {
    private fun latinModels() = listOf(
        Routes.Model("ct2-local-opus-en-latin-int8",setOf("en"),setOf("la")),
        Routes.Model("ct2-local-opus-latin-en-int8",setOf("la"),setOf("en")),
    )
    fun catalog(): List<Routes.Model> {
        val ids = (Ct2Catalog.models.filter { it.downloadEnabled }.sortedBy { it.id != StarterModels.MULTILINGUAL }.map { it.id } +
            TranslationCatalog.models.filter{it.localModule==null}.map { it.id }).distinct()
        return (ids.mapNotNull(InstalledTranslationModels::catalogModel) + latinModels() +
            MarianPackage.pairs.map { Routes.Model(it.id,setOf(it.source),setOf(it.target)) }).distinctBy { it.id }
    }
    fun installed(context: Context,preferred: String): List<Routes.Model> {
        val direct = InstalledTranslationModels.available(context,preferred)
        val legacy = MarianPackage.pairs.filter { pair ->
            MarianPackage.installed(context,pair)?.let { row ->
                row.isValid && pair.parts.all { part -> File(row.path,part.fileName).let { it.isFile && it.length()==part.bytes } }
            } == true
        }.map { Routes.Model(it.id,setOf(it.source),setOf(it.target)) }
        return (direct + legacy).distinctBy { it.id }.sortedBy { it.id != preferred }
    }
    fun enqueue(context: Context, ids: List<String>) {
        val downloads = FileDownloads(context.applicationContext)
        for (id in ids.distinct()) {
            if (TranslationOptions.installed(context,id)) continue
            val starter = StarterModels.parts.firstOrNull { it.id == id }
            if (starter != null) {
                downloads.enqueue(DownloadSpec.parse(starter.url,starter.name),true,starter.downloadId)
                continue
            }
            val ct2 = Ct2Catalog.find(id)
            if (ct2 != null) { Ct2Package.enqueue(context,downloads,ct2);continue }
            val marian = MarianPackage.find(id)
            if (marian != null) { MarianPackage.enqueue(context,downloads,marian);continue }
            val gguf = TranslationCatalog.find(id)
            downloads.enqueue(DownloadSpec.parse(gguf.url,gguf.fileName),true,gguf.id)
        }
    }
    fun downloadIds(ids:List<String>):Set<String> = ids.flatMap { id ->
        StarterModels.parts.firstOrNull { it.id==id }?.let { listOf(it.downloadId) }
            ?: Ct2Catalog.find(id)?.let { Ct2Package.parts(it).map { part->part.id } }
            ?: MarianPackage.find(id)?.parts?.map { it.id }
            ?: listOf(id)
    }.toSet()
    fun bytes(id: String): Long =
        StarterModels.parts.firstOrNull { it.id == id }?.bytes
            ?: Ct2Catalog.find(id)?.let { it.archive?.bytes ?: it.bytes }
            ?: MarianPackage.find(id)?.downloadBytes
            ?: TranslationCatalog.models.firstOrNull { it.id == id }?.bytes ?: 0L
    fun bytes(ids: List<String>): Long = ids.distinct().sumOf { bytes(it) }
}
