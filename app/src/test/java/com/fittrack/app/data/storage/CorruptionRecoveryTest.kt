package com.fittrack.app.data.storage

import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CorruptionRecoveryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val spec = DocumentSpec(Note.serializer())

    private fun StorageFixture.primary() = paths.topLevel("profile.json")

    private fun StorageFixture.quarantineFiles(): List<File> =
        primary().parentFile?.listFiles { f -> f.name.startsWith("profile.json.corrupt-") }.orEmpty().sortedBy { it.name }

    /** Two committed versions so both primary and backup exist and differ. */
    private suspend fun StorageFixture.twoVersions() {
        val s = store("profile.json", spec)
        s.write(Note("v1"))
        s.write(Note("v2"))
    }

    @Test
    fun corruptPrimaryWithValidBackupIsRestoredAndOriginalQuarantined() = runTest {
        val f = StorageFixture(tmp.root)
        f.twoVersions()
        f.primary().writeText("{ broken")
        val fresh = f.restarted().store("profile.json", spec)

        val result = fresh.read() as ReadResult.Loaded
        assertEquals(Note("v1"), result.value) // the backup held v1 (previous version)
        val recovery = result.recovery
        assertNotNull(recovery)
        assertEquals(CorruptionKind.MALFORMED_JSON, requireNotNull(recovery).problem)
        val quarantined = File(f.primary().parentFile, recovery.quarantinedAs)
        assertEquals("{ broken", quarantined.text())

        // primary is repaired on disk and readable by a third instance, without further recovery
        val third = f.restarted().store("profile.json", spec).read() as ReadResult.Loaded
        assertEquals(Note("v1"), third.value)
        assertNull(third.recovery)
        assertEquals(1, f.quarantineFiles().size)
    }

    @Test
    fun recoveryUpdatesObservableAndCachedState() = runTest {
        val f = StorageFixture(tmp.root)
        f.twoVersions()
        f.primary().writeText("")
        val g = f.restarted()
        val store = g.store("profile.json", spec)
        val recovered = store.read() as ReadResult.Loaded
        assertNotNull(recovered.recovery)
        assertEquals(StoreState.Present(Note("v1")), store.observe().first())
        assertEquals(Note("v1"), (store.read() as ReadResult.Loaded).value)
    }

    @Test
    fun corruptPrimaryAndCorruptBackupFailsExplicitlyAndKeepsBothFiles() = runTest {
        val f = StorageFixture(tmp.root)
        f.twoVersions()
        f.primary().writeText("PRIMARY-DAMAGED")
        f.paths.backupFileFor(f.primary()).writeText("BACKUP-DAMAGED")
        val store = f.restarted().store("profile.json", spec)

        val e = assertFailsWith<StorageException.Corrupted> { store.read() }
        assertEquals(BackupStatus.CORRUPTED, e.backup)
        assertNotNull(e.quarantinedAs)
        assertEquals("PRIMARY-DAMAGED", File(f.primary().parentFile, requireNotNull(e.quarantinedAs).substringAfterLast('/')).text())
        // nothing was deleted or overwritten
        assertEquals("PRIMARY-DAMAGED", f.primary().text())
        assertEquals("BACKUP-DAMAGED", f.paths.backupFileFor(f.primary()).text())
    }

    @Test
    fun corruptPrimaryWithoutBackupFailsExplicitlyAndKeepsTheFile() = runTest {
        val f = StorageFixture(tmp.root)
        f.primary().writeText("only-copy-but-damaged")
        val store = f.store("profile.json", spec)
        val e = assertFailsWith<StorageException.Corrupted> { store.read() }
        assertEquals(BackupStatus.MISSING, e.backup)
        assertEquals("only-copy-but-damaged", f.primary().text())
        assertEquals(1, f.quarantineFiles().size)
    }

    @Test
    fun repeatedFailedReadsDoNotMultiplyQuarantineCopies() = runTest {
        val f = StorageFixture(tmp.root)
        f.primary().writeText("damaged")
        val store = f.store("profile.json", spec)
        repeat(4) { assertFailsWith<StorageException.Corrupted> { store.read() } }
        assertEquals(1, f.quarantineFiles().size)
    }

    @Test
    fun writeOverUnrecoverableCorruptionQuarantinesThenReplaces() = runTest {
        val f = StorageFixture(tmp.root)
        f.primary().writeText("damaged-content")
        val result = f.store("profile.json", spec).write(Note("fresh"))
        assertNotNull(result.replacedCorruptedAs)
        assertEquals("damaged-content", File(f.primary().parentFile, requireNotNull(result.replacedCorruptedAs).substringAfterLast('/')).text())
        assertEquals(ReadResult.Loaded(Note("fresh")), f.restarted().store("profile.json", spec).read())
    }

    @Test
    fun writeOverCorruptionDoesNotPoisonTheValidBackup() = runTest {
        val f = StorageFixture(tmp.root)
        f.twoVersions()
        f.primary().writeText("damaged")
        f.restarted().store("profile.json", spec).write(Note("v3"))
        // backup (v1) must still be a valid, readable document: the corrupt primary was not copied over it
        val backup = f.paths.backupFileFor(f.primary()).text()
        assertTrue(backup, backup.contains("v1"))
        assertTrue(f.primary().text().contains("v3"))
    }

    @Test
    fun missingBackupAndMissingPrimaryIsJustMissing() = runTest {
        val f = StorageFixture(tmp.root)
        assertEquals(ReadResult.Missing, f.store("profile.json", spec).read())
        assertEquals(0, f.quarantineFiles().size)
    }

    @Test
    fun quarantineNamesAreUniqueAcrossRepeatedCorruptions() = runTest {
        val f = StorageFixture(tmp.root) // fixed clock: identical timestamps force suffixing
        val names = mutableSetOf<String>()
        repeat(4) { i ->
            val g = f.restarted()
            g.store("profile.json", spec).write(Note("good-$i"))
            g.store("profile.json", spec).write(Note("good-$i-b"))
            f.primary().writeText("damaged-$i")
            val recovered = g.restarted().store("profile.json", spec).read() as ReadResult.Loaded
            names += requireNotNull(recovered.recovery).quarantinedAs
        }
        assertEquals(4, names.size)
        assertEquals(4, f.quarantineFiles().size)
        assertEquals(setOf("damaged-0", "damaged-1", "damaged-2", "damaged-3"), f.quarantineFiles().map { it.text() }.toSet())
    }

    @Test
    fun noSilentDataLossEveryDiscardedByteSequenceSurvivesInQuarantine() = runTest {
        val f = StorageFixture(tmp.root)
        f.twoVersions()
        val damaged = "{\"schemaVersion\":1,\"title\":\"user data that got damaged"
        f.primary().writeText(damaged)
        f.restarted().store("profile.json", spec).read()
        assertTrue(f.quarantineFiles().any { it.text() == damaged })
    }

    @Test
    fun schemaMismatchPrimaryIsRecoveredFromBackup() = runTest {
        val f = StorageFixture(tmp.root)
        f.twoVersions()
        f.primary().writeText("""{"schemaVersion":1,"count":"not-a-number","title":"x"}""")
        val r = f.restarted().store("profile.json", spec).read() as ReadResult.Loaded
        assertEquals(CorruptionKind.SCHEMA_MISMATCH, requireNotNull(r.recovery).problem)
        assertEquals(Note("v1"), r.value)
    }

    @Test
    fun unsupportedNewerSchemaIsNeverTreatedAsCorruptionOrRestoredFromBackup() = runTest {
        val f = StorageFixture(tmp.root)
        f.twoVersions()
        val newer = """{"schemaVersion":99,"title":"from the future"}"""
        f.primary().writeText(newer)
        val before = f.paths.backupFileFor(f.primary()).text()
        val store = f.restarted().store("profile.json", spec)
        val e = assertFailsWith<StorageException.UnsupportedSchemaVersion> { store.read() }
        assertEquals(99, e.found)
        assertEquals(newer, f.primary().text())
        assertEquals(before, f.paths.backupFileFor(f.primary()).text())
        assertEquals(0, f.quarantineFiles().size)
        // writing and updating are refused as well
        assertFailsWith<StorageException.UnsupportedSchemaVersion> { store.write(Note("overwrite")) }
        assertFailsWith<StorageException.UnsupportedSchemaVersion> { store.update { it } }
        assertEquals(newer, f.primary().text())
    }

    @Test
    fun backupWithNewerSchemaIsNotUsedForRecovery() = runTest {
        val f = StorageFixture(tmp.root)
        f.primary().writeText("damaged")
        f.paths.backupFileFor(f.primary()).writeText("""{"schemaVersion":42,"title":"x"}""")
        val e = assertFailsWith<StorageException.Corrupted> { f.store("profile.json", spec).read() }
        assertEquals(BackupStatus.UNSUPPORTED_SCHEMA, e.backup)
        assertEquals("damaged", f.primary().text())
    }

    @Test
    fun ioFailureDuringRestoreIsReportedAndNothingIsDiscarded() = runTest {
        val faulty = FaultyFileOps()
        val f = StorageFixture(tmp.root, faulty)
        f.twoVersions()
        f.primary().writeText("damaged")
        val g = f.restarted(faulty)
        faulty.failOn(FaultyFileOps.Op.MOVE_ATOMIC, matches = { it.name == "profile.json" })
        assertFailsWith<StorageException.RecoveryFailed> { g.store("profile.json", spec).read() }
        assertEquals("damaged", f.primary().text())
        assertTrue(f.paths.backupFileFor(f.primary()).text().contains("v1"))
        assertEquals(1, f.quarantineFiles().size)
    }

    @Test
    fun quarantineCopyFailureAbortsRecoveryWithoutTouchingFiles() = runTest {
        val faulty = FaultyFileOps()
        val f = StorageFixture(tmp.root, faulty)
        f.twoVersions()
        f.primary().writeText("damaged")
        val g = f.restarted(faulty)
        faulty.failOn(FaultyFileOps.Op.COPY_SYNCED)
        assertFailsWith<StorageException.RecoveryFailed> { g.store("profile.json", spec).read() }
        assertEquals("damaged", f.primary().text())
    }

    @Test
    fun orphanedTempFilesAreRemovedOnFirstAccessAndNeverPromoted() = runTest {
        val f = StorageFixture(tmp.root)
        f.store("profile.json", spec).write(Note("committed"))
        val tempFile = f.paths.tempFileFor(f.primary()).also { it.writeText("""{"schemaVersion":1,"title":"HALF""") }
        val bakTemp = f.paths.backupTempFileFor(f.primary()).also { it.writeText("junk") }
        val r = f.restarted().store("profile.json", spec).read() as ReadResult.Loaded
        assertEquals(Note("committed"), r.value)
        assertFalse(tempFile.exists())
        assertFalse(bakTemp.exists())
        assertNotEquals("HALF", f.primary().text())
    }

    @Test
    fun crashDuringWriteThenRestartReadsOldDataAndWritesAgain() = runTest {
        val faulty = FaultyFileOps()
        val f = StorageFixture(tmp.root, faulty)
        f.store("profile.json", spec).write(Note("old"))
        faulty.partialWriteOnNext = { it.name.endsWith(".tmp") }
        assertFailsWith<SimulatedCrash> { f.store("profile.json", spec).write(Note("new-new-new-new-new")) }
        val g = f.restarted()
        assertEquals(ReadResult.Loaded(Note("old")), g.store("profile.json", spec).read())
        g.store("profile.json", spec).write(Note("after-restart"))
        assertEquals(ReadResult.Loaded(Note("after-restart")), g.restarted().store("profile.json", spec).read())
    }
}
