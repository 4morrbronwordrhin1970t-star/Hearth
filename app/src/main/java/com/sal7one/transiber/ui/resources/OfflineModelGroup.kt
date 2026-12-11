package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.R

/** Capability is a stable navigation identity; a language is only a model attribute. */
internal enum class OfflineModelGroup(val title: Int, val detail: Int) {
    TRANSLATION(R.string.v9_group_translation, R.string.v9_group_translation_detail),
    RECOGNITION(R.string.v9_group_speech, R.string.v9_group_speech_detail),
    CAMERA(R.string.v9_group_camera, R.string.v9_group_camera_detail),
    READ_ALOUD(R.string.v9_group_voice, R.string.v9_group_voice_detail),
}
