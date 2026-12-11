package com.sal7one.transiber.ui.i18n

import com.sal7one.transiber.R
import com.sal7one.transiber.platform.android.localization.UiText

internal fun UiText.label(value: com.sal7one.transiber.ui.MainTab): String = this(when (value) {
    com.sal7one.transiber.ui.MainTab.CAPTIONS -> R.string.label_maintab_captions_label
    com.sal7one.transiber.ui.MainTab.TALK -> R.string.label_maintab_talk_label
    com.sal7one.transiber.ui.MainTab.TRANSLATE -> R.string.label_maintab_translate_label
    com.sal7one.transiber.ui.MainTab.CAMERA -> R.string.label_maintab_camera_label
    com.sal7one.transiber.ui.MainTab.SETTINGS -> R.string.label_maintab_settings_label
})

internal fun UiText.title(value: com.sal7one.transiber.ui.MainTab): String = this(when (value) {
    com.sal7one.transiber.ui.MainTab.CAPTIONS -> R.string.label_maintab_captions_title
    com.sal7one.transiber.ui.MainTab.TALK -> R.string.label_maintab_talk_title
    com.sal7one.transiber.ui.MainTab.TRANSLATE -> R.string.label_maintab_translate_title
    com.sal7one.transiber.ui.MainTab.CAMERA -> R.string.label_maintab_camera_title
    com.sal7one.transiber.ui.MainTab.SETTINGS -> R.string.label_maintab_settings_title
})

internal fun UiText.label(value: com.sal7one.transiber.ui.theme.ThemeMode): String = this(when (value) {
    com.sal7one.transiber.ui.theme.ThemeMode.SYSTEM -> R.string.label_thememode_system_label
    com.sal7one.transiber.ui.theme.ThemeMode.LIGHT -> R.string.label_thememode_light_label
    com.sal7one.transiber.ui.theme.ThemeMode.DARK -> R.string.label_thememode_dark_label
})

internal fun UiText.label(value: com.sal7one.transiber.ui.theme.AccentPreset): String = this(when (value) {
    com.sal7one.transiber.ui.theme.AccentPreset.CLEAN -> R.string.label_accentpreset_clean_label
    com.sal7one.transiber.ui.theme.AccentPreset.INK -> R.string.label_accentpreset_ink_label
    com.sal7one.transiber.ui.theme.AccentPreset.SKY -> R.string.label_accentpreset_sky_label
    com.sal7one.transiber.ui.theme.AccentPreset.OCEAN -> R.string.label_accentpreset_ocean_label
    com.sal7one.transiber.ui.theme.AccentPreset.EMBER -> R.string.label_accentpreset_ember_label
    com.sal7one.transiber.ui.theme.AccentPreset.FOREST -> R.string.label_accentpreset_forest_label
    com.sal7one.transiber.ui.theme.AccentPreset.AMETHYST -> R.string.label_accentpreset_amethyst_label
})

internal fun UiText.description(value: com.sal7one.transiber.ui.theme.AccentPreset): String = this(when (value) {
    com.sal7one.transiber.ui.theme.AccentPreset.CLEAN -> R.string.label_accentpreset_clean_description
    com.sal7one.transiber.ui.theme.AccentPreset.INK -> R.string.label_accentpreset_ink_description
    com.sal7one.transiber.ui.theme.AccentPreset.SKY -> R.string.label_accentpreset_sky_description
    com.sal7one.transiber.ui.theme.AccentPreset.OCEAN -> R.string.label_accentpreset_ocean_description
    com.sal7one.transiber.ui.theme.AccentPreset.EMBER -> R.string.label_accentpreset_ember_description
    com.sal7one.transiber.ui.theme.AccentPreset.FOREST -> R.string.label_accentpreset_forest_description
    com.sal7one.transiber.ui.theme.AccentPreset.AMETHYST -> R.string.label_accentpreset_amethyst_description
})

internal fun UiText.label(value: com.sal7one.transiber.ui.theme.NavigationLayout): String = this(when (value) {
    com.sal7one.transiber.ui.theme.NavigationLayout.SIMPLE -> R.string.label_navigationlayout_simple_label
    com.sal7one.transiber.ui.theme.NavigationLayout.TABS -> R.string.label_navigationlayout_tabs_label
})

internal fun UiText.label(value: com.sal7one.transiber.ui.settings.SettingsLocation): String = this(when (value) {
    com.sal7one.transiber.ui.settings.SettingsLocation.LOCAL -> R.string.label_settingslocation_local_label
    com.sal7one.transiber.ui.settings.SettingsLocation.CLOUD -> R.string.label_settingslocation_cloud_label
})

internal fun UiText.label(value: com.sal7one.transiber.ui.settings.SettingsFeature): String = this(when (value) {
    com.sal7one.transiber.ui.settings.SettingsFeature.SPEECH -> R.string.label_settingsfeature_speech_label
    com.sal7one.transiber.ui.settings.SettingsFeature.TRANSLATION -> R.string.label_settingsfeature_translation_label
    com.sal7one.transiber.ui.settings.SettingsFeature.VOICES -> R.string.label_settingsfeature_voices_label
    com.sal7one.transiber.ui.settings.SettingsFeature.CAMERA -> R.string.label_settingsfeature_camera_label
})

internal fun UiText.label(value: com.sal7one.transiber.ui.components.CapabilityStatus): String = this(when (value) {
    com.sal7one.transiber.ui.components.CapabilityStatus.READY -> R.string.label_capabilitystatus_ready_label
    com.sal7one.transiber.ui.components.CapabilityStatus.SETUP_NEEDED -> R.string.label_capabilitystatus_setup_needed_label
    com.sal7one.transiber.ui.components.CapabilityStatus.PARTLY_READY -> R.string.label_capabilitystatus_partly_ready_label
    com.sal7one.transiber.ui.components.CapabilityStatus.UNAVAILABLE -> R.string.label_capabilitystatus_unavailable_label
})

