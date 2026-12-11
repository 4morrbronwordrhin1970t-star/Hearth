package com.sal7one.transiber.platform.android.tasks.translation

import com.sal7one.transiber.platform.android.engines.translation.MarianCascadeSession

import com.sal7one.transiber.platform.android.protocols.translation.CloudTranslationConnection
import com.sal7one.transiber.platform.android.protocols.translation.CloudTranslationLanguages
import com.sal7one.transiber.platform.android.engines.translation.PlatformTranslation
import com.sal7one.transiber.platform.android.registry.TranslationOptions

import android.content.Context
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.common_jni.translation.TranslationAcceleration
import com.sal7one.transiber.platform.android.engines.translation.CloudTextTranslator
import com.sal7one.transiber.platform.android.registry.translation.MarianCascade

internal data class ConversationTranslatorSnapshot(
    val localId: String,
    val cloud: CloudTranslationConnection? = null,
    val languages: CloudTranslationLanguages? = null,
    val acceleration: TranslationAcceleration = TranslationAcceleration.CPU,
    val jisrDialect: String = "ar",
    val installedModels: List<Routes.Model> = emptyList(),
    val resolvedPath:List<Routes.Step>?=null,
    val documentOptions:com.sal7one.hearth.core.tasks.DocumentTranslationOptions=com.sal7one.hearth.core.tasks.DocumentTranslationOptions(),
) {
    val label get() = cloud?.provider?.label ?: when(installedModels.size){
        0 -> TranslationOptions.label(localId)
        1 -> TranslationOptions.label(installedModels.single().id)
        else -> "Installed offline models · Auto"
    }
    fun open(context: Context): CancellableTextTranslator = open(context,false)
    fun open(context: Context,documentMode:Boolean): CancellableTextTranslator {
        if (cloud == null) com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.requireAllowed(context, "translation")
        val graph = cloud == null && installedModels.isNotEmpty()
        require(!documentMode || !documentOptions.customized || (graph && resolvedPath?.size==1 &&
            com.sal7one.common_jni.translation.TranslationCatalog.models.any{it.id==resolvedPath.single().modelId && it.family=="hy-mt2"})){
            "Custom style and terminology require a direct HY-MT2 route"
        }
        val engine = when {
            cloud != null -> CloudTextTranslator(cloud,checkNotNull(languages))
            graph -> InstalledOfflineTranslator(installedModels,resolvedPath=resolvedPath,documentMode=documentMode,documentOptions=documentOptions) { id ->
                InstalledTranslationModels.open(context,id,if (id == localId) acceleration else TranslationAcceleration.CPU,jisrDialect)
            }
            localId == TranslationOptions.ML_KIT -> PlatformTranslation.open()
            MarianCascade.find(localId) != null -> MarianCascadeSession.open(context,checkNotNull(MarianCascade.find(localId)))
            else -> InstalledTranslationModels.open(context,localId,acceleration,jisrDialect)
        }
        return com.sal7one.common_jni.translation.TranslationTaskSession(engine,
            maximumCharacters=if(cloud==null)320 else 4000,graphOwnsChunks=graph,documentMode=documentMode)
    }
}
