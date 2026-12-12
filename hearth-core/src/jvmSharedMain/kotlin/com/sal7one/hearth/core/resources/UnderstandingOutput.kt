package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.tasks.LanguageExplanation
import kotlinx.serialization.json.*

/** One strict output contract for every instruction-model adapter. */
object UnderstandingOutput {
    fun parse(raw:String,source:String):LanguageExplanation {
        require(raw.length<=12000){"Understanding output exceeds limit"}
        val obj=Json.parseToJsonElement(raw.trim()).jsonObject
        fun field(key:String):String {
            val value=obj[key]?:return ""
            require(value is JsonPrimitive && value.isString && value.content.length<=1600){"Invalid explanation field: $key"}
            return value.content
        }
        return LanguageExplanation(field("meaning"),field("grammar"),field("tone"),field("alternative"),source)
    }
}
