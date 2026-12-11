package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.OfflineTranslationRoutes
import com.sal7one.hearth.core.registry.*
import kotlin.test.*

class ResourceInventoryTest {
    private val route=OfflineTranslationRoutes.Model("translation",setOf("en"),setOf("la"))
    private val translation=ModelDescriptor("translation","Translation",ModelCapability.TRANSLATION,setOf("en","la"),"ct2",setOf("shared","weights"),route)
    private val ocr=ModelDescriptor("ocr","OCR",ModelCapability.TEXT_RECOGNITION,setOf("la"),"ocr",setOf("shared","recognizer"))
    @Test fun capabilityAndInstallationAreSeparate(){
        val registry=CapabilityRegistry(listOf(translation,ocr))
        val inventory=ResourceInventory(registry,emptySet(),emptyMap())
        assertEquals(setOf("en","la"),registry.languages(ModelCapability.TRANSLATION))
        assertFalse(inventory.ready(translation))
        assertEquals(setOf("shared","weights","recognizer"),inventory.pending(listOf(translation,ocr)))
    }
    @Test fun sharedAssetsAndActiveTransfersAreNotRepeated(){
        val inventory=ResourceInventory(CapabilityRegistry(listOf(translation,ocr)),emptySet(),
            mapOf("shared" to AssetState("shared",AssetPhase.PRESENT),"weights" to AssetState("weights",AssetPhase.TRANSFERRING)))
        assertEquals(setOf("recognizer"),inventory.pending(listOf(translation,ocr)))
        assertFalse(inventory.ready(translation))
    }
    @Test fun installedModelDoesNotDependOnDownloadRecord(){
        val inventory=ResourceInventory(CapabilityRegistry(listOf(translation,ocr)),setOf(ModelCapability.TRANSLATION to translation.id),emptyMap())
        assertTrue(inventory.ready(translation))
        assertTrue(inventory.missing(translation).isEmpty())
        assertEquals(listOf(translation),inventory.installedModels(ModelCapability.TRANSLATION))
    }
    @Test fun conflictingModelIdentityFails(){
        assertFailsWith<IllegalArgumentException>{CapabilityRegistry(listOf(translation,translation))}
        assertFailsWith<IllegalArgumentException>{translation.copy(translation=null)}
    }
}
