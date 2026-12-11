@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fittrack.app.data.repository

import com.fittrack.app.data.storage.FaultyFileOps
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.testing.TestGraph
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfileRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun graph(ops: com.fittrack.app.data.storage.FileOps = com.fittrack.app.data.storage.JvmFileOps()) = TestGraph(tmp.root, ops = ops)

    @Test
    fun createThenGetAndPersistAcrossRepositoryRecreation() = runTest {
        val g = graph()
        val profile = g.profile()
        assertEquals(DataResult.Ok(profile), g.profiles.create(profile))
        assertEquals(DocumentState.Available(profile), g.profiles.get())
        assertEquals(DocumentState.Available(profile), g.restarted().profiles.get())
        assertTrue(g.file("profile.json").readText().startsWith("{\"schemaVersion\":1,"))
    }

    @Test
    fun missingProfileIsMissingNotAnError() = runTest {
        assertEquals(DocumentState.Missing, graph().profiles.get())
    }

    @Test
    fun secondCreateIsAConflictAndDoesNotOverwrite() = runTest {
        val g = graph()
        g.profiles.create(g.profile())
        val other = g.profile(id = "other", weightKg = 60.0)
        assertEquals(DataErrorKind.CONFLICT, (g.profiles.create(other) as DataResult.Err).error.kind)
        assertEquals("profile-1", (g.profiles.get() as DocumentState.Available).value.id)
    }

    @Test
    fun invalidProfileIsRejectedAndNothingIsWritten() = runTest {
        val g = graph()
        val result = g.profiles.create(g.profile().copy(heightCm = 10.0))
        val error = (result as DataResult.Err).error
        assertEquals(DataErrorKind.INVALID, error.kind)
        assertEquals("heightCm", error.issues.single().field)
        assertFalse(g.file("profile.json").exists())
    }

    @Test
    fun updatePreservesIdCreationTimeAndStartingWeightAndSetsUpdatedAt() = runTest {
        val g = graph()
        val original = g.profile()
        g.profiles.create(original)
        g.clock.advance(Duration.ofHours(5))
        val result = g.profiles.update { it.copy(id = "hijack", name = "New", weightKg = 55.0, createdAt = g.clock.instant()) }
        val updated = (result as DataResult.Ok).value
        assertEquals("profile-1", updated.id)
        assertEquals(original.createdAt, updated.createdAt)
        assertEquals(80.0, updated.weightKg, 0.0)
        assertEquals("New", updated.name)
        assertEquals(g.clock.instant(), updated.updatedAt)
        assertEquals(DocumentState.Available(updated), g.restarted().profiles.get())
    }

    @Test
    fun invalidUpdateIsRejectedAndStoredProfileUnchanged() = runTest {
        val g = graph()
        val original = g.profile()
        g.profiles.create(original)
        val result = g.profiles.update { it.copy(heightCm = Double.NaN) }
        assertEquals(DataErrorKind.INVALID, (result as DataResult.Err).error.kind)
        assertEquals(DocumentState.Available(original), g.restarted().profiles.get())
    }

    @Test
    fun updateWithoutProfileIsNotFound() = runTest {
        assertEquals(DataErrorKind.NOT_FOUND, (graph().profiles.update { it } as DataResult.Err).error.kind)
    }

    @Test
    fun storageWriteFailureIsReportedAndPreviousDataKept() = runTest {
        val faulty = FaultyFileOps()
        val g = graph(faulty)
        val original = g.profile()
        g.profiles.create(original)
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, matches = { it.name.startsWith("profile.json") })
        val result = g.profiles.update { it.copy(name = "Lost") }
        assertEquals(DataErrorKind.WRITE_FAILED, (result as DataResult.Err).error.kind)
        assertEquals(DocumentState.Available(original), g.restarted().profiles.get())
    }

    @Test
    fun diskFullIsReportedAsInsufficientStorage() = runTest {
        val faulty = FaultyFileOps()
        val g = graph(faulty)
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, error = { IOException("No space left on device") })
        assertEquals(DataErrorKind.INSUFFICIENT_STORAGE, (g.profiles.create(g.profile()) as DataResult.Err).error.kind)
    }

    @Test
    fun corruptedProfileWithBackupIsRestoredAndANoticeIsPosted() = runTest {
        val g = graph()
        val original = g.profile()
        g.profiles.create(original)
        g.profiles.update { it.copy(name = "Second") }
        g.file("profile.json").writeText("{ damaged")
        val fresh = g.restarted()
        val state = fresh.profiles.get()
        assertEquals(original.name, (state as DocumentState.Available).value.name)
        assertEquals(DocumentKind.PROFILE, fresh.notices.notices.value.single().document)
    }

    @Test
    fun corruptedProfileWithoutBackupFailsAndIsNeverReplacedSilently() = runTest {
        val g = graph()
        g.file("profile.json").writeText("{ damaged")
        assertEquals(DataErrorKind.CORRUPTED, (g.profiles.get() as DocumentState.Failed).error.kind)
        assertEquals(DataErrorKind.CORRUPTED, (g.profiles.create(g.profile()) as DataResult.Err).error.kind)
        assertEquals(DataErrorKind.CORRUPTED, (g.profiles.update { it } as DataResult.Err).error.kind)
        assertEquals("{ damaged", g.file("profile.json").readText())
    }

    @Test
    fun explicitReplaceOfUnreadableProfileKeepsQuarantinedCopy() = runTest {
        val g = graph()
        g.file("profile.json").writeText("{ damaged")
        val replacement = g.profile()
        assertEquals(DataResult.Ok(replacement), g.profiles.replaceUnreadable(replacement))
        assertEquals(DocumentState.Available(replacement), g.restarted().profiles.get())
        val quarantined = g.paths.root.listFiles { f -> f.name.startsWith("profile.json.corrupt-") }.orEmpty()
        assertEquals("{ damaged", quarantined.single().readText())
    }

    @Test
    fun replaceIsRefusedForReadableProfileAndForNewerSchema() = runTest {
        val g = graph()
        g.profiles.create(g.profile())
        assertEquals(DataErrorKind.CONFLICT, (g.profiles.replaceUnreadable(g.profile(id = "x")) as DataResult.Err).error.kind)

        val h = TestGraph(tmp.newFolder())
        val newer = """{"schemaVersion":7,"id":"future"}"""
        h.file("profile.json").writeText(newer)
        assertEquals(DataErrorKind.UNSUPPORTED_VERSION, (h.profiles.get() as DocumentState.Failed).error.kind)
        assertEquals(DataErrorKind.UNSUPPORTED_VERSION, (h.profiles.replaceUnreadable(h.profile()) as DataResult.Err).error.kind)
        assertEquals(newer, h.file("profile.json").readText())
    }

    @Test
    fun storedProfileFailingValidationIsReportedAsInvalidWithoutRewriting() = runTest {
        val g = graph()
        g.profiles.create(g.profile())
        val text = g.file("profile.json").readText().replace("\"heightCm\":178.0", "\"heightCm\":9.0")
        g.file("profile.json").writeText(text)
        assertEquals(DataErrorKind.INVALID, (g.restarted().profiles.get() as DocumentState.Failed).error.kind)
        assertEquals(text, g.file("profile.json").readText())
    }

    @Test
    fun observeEmitsLoadingThenMissingThenCommittedProfile() = runTest(UnconfinedTestDispatcher()) {
        val g = graph()
        val seen = mutableListOf<DocumentState<*>>()
        val job = launch { g.profiles.observe().take(3).toList(seen) }
        val profile = g.profile()
        g.profiles.create(profile)
        job.join()
        assertEquals(listOf(DocumentState.Loading, DocumentState.Missing, DocumentState.Available(profile)), seen)
    }

    @Test
    fun observeRecoversAfterRetry() = runTest(UnconfinedTestDispatcher()) {
        val g = graph()
        g.file("profile.json").writeText("{ damaged")
        val flow = g.profiles.observe()
        assertTrue(flow.first { it !is DocumentState.Loading } is DocumentState.Failed)
        g.profiles.replaceUnreadable(g.profile(sex = Sex.FEMALE))
        g.profiles.retry()
        assertEquals(Sex.FEMALE, ((flow.first { it is DocumentState.Available }) as DocumentState.Available).value.sex)
    }
}
