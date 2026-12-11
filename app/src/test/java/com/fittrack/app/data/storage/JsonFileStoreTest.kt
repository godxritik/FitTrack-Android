@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fittrack.app.data.storage

import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JsonFileStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val noteSpec = DocumentSpec(Note.serializer())

    private fun fixture(ops: FileOps = JvmFileOps()) = StorageFixture(tmp.root, ops)

    // ---- serialization & persistence ----

    @Test
    fun writeThenReadRoundTripsNestedData() = runTest {
        val store = fixture().store("profile.json", noteSpec)
        val note = Note("hello", listOf("a", "b"), Nested(7, mapOf("x" to 1, "y" to 2)), 3, "opt")
        store.write(note)
        assertEquals(ReadResult.Loaded(note), store.read())
    }

    @Test
    fun fileOnDiskIsFlatJsonWithSchemaVersionFirst() = runTest {
        val f = fixture()
        f.store("profile.json", noteSpec).write(Note("t", count = 5))
        val text = f.paths.topLevel("profile.json").text()
        assertTrue(text, text.startsWith("{\"schemaVersion\":1,"))
        assertTrue(text.contains("\"title\":\"t\""))
        assertTrue(text.contains("\"count\":5"))
        // explicitNulls = false: absent optional is not written
        assertFalse(text.contains("optional"))
    }

    @Test
    fun unicodeAndHindiTextIsPreserved() = runTest {
        val f = fixture()
        val note = Note("दाल चावल — ಕನ್ನಡ — 日本語 — 🍛", listOf("पनीर", "ñandú", "é"), Nested(items = mapOf("रोटी" to 2)))
        f.store("profile.json", noteSpec).write(note)
        val fresh = f.restarted().store("profile.json", noteSpec)
        assertEquals(ReadResult.Loaded(note), fresh.read())
        // stored as UTF-8 bytes
        assertTrue(f.paths.topLevel("profile.json").readBytes().decodeToString().contains("दाल चावल"))
    }

    @Test
    fun missingFileIsReportedAsMissingNotAsError() = runTest {
        val store = fixture().store("profile.json", noteSpec)
        assertEquals(ReadResult.Missing, store.read())
    }

    @Test
    fun emptyFileIsCorruptedNotMissing() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("")
        val e = assertFailsWith<StorageException.Corrupted> { f.store("profile.json", noteSpec).read() }
        assertEquals(CorruptionKind.EMPTY, e.kind)
        assertEquals(BackupStatus.MISSING, e.backup)
    }

    @Test
    fun invalidJsonIsCorrupted() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("{ not json at all")
        val e = assertFailsWith<StorageException.Corrupted> { f.store("profile.json", noteSpec).read() }
        assertEquals(CorruptionKind.MALFORMED_JSON, e.kind)
    }

    @Test
    fun invalidUtf8IsCorrupted() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeBytes(byteArrayOf(0x7B, 0xC3.toByte(), 0x28, 0x7D))
        val e = assertFailsWith<StorageException.Corrupted> { f.store("profile.json", noteSpec).read() }
        assertEquals(CorruptionKind.INVALID_ENCODING, e.kind)
    }

    @Test
    fun nonObjectAndVersionProblemsAreClassified() = runTest {
        val cases = mapOf(
            "[1,2]" to CorruptionKind.NOT_AN_OBJECT,
            "{\"title\":\"x\"}" to CorruptionKind.MISSING_SCHEMA_VERSION,
            "{\"schemaVersion\":\"1\",\"title\":\"x\"}" to CorruptionKind.INVALID_SCHEMA_VERSION,
            "{\"schemaVersion\":1.5,\"title\":\"x\"}" to CorruptionKind.INVALID_SCHEMA_VERSION,
            "{\"schemaVersion\":0,\"title\":\"x\"}" to CorruptionKind.INVALID_SCHEMA_VERSION,
        )
        for ((content, kind) in cases) {
            val f = StorageFixture(tmp.newFolder())
            f.paths.topLevel("profile.json").writeText(content)
            val e = assertFailsWith<StorageException.Corrupted> { f.store("profile.json", noteSpec).read() }
            assertEquals(content, kind, e.kind)
        }
    }

    @Test
    fun missingRequiredFieldGivesMeaningfulErrorWithoutLeakingContent() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("""{"schemaVersion":1,"id":"SECRET-ID-123"}""")
        val e = assertFailsWith<StorageException.Corrupted> {
            f.store("profile.json", DocumentSpec(RequiredFields.serializer())).read()
        }
        assertEquals(CorruptionKind.SCHEMA_MISMATCH, e.kind)
        assertTrue(requireNotNull(e.detail).contains("name"))
        assertFalse(requireNotNull(e.message).contains("SECRET-ID-123"))
    }

    @Test
    fun wrongTypeErrorDoesNotLeakContent() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("""{"schemaVersion":1,"title":"x","count":"PRIVATE-VALUE"}""")
        val e = assertFailsWith<StorageException.Corrupted> { f.store("profile.json", noteSpec).read() }
        assertEquals(CorruptionKind.SCHEMA_MISMATCH, e.kind)
        assertFalse(e.toString().contains("PRIVATE-VALUE"))
    }

    @Test
    fun malformedJsonErrorDoesNotQuoteTheInput() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("""{"title":"PRIVATE-VALUE", oops""")
        val e = assertFailsWith<StorageException.Corrupted> { f.store("profile.json", noteSpec).read() }
        assertFalse(e.toString().contains("PRIVATE-VALUE"))
    }

    @Test
    fun unknownOptionalFieldsAreIgnored() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("""{"schemaVersion":1,"title":"t","futureField":{"a":1},"count":2}""")
        assertEquals(ReadResult.Loaded(Note("t", count = 2)), f.store("profile.json", noteSpec).read())
    }

    @Test
    fun absentOptionalAndDefaultedFieldsDecodeToDefaults() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("""{"schemaVersion":1,"title":"t"}""")
        assertEquals(ReadResult.Loaded(Note("t")), f.store("profile.json", noteSpec).read())
    }

    @Test
    fun valuesPersistAcrossNewStoreInstancesAndRestarts() = runTest {
        val f = fixture()
        f.store("profile.json", noteSpec).write(Note("persisted", count = 9))
        assertEquals(ReadResult.Loaded(Note("persisted", count = 9)), f.store("profile.json", noteSpec).read()) // same env
        assertEquals(ReadResult.Loaded(Note("persisted", count = 9)), f.restarted().store("profile.json", noteSpec).read()) // new env
    }

    @Test
    fun serializationFailureLeavesExistingDataUntouched() = runTest {
        val f = fixture()
        val spec = DocumentSpec(Exploding.serializer())
        f.paths.topLevel("profile.json").writeText("""{"schemaVersion":1,"v":1}""")
        val store = f.store("profile.json", spec)
        val before = f.paths.topLevel("profile.json").readBytes()
        assertFailsWith<StorageException.SerializationFailure> { store.write(Exploding(1)) }
        assertEquals(before.decodeToString(), f.paths.topLevel("profile.json").readBytes().decodeToString())
        assertFalse(f.paths.tempFileFor(f.paths.topLevel("profile.json")).exists())
        // state not published either
        assertEquals(1, (store.read() as ReadResult.Loaded).value.v)
    }

    @Test
    fun nonObjectModelsAreRejectedAsSerializationFailures() = runTest {
        val f = fixture()
        val store = f.store("profile.json", DocumentSpec(kotlinx.serialization.builtins.ListSerializer(Note.serializer())))
        assertFailsWith<StorageException.SerializationFailure> { store.write(listOf(Note("a"))) }
        assertFalse(f.paths.topLevel("profile.json").exists())
    }

    // ---- readOrInitialize / update / delete ----

    @Test
    fun readOrInitializeCreatesTheFileOnceAndNeverOverwrites() = runTest {
        val f = fixture()
        val store = f.store("profile.json", noteSpec)
        val first = store.readOrInitialize { Note("default") }
        assertTrue(first.initialized)
        assertEquals(Note("default"), first.value)
        store.write(Note("changed"))
        val second = f.restarted().store("profile.json", noteSpec).readOrInitialize { Note("default") }
        assertFalse(second.initialized)
        assertEquals(Note("changed"), second.value)
    }

    @Test
    fun readOrInitializeDoesNotReplaceCorruptedData() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("garbage")
        assertFailsWith<StorageException.Corrupted> { f.store("profile.json", noteSpec).readOrInitialize { Note("default") } }
        assertEquals("garbage", f.paths.topLevel("profile.json").text())
    }

    @Test
    fun updateAppliesTransformAtomicallyAndKeepsBackup() = runTest {
        val f = fixture()
        val store = f.store("profile.json", noteSpec)
        store.write(Note("a", count = 1))
        val result = store.update { it.copy(count = it.count + 1) }
        assertEquals(2, result.value.count)
        assertTrue(f.paths.backupFileFor(f.paths.topLevel("profile.json")).text().contains("\"count\":1"))
    }

    @Test
    fun updateOnMissingFileNeedsInitialValue() = runTest {
        val f = fixture()
        val store = f.store("profile.json", noteSpec)
        assertFailsWith<StorageException.FileNotFound> { store.update { it } }
        val r = store.update(initial = { Note("seed") }) { it.copy(count = 4) }
        assertEquals(Note("seed", count = 4), r.value)
        assertEquals(ReadResult.Loaded(Note("seed", count = 4)), f.restarted().store("profile.json", noteSpec).read())
    }

    @Test
    fun failingTransformWritesNothing() = runTest {
        val f = fixture()
        val store = f.store("profile.json", noteSpec)
        store.write(Note("a", count = 1))
        assertFailsWith<IllegalStateException> { store.update { error("boom") } }
        assertEquals(1, (store.read() as ReadResult.Loaded).value.count)
        assertEquals(1, (f.restarted().store("profile.json", noteSpec).read() as ReadResult.Loaded).value.count)
    }

    @Test
    fun deleteRemovesFileAndBackupAndPublishesAbsent() = runTest {
        val f = fixture()
        val store = f.store("profile.json", noteSpec)
        store.write(Note("a"))
        store.write(Note("b"))
        assertTrue(store.delete())
        assertEquals(ReadResult.Missing, store.read())
        assertFalse(f.paths.backupFileFor(f.paths.topLevel("profile.json")).exists())
        assertFalse(store.delete())
    }

    // ---- reads avoid the disk ----

    @Test
    fun cachedReadsDoNotTouchTheDisk() = runTest {
        val faulty = FaultyFileOps()
        val f = fixture(faulty)
        val store = f.store("profile.json", noteSpec)
        store.write(Note("a"))
        var reads = 0
        faulty.beforeCall = { op, _ -> if (op == FaultyFileOps.Op.READ) reads++ }
        repeat(5) { store.read() }
        assertEquals(0, reads)
        // A second instance in the same environment shares the cache.
        f.store("profile.json", noteSpec).read()
        assertEquals(0, reads)
        // A new environment (restart) reads once and then caches.
        val g = f.restarted(faulty)
        val again = g.store("profile.json", noteSpec)
        repeat(3) { again.read() }
        assertEquals(1, reads)
    }

    // ---- observable state ----

    @Test
    fun observeEmitsInitialStateAndCommittedChanges() = runTest(UnconfinedTestDispatcher()) {
        val f = StorageFixture(tmp.root, dispatchers = TestDispatchers(UnconfinedTestDispatcher(testScheduler)))
        val store = f.store("profile.json", noteSpec)
        val seen = mutableListOf<StoreState<Note>>()
        val job = launch { store.observe().toList(seen) }
        store.write(Note("one"))
        store.write(Note("two"))
        store.delete()
        job.cancel()
        assertEquals(
            listOf(
                StoreState.Absent,
                StoreState.Present(Note("one")),
                StoreState.Present(Note("two")),
                StoreState.Absent,
            ),
            seen,
        )
    }

    @Test
    fun failedWriteDoesNotPublishNewState() = runTest {
        val faulty = FaultyFileOps()
        val f = fixture(faulty)
        val store = f.store("profile.json", noteSpec)
        store.write(Note("committed"))
        faulty.failOn(FaultyFileOps.Op.MOVE_ATOMIC, matches = { it.name == "profile.json" })
        assertFailsWith<StorageException.WriteFailed> { store.write(Note("never")) }
        assertEquals(StoreState.Present(Note("committed")), store.observe().first())
        assertEquals(ReadResult.Loaded(Note("committed")), store.read())
        assertEquals(ReadResult.Loaded(Note("committed")), f.restarted().store("profile.json", noteSpec).read())
    }

    @Test
    fun failedUpdateDoesNotPublishNewState() = runTest {
        val faulty = FaultyFileOps()
        val f = fixture(faulty)
        val store = f.store("profile.json", noteSpec)
        store.write(Note("committed", count = 1))
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED)
        assertFailsWith<StorageException.WriteFailed> { store.update { it.copy(count = 99) } }
        assertEquals(1, (store.read() as ReadResult.Loaded).value.count)
    }

    @Test
    fun observeSurfacesLoadErrorsToTheCollector() = runTest {
        val f = fixture()
        f.paths.topLevel("profile.json").writeText("garbage")
        assertFailsWith<StorageException.Corrupted> { f.store("profile.json", noteSpec).observe().first() }
    }

    // ---- misc ----

    @Test
    fun storesRefuseFilesOutsideTheRoot() {
        val f = fixture()
        assertFailsWith<StorageException.InvalidPath> { f.env.store(File(tmp.root, "x.json"), noteSpec) }
    }

    @Test
    fun writeFailureStagesAreReportedWithoutAbsolutePaths() = runTest {
        val faulty = FaultyFileOps()
        val f = fixture(faulty)
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, error = { IOException("x") })
        val e = assertFailsWith<StorageException.WriteFailed> { f.store("profile.json", noteSpec).write(Note("a")) }
        assertEquals("profile.json", e.file)
        assertNull(requireNotNull(e.message).find { it == '\\' })
    }

    @Serializable
    private data class Exploding(val v: Int) {
        // Encoding a Double NaN into JSON fails in strict mode; used elsewhere. Here a custom failure:
        @SerialName("bad")
        val bad: Double = Double.NaN
    }
}
