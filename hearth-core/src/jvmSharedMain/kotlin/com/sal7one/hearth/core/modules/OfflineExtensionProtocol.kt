package com.sal7one.hearth.core.modules

import kotlinx.serialization.json.*

/** Versioned IPC for separately installed, user-trusted offline providers.
 * Model packages remain data-only. Providers contain their own engine/runtime;
 * this protocol is independent of model architecture, language, and task kind.
 */
object OfflineExtensionProtocol {
    const val VERSION = 1
    const val SERVICE_ACTION = "com.sal7one.hearth.OFFLINE_EXTENSION_V1"
    const val DESCRIBE = 1
    const val EXECUTE = 2
    const val MAX_DESCRIPTOR_BYTES = 64 * 1024
    const val MAX_TEXT_BYTES = 64 * 1024
    const val MAX_MESSAGE_BYTES = 256 * 1024
    const val MAX_FILE_BYTES = 512L * 1024 * 1024
    const val TIMEOUT_MS = 600_000L
    private val identifier = Regex("[a-z][a-z0-9_.-]{0,79}")
    private val language = Regex("(?:[A-Za-z]{2,8}(?:-[A-Za-z0-9]{1,8}){0,6}|[xX](?:-[A-Za-z0-9]{1,8}){1,6})")
    private val mime = Regex("[a-zA-Z0-9.+_-]+/[a-zA-Z0-9.+_*-]+")
    private val filename = Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,119}")

    data class Operation(
        val id: String, val label: String, val kind: String, val input: String, val output: String,
        val inputMime: String, val outputMime: String, val outputName: String,
        val sources: List<String>, val targets: List<String>,
    )
    data class Descriptor(val id: String, val label: String, val operations: List<Operation>)
    data class Result(val text: String, val file: Boolean)

    private fun bytes(s: String) = s.toByteArray(Charsets.UTF_8).size
    private fun bounded(s: String, limit: Int, name: String): String {
        require(bytes(s) <= limit) { "$name exceeds $limit UTF-8 bytes" }
        return s
    }
    private fun JsonObject.text(key: String, max: Int = 160): String {
        val p = getValue(key).jsonPrimitive
        require(p.isString && p.content.isNotBlank() && p.content.none { Character.isISOControl(it) }) { "Invalid $key" }
        return bounded(p.content, max, key)
    }
    private fun JsonObject.version() {
        require(getValue("schemaVersion").jsonPrimitive.let { !it.isString && it.int == VERSION }) { "Unsupported offline extension protocol" }
    }
    private fun parse(raw: String, limit: Int): JsonObject = Json.parseToJsonElement(bounded(raw, limit, "JSON")).jsonObject
    private fun JsonObject.languages(key: String): List<String> {
        val values = getValue(key).jsonArray.map {
            require(it.jsonPrimitive.isString)
            it.jsonPrimitive.content
        }
        require(values.size <= 500 && values.distinct().size == values.size &&
            values.all { it == "auto" || language.matches(it) }) { "Invalid language declarations: $key" }
        return values
    }
    fun parseDescriptor(raw: String): Descriptor {
        val d = parse(raw, MAX_DESCRIPTOR_BYTES)
        d.version()
        require(d.keys == setOf("schemaVersion", "id", "label", "operations"))
        val id = d.text("id", 80)
        require(identifier.matches(id))
        val operations = d.getValue("operations").jsonArray.map { item ->
            val o = item.jsonObject
            require(o.keys == setOf("id", "label", "kind", "input", "output", "inputMime", "outputMime", "outputName", "sources", "targets"))
            val op = Operation(o.text("id", 80), o.text("label"), o.text("kind", 80), o.text("input", 8),
                o.text("output", 8), o.text("inputMime", 100), o.text("outputMime", 100),
                o.text("outputName", 120), o.languages("sources"), o.languages("targets"))
            require(identifier.matches(op.id) && identifier.matches(op.kind))
            require(op.input in setOf("text", "file") && op.output in setOf("text", "file"))
            require(mime.matches(op.inputMime) && mime.matches(op.outputMime) && filename.matches(op.outputName) &&
                !op.outputName.endsWith('.') && op.outputName.substringBefore('.').uppercase() !in
                (setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }))
            require(op.input != "text" || op.inputMime == "text/plain")
            require(op.output != "text" || op.outputMime == "text/plain")
            require("auto" !in op.targets)
            require(op.outputName.lowercase() !in setOf("input.bin", "request.json", "response.json"))
            op
        }
        require(operations.size in 1..64 && operations.map { it.id }.distinct().size == operations.size)
        return Descriptor(id, d.text("label"), operations)
    }
    fun request(op: Operation, source: String, target: String, text: String): String {
        fun verifyLanguage(value: String, allowed: List<String>, auto: Boolean) {
            if (allowed.isNotEmpty()) require(value in allowed) { "Language $value is not declared by this operation" }
            else require(value.isEmpty() || language.matches(value) || auto && value == "auto") { "Invalid language code" }
        }
        verifyLanguage(source, op.sources, true); verifyLanguage(target, op.targets, false)
        require(op.input != "file" || text.isEmpty()) { "File operations must not carry hidden text" }
        bounded(text, MAX_TEXT_BYTES, "Text")
        return bounded(buildJsonObject {
            put("schemaVersion", VERSION); put("operation", op.id); put("source", source); put("target", target); put("text", text)
        }.toString(), MAX_MESSAGE_BYTES, "Request")
    }
    fun parseResult(op: Operation, raw: String): Result {
        val r = parse(raw, MAX_MESSAGE_BYTES)
        r.version()
        val success = r.getValue("ok").jsonPrimitive
        require(!success.isString)
        if (!success.boolean) {
            require(r.keys == setOf("schemaVersion", "ok", "error"))
            throw IllegalStateException(bounded(r.getValue("error").jsonPrimitive.content, 4096, "Provider error"))
        }
        require(r.keys == setOf("schemaVersion", "ok", "text", "file"))
        val text = r.getValue("text").jsonPrimitive
        val file = r.getValue("file").jsonPrimitive
        require(text.isString && !file.isString && file.boolean == (op.output == "file")) { "Provider returned the wrong output type" }
        return Result(bounded(text.content, MAX_TEXT_BYTES, "Provider text"), file.boolean)
    }
}
