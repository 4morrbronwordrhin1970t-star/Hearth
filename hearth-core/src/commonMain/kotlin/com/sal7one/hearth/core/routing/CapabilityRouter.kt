package com.sal7one.hearth.core.routing

import com.sal7one.hearth.core.OfflineTranslationRoutes
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.ResourceInventory

/** Shared routing policy for local capabilities. UI may choose explicitly; automatic resolution
 * only uses verified, compatible resources. Platform adapters still own I/O and credentials.
 */
class CapabilityRouter(private val inventory: ResourceInventory) {
    fun candidates(capability:ModelCapability,language:String,preferred:String?=null,
                   cost:(ModelDescriptor)->Long={0}):List<ModelDescriptor> =
        inventory.registry.supporting(capability,language).filter{it.runtimeAvailable && inventory.resolution(it).available}
            .sortedWith(compareBy<ModelDescriptor>{!inventory.ready(it)}.thenBy{it.id!=preferred}.thenBy{old->inventory.registry.replacements(old).any(inventory::ready)}.thenBy(cost).thenBy{it.id})
    fun installed(capability:ModelCapability,language:String,preferred:String?=null,
                  cost:(ModelDescriptor)->Long={0}):List<ModelDescriptor> =
        candidates(capability,language,preferred,cost).filter(inventory::ready)
    fun resolve(capability:ModelCapability,language:String,selected:String?=null,
                rank:Comparator<ModelDescriptor> = compareBy{it.id}):ModelDescriptor? {
        val compatible=installed(capability,language)
        return if(selected!=null)compatible.firstOrNull{it.id==selected}
            else compatible.filterNot{old->inventory.registry.replacements(old).any(inventory::ready)}.minWithOrNull(rank)
    }
    fun translationModels(installedOnly:Boolean,preferred:String?=null):List<OfflineTranslationRoutes.Model> =
        inventory.registry.models(ModelCapability.TRANSLATION)
            .filter{it.runtimeAvailable && inventory.resolution(it).available && (inventory.ready(it) || !installedOnly && it.assets.isNotEmpty())}
            .sortedWith(compareBy<ModelDescriptor>{it.id!=preferred}.thenBy{old->
                inventory.registry.replacements(old).any(inventory::ready)
            }).mapNotNull{it.translation}
    data class TranslationPlan(val source:String,val target:String,val legs:List<OfflineTranslationRoutes.Step>,
                               val models:List<OfflineTranslationRoutes.Model>)
    fun resolveTranslation(source:String,target:String,selected:String?=null,preferred:String?=null):TranslationPlan? {
        val models=translationModels(true,preferred).filter{selected==null||it.id==selected}
        val legs=OfflineTranslationRoutes.Graph(models).find(source,target) ?: return null
        val ids=legs.map{it.modelId}.toSet()
        return TranslationPlan(source,target,legs,models.filter{it.id in ids})
    }
    fun translationRoute(source:String,target:String,selected:String?=null,preferred:String?=null):List<OfflineTranslationRoutes.Step>? {
        return resolveTranslation(source,target,selected,preferred)?.legs
    }
    fun translationGraph(preferred:String?=null)=OfflineTranslationRoutes.Graph(translationModels(true,preferred))
}
