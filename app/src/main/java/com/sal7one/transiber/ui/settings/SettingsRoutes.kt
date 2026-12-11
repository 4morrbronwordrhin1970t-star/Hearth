package com.sal7one.transiber.ui.settings

/** Canonical phone settings routes. Legacy external IDs retain their meaning. */
internal object SettingsRoutes {
    private val surfaces = setOf(1, 2, 3, 4, 5, 6, 8, 9, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21, 22)
    fun isSettingsSurface(page: Int): Boolean = page in surfaces
    fun legacyOfflineSection(page: Int): String? = when (page) {
        4 -> "Speech"
        9 -> "Translation"
        12 -> "Voices"
        else -> null
    }
}
