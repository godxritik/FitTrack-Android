@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fittrack.app.data.storage

import com.fittrack.app.core.DefaultDispatcherProvider
import com.fittrack.app.core.DispatcherProvider
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.Serializable

@Serializable
data class Nested(val a: Int = 0, val items: Map<String, Int> = emptyMap())

@Serializable
data class Note(
    val title: String,
    val tags: List<String> = emptyList(),
    val nested: Nested = Nested(),
    val count: Int = 0,
    val optional: String? = null,
)

@Serializable
data class Counter(val value: Int = 0)

@Serializable
data class RequiredFields(val id: String, val name: String)

/** Simulates the process dying mid-operation: not an IOException, so no cleanup code runs. */
class SimulatedCrash : Error("simulated process death")

class FixedClock(private var now: Instant = Instant.parse("2026-12-11T12:00:00.123Z")) : Clock() {
    override fun getZone() = ZoneOffset.UTC
    override fun withZone(zone: java.time.ZoneId?): Clock = this
    override fun instant(): Instant = now
    fun set(instant: Instant) {
        now = instant
    }
}

class TestDispatchers(override val io: CoroutineDispatcher, override val default: CoroutineDispatcher = io) :
    DispatcherProvider

/** Wraps a real [FileOps] and fails, crashes or observes chosen calls. */
class FaultyFileOps(private val delegate: FileOps = JvmFileOps()) : FileOps {

    enum class Op { READ, EXISTS, WRITE_SYNCED, COPY_SYNCED, MOVE_ATOMIC, DELETE, SYNC_DIR, MKDIRS }

    private class Rule(
        val op: Op,
        val matches: (File) -> Boolean,
        val nth: Int,
        val action: (File) -> Unit,
        var seen: Int = 0,
    )

    private val rules = mutableListOf<Rule>()

    /** Called before every operation (after rule evaluation order is irrelevant). */
    @Volatile
    var beforeCall: (Op, File) -> Unit = { _, _ -> }

    /** Throw [error] on the [nth] call of [op] whose file satisfies [matches]. */
    fun failOn(
        op: Op,
        nth: Int = 1,
        error: () -> Throwable = { IOException("injected failure") },
        matches: (File) -> Boolean = { true },
    ) {
        rules += Rule(op, matches, nth, { throw error() })
    }

    /** For WRITE_SYNCED: write only the first half of the bytes, then fail (like a crash mid-write). */
    var partialWriteOnNext: ((File) -> Boolean)? = null
    var partialWriteError: () -> Throwable = { SimulatedCrash() }

    private fun hit(op: Op, file: File) {
        beforeCall(op, file)
        val fire = synchronized(rules) {
            rules.firstOrNull { it.op == op && it.matches(file) && ++it.seen == it.nth }
        }
        fire?.action?.invoke(file)
    }

    override fun readBytes(file: File): ByteArray? {
        hit(Op.READ, file)
        return delegate.readBytes(file)
    }

    override fun exists(file: File): Boolean {
        hit(Op.EXISTS, file)
        return delegate.exists(file)
    }

    override fun writeSynced(file: File, bytes: ByteArray) {
        hit(Op.WRITE_SYNCED, file)
        val partial = partialWriteOnNext
        if (partial != null && partial(file)) {
            partialWriteOnNext = null
            delegate.writeSynced(file, bytes.copyOf(bytes.size / 2))
            throw partialWriteError()
        }
        delegate.writeSynced(file, bytes)
    }

    override fun copySynced(source: File, target: File) {
        hit(Op.COPY_SYNCED, target)
        delegate.copySynced(source, target)
    }

    override fun moveAtomic(source: File, target: File) {
        hit(Op.MOVE_ATOMIC, target)
        delegate.moveAtomic(source, target)
    }

    override fun delete(file: File): Boolean {
        hit(Op.DELETE, file)
        return delegate.delete(file)
    }

    override fun syncDirectory(dir: File): Boolean {
        hit(Op.SYNC_DIR, dir)
        return delegate.syncDirectory(dir)
    }

    override fun createDirectories(dir: File) {
        hit(Op.MKDIRS, dir)
        delegate.createDirectories(dir)
    }
}

/** One storage sandbox on a temp directory. Create a new instance to simulate an app restart. */
class StorageFixture(
    tempDir: File,
    val ops: FileOps = JvmFileOps(),
    val clock: FixedClock = FixedClock(),
    val dispatchers: DispatcherProvider = TestDispatchers(UnconfinedTestDispatcher()),
    val locks: FileLocks = FileLocks(),
) {
    val paths = StoragePaths(File(tempDir, "fittrack")).also { it.ensureDirectories() }
    val env = StorageEnvironment(paths, dispatchers, clock, locks, ops)

    fun <T : Any> store(fileName: String, spec: DocumentSpec<T>): JsonFileStore<T> =
        env.store(paths.topLevel(fileName), spec)

    /** A fresh environment over the same directory, as after a process restart (new locks, empty caches). */
    fun restarted(ops: FileOps = JvmFileOps(), dispatchers: DispatcherProvider = this.dispatchers) =
        StorageFixture(requireNotNull(paths.root.parentFile), ops, clock, dispatchers, FileLocks())

    companion object {
        fun realThreads(tempDir: File, ops: FileOps = JvmFileOps()) =
            StorageFixture(tempDir, ops, dispatchers = DefaultDispatcherProvider())
    }
}

inline fun <reified E : Throwable> assertFailsWith(block: () -> Unit): E {
    try {
        block()
    } catch (e: Throwable) {
        if (e is E) return e
        throw AssertionError("Expected ${E::class.simpleName} but got $e", e)
    }
    throw AssertionError("Expected ${E::class.simpleName} but nothing was thrown")
}

fun File.text(): String = readText(Charsets.UTF_8)
