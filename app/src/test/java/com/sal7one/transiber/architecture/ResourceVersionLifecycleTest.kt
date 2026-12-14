package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.tasks.*
import org.junit.Assert.*
import org.junit.Test

class ResourceVersionLifecycleTest {
    private fun model(id:String,revision:String,cap:ModelCapability=ModelCapability.DICTIONARY,asset:String=id)=
        ModelDescriptor(id,id,cap,setOf("eo"),"sqlite-lexicon",setOf(asset),provenance=ModelProvenance(revision=revision))
    private val old=model("old","v1")
    private val newer=model("new","v2")
    private val alias=model("old","v1",ModelCapability.SPELLING,"old")
    private val dependent=model("dependent","v1",ModelCapability.MORPHOLOGY)
    private fun inv(vararg installed:ModelDescriptor)=ResourceInventory(
        CapabilityRegistry(listOf(old,newer,alias,dependent),mapOf(dependent.identity to listOf(ResourceRequirement(alias.identity))),
            mapOf(newer.identity to setOf(old.identity))),
        installed.map{it.capability to it.id}.toSet(),emptyMap())
    @Test fun upgradeOnlyAfterVerifiedAndOldVersionCanReturn(){
        val subject=WorkspaceSubject(LanguageContent("fixture","saluton","eo",ContentOrigin.TYPED),"zh")
        val before=inv(old,alias)
        assertEquals(listOf(newer),before.updates(old))
        assertEquals(setOf(old.id),WorkspaceResourcePlan(before,subject).installedFor(WorkspaceTaskKind.DICTIONARY))
        val both=inv(old,alias,newer)
        assertTrue(both.updates(old).isEmpty())
        assertEquals(setOf(newer.id),WorkspaceResourcePlan(both,subject).installedFor(WorkspaceTaskKind.DICTIONARY))
        assertTrue(both.ready(old))
        assertEquals(setOf(old.id),WorkspaceResourcePlan(before,subject).installedFor(WorkspaceTaskKind.DICTIONARY))
    }
    @Test fun removalChecksDependenciesOnSharedAliases(){
        val i=inv(old,alias,dependent)
        assertEquals(listOf(dependent),i.removalDependents(old))
        assertEquals(listOf(dependent),i.removalDependents(alias))
        assertTrue(inv(old,alias).removalDependents(old).isEmpty())
    }
    @Test fun cycleAndCrossCapabilityAreNotValidVersionDeclarations(){
        assertTrue(runCatching{CapabilityRegistry(listOf(old,newer),emptyMap(),
            mapOf(old.identity to setOf(newer.identity),newer.identity to setOf(old.identity)))}.isFailure)
        assertTrue(runCatching{CapabilityRegistry(listOf(old,alias),emptyMap(),
            mapOf(old.identity to setOf(alias.identity)))}.isFailure)
    }
}
