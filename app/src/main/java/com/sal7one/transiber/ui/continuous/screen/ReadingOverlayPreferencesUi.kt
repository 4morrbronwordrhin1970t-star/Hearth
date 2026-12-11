package com.sal7one.transiber.ui.continuous.screen

import com.sal7one.transiber.features.screen.ReadingOverlaySettings
import com.sal7one.transiber.platform.android.storage.screen.ReadingOverlayPreferences

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.sal7one.transiber.platform.android.storage.UserPreferences
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@Composable
internal fun rememberReadingOverlaySettings(): Pair<ReadingOverlaySettings, ReadingOverlayPreferences> {
    val context = LocalContext.current.applicationContext
    val preferences = remember(context) { ReadingOverlayPreferences(context) }
    val changes = remember(preferences) { preferences.values() }
    val settings by changes.collectAsState(initial = preferences.read())
    return settings to preferences
}
