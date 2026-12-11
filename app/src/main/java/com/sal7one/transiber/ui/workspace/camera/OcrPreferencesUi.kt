package com.sal7one.transiber.ui.workspace.camera

import com.sal7one.transiber.features.ocr.OcrSelection
import com.sal7one.transiber.platform.android.storage.ocr.OcrPreferences

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.sal7one.transiber.platform.android.runtime.ByokPolicy

@Composable internal fun rememberOcrPreferences(workspace:Boolean=false): Pair<OcrSelection,OcrPreferences> {
    val context=LocalContext.current
    val store=remember(context,workspace) { OcrPreferences(context,workspace) }
    var selection by remember(store) { mutableStateOf(store.read()) }
    DisposableEffect(store) {
        val unsubscribe=store.observe { selection=store.read() }
        selection=store.read()
        onDispose { unsubscribe() }
    }
    return selection to store
}
