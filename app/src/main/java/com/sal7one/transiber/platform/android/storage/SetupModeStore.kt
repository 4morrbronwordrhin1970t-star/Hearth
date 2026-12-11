package com.sal7one.transiber.platform.android.storage

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class SetupMode { BASIC, ADVANCED }
object SetupModeStore {
    private const val STORE = "hearth-setup"
    fun current(context: Context): SetupMode = fromStored(UserPreferences.store(context, STORE).getString("mode", null))
    fun mode(context: Context): Flow<SetupMode> = UserPreferences.values(context, STORE).map { fromStored(it["mode"] as? String) }
    fun setMode(context: Context, mode: SetupMode) { UserPreferences.store(context, STORE).edit().putString("mode", mode.name).apply() }
    private fun fromStored(value: String?) = SetupMode.entries.firstOrNull { it.name == value } ?: SetupMode.BASIC
}
