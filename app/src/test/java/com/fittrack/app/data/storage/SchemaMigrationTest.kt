package com.fittrack.app.data.storage

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Synthetic schema history for a toy document: v1 {name} -> v2 {title} -> v3 {title, wordCount}. */
@Serializable
data class Doc(val title: String, val wordCount: Int)

class SchemaMigrationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun rename(doc: JsonObject) = JsonObject(
        doc.filterKeys { it != "name" } + ("title" to (doc["name"] ?: JsonPrimitive(""))),
    )

    private fun addWordCount(doc: JsonObject) = JsonObject(
        doc + ("wordCount" to JsonPrimitive(doc.getValue("title").jsonPrimitive.content.split(" ").size)),
    )

    private val v1ToV2 = Migration(1, ::rename)
    private val v2ToV3 = Migration(2, ::addWordCount)

    private fun spec(vararg steps: Migration, current: Int = steps.size + 1) =
        DocumentSpec(Doc.serializer(), SequentialSchemaMigrator(current, steps.toList()))

    private fun StorageFixture.primary() = paths.topLevel("profile.json")

    // ---- migrator in isolation (pure, deterministic) ----

    @Test
    fun migratorAppliesStepsSequentiallyAndAdvancesVersionItself() {
        val migrator = SequentialSchemaMigrator(3, listOf(v1ToV2, v2ToV3))
        val v1 = buildJsonObject { put("schemaVersion", 1); put("name", "hello big world") }
        val out = migrator.migrate(v1, 1)
        assertEquals(3, out.getValue("schemaVersion").jsonPrimitive.int)
        assertEquals("hello big world", out.getValue("title").jsonPrimitive.content)
        assertEquals(3, out.getValue("wordCount").jsonPrimitive.int)
        assertFalse(out.containsKey("name"))
    }

    @Test
    fun migratorIsDeterministic() {
        val migrator = SequentialSchemaMigrator(3, listOf(v1ToV2, v2ToV3))
        val v1 = buildJsonObject { put("schemaVersion", 1); put("name", "a b") }
        assertEquals(migrator.migrate(v1, 1), migrator.migrate(v1, 1))
    }

    @Test
    fun migrationStartingMidChainOnlyRunsRemainingSteps() {
        val migrator = SequentialSchemaMigrator(3, listOf(v1ToV2, v2ToV3))
        val v2 = buildJsonObject { put("schemaVersion", 2); put("title", "one two") }
        assertEquals(2, migrator.migrate(v2, 2).getValue("wordCount").jsonPrimitive.int)
    }

    @Test
    fun invalidChainsAreRejectedAtConstruction() {
        assertFailsWith<IllegalArgumentException> { SequentialSchemaMigrator(3, listOf(v1ToV2)) } // does not reach current-1
        assertFailsWith<IllegalArgumentException> { SequentialSchemaMigrator(4, listOf(v1ToV2, v2ToV3.let { Migration(3, it.transform) })) } // gap
        assertFailsWith<IllegalArgumentException> { SequentialSchemaMigrator(2, listOf(v1ToV2, v1ToV2)) } // duplicate
        assertFailsWith<IllegalArgumentException> { SequentialSchemaMigrator(0, emptyList()) }
    }

    @Test
    fun stepThatThrowsBecomesMigrationFailedWithoutLeakingMessage() {
        val migrator = SequentialSchemaMigrator(2, listOf(Migration(1) { error("PRIVATE-VALUE") }))
        val e = assertFailsWith<StorageException.MigrationFailed> { migrator.migrate(buildJsonObject { put("schemaVersion", 1) }, 1) }
        assertEquals(1, e.fromVersion)
        assertEquals(2, e.toVersion)
        assertFalse(e.toString().contains("PRIVATE-VALUE"))
    }

    // ---- through the store ----

    @Test
    fun olderDocumentIsMigratedPersistedAndOldVersionKeptAsBackup() = runTest {
        val f = StorageFixture(tmp.root)
        f.primary().writeText("""{"schemaVersion":2,"title":"a b c"}""")
        val store = f.store("profile.json", spec(v1ToV2, v2ToV3))
        val r = store.read() as ReadResult.Loaded
        assertEquals(Doc("a b c", 3), r.value)
        assertEquals(2, r.migratedFromVersion)
        assertTrue(f.primary().text().contains("\"schemaVersion\":3"))
        assertTrue(f.paths.backupFileFor(f.primary()).text().contains("\"schemaVersion\":2"))
        // second read: already current
        val again = f.restarted().store("profile.json", spec(v1ToV2, v2ToV3)).read() as ReadResult.Loaded
        assertNull(again.migratedFromVersion)
        assertEquals(Doc("a b c", 3), again.value)
    }

    @Test
    fun multipleSequentialMigrationsRunFromOldestVersion() = runTest {
        val f = StorageFixture(tmp.root)
        f.primary().writeText("""{"schemaVersion":1,"name":"x y"}""")
        val r = f.store("profile.json", spec(v1ToV2, v2ToV3)).read() as ReadResult.Loaded
        assertEquals(Doc("x y", 2), r.value)
        assertEquals(1, r.migratedFromVersion)
    }

    @Test
    fun newerThanSupportedSchemaIsRejectedAndSourceUnmodified() = runTest {
        val f = StorageFixture(tmp.root)
        val content = """{"schemaVersion":4,"title":"t","wordCount":1}"""
        f.primary().writeText(content)
        val e = assertFailsWith<StorageException.UnsupportedSchemaVersion> {
            f.store("profile.json", spec(v1ToV2, v2ToV3)).read()
        }
        assertEquals(4, e.found)
        assertEquals(3, e.current)
        assertEquals(1, e.oldestSupported)
        assertEquals(content, f.primary().text())
        assertFalse(f.paths.backupFileFor(f.primary()).exists())
    }

    @Test
    fun olderThanOldestSupportedIsRejectedWithoutChanges() = runTest {
        val f = StorageFixture(tmp.root)
        val content = """{"schemaVersion":1,"name":"x"}"""
        f.primary().writeText(content)
        // only v2 -> v3 is supported
        assertFailsWith<StorageException.UnsupportedSchemaVersion> {
            f.store("profile.json", DocumentSpec(Doc.serializer(), SequentialSchemaMigrator(3, listOf(v2ToV3)))).read()
        }
        assertEquals(content, f.primary().text())
    }

    @Test
    fun failedMigrationPreservesOriginalData() = runTest {
        val f = StorageFixture(tmp.root)
        val content = """{"schemaVersion":1,"name":"keep me"}"""
        f.primary().writeText(content)
        val failing = DocumentSpec(
            Doc.serializer(),
            SequentialSchemaMigrator(2, listOf(Migration(1) { error("bug in migration") })),
        )
        val e = assertFailsWith<StorageException.MigrationFailed> { f.store("profile.json", failing).read() }
        assertEquals(1, e.fromVersion)
        assertEquals(content, f.primary().text())
        assertFalse(f.paths.backupFileFor(f.primary()).exists())
        assertEquals(0, f.primary().parentFile?.listFiles { x -> x.name.contains("corrupt") }.orEmpty().size)
    }

    @Test
    fun migrationProducingInvalidContentIsRejectedAndSourceKept() = runTest {
        val f = StorageFixture(tmp.root)
        val content = """{"schemaVersion":1,"name":"keep me"}"""
        f.primary().writeText(content)
        // v1 -> v2 forgets to produce `title` and `wordCount`
        val sloppy = DocumentSpec(Doc.serializer(), SequentialSchemaMigrator(2, listOf(Migration(1) { it })))
        val e = assertFailsWith<StorageException.MigrationFailed> { f.store("profile.json", sloppy).read() }
        assertTrue(e.reason, e.reason.contains("invalid"))
        assertEquals(content, f.primary().text())
    }

    @Test
    fun failedMigrationDoesNotFallBackToTheBackup() = runTest {
        val f = StorageFixture(tmp.root)
        f.primary().writeText("""{"schemaVersion":1,"name":"x"}""")
        f.paths.backupFileFor(f.primary()).writeText("""{"schemaVersion":3,"title":"older good","wordCount":2}""")
        val bad = DocumentSpec(Doc.serializer(), SequentialSchemaMigrator(3, listOf(v1ToV2, Migration(2) { error("x") })))
        assertFailsWith<StorageException.MigrationFailed> { f.store("profile.json", bad).read() }
        assertTrue(f.primary().text().contains("\"schemaVersion\":1"))
    }

    @Test
    fun writeStampsTheCurrentSchemaVersion() = runTest {
        val f = StorageFixture(tmp.root)
        f.store("profile.json", spec(v1ToV2, v2ToV3)).write(Doc("t", 1))
        assertTrue(f.primary().text().startsWith("{\"schemaVersion\":3,"))
    }

    @Test
    fun failureToPersistMigrationStillReturnsMigratedValueAndKeepsOriginal() = runTest {
        val faulty = FaultyFileOps()
        val f = StorageFixture(tmp.root, faulty)
        val content = """{"schemaVersion":2,"title":"a b"}"""
        f.primary().writeText(content)
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED)
        val r = f.store("profile.json", spec(v1ToV2, v2ToV3)).read() as ReadResult.Loaded
        assertEquals(Doc("a b", 2), r.value)
        assertEquals(content, f.primary().text())
    }
}
