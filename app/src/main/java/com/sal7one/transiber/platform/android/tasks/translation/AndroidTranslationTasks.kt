package com.sal7one.transiber.platform.android.tasks.translation

import android.content.Context
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import com.sal7one.hearth.core.routing.CapabilityRouter
import com.sal7one.transiber.platform.android.registry.TranslationModelRegistry
import com.sal7one.transiber.platform.android.registry.TranslationOptions
import com.sal7one.transiber.platform.android.engines.translation.PlatformTranslation
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings as Settings
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy

/** Model binding and route admission for every Android translation task.
 * Settings provide preferences and connections; no UI or feature owns model routing.
 * The returned plan is immutable. Unknown live speech may choose a language only
 * from the captured capability graph; known directions freeze their precise legs.
 */
internal object AndroidTranslationTasks {
    fun snapshot(context:Context,localId:String,providerId:String=Settings.selected(context)):ConversationTranslatorSnapshot {
        check(ByokPolicy.FEATURE_BYOK || providerId==Settings.LOCAL || providerId.isBlank()){"Cloud translation is unavailable in the offline build."}
        return if(providerId==Settings.LOCAL || providerId.isBlank())localSnapshot(context,localId)
            else Settings.connectionSnapshot(context,localId,providerId)
    }
    fun localSnapshot(context:Context,localId:String,installed:List<Routes.Model>?=null):ConversationTranslatorSnapshot =
        ConversationTranslatorSnapshot(localId,acceleration=Settings.acceleration(context),jisrDialect=Settings.jisrDialect(context),
            installedModels=if(localId==TranslationOptions.ML_KIT && PlatformTranslation.available)emptyList()
                else installed ?: InstalledTranslationModels.available(context,localId))

    fun resolveTask(context:Context,source:String,target:String,localId:String,
                    providerId:String=Settings.selected(context),explicit:String?=null):ConversationTranslatorSnapshot? {
        if(source==target)return null
        val known=source !in setOf("","auto","model","und","mul")
        if(explicit==null && Settings.provider(providerId)!=null){
            val route=Settings.connectionSnapshot(context,localId,providerId)
            require(route.languages?.let{if(known)it.supports(source,target) else it.sourceLanguages.any{from->it.supports(from,target)}}==true){
                "Translation is unavailable for $source → $target"
            }
            return route
        }
        require(explicit!=null || providerId==Settings.LOCAL || providerId.isBlank()){"Unknown translation provider: $providerId"}
        LocalModelPolicy.requireAllowed(context,"translation")
        if(localId==TranslationOptions.ML_KIT && explicit==null){
            require(PlatformTranslation.available && target in TranslationOptions.mlKitCodes && (!known || source in TranslationOptions.mlKitCodes)){
                "Translation is unavailable for $source → $target"
            }
            return localSnapshot(context,localId)
        }
        val inventory=TranslationModelRegistry.inventory(context)
        val router=CapabilityRouter(inventory)
        if(!known){
            val models=router.translationModels(true,localId).filter{explicit==null||it.id==explicit}
            check(Routes.Graph(models).languages.any{it!=target && Routes.Graph(models).find(it,target)!=null}){
                "Prepare the required translation models for $source → $target"
            }
            return localSnapshot(context,localId,models)
        }
        val plan=router.resolveTranslation(source,target,explicit,localId)
            ?:throw com.sal7one.hearth.core.workspace.WorkspaceResourceException(
                com.sal7one.hearth.core.workspace.WorkspaceResourcePlan.localTranslationAvailability(
                    inventory,source,target,explicit,localId))
        return localSnapshot(context,localId,plan.models).copy(resolvedPath=plan.legs)
    }
}
