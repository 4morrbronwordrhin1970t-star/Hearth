package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.routing.CapabilityRouter
import org.junit.Assert.*
import org.junit.Test

class ResourceDependencyContractTest {
    private fun model(id:String,kind:ModelCapability=ModelCapability.DICTIONARY,rev:String="v1",runtime:Boolean=true)=
        ModelDescriptor(id,id,kind,setOf("eo"),"sqlite-lexicon",setOf(id),provenance=ModelProvenance(revision=rev),runtimeAvailable=runtime)
    private val a=model("dictionary")
    private val b=model("shared-wordlist",ModelCapability.SPELLING)
    private val c=model("morphology",ModelCapability.MORPHOLOGY)
    private fun requires(m:ModelDescriptor,revision:String?=null)=ResourceRequirement(m.identity,revision)
    private fun inventory(models:List<ModelDescriptor>,requirements:Map<ResourceIdentity,List<ResourceRequirement>>,vararg installed:ModelDescriptor)=
        ResourceInventory(CapabilityRegistry(models,requirements),installed.map{it.capability to it.id}.toSet(),emptyMap())

    @Test fun oneSharedDependencyOrderedOnceAndDiscoverableBeforeInstallation(){
        val i=inventory(listOf(a,b,c),mapOf(a.identity to listOf(requires(b,"v1")),c.identity to listOf(requires(b))))
        assertEquals(setOf("eo"),i.registry.languages(ModelCapability.DICTIONARY))
        assertEquals(listOf(b,a,c),ResourceCoordinator.preparationModels(i,listOf(a.identity,c.identity)))
        assertEquals(setOf(a.id,b.id),i.missing(a))
        val batch=ResourceCoordinator.plan(ResourceCoordinator.preparationModels(i,listOf(a.identity,c.identity))
            .flatMap{it.assets}.map{ResourceTransfer(it,10,10)},emptySet(),emptySet(),emptyMap())
        assertEquals(30L,batch.remainingBytes)
        assertEquals(3,batch.transfers.size)
    }
    @Test fun installedRootIsNotReadyUntilDependencyIsInstalled(){
        val i=inventory(listOf(a,b),mapOf(a.identity to listOf(requires(b))),a)
        assertFalse(i.ready(a))
        assertEquals(setOf(b.id),i.missing(a))
        val complete=i.copy(installed=i.installed+(b.capability to b.id))
        assertTrue(complete.ready(a))
        assertTrue(complete.missing(a).isEmpty())
    }
    @Test fun missingCycleRevisionMismatchAndRuntimeAreExplicit(){
        for((models,reqs) in listOf(
            listOf(a) to mapOf(a.identity to listOf(requires(b))),
            listOf(a,b) to mapOf(a.identity to listOf(requires(b)),b.identity to listOf(requires(a))),
            listOf(a,b) to mapOf(a.identity to listOf(requires(b,"v2"))),
            listOf(a,b.copy(runtimeAvailable=false)) to mapOf(a.identity to listOf(requires(b)))
        )){
            val i=inventory(models,reqs)
            assertFalse(i.registry.resolveResources(listOf(a.identity)).available)
            assertNotNull(i.registry.resolveResources(listOf(a.identity)).error)
            assertTrue(CapabilityRouter(i).candidates(a.capability,"eo").isEmpty())
            assertTrue(runCatching{ResourceCoordinator.preparationModels(i,listOf(a.identity))}.isFailure)
        }
    }
}
