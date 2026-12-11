package com.sal7one.transiber.platform.android.localization

internal fun UiText.note(choices: com.sal7one.transiber.features.captions.CaptionLanguageChoices): String =
    choices.localizedNote?.let { message(it) } ?: choices.note
