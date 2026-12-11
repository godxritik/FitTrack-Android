package com.fittrack.app.data.storage

import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoragePathsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var paths: StoragePaths

    @Before
    fun setUp() {
        paths = StoragePaths(File(tmp.root, "fittrack"))
    }

    @Test
    fun ensureDirectoriesCreatesRootAndShardDirectoriesIdempotently() {
        paths.ensureDirectories()
        paths.ensureDirectories()
        assertTrue(File(paths.root, "food_log").isDirectory)
        assertTrue(File(paths.root, "workout_log").isDirectory)
    }

    @Test
    fun topLevelResolvesDocumentedNames() {
        listOf("meta.json", "profile.json", "foods.json", "favourites.json", "exercises.json", "ai_providers.json", "secrets.json", "weight_log.json")
            .forEach { assertEquals(File(paths.root, it).canonicalFile, paths.topLevel(it).canonicalFile) }
    }

    @Test
    fun dayShardResolvesIsoDates() {
        val food = paths.dayShard(DayShardKind.FOOD_LOG, LocalDate.of(2026, 12, 11))
        val workout = paths.dayShard(DayShardKind.WORKOUT_LOG, LocalDate.of(2026, 1, 2))
        assertEquals("food_log/2026-12-11.json", paths.relativeName(food))
        assertEquals("workout_log/2026-01-02.json", paths.relativeName(workout))
    }

    @Test
    fun dayShardRejectsYearsOutsideFourDigits() {
        assertFailsWith<StorageException.InvalidPath> { paths.dayShard(DayShardKind.FOOD_LOG, LocalDate.of(12026, 1, 1)) }
        assertFailsWith<StorageException.InvalidPath> { paths.dayShard(DayShardKind.FOOD_LOG, LocalDate.of(-1, 1, 1)) }
    }

    @Test
    fun topLevelRejectsBadNames() {
        listOf(
            "", "..", "../x.json", "a/b.json", "a\\b.json", "/etc/passwd", "C:\\x.json", "Profile.json", "profile",
            "profile.json.bak", ".hidden.json", "pro file.json", "profile.json\u0000", "x.JSON", "1x.json",
        ).forEach { name ->
            assertFailsWith<StorageException.InvalidPath> { paths.topLevel(name) }
        }
    }

    @Test
    fun resolveRejectsTraversalAbsoluteAndInvalidPaths() {
        listOf(
            "../outside.json", "food_log/../../outside.json", "..", ".", "./a.json", "a//b.json", "/abs.json",
            "\\abs.json", "a\\..\\b.json", "C:/x.json", "a/.hidden", "food_log/", "a/b\u0000.json", "", "a/ b.json",
            "%2e%2e/x.json",
        ).forEach { path ->
            assertFailsWith<StorageException.InvalidPath> { paths.resolve(path) }
        }
    }

    @Test
    fun resolveAcceptsPlainRelativePaths() {
        assertEquals("food_log/2026-12-11.json", paths.relativeName(paths.resolve("food_log/2026-12-11.json")))
        assertTrue(paths.isInside(paths.resolve("profile.json")))
    }

    @Test
    fun paths_outsideRootAreRejected() {
        val outside = File(tmp.root, "other/secret.json")
        assertFalse(paths.isInside(outside))
        assertFailsWith<StorageException.InvalidPath> { paths.requireInside(outside) }
        // A sibling whose name merely starts with the root's name must not count as inside.
        val lookalike = File(tmp.root, "fittrack-evil/x.json")
        assertFailsWith<StorageException.InvalidPath> { paths.requireInside(lookalike) }
        assertFailsWith<StorageException.InvalidPath> { paths.requireInside(File(paths.root, "../escape.json")) }
    }

    @Test
    fun linkEscapingTheRootIsRejected() {
        paths.ensureDirectories()
        val outsideDir = tmp.newFolder("outside")
        val link = File(paths.root, "link")
        // Symlinks need privileges on Windows; directory junctions do not, so fall back to one.
        val created = createSymlink(link, outsideDir) || createJunction(link, outsideDir)
        org.junit.Assume.assumeTrue("neither symlink nor junction can be created on this platform", created)
        assertFailsWith<StorageException.InvalidPath> { paths.requireInside(File(link, "x.json")) }
    }

    private fun createSymlink(link: File, target: File): Boolean = try {
        java.nio.file.Files.createSymbolicLink(link.toPath(), target.toPath())
        true
    } catch (_: Exception) {
        false
    }

    private fun createJunction(link: File, target: File): Boolean {
        if (!System.getProperty("os.name").orEmpty().startsWith("Windows")) return false
        return try {
            val process = ProcessBuilder("cmd", "/c", "mklink", "/J", link.absolutePath, target.absolutePath)
                .redirectErrorStream(true)
                .start()
            process.inputStream.readBytes()
            process.waitFor() == 0 && link.isDirectory
        } catch (_: java.io.IOException) {
            false
        }
    }

    @Test
    fun auxiliaryFilesLiveNextToThePrimaryFile() {
        val primary = paths.topLevel("profile.json")
        assertEquals("profile.json.tmp", paths.tempFileFor(primary).name)
        assertEquals("profile.json.bak", paths.backupFileFor(primary).name)
        assertEquals("profile.json.bak.tmp", paths.backupTempFileFor(primary).name)
        assertEquals(primary.parentFile, paths.tempFileFor(primary).parentFile)
        assertFailsWith<StorageException.InvalidPath> { paths.tempFileFor(File(tmp.root, "x.json")) }
    }

    @Test
    fun quarantineNamesAreUniqueAndWindowsSafe() {
        val primary = paths.topLevel("profile.json")
        val clock = FixedClock()
        val taken = mutableSetOf<String>()
        val names = (1..5).map {
            paths.quarantineFileFor(primary, clock) { f -> f.name in taken }.also { taken += it.name }.name
        }
        assertEquals(5, names.toSet().size)
        assertEquals("profile.json.corrupt-20261211T120000123Z", names[0])
        assertEquals("profile.json.corrupt-20261211T120000123Z-1", names[1])
        names.forEach { assertFalse(it.contains(':')) }
    }

    @Test
    fun stagingLocationsAreSiblingsOfTheRootAndValidateIds() {
        assertEquals(paths.root.absoluteFile.parentFile, paths.stagingDir("abc-123").parentFile)
        assertEquals(paths.root.absoluteFile.parentFile, paths.replacedDir("abc-123").parentFile)
        assertEquals(paths.root.absoluteFile.parentFile, paths.swapJournal().parentFile)
        assertFailsWith<StorageException.InvalidPath> { paths.stagingDir("../x") }
        assertFailsWith<StorageException.InvalidPath> { paths.stagingDir("") }
    }

    @Test
    fun errorMessagesDoNotContainAbsolutePaths() {
        val e = assertFailsWith<StorageException.InvalidPath> { paths.requireInside(File(tmp.root, "other/x.json")) }
        assertFalse(requireNotNull(e.message).contains(tmp.root.name))
    }
}
