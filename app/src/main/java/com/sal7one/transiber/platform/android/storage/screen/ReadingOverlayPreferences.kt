package com.sal7one.transiber.platform.android.storage.screen

import com.sal7one.transiber.features.screen.ReadingOverlaySettings
import com.sal7one.transiber.inputs.screen.ReadingMotionExclusions

import android.content.Context
import com.sal7one.transiber.platform.android.storage.UserPreferences
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Uses Hearth's existing DataStore; no second preference file or competing state owner. */
internal class ReadingOverlayPreferences(context: Context) {
    private val app = context.applicationContext
    private val preferences get() = UserPreferences.store(app, "reading-overlay")
    fun read() = ReadingOverlaySettings.from(preferences.all)
    fun values() = UserPreferences.values(app, "reading-overlay")
        .map { ReadingOverlaySettings.from(it) }.distinctUntilChanged()
    fun update(change: (ReadingOverlaySettings) -> ReadingOverlaySettings) { write(change(read())) }
    fun write(value: ReadingOverlaySettings) {
        val next = value.bounded()
        preferences.edit().putString("mode", next.mode)
            .putLong("settle", next.settleMs).putLong("scan", next.scanMs)
            .putLong("refresh-cooldown", next.refreshCooldownMs).putString("change-sensitivity", next.changeSensitivity)
            .putBoolean("pass-through", next.passThrough).putBoolean("show-original", next.showOriginal)
            .putBoolean("translation-visible", next.translationVisible).putFloat("textSize", next.textSizeSp)
            .putBoolean("compact-handle", next.compactHandle)
            .putBoolean("replace-text", next.replaceText)
            .putInt("box-width-percent", next.boxWidthPercent).putInt("box-height-percent", next.boxHeightPercent)
            .putInt("box-background-argb", next.boxBackgroundArgb).putInt("box-text-argb", next.boxTextArgb)
            .putInt("box-opacity", next.boxOpacity)
            .putString("motion-exclusions", ReadingMotionExclusions.encode(next.motionExclusions)).apply()
    }
}
