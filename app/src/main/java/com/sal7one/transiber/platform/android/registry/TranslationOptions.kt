package com.sal7one.transiber.platform.android.registry

import com.sal7one.transiber.platform.android.engines.translation.PlatformTranslation

import com.sal7one.transiber.platform.android.registry.translation.MarianCascade

import android.content.Context
import com.sal7one.transiber.platform.android.registry.TranslationModelRegistry
import com.sal7one.hearth.core.OfflineTranslationRoutes

/** Runtime capabilities shared by setup, overlay and inference routing. */
object TranslationOptions {
    const val ML_KIT = "ml-kit"
    const val MARIAN_EN_AR = "marian-en-ar"
    const val MARIAN_RU_EN = "marian-ru-en"
    const val MARIAN_ZH_EN = "marian-zh-en"
    const val MARIAN_RU_AR_VIA_EN = "marian-ru-ar-via-en"
    const val MARIAN_ZH_AR_VIA_EN = "marian-zh-ar-via-en"
    val mlKitCodes: Set<String> get() = PlatformTranslation.languages
    private fun route(id: String): OfflineTranslationRoutes.Model? = when {
        id == ML_KIT -> OfflineTranslationRoutes.Model(id,mlKitCodes,mlKitCodes)
        else -> TranslationModelRegistry.find(id)?.route ?: MarianCascade.find(id)?.let {
            OfflineTranslationRoutes.Model(it.id,setOf(it.source),setOf(it.target))
        }
    }
    fun sourceLanguages(id: String): Set<String> = route(id)?.sources.orEmpty()
    private fun canonical(code:String,codes:Set<String>):String {
        if(code in codes)return code
        val exact=code.trim().replace('_','-')
        codes.firstOrNull{it.equals(exact,true)}?.let{return it}
        return com.sal7one.common_jni.translation.TranslationLanguages.normalize(code)
    }
    fun targetLanguages(id: String, source: String = "auto"): Set<String> =
        route(id)?.let { if(source in setOf("auto","model","und","mul","")) it.targets else it.outputs(canonical(source,it.sources)) }.orEmpty()
    fun languages(id: String): Set<String> = sourceLanguages(id) + targetLanguages(id)
    fun supports(id: String, source: String, target: String): Boolean = route(id)?.let {
        val from=canonical(source,it.sources);val to=canonical(target,it.targets)
        from!=to && to in it.outputs(from)
    } == true
    fun installed(context: Context, id: String): Boolean = when {
        id == ML_KIT -> PlatformTranslation.available
        else -> TranslationModelRegistry.find(id)?.installed?.invoke(context)
            ?: MarianCascade.find(id)?.let { MarianCascade.installed(context,it) } ?: false
    }
    fun label(id: String): String = if (id == ML_KIT) "ML Kit · lightweight language packs"
        else if (MarianCascade.find(id) != null) MarianCascade.find(id)!!.let {
            "Marian / OPUS-MT · ${com.sal7one.common_jni.translation.TranslationLanguages.label(it.source)} → English → " +
                "${com.sal7one.common_jni.translation.TranslationLanguages.label(it.target)} · 2 models · ${it.downloadBytes / 1_048_576} MiB"
        }
        else TranslationModelRegistry.find(id)?.label ?: "Select a translator"
}
