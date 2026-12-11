package com.sal7one.transiber.platform.android.localization

import android.content.Context
import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import kotlinx.coroutines.flow.MutableStateFlow

/** A resource snapshot, safe to capture in UI callbacks; never translates provider output. */
class UiText(private val resources: Resources) {
    val locale: java.util.Locale get() = resources.configuration.locales[0]
    operator fun invoke(@StringRes id: Int, vararg arguments: Any?): String =
        if (arguments.isEmpty()) resources.getString(id) else resources.getString(id, *arguments)
}

object AppLocale {
    internal val revision = MutableStateFlow(0)
    fun selected(): String = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    fun select(tag: String) {
        require(tag in setOf("", "en", "ar", "zh"))
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
        revision.value++
    }
}

/** Also works for service-owned windows on Android 9–12. No Activity is retained. */
fun Context.uiText(): UiText = UiText(ContextCompat.getContextForLanguage(this).resources)
