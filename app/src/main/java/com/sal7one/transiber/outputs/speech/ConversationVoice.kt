package com.sal7one.transiber.outputs.speech

import com.sal7one.transiber.features.conversation.ConversationTurn

import android.content.Context
import com.sal7one.transiber.outputs.speech.VoicePlayer

/** Traveler modes use the same selected Android/local/server voice as Hearth's text tools. */
internal class ConversationVoice(context: Context, changed: (Boolean,String?)->Unit) : AutoCloseable {
    private val player=VoicePlayer(context,languageVoices=true,changed=changed)
    fun speak(turn: ConversationTurn,system: Boolean?=null)=player.speak(turn.translation,turn.target,
        when(system){true->com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.SYSTEM;false->com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.CUSTOM;null->com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.DEFAULT})
    fun stop()=player.stop()
    override fun close()=player.close()
}
