package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class ResourceRemovalContractTest{
    private fun model(id:String,assets:Set<String>,cap:ModelCapability=ModelCapability.TEXT_RECOGNITION)=
        ModelDescriptor(id,id,cap,setOf("en"),"fixture",assets)
    @Test fun sharedOcrDetectorAndActiveTransferArePreserved(){
        val a=model("a",setOf("detector","reader-a"))
        val b=model("b",setOf("detector","reader-b"))
        val alias=model("a",a.assets,ModelCapability.TEXT_ANALYSIS)
        val registry=CapabilityRegistry(listOf(a,b,alias))
        val inventory=ResourceInventory(registry,setOf(a.capability to a.id,alias.capability to alias.id,b.capability to b.id),emptyMap())
        val plan=inventory.removalPlan(a)
        assertTrue(plan.allowed)
        assertEquals(setOf("reader-a"),plan.removeAssets)
        assertEquals(setOf("detector"),plan.preserveAssets)
        assertEquals(setOf(a.identity,alias.identity),plan.aliases)
        val active=inventory.copy(installed=setOf(a.capability to a.id),assets=mapOf("reader-b" to AssetState("reader-b",AssetPhase.INSTALLING)))
        assertEquals(setOf("detector"),active.removalPlan(a).preserveAssets)
    }
    @Test fun whollySharedAssetsAndDeclaredDependenciesCannotBeRemoved(){
        val a=model("a",setOf("file"))
        val b=model("b",setOf("file"))
        val inventory=ResourceInventory(CapabilityRegistry(listOf(a,b)),setOf(a.capability to a.id,b.capability to b.id),emptyMap())
        assertFalse(inventory.removalPlan(a).allowed)
        val other=model("other",setOf("other-file"))
        val dependent=ResourceInventory(CapabilityRegistry(listOf(a,other),mapOf(other.identity to listOf(ResourceRequirement(a.identity)))),
            setOf(a.capability to a.id,other.capability to other.id),emptyMap())
        assertEquals(setOf(other.identity),dependent.removalPlan(a).blockedBy)
        assertFalse(dependent.removalPlan(a).allowed)
    }
    @Test fun privateRemovalNeverTraversesExternalLinks(){
        val temp=Files.createTempDirectory("hearth-removal-test")
        try{
            val root=Files.createDirectories(temp.resolve("models"))
            val outside=Files.createDirectories(temp.resolve("external"))
            Files.write(outside.resolve("original"),"keep".toByteArray())
            val model=Files.createDirectories(root.resolve("model"))
            Files.write(model.resolve("weights"),"fixture".toByteArray())
            Files.createSymbolicLink(model.resolve("external-link"),outside)
            assertTrue(runCatching{OwnedResourceFiles.remove(root,outside)}.isFailure)
            assertTrue(runCatching{OwnedResourceFiles.remove(root,model.resolve("external-link"))}.isFailure)
            assertTrue(OwnedResourceFiles.remove(root,model))
            assertFalse(Files.exists(model))
            assertEquals("keep",String(Files.readAllBytes(outside.resolve("original"))))
        }finally{temp.toFile().deleteRecursively()}
    }
}
