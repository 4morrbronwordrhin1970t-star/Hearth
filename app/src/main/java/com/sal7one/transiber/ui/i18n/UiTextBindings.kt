package com.sal7one.transiber.ui.i18n

import com.sal7one.transiber.platform.android.localization.AppLocale
import com.sal7one.transiber.platform.android.localization.UiText
import com.sal7one.transiber.platform.android.localization.uiText

import android.content.Context
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun rememberUiText(): UiText {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val revision by AppLocale.revision.collectAsState()
    return remember(context, configuration, revision) { context.uiText() }
}

/** Service Compose windows do not have an AppCompatActivity to supply RTL configuration. */
@Composable
fun UiLocaleProvider(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val revision by AppLocale.revision.collectAsState()
    val localized = remember(context, configuration, revision) { ContextCompat.getContextForLanguage(context) }
    val direction = if (localized.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL)
        androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr
    CompositionLocalProvider(LocalContext provides localized,
        androidx.compose.ui.platform.LocalLayoutDirection provides direction, content = content)
}
