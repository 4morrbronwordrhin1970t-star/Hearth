package com.sal7one.hearth.desktop.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.security.MessageDigest
import java.util.prefs.Preferences

/** Durable registrations contain paths only, never implicit code-execution permission. */
class DesktopExtensionRegistry(
    private val preferences: Preferences = Preferences.userNodeForPackage(DesktopExtensionHost::class.java).node("offline-providers-v1"),
) {
    private val mutable = MutableStateFlow(runCatching {
        preferences.keys().mapNotNull { preferences.get(it,null) }.distinct().sorted()
    }.getOrDefault(emptyList()))
    val paths = mutable.asStateFlow()
    private fun key(path: String) = MessageDigest.getInstance("SHA-256")
        .digest(path.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    suspend fun open(path: Path, register: Boolean): DesktopExtensionHost.Provider = withContext(Dispatchers.IO) {
        val provider = DesktopExtensionHost.inspect(path)
        if (register) {
            val value = provider.root.toString()
            require(mutable.value.size < 128 || value in mutable.value) { "Provider library is full" }
            preferences.put(key(value),value); preferences.flush()
            mutable.value = (mutable.value + value).distinct().sorted()
        }
        provider
    }
    fun forget(path: String) {
        preferences.remove(key(path)); preferences.flush()
        mutable.value = mutable.value.filterNot { it == path }
    }
}
