@file:JvmName("OcrSelectionKt")
package com.sal7one.transiber.features.ocr

import com.sal7one.transiber.platform.android.protocols.translation.CloudTranslationLanguages
import com.sal7one.transiber.platform.android.registry.TranslationOptions

/** Unknown cloud capabilities must not fall back to a different local translator. */
internal fun ocrTranslationTargets(selection: OcrSelection, localId: String,
    cloud: CloudTranslationLanguages?, networkAllowed: Boolean): Set<String> =
    if(selection.providerId != "local" && selection.providerId.isNotBlank()) {
        if(networkAllowed) cloud?.targetLanguages.orEmpty().filter { cloud?.supports(selection.source,it)==true }.toSet()
        else emptySet()
    } else if(localId == TranslationOptions.ML_KIT && !networkAllowed) emptySet()
    else TranslationOptions.languages(localId).filter { TranslationOptions.supports(localId,selection.source,it) }.toSet()
