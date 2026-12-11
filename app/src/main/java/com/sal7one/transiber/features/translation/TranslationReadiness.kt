package com.sal7one.transiber.features.translation

import com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks

import com.sal7one.transiber.platform.android.protocols.translation.CloudTranslationProtocol
import com.sal7one.transiber.platform.android.engines.translation.PlatformTranslation
import com.sal7one.transiber.platform.android.registry.TranslationOptions
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings

import com.sal7one.transiber.platform.android.resources.translation.Ct2Package
import com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels
import com.sal7one.transiber.platform.android.resources.translation.MarianPackage

import android.content.Context
import com.sal7one.common_jni.translation.TranslationCatalog
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import java.io.File

/** Presence and request-contract checks only: never downloads, sends text or opens model weights. */
internal suspend fun checkTranslationSetup(context: Context, localId: String, providerId: String, source: String, target: String): String {
    val knownSource = source !in setOf("auto", "model", "und", "mul", "")
    if (source == target) return "$source → $target · original text (same language)"
    if (providerId != "local") {
        check(ByokPolicy.FEATURE_BYOK) { "Cloud translation is unavailable in the offline build." }
        val provider = ConversationTranslationSettings.provider(providerId) ?: error("Unknown translation provider: $providerId")
        val connection = ConversationTranslationSettings.connection(context, provider)
        val languages = ConversationTranslationSettings.capabilities(context, provider) ?: error("Check ${provider.label} languages in Translation settings first.")
        check(target in languages.targetLanguages && (!knownSource || languages.supports(source, target))) { "${provider.label} does not support $source → $target." }
        // Validate the real request contract without sending text or testing billing.
        CloudTranslationProtocol.translateRequest(connection, "Setup check", if (knownSource) source else languages.sourceLanguages.first { languages.supports(it, target) }, target)
        return "${provider.label} · saved connection and supported languages"
    }
    com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.requireAllowed(context, "translation")
    if (localId == TranslationOptions.ML_KIT) {
        check(PlatformTranslation.available) { "ML Kit is unavailable in this build. Select an imported local translator." }
        check(target in TranslationOptions.mlKitCodes && (!knownSource || source in TranslationOptions.mlKitCodes)) { "ML Kit does not support $source → $target." }
        val required = if (knownSource) setOf(source, target) else setOf(target)
        val missing = required - PlatformTranslation.installed()
        check(missing.isEmpty()) { "Download ML Kit language packs in Models: ${missing.joinToString()}" }
        return "ML Kit packs installed${if (!knownSource) " · source pack must match detected speech" else ""}"
    }
    val snapshot=AndroidTranslationTasks.localSnapshot(context,localId)
    val graph=com.sal7one.hearth.core.OfflineTranslationRoutes.Graph(snapshot.installedModels)
    val from=if(knownSource)source else graph.languages.firstOrNull { graph.find(it,target)?.isNotEmpty()==true }
    val path=from?.let{graph.find(it,target)}
    check(!path.isNullOrEmpty()) { "Download the required translation languages in Models: $source → $target." }
    return path.joinToString(" · ") { step -> "${TranslationOptions.label(step.modelId)}: ${step.source} → ${step.target}" } +
        if(knownSource) "" else " · detected source must match an installed route"
}
