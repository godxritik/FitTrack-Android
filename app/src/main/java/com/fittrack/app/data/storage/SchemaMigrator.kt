package com.fittrack.app.data.storage

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Name of the version field every persistent document carries (DATA_SCHEMA.md §2). */
const val SCHEMA_VERSION_FIELD = "schemaVersion"

/**
 * Upgrades a document (as a [JsonObject]) from an older schema version to [currentVersion].
 *
 * Implementations must be pure and deterministic (same input, same output; no clock, I/O or
 * randomness) so they are independently testable. They run on the raw JSON tree *before* it is
 * decoded into a model, so old shapes never need to exist as Kotlin classes.
 */
interface SchemaMigrator {
    val currentVersion: Int
    val oldestSupportedVersion: Int

    /**
     * @param document the stored document whose `schemaVersion` is [fromVersion]
     * @return the document at [currentVersion] (its `schemaVersion` field already set)
     * @throws StorageException.MigrationFailed when a step fails
     */
    fun migrate(document: JsonObject, fromVersion: Int): JsonObject

    companion object {
        /** For documents that have only ever had one version. */
        fun none(currentVersion: Int = 1): SchemaMigrator = SequentialSchemaMigrator(currentVersion, emptyList())
    }
}

/** One step: [fromVersion] -> `fromVersion + 1`. The step must not touch `schemaVersion`; it is set for it. */
class Migration(
    val fromVersion: Int,
    val transform: (JsonObject) -> JsonObject,
)

/**
 * Applies [migrations] in order (v1->v2, v2->v3, …). The chain must be contiguous and end at
 * `currentVersion - 1`; the oldest supported version is the first step's `fromVersion`.
 * Version steps are applied one at a time and `schemaVersion` is advanced by the framework, so a
 * step cannot forget or skip it.
 */
class SequentialSchemaMigrator(
    override val currentVersion: Int,
    migrations: List<Migration>,
) : SchemaMigrator {

    private val byFromVersion: Map<Int, Migration>

    override val oldestSupportedVersion: Int

    init {
        require(currentVersion >= 1) { "currentVersion must be >= 1" }
        val sorted = migrations.sortedBy { it.fromVersion }
        byFromVersion = sorted.associateBy { it.fromVersion }
        require(byFromVersion.size == sorted.size) { "duplicate migration fromVersion" }
        oldestSupportedVersion = sorted.firstOrNull()?.fromVersion ?: currentVersion
        sorted.forEachIndexed { index, migration ->
            require(migration.fromVersion == oldestSupportedVersion + index) { "migration chain has a gap" }
        }
        require(sorted.isEmpty() || sorted.last().fromVersion == currentVersion - 1) {
            "migration chain must end at currentVersion - 1"
        }
        require(oldestSupportedVersion >= 1) { "versions start at 1" }
    }

    override fun migrate(document: JsonObject, fromVersion: Int): JsonObject {
        if (fromVersion == currentVersion) return document
        if (fromVersion !in oldestSupportedVersion until currentVersion) {
            throw StorageException.MigrationFailed(null, fromVersion, currentVersion, "no migration path")
        }
        var doc = document
        for (version in fromVersion until currentVersion) {
            val step = byFromVersion.getValue(version)
            val result = try {
                step.transform(doc)
            } catch (e: Exception) {
                // Migration steps are arbitrary caller code; wrap anything they throw. Only the class name is kept.
                throw StorageException.MigrationFailed(null, version, version + 1, "step threw ${e::class.simpleName}")
            }
            doc = JsonObject(result + (SCHEMA_VERSION_FIELD to JsonPrimitive(version + 1)))
        }
        return doc
    }
}
