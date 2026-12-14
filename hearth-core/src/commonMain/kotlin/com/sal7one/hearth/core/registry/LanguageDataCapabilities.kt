package com.sal7one.hearth.core.registry

/** Independent capability declarations plus the legacy combined analysis projection. */
fun languageDataCapabilities(morphology:Boolean):List<ModelCapability> =
    if(morphology) listOf(ModelCapability.TEXT_ANALYSIS,ModelCapability.MORPHOLOGY)
    else listOf(ModelCapability.DICTIONARY,ModelCapability.TEXT_ANALYSIS,ModelCapability.SPELLING)
