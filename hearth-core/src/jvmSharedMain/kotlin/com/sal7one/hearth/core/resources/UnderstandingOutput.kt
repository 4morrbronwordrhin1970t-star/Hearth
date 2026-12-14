package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.tasks.LanguageExplanation
import kotlinx.serialization.json.*

/** One strict output contract for every instruction-model adapter. */
object UnderstandingOutput {
    fun parse(raw:String,source:String):LanguageExplanation {
        require(raw.length<=12000){"Understanding output exceeds limit"}
        val text=raw.trim()
        val body=if(text.startsWith("```")){
            val lines=text.lines()
            require(lines.size>=3 && lines.first().trim().lowercase() in setOf("```json","```") && lines.last()=="```"){
                "Incomplete explanation JSON block"
            }
            lines.drop(1).dropLast(1).joinToString("\n")
        }else text
        val obj=try{Json.parseToJsonElement(body).jsonObject}
            catch(e:IllegalArgumentException){throw IllegalArgumentException("Invalid explanation JSON",e)}
        require(obj.keys.all{it in setOf("meaning","grammar","tone","alternative")}){"Unknown explanation field"}
        fun field(key:String):String {
            val value=obj[key]?:return ""
            require(value is JsonPrimitive && value.isString && value.content.length<=1600){"Invalid explanation field: $key"}
            require(value.content.none{it.code<32 && it !in "\n\t\r"}){"Invalid control character in explanation"}
            return value.content.trim()
        }
        val meaning=field("meaning")
        require(meaning.isNotBlank()){"Missing explanation meaning"}
        return LanguageExplanation(meaning,field("grammar"),field("tone"),field("alternative"),source)
    }
}
