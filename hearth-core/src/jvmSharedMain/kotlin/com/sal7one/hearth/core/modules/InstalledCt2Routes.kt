package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.EngineSelection
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import kotlinx.serialization.json.*

/** Snapshot installed CT2 selections, including their integrity pins, for one local job. */
object InstalledCt2Routes {
    const val KEY = "hearth.ct2.routes.v1"
    fun model(s: EngineSelection) = Routes.Model(s.modelId,
        s.options["sources"].orEmpty().split(',').filter(String::isNotBlank).toSet(),
        s.options["targets"].orEmpty().split(',').filter(String::isNotBlank).toSet())

    fun combine(preferred: EngineSelection, installed: List<EngineSelection>): EngineSelection {
        if (preferred.engineId != "marian-local") return preferred
        val choices = (listOf(preferred) + installed).filter {
            it.engineId == "marian-local" && it.modelPath.isNotBlank() && KEY !in it.options
        }.distinctBy { it.modelId }.take(128)
        if (choices.size < 2) return preferred
        val models = choices.map(::model)
        val encoded = buildJsonArray {
            choices.forEach { selection -> add(buildJsonObject {
                put("id", selection.modelId); put("path",selection.modelPath)
                putJsonObject("options") { selection.options.forEach { (key,value) -> put(key,value) } }
            }) }
        }.toString()
        return preferred.copy(options = preferred.options + mapOf(KEY to encoded,
            "sources" to models.flatMap { it.sources }.distinct().sorted().joinToString(","),
            "targets" to models.flatMap { it.targets }.distinct().sorted().joinToString(",")))
    }
    fun decode(raw: String): List<EngineSelection> {
        require(raw.length <= 2_000_000)
        val selections = Json.parseToJsonElement(raw).jsonArray.map { item ->
            val o = item.jsonObject
            val options = o.getValue("options").jsonObject.mapValues { it.value.jsonPrimitive.content }
            require(KEY !in options && options["profile"]?.toIntOrNull() in 0..6)
            EngineSelection("marian-local",o.getValue("id").jsonPrimitive.content,
                o.getValue("path").jsonPrimitive.content,options=options)
        }
        require(selections.size in 2..128 && selections.map { it.modelId }.distinct().size == selections.size)
        return selections
    }
}
