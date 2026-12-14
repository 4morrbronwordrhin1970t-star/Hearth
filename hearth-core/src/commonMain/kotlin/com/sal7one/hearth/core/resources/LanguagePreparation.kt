package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.registry.*

/** Only explicitly chosen capabilities participate. A language alone never implies a download. */
data class LanguagePreparationRequest(
    val language:String,
    val referenceLanguage:String,
    val capabilities:Set<ModelCapability>,
    val selectedModels:Map<ModelCapability,Set<String>> = emptyMap(),
    val translationDirections:List<Pair<String,String>> = emptyList(),
    val translationPreferences:Map<Pair<String,String>,String> = emptyMap()
){
    init{
        require(language.isNotBlank() && referenceLanguage.isNotBlank())
        require(ModelCapability.TEXT_ANALYSIS !in capabilities){"Choose independent analysis capabilities"}
        require(selectedModels.keys.all{it in capabilities && it!=ModelCapability.TRANSLATION})
        require(selectedModels.values.all{it.isNotEmpty() && it.all(String::isNotBlank)})
        require(translationDirections.all{it.first.isNotBlank() && it.second.isNotBlank() && language in listOf(it.first,it.second)})
    }
    val directions get()=if(ModelCapability.TRANSLATION !in capabilities)emptyList() else
        translationDirections.ifEmpty{listOf(language to referenceLanguage,referenceLanguage to language)}.distinct()
    fun frozen()=copy(capabilities=capabilities.toSet(),selectedModels=selectedModels.mapValues{it.value.toSet()}.toMap(),
        translationDirections=translationDirections.toList(),translationPreferences=translationPreferences.toMap())
}
enum class PreparationStatus { READY, NEEDS_RESOURCES, UNAVAILABLE }
data class CapabilityPreparation(
    val capability:ModelCapability,
    val status:PreparationStatus,
    val models:List<ResourceIdentity> = emptyList(),
    val missingAssets:Set<String> = emptySet(),
    val direction:Pair<String,String>?=null,
    val reason:String?=null
)
data class LanguagePreparationPlan(
    val request:LanguagePreparationRequest,
    val choices:List<CapabilityPreparation>,
    val models:List<ResourceIdentity>,
    val missingAssets:Set<String>,
    val batch:ResourceBatch,
    val licenseResources:List<ResourceIdentity>
)
