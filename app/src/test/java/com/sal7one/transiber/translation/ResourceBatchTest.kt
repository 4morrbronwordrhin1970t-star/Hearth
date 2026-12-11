package com.sal7one.transiber.translation

import com.sal7one.hearth.core.resources.*
import org.junit.Assert.*
import org.junit.Test

class ResourceBatchTest {
    @Test fun sharedAssetsAndAtomicPackageCountOnce() {
        val a=ResourceTransfer("a",100,500,"package")
        val b=ResourceTransfer("b",200,500,"package")
        val c=ResourceTransfer("c",50,70)
        val plan=ResourceBatch.plan(listOf(a,b,a,c),emptySet(),emptySet(),mapOf("a" to 40))
        assertEquals(310L,plan.remainingBytes)
        assertEquals(570L,plan.installationBytes)
        assertEquals(880L,plan.required(false,0))
        assertEquals(570L,plan.required(true,0))
    }
    @Test fun installedAndActiveNeverRequeue() {
        val list=listOf(ResourceTransfer("a",100,100),ResourceTransfer("b",100,100),ResourceTransfer("c",100,100))
        assertEquals(listOf("c"),ResourceBatch.plan(list,setOf("a"),setOf("b"),emptyMap()).transfers.map{it.id})
    }
    @Test fun activeTransfersStillReserveDisk() {
        val plan=ResourceBatch.plan(listOf(ResourceTransfer("a",100,200),ResourceTransfer("b",100,200)),
            emptySet(),setOf("a"),mapOf("a" to 40))
        assertEquals(listOf("b"),plan.transfers.map{it.id})
        assertEquals(160L,plan.remainingBytes)
        assertEquals(400L,plan.installationBytes)
    }
    @Test(expected=IllegalArgumentException::class) fun conflictingPinsFail() {
        ResourceBatch.plan(listOf(ResourceTransfer("a",1,2),ResourceTransfer("a",2,2)),emptySet(),emptySet(),emptyMap())
    }
    @Test fun sharedTransferCanInstallIntoDifferentPackages() {
        val plan=ResourceBatch.plan(listOf(ResourceTransfer("shared",100,200,"a"),ResourceTransfer("shared",100,300,"b")),
            emptySet(),emptySet(),emptyMap())
        assertEquals(1,plan.transfers.size)
        assertEquals(100L,plan.remainingBytes)
        assertEquals(500L,plan.installationBytes)
    }
}
