package com.fittrack.app.data.storage

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Uses real threads (Dispatchers.IO) so races would actually occur; coordination is via latches/deferreds, never sleeps. */
class JsonFileStoreConcurrencyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val spec = DocumentSpec(Counter.serializer())

    @Test
    fun concurrentUpdatesOnOneStoreLoseNothing() = runBlocking {
        val f = StorageFixture.realThreads(tmp.root)
        val store = f.store("profile.json", spec)
        val n = 200
        coroutineScope {
            (1..n).map { async(Dispatchers.Default) { store.update(initial = { Counter() }) { Counter(it.value + 1) } } }.awaitAll()
        }
        assertEquals(n, (store.read() as ReadResult.Loaded).value.value)
        assertEquals(n, (f.restarted().store("profile.json", spec).read() as ReadResult.Loaded).value.value)
    }

    @Test
    fun multipleStoreInstancesForTheSameFileShareOneLock() = runBlocking {
        val f = StorageFixture.realThreads(tmp.root)
        val stores = List(8) { f.store("profile.json", spec) }
        val perStore = 50
        coroutineScope {
            stores.map { s ->
                async(Dispatchers.Default) { repeat(perStore) { s.update(initial = { Counter() }) { Counter(it.value + 1) } } }
            }.awaitAll()
        }
        assertEquals(stores.size * perStore, (stores[0].read() as ReadResult.Loaded).value.value)
        assertEquals(1, f.locks.registrySize())
    }

    @Test
    fun updatesNeverOverlapInsideTheCriticalSection() = runBlocking {
        val f = StorageFixture.realThreads(tmp.root)
        val store = f.store("profile.json", spec)
        val inside = AtomicInteger()
        val maxInside = AtomicInteger()
        coroutineScope {
            (1..100).map {
                async(Dispatchers.Default) {
                    store.update(initial = { Counter() }) { c ->
                        maxInside.accumulateAndGet(inside.incrementAndGet()) { a, b -> maxOf(a, b) }
                        inside.decrementAndGet()
                        Counter(c.value + 1)
                    }
                }
            }.awaitAll()
        }
        assertEquals(1, maxInside.get())
    }

    @Test
    fun differentFilesProceedConcurrently() = runBlocking {
        // File A's update is parked inside its critical section; an update on file B must still complete.
        val f = StorageFixture.realThreads(tmp.root)
        val a = f.store("profile.json", spec)
        val b = f.store("meta.json", spec)
        val aInside = CountDownLatch(1)
        val releaseA = CountDownLatch(1)
        val aJob = async(Dispatchers.Default) {
            a.update(initial = { Counter() }) {
                aInside.countDown()
                check(releaseA.await(10, TimeUnit.SECONDS)) { "test did not release A" }
                Counter(it.value + 1)
            }
        }
        assertTrue(aInside.await(10, TimeUnit.SECONDS))
        withTimeout(10_000) { b.update(initial = { Counter() }) { Counter(it.value + 5) } }
        assertEquals(5, (b.read() as ReadResult.Loaded).value.value)
        releaseA.countDown()
        aJob.await()
        assertEquals(1, (a.read() as ReadResult.Loaded).value.value)
    }

    @Test
    fun sameFileOperationWaitsForTheLockHolder() = runBlocking {
        val f = StorageFixture.realThreads(tmp.root)
        val a1 = f.store("profile.json", spec)
        val a2 = f.store("profile.json", spec)
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = async(Dispatchers.Default) {
            a1.update(initial = { Counter() }) {
                inside.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                Counter(10)
            }
        }
        assertTrue(inside.await(10, TimeUnit.SECONDS))
        val waiter = async(Dispatchers.Default) { a2.update { Counter(it.value + 1) } }
        // The waiter cannot complete while the holder holds the lock.
        assertFalse(waiter.isCompleted)
        release.countDown()
        holder.await()
        assertEquals(11, waiter.await().value.value)
    }

    @Test
    fun cancellingAWaiterLeavesStateAndLockIntact() = runBlocking {
        val f = StorageFixture.realThreads(tmp.root)
        val store = f.store("profile.json", spec)
        store.write(Counter(1))
        val inside = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = async(Dispatchers.Default) {
            store.update { inside.countDown(); check(release.await(10, TimeUnit.SECONDS)); Counter(2) }
        }
        assertTrue(inside.await(10, TimeUnit.SECONDS))
        val waiter = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { store.update { Counter(999) } }
        waiter.cancelAndJoin()
        release.countDown()
        holder.await()
        assertEquals(2, (store.read() as ReadResult.Loaded).value.value) // the cancelled update never ran
        store.update { Counter(it.value + 1) }                          // lock is still usable
        assertEquals(3, (f.restarted().store("profile.json", spec).read() as ReadResult.Loaded).value.value)
    }

    @Test
    fun cancellationDuringDiskWorkStillCommitsOrNotAtAllNeverHalf() = runBlocking {
        val faulty = FaultyFileOps()
        val f = StorageFixture.realThreads(tmp.root, faulty)
        val store = f.store("profile.json", spec)
        store.write(Counter(1))
        val inDisk = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        faulty.beforeCall = { op, file ->
            if (op == FaultyFileOps.Op.WRITE_SYNCED && file.name.endsWith(".tmp")) {
                inDisk.countDown()
                check(proceed.await(10, TimeUnit.SECONDS))
            }
        }
        val job = launch(Dispatchers.Default) { store.write(Counter(2)) }
        assertTrue(inDisk.await(10, TimeUnit.SECONDS))
        job.cancel()            // cancelled while the blocking write is in flight
        proceed.countDown()
        job.join()
        faulty.beforeCall = { _, _ -> }
        // Operation ran to completion despite cancellation: disk, cache and observable state agree.
        val cached = (store.read() as ReadResult.Loaded).value.value
        val onDisk = (f.restarted().store("profile.json", spec).read() as ReadResult.Loaded).value.value
        assertEquals(2, cached)
        assertEquals(cached, onDisk)
        assertFalse(f.paths.tempFileFor(f.paths.topLevel("profile.json")).exists())
    }

    @Test
    fun cancellationExceptionIsNeverSwallowedByTheStore() = runBlocking {
        val f = StorageFixture.realThreads(tmp.root)
        val store = f.store("profile.json", spec)
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) {
            started.complete(Unit)
            try {
                while (true) store.update(initial = { Counter() }) { Counter(it.value + 1) }
            } catch (e: CancellationException) {
                throw e
            }
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        // Whatever was committed is consistent with what is on disk.
        val cached = (store.read() as ReadResult.Loaded).value.value
        assertEquals(cached, (f.restarted().store("profile.json", spec).read() as ReadResult.Loaded).value.value)
    }
}
