package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.routing.*
import com.sal7one.hearth.desktop.data.*
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test
class CapabilityRegistryAcceptanceTest {
 @Test fun productionCatalogueLoadsAndPinsAreValid() {
  val path=Files.createTempDirectory("hearth-catalog")
  try {
   val cards=DesktopModelLibrary(path).catalog
   assertTrue(cards.size>10)
   val engines=cards.filter{it.stage!=null}.distinctBy{it.engineId}.map{EngineDescriptor(it.engineId,it.name,it.stage!!,EngineKind.LOCAL,requiresModel=true,languages=it.languages)}
   val inventory=DesktopCapabilityInventory.build(cards,emptyMap(),engines)
   assertTrue(inventory.registry.models.size>10)
   assertTrue(inventory.registry.pins.isNotEmpty())
   assertTrue(inventory.registry.languages(ModelCapability.TRANSLATION).contains("en"))
   assertTrue(inventory.installed.isEmpty())
   println("Production catalogue: ${cards.size} cards, ${inventory.registry.models.size} capability entries, ${inventory.registry.pins.size} verified pin definitions")
  }finally{path.toFile().deleteRecursively()}
 }
 @Test fun incompatibleModelsAreDiscoverableButNeverRouted(){
  val m=ModelDescriptor("voice","voice",ModelCapability.SPEECH_OUTPUT,setOf("en"),"adapter",setOf("file"),runtimeAvailable=false)
  val i=com.sal7one.hearth.core.resources.ResourceInventory(CapabilityRegistry(listOf(m)),setOf(m.capability to m.id),emptyMap())
  assertEquals(setOf("en"),i.registry.languages(m.capability))
  assertTrue(CapabilityRouter(i).installed(m.capability,"en").isEmpty())
 }
}
