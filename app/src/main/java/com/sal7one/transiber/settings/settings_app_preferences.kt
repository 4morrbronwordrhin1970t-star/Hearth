package com.sal7one.transiber.settings

import com.sal7one.transiber.R as UiR
import com.sal7one.transiber.i18n.rememberUiText

import androidx.compose.runtime.Composable

/** Common settings stay direct links rather than another collapsed section. */
@Composable
internal fun SettingsAppPreferences(onAppearance: () -> Unit, onShortcuts: () -> Unit) {
    val uiText = rememberUiText()
    SettingsSection {
        com.sal7one.transiber.i18n.AppLanguageSettings()
        SettingsLink(uiText(UiR.string.ui_appearance_navigation_433af), uiText(UiR.string.ui_themes_light_or_dark_simple_home_or_classic_tabs_24bee), onAppearance)
        SettingsLink(uiText(UiR.string.overlay_shortcuts_title), uiText(UiR.string.overlay_shortcuts_detail), onShortcuts)
    }
}
