package com.sal7one.transiber.ui.workspace

import com.sal7one.transiber.platform.android.storage.translation.TypedTranslationPreferences
import com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.sal7one.transiber.platform.android.storage.UserPreferences
import kotlinx.coroutines.flow.map

@Composable
internal fun rememberTypedTranslationPreferences(): TypedTranslationPreferences {
    val context = LocalContext.current.applicationContext
    val changes = remember(context) { TypedTranslationSettings.values(context) }
    val preferences by changes.collectAsState(initial = TypedTranslationSettings.current(context))
    return preferences
}
