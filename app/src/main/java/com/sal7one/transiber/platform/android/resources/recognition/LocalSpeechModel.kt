package com.sal7one.transiber.platform.android.resources.recognition

import com.sal7one.common_jni.speech.SpeechProfile
import java.io.File

internal data class LocalSpeechModel(val id: String, val profile: SpeechProfile, val root: File)
internal data class LocalSpeechModelSnapshot(val models: List<LocalSpeechModel>, val issues: List<String>)

