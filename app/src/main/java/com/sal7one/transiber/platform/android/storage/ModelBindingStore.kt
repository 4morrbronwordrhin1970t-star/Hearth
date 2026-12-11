package com.sal7one.transiber.platform.android.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Private copy availability and original document access are separate facts. */
enum class ModelSourceAccess { NOT_RECORDED, GRANT_RETAINED_NOT_PROBED, GRANT_MISSING }
data class ModelBindingCheck(val modelId: String, val paths: List<String>, val available: Boolean,
    val error: String? = null, val changedSinceImport: Boolean = false, val sourceUri: String? = null,
    val sourceAccess: ModelSourceAccess = ModelSourceAccess.NOT_RECORDED,
    /** Missing setup requirements are not evidence that an installed copy broke. */
    val installationRecorded: Boolean = true)

data class ModelSourceCheck(val readable: Boolean, val bytes: Long? = null, val error: String? = null)
internal data class SourceBinding(val id: String, val sourceUri: String?, val paths: List<BoundModelPath>, val error: String? = null)

internal object ModelBindingStore {
    const val STORE = "model-source-bindings"
    val mutableChecks = MutableStateFlow<List<ModelBindingCheck>>(emptyList())
    val checks = mutableChecks.asStateFlow()
    val bindingMutex = Mutex()

    /** Call only after the ordinary pinned/TOFU import has succeeded. */
    suspend fun recordImported(context: Context, modelId: String, source: Uri, artifactPaths: List<File>) = withContext(Dispatchers.IO) {
        bindingMutex.withLock {
            require(source.scheme == "content") { "Model source must be a selected document" }
            require(source.toString().length <= 8192) { "Model source URI is too long" }
            require(artifactPaths.isNotEmpty() && artifactPaths.size <= 32) { "A model binding requires 1..32 private paths" }
            // Persist the grant when the provider supports it. The verified private
            // copy remains usable when an original source cannot retain a grant.
            try { context.contentResolver.takePersistableUriPermission(source, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) { /* Report GRANT_MISSING independently of private copy availability. */ }
            val binding = SourceBinding(modelId, source.toString(), artifactPaths.map { ModelPathSnapshots.capture(context.filesDir, it) })
            save(context, binding)
            val states=binding.paths.map{ModelPathSnapshots.check(context.filesDir,it)}
            val granted=context.contentResolver.persistedUriPermissions.any{it.isReadPermission && it.uri.toString()==binding.sourceUri}
            val result=ModelBindingCheck(modelId,binding.paths.map{it.path},states.all{it.available},
                states.firstOrNull{!it.available}?.error,states.any{it.changed},binding.sourceUri,
                if(granted)ModelSourceAccess.GRANT_RETAINED_NOT_PROBED else ModelSourceAccess.GRANT_MISSING)
            mutableChecks.value=(mutableChecks.value.filterNot{it.modelId==modelId}+result).sortedBy{it.modelId}
        }
    }
    suspend fun forget(context: Context, modelId: String) = withContext(Dispatchers.IO) {
        bindingMutex.withLock {
            check(UserPreferences.store(context, STORE).edit().remove(modelId).commit()) { "Could not remove model source binding" }
            mutableChecks.value = mutableChecks.value.filterNot { it.modelId == modelId }
        }
    }
    fun save(context: Context, binding: SourceBinding) {
        require(binding.id.isNotBlank() && binding.id.length <= 512 && '\u0000' !in binding.id) { "Invalid model binding id" }
        check(UserPreferences.store(context, STORE).edit().putString(binding.id, encode(binding).toString()).commit()) { "Could not save model source binding" }
    }
    fun read(context: Context): List<SourceBinding> = UserPreferences.store(context, STORE).all.map { (id, value) -> try {
        val raw = value as? String ?: error("Invalid model binding: $id")
        require(raw.length <= 4 * 1024 * 1024) { "Model binding is too large: $id" }
        val json = JSONObject(raw)
        require(json.getInt("version") == 1) { "Unsupported model binding: $id" }
        val paths = json.getJSONArray("paths")
        require(paths.length() in 1..32) { "Invalid model binding path count: $id" }
        SourceBinding(id, json.optString("sourceUri").takeIf { it.isNotBlank() }, (0 until paths.length()).map { i ->
            val path = paths.getJSONObject(i); val files = path.getJSONArray("files")
            require(files.length() <= ModelPathSnapshots.MAX_FILES) { "Model binding has too many files: $id" }
            BoundModelPath(path.getString("path"), path.getBoolean("directory"), path.getLong("bytes"), (0 until files.length()).map { j ->
                val file = files.getJSONObject(j)
                BoundModelFile(file.getString("relative"), file.getLong("bytes"), file.getLong("modified"))
            }, path.optString("error").takeIf { it.isNotBlank() })
        })
    } catch (error: Exception) {
        SourceBinding(id, null, emptyList(), "Saved model binding is invalid: ${error.message ?: error.toString()}. Import or locate this model again.")
    }
    }
    fun encode(binding: SourceBinding) = JSONObject().put("version", 1).put("sourceUri", binding.sourceUri.orEmpty())
        .put("paths", JSONArray(binding.paths.map { path -> JSONObject().put("path", path.path).put("directory", path.directory).put("bytes", path.bytes)
            .put("error", path.error.orEmpty())
            .put("files", JSONArray(path.files.map { JSONObject().put("relative", it.relative).put("bytes", it.bytes).put("modified", it.modified) })) }))
}
