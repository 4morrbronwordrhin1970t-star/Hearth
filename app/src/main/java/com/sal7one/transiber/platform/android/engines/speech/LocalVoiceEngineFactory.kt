package com.sal7one.transiber.platform.android.engines.speech

import android.content.Context
import com.sal7one.transiber.platform.android.registry.speech.LocalVoiceFamilies

internal object LocalVoiceEngineFactory {
    fun open(context: Context,family: String) =
        checkNotNull(LocalVoiceFamilies.find(family)) { "Unknown speech model family: $family" }
            .createEngine(LocalVoiceFamilies.directory(context,family))
}
