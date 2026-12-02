package com.sal7one.common_jni.translation

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

/**
 * Owns the adapter between a verified model package and the installed CT2 JNI protocol.
 * Protocol 2 binaries distributed before native mode 6 support accept mode 0 only for
 * Marian models. The Latin adapter inserts the exact publisher language token before
 * normal SentencePiece encoding, without changing the installed model or its manifest.
 */
internal class Ct2RuntimeInput private constructor(
    val directory: File,
    val nativeMode: Int,
    private val prefix: String?,
    private val temporary: Boolean,
) : AutoCloseable {
    fun encode(text: String): String {
        val tag = prefix ?: return text
        require(!text.contains(tag)) { "The input contains a reserved model language marker." }
        return "$tag $text"
    }

    override fun close() {
        if (temporary) directory.deleteRecursively()
    }

    companion object {
        const val LATIN_TAG = ">>lat_Latn<<"

        fun prepare(root: File, spec: Ct2ModelSpec): Ct2RuntimeInput {
            if (spec.tokenizerMode != 6) {
                require(spec.tokenizerMode in 0..5) { "Unsupported CT2 model adapter" }
                return Ct2RuntimeInput(root, spec.tokenizerMode, null, false)
            }
            require(spec.sources == setOf("en") && spec.targets == setOf("la")) {
                "The Latin Marian adapter requires English → Latin."
            }
            // All original files have been verified by the session before this call.
            val work = Files.createTempDirectory(requireNotNull(root.parentFile).toPath(), ".ct2-session-").toFile()
            try {
                val source = File(root, "src.spm.model")
                require(source.length() in 1..16_777_216) { "Invalid source tokenizer size" }
                File(work, source.name).writeBytes(MarianPrefixTokenizer.derive(source.readBytes(), LATIN_TAG))
                // Hard links avoid downloading or copying the large installed model weights.
                spec.files.filter { it.name != source.name }.forEach { part ->
                    val original = File(root, part.name)
                    Files.createLink(File(work, part.name).toPath(), original.toPath())
                }
                return Ct2RuntimeInput(work, 0, LATIN_TAG, true)
            } catch (error: Throwable) {
                work.deleteRecursively()
                throw error
            }
        }
    }
}

/**
 * SentencePiece ModelProto transformation. Add one USER_DEFINED piece for the target
 * token and disable the leading dummy space. The explicit separator after the token
 * produces the same original word-boundary pieces as mode 6's native prefix insertion.
 * Unknown fields are preserved byte for byte. Original tokenizer bytes remain immutable.
 */
internal object MarianPrefixTokenizer {
    private data class Field(val number: Int, val wire: Int, val value: ByteArray, val raw: ByteArray)
    private fun varint(value: Long): ByteArray {
        var n = value
        val out = ByteArrayOutputStream()
        while (n >= 128) { out.write(((n and 127) or 128).toInt()); n = n ushr 7 }
        out.write(n.toInt())
        return out.toByteArray()
    }
    private fun fields(data: ByteArray): List<Field> {
        var pos = 0
        fun read(): Long {
            var v = 0L
            for (shift in 0..63 step 7) {
                require(pos < data.size) { "Truncated tokenizer protobuf" }
                val b = data[pos++].toInt() and 255
                v = v or ((b and 127).toLong() shl shift)
                if (b < 128) return v
            }
            error("Invalid tokenizer protobuf varint")
        }
        val result = mutableListOf<Field>()
        while (pos < data.size) {
            val start = pos
            val key = read()
            val number = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            require(number > 0)
            val valueStart: Int
            when (wire) {
                0 -> { valueStart = pos; read() }
                1, 5 -> { valueStart = pos; pos += if (wire == 1) 8 else 4 }
                2 -> {
                    val size = read()
                    require(size in 0..(data.size - pos).toLong())
                    valueStart = pos; pos += size.toInt()
                }
                else -> error("Unsupported tokenizer protobuf field")
            }
            require(pos <= data.size)
            result += Field(number, wire, data.copyOfRange(valueStart, pos), data.copyOfRange(start, pos))
        }
        return result
    }
    private fun message(number: Int, bytes: ByteArray): ByteArray =
        varint((number * 8 + 2).toLong()) + varint(bytes.size.toLong()) + bytes

    fun derive(original: ByteArray, tag: String): ByteArray {
        val parts = fields(original)
        require(parts.count { it.number == 3 && it.wire == 2 } == 1) { "Missing SentencePiece normalizer" }
        require(parts.filter { it.number == 1 && it.wire == 2 }.none { part ->
            fields(part.value).any { it.number == 1 && it.value.toString(Charsets.UTF_8) == tag }
        }) { "Unexpected existing target marker in tokenizer" }
        val out = ByteArrayOutputStream()
        for (part in parts) {
            if (part.number == 3 && part.wire == 2) {
                val norm = ByteArrayOutputStream()
                fields(part.value).filter { it.number != 3 }.forEach { norm.write(it.raw) }
                // NormalizerSpec.add_dummy_prefix = false.
                norm.write(byteArrayOf(24, 0))
                out.write(message(3, norm.toByteArray()))
            } else out.write(part.raw)
        }
        // SentencePiece.piece (1), score (2, fixed32), type (3, USER_DEFINED = 4).
        val piece = message(1, tag.toByteArray(Charsets.UTF_8)) + byteArrayOf(21, 0, 0, 0, 0, 24, 4)
        out.write(message(1, piece))
        return out.toByteArray()
    }
}
