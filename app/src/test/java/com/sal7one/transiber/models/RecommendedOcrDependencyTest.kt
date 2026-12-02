package com.sal7one.transiber.models

import com.sal7one.transiber.ocr.OcrCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

class RecommendedOcrDependencyTest {
    @Test fun addsMissingSharedDetectorWithoutDuplicatingInstalledOrActiveComponents() {
        val detector = OcrCatalog.detector.id
        val latin = OcrCatalog.profile("latin").asset.id
        val cjk = OcrCatalog.profile("cjk").asset.id
        assertEquals(setOf(latin, detector), OfflineModelLibrary.pendingSelection(setOf(latin), setOf(latin, detector)))
        assertEquals(setOf(latin), OfflineModelLibrary.pendingSelection(setOf(latin), setOf(latin)))
        assertEquals(setOf(latin, cjk, detector), OfflineModelLibrary.pendingSelection(setOf(latin, cjk), setOf(latin, cjk, detector)))
        assertEquals(emptySet<String>(), OfflineModelLibrary.pendingSelection(setOf(latin), setOf(detector)))
    }
}
