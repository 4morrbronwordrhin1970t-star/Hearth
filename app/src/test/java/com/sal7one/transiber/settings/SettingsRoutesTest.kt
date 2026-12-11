package com.sal7one.transiber.settings

import com.sal7one.transiber.ui.settings.SettingsRoutes

import org.junit.Assert.*
import org.junit.Test

class SettingsRoutesTest {
    @Test fun settingsAndAllDescendantsHaveNoGlobalGear() {
        for (page in listOf(1,2,3,4,5,6,8,9,12,13,14,15,16,17))
            assertTrue("page $page", SettingsRoutes.isSettingsSurface(page))
        for (page in listOf(0,7,10,11))
            assertFalse("page $page", SettingsRoutes.isSettingsSurface(page))
    }

    @Test fun oldOfflineLinksOpenTheCorrespondingRealTab() {
        assertEquals("Speech",SettingsRoutes.legacyOfflineSection(4))
        assertEquals("Translation",SettingsRoutes.legacyOfflineSection(9))
        assertEquals("Voices",SettingsRoutes.legacyOfflineSection(12))
        assertNull(SettingsRoutes.legacyOfflineSection(3))
    }
}
