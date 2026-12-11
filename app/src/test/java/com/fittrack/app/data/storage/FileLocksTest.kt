package com.fittrack.app.data.storage

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FileLocksTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun sameCanonicalFileSharesOneEntryEvenWithDifferentSpellings() {
        val locks = FileLocks()
        val a = File(tmp.root, "x.json")
        val b = File(tmp.root, "sub/../x.json")
        assertSame(locks.entryFor(a), locks.entryFor(b))
    }

    @Test
    fun differentFilesGetDifferentEntries() {
        val locks = FileLocks()
        val a = locks.entryFor(File(tmp.root, "a.json"))
        val b = locks.entryFor(File(tmp.root, "b.json"))
        assertTrue(a !== b)
    }

    @Test
    fun registryDoesNotGrowWithoutBoundWhenEntriesAreUnused() {
        val locks = FileLocks()
        repeat(5_000) { locks.entryFor(File(tmp.root, "f$it.json")) }
        repeat(20) {
            System.gc()
            // lookups trigger the periodic purge of cleared references
            repeat(64) { i -> locks.entryFor(File(tmp.root, "probe$i.json")) }
        }
        assertTrue("registry size ${locks.registrySize()}", locks.registrySize() < 1_000)
    }

    @Test
    fun entriesInUseAreNeverDroppedSoStoresAlwaysShareTheLock() {
        val locks = FileLocks()
        val held = locks.entryFor(File(tmp.root, "keep.json"))
        repeat(10) {
            System.gc()
            repeat(64) { i -> locks.entryFor(File(tmp.root, "noise$i.json")) }
            assertSame(held, locks.entryFor(File(tmp.root, "keep.json")))
        }
    }

    @Test
    fun multiFileLockingAcquiresInConsistentOrderSoOppositeOrdersDoNotDeadlock() = runBlocking {
        val locks = FileLocks()
        val a = File(tmp.root, "a.json")
        val b = File(tmp.root, "b.json")
        val counter = java.util.concurrent.atomic.AtomicInteger()
        withTimeout(10_000) {
            coroutineScope {
                (1..50).map { i ->
                    async(Dispatchers.Default) {
                        locks.withLocks(if (i % 2 == 0) listOf(a, b) else listOf(b, a)) { counter.incrementAndGet() }
                    }
                }.forEach { it.await() }
            }
        }
        assertEquals(50, counter.get())
    }

    @Test
    fun withLocksToleratesDuplicates() = runTest {
        val locks = FileLocks()
        val a = File(tmp.root, "a.json")
        assertEquals(1, locks.withLocks(listOf(a, a, File(tmp.root, "./a.json"))) { 1 })
    }
}
