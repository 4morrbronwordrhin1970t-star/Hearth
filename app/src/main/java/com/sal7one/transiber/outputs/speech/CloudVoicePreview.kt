package com.sal7one.transiber.outputs.speech

import android.content.Context
import android.media.AudioManager
import com.sal7one.transiber.platform.android.engines.cloud.CloudTtsSpeaker
import com.sal7one.transiber.platform.android.storage.cloud.CloudVoiceStore

/** The same speaker contract is used by captions, workspace output and voice previews. */
internal fun cloudVoicePreview(context:Context,onError:(String)->Unit,onPlaying:(Boolean)->Unit):CaptionSpeaker {
    val app=context.applicationContext
    return CloudTtsSpeaker({CloudVoiceStore.config(app)},{CloudVoiceStore.key(app,it)},onError,
        app.cacheDir,app.getSystemService(AudioManager::class.java),onPlaying)
}
