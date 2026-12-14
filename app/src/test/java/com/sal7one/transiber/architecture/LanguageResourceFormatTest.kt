package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.registry.LanguageResourceCatalog
import com.sal7one.hearth.core.registry.SyntaxResourceCatalog
import com.sal7one.hearth.core.registry.UnderstandingResource
import com.sal7one.transiber.platform.android.resources.formats.AndroidLanguageResourceFormats
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets
import org.junit.Assert.*
import org.junit.Test

class LanguageResourceFormatTest {
    @Test fun everyLexicalCatalogEntryUsesTheRegisteredFormat() {
        assertTrue(LanguageResourceCatalog.packs.isNotEmpty())
        for(pack in LanguageResourceCatalog.packs){
            val binding=checkNotNull(AndroidLanguageResourceFormats.find(pack.id))
            assertEquals(pack.filename,binding.filename)
            if(pack.downloadable){
                val asset=checkNotNull(binding.asset)
                assertEquals(pack.url,asset.url)
                assertEquals(pack.bytes,asset.bytes)
                assertEquals(pack.sha256,asset.sha256)
                assertEquals(pack.installedBytes,asset.installedBytes)
                assertEquals(asset,DownloadAssets.find(pack.id))
            }else{
                assertNull(binding.asset)
                assertNull(DownloadAssets.find(pack.id))
                assertTrue(pack.descriptors().all{it.assets.isEmpty() && it.provenance.pins.isEmpty()})
            }
        }
    }
    @Test fun everySyntaxCatalogEntryUsesTheRegisteredFormat() {
        assertTrue(SyntaxResourceCatalog.packs.isNotEmpty())
        for(pack in SyntaxResourceCatalog.packs){
            val binding=checkNotNull(AndroidLanguageResourceFormats.find(pack.id))
            assertEquals(pack.filename,binding.filename)
            assertEquals(pack.url,checkNotNull(binding.asset).url)
            assertEquals(pack.bytes,checkNotNull(binding.asset).bytes)
            assertEquals(pack.sha256,checkNotNull(binding.asset).sha256)
            assertEquals(binding.asset,DownloadAssets.find(pack.id))
        }
    }
    @Test fun understandingUsesTheSameCatalogPinAndUnknownFormatIsNotFabricated() {
        val binding=checkNotNull(AndroidLanguageResourceFormats.find(UnderstandingResource.id))
        assertEquals(UnderstandingResource.filename,binding.filename)
        assertEquals(UnderstandingResource.url,checkNotNull(binding.asset).url)
        assertEquals(UnderstandingResource.bytes,checkNotNull(binding.asset).bytes)
        assertEquals(UnderstandingResource.sha256,checkNotNull(binding.asset).sha256)
        assertEquals(binding.asset,DownloadAssets.find(UnderstandingResource.id))
        assertNull(AndroidLanguageResourceFormats.find("unknown-resource-fixture"))
    }
}
