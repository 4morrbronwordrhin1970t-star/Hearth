package com.sal7one.transiber.ui.settings

import com.sal7one.transiber.platform.android.storage.SetupMode
import com.sal7one.transiber.platform.android.storage.SetupModeStore

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Composable fun rememberSetupMode(): SetupMode {
    val context = LocalContext.current.applicationContext
    val source = remember(context) { SetupModeStore.mode(context) }
    val mode by source.collectAsState(initial = SetupModeStore.current(context))
    return mode
}
