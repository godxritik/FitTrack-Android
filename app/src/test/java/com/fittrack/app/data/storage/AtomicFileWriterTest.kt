package com.fittrack.app.data.storage

import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AtomicFileWriterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val faulty = FaultyFileOps()
    private lateinit var paths: StoragePaths
    private lateinit var writer: AtomicFileWriter
    private lateinit var target: File

    private fun bytes(text: String) = text.toByteArray()

    @Before
    fun setUp() {
        paths = StoragePaths(File(tmp.root, "fittrack")).also { it.ensureDirectories() }
        writer = AtomicFileWriter(faulty, paths)
        target = paths.topLevel("profile.json")
    }

    private fun assertNoTempFiles() {
        assertFalse(paths.tempFileFor(target).exists())
        assertFalse(paths.backupTempFileFor(target).exists())
    }

    @Test
    fun firstWriteCreatesFileWithoutBackup() {
        writer.write(target, bytes("one"), BackupPolicy.PRESERVE_PREVIOUS)
        assertEquals("one", target.text())
        assertFalse(paths.backupFileFor(target).exists())
        assertNoTempFiles()
    }

    @Test
    fun replacementPreservesPreviousVersionAsBackup() {
        writer.write(target, bytes("one"), BackupPolicy.NONE)
        writer.write(target, bytes("two"), BackupPolicy.PRESERVE_PREVIOUS)
        assertEquals("two", target.text())
        assertEquals("one", paths.backupFileFor(target).text())
        writer.write(target, bytes("three"), BackupPolicy.PRESERVE_PREVIOUS)
        assertEquals("two", paths.backupFileFor(target).text())
        assertNoTempFiles()
    }

    @Test
    fun backupPolicyNoneLeavesExistingBackupAlone() {
        writer.write(target, bytes("one"), BackupPolicy.NONE)
        writer.write(target, bytes("two"), BackupPolicy.PRESERVE_PREVIOUS)
        writer.write(target, bytes("three"), BackupPolicy.NONE)
        assertEquals("one", paths.backupFileFor(target).text())
    }

    @Test
    fun failureBeforeWritingLeavesEverythingUntouched() {
        writer.write(target, bytes("old"), BackupPolicy.NONE)
        faulty.failOn(FaultyFileOps.Op.MKDIRS)
        val e = assertFailsWith<StorageException.WriteFailed> { writer.write(target, bytes("new"), BackupPolicy.PRESERVE_PREVIOUS) }
        assertEquals(WriteStage.PREPARE, e.stage)
        assertEquals("old", target.text())
        assertFalse(paths.backupFileFor(target).exists())
    }

    @Test
    fun failureCreatingTempFileLeavesDestinationUntouched() {
        writer.write(target, bytes("old"), BackupPolicy.NONE)
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, matches = { it.name.endsWith(".tmp") })
        val e = assertFailsWith<StorageException.WriteFailed> { writer.write(target, bytes("new"), BackupPolicy.PRESERVE_PREVIOUS) }
        assertEquals(WriteStage.TEMP_WRITE, e.stage)
        assertEquals("old", target.text())
        assertNoTempFiles()
    }

    @Test
    fun ioFailureInTheMiddleOfTheTempWriteIsCleanedUpAndDestinationUntouched() {
        writer.write(target, bytes("old"), BackupPolicy.NONE)
        faulty.partialWriteOnNext = { it.name.endsWith(".tmp") }
        faulty.partialWriteError = { IOException("disk error") }
        assertFailsWith<StorageException.WriteFailed> { writer.write(target, bytes("new-new-new"), BackupPolicy.NONE) }
        assertEquals("old", target.text())
        assertNoTempFiles()
    }

    @Test
    fun failureJustBeforeReplacementKeepsOldContentAndRemovesTemp() {
        writer.write(target, bytes("old"), BackupPolicy.NONE)
        faulty.failOn(FaultyFileOps.Op.MOVE_ATOMIC, matches = { it == target })
        val e = assertFailsWith<StorageException.WriteFailed> { writer.write(target, bytes("new"), BackupPolicy.PRESERVE_PREVIOUS) }
        assertEquals(WriteStage.REPLACE, e.stage)
        assertEquals("old", target.text())
        assertNoTempFiles()
        // The backup written before the failed replacement equals the still-current primary: harmless.
        assertEquals("old", paths.backupFileFor(target).text())
    }

    @Test
    fun backupStepFailureAbortsBeforeTouchingTheDestination() {
        writer.write(target, bytes("old"), BackupPolicy.NONE)
        faulty.failOn(FaultyFileOps.Op.COPY_SYNCED)
        val e = assertFailsWith<StorageException.WriteFailed> { writer.write(target, bytes("new"), BackupPolicy.PRESERVE_PREVIOUS) }
        assertEquals(WriteStage.BACKUP, e.stage)
        assertEquals("old", target.text())
        assertNoTempFiles()
    }

    @Test
    fun simulatedCrashMidWriteLeavesOldFileAndOrphanThatIsCleanedByNextWrite() {
        writer.write(target, bytes("old"), BackupPolicy.NONE)
        faulty.partialWriteOnNext = { it.name.endsWith(".tmp") }
        assertFailsWith<SimulatedCrash> { writer.write(target, bytes("brand-new-content"), BackupPolicy.NONE) }
        assertEquals("old", target.text())
        assertTrue("orphan expected after a crash", paths.tempFileFor(target).exists())
        // The orphan holds partial data and must never be promoted.
        assertTrue(paths.tempFileFor(target).length() < "brand-new-content".length)

        writer.write(target, bytes("fresh"), BackupPolicy.PRESERVE_PREVIOUS)
        assertEquals("fresh", target.text())
        assertNoTempFiles()
    }

    @Test
    fun simulatedCrashBeforeFirstCommitLeavesNoPrimaryFile() {
        faulty.failOn(FaultyFileOps.Op.MOVE_ATOMIC, error = { SimulatedCrash() }, matches = { it == target })
        assertFailsWith<SimulatedCrash> { writer.write(target, bytes("never-committed"), BackupPolicy.NONE) }
        assertFalse(target.exists())
        assertTrue(paths.tempFileFor(target).exists())
    }

    @Test
    fun diskFullIsReportedAsInsufficientStorage() {
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, error = { IOException("No space left on device") })
        val e = assertFailsWith<StorageException.InsufficientStorage> { writer.write(target, bytes("x"), BackupPolicy.NONE) }
        assertEquals(WriteStage.TEMP_WRITE, e.stage)
    }

    @Test
    fun noNonAtomicFallbackWhenAtomicMoveIsUnsupported() {
        writer.write(target, bytes("old"), BackupPolicy.NONE)
        faulty.failOn(FaultyFileOps.Op.MOVE_ATOMIC, matches = { it == target }, error = { IOException("Atomic move not supported by this file system") })
        assertFailsWith<StorageException.WriteFailed> { writer.write(target, bytes("new"), BackupPolicy.NONE) }
        assertEquals("old", target.text())
    }

    @Test
    fun largeContentIsWrittenCompletely() {
        val big = ByteArray(3 * 1024 * 1024) { (it % 251).toByte() }
        writer.write(target, big, BackupPolicy.NONE)
        assertArrayEquals(big, target.readBytes())
    }

    @Test
    fun deleteRemovesPrimaryBackupAndTempFilesButNotQuarantine() {
        writer.write(target, bytes("one"), BackupPolicy.NONE)
        writer.write(target, bytes("two"), BackupPolicy.PRESERVE_PREVIOUS)
        val quarantine = File(target.parentFile, "profile.json.corrupt-20261211T120000123Z").also { it.writeText("x") }
        paths.tempFileFor(target).writeText("orphan")
        assertTrue(writer.delete(target))
        assertFalse(target.exists())
        assertFalse(paths.backupFileFor(target).exists())
        assertNoTempFiles()
        assertTrue(quarantine.exists())
        assertFalse(writer.delete(target))
    }

    @Test
    fun writerRefusesTargetsOutsideTheRoot() {
        assertFailsWith<StorageException.InvalidPath> { writer.write(File(tmp.root, "x.json"), bytes("x"), BackupPolicy.NONE) }
    }
}
