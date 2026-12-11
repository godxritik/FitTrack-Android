package com.fittrack.app.data.storage

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull

/**
 * JSON configuration used for every FitTrack document (ARCHITECTURE §5):
 * unknown keys are ignored, absent nullable keys decode to null, defaults are written so the
 * on-disk shape is explicit, and parsing is strict (no lenient quoting).
 *
 * Note: ignoring unknown keys means fields added by a *newer minor build* are dropped when the
 * file is rewritten. Files whose `schemaVersion` is newer than supported are refused instead
 * (never rewritten), which is the protection that matters.
 */
val FitTrackJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
    isLenient = false
    prettyPrint = false
}

/**
 * Describes one persistent document: its model serializer and schema history.
 *
 * The model [T] must NOT need to declare `schemaVersion`; the store injects it on write and
 * reads it before decoding (the file layout stays flat, as in DATA_SCHEMA.md). Models must be
 * immutable, because the store caches and shares decoded instances.
 */
class DocumentSpec<T>(
    val serializer: KSerializer<T>,
    val migrator: SchemaMigrator = SchemaMigrator.none(1),
) {
    val currentVersion: Int get() = migrator.currentVersion
    internal val typeLabel: String get() = serializer.descriptor.serialName
}

/** Result of turning stored bytes into a model. Pure; no I/O. */
internal sealed interface DecodeOutcome<out T> {
    /**
     * @param canonicalBytes bytes representing this value at the current schema version: the
     * original bytes when no migration was needed, otherwise the re-encoded migrated document.
     */
    class Ok<T>(val value: T, val migratedFromVersion: Int?, val canonicalBytes: ByteArray) : DecodeOutcome<T>

    class Corrupt(val kind: CorruptionKind, val detail: String? = null) : DecodeOutcome<Nothing>

    class UnsupportedVersion(val found: Int) : DecodeOutcome<Nothing>

    class MigrationFailed(val from: Int, val to: Int, val reason: String) : DecodeOutcome<Nothing>
}

@OptIn(ExperimentalSerializationApi::class)
internal class DocumentCodec<T>(
    private val spec: DocumentSpec<T>,
    private val json: Json = FitTrackJson,
) {

    fun currentVersion(): Int = spec.currentVersion

    fun oldestSupportedVersion(): Int = spec.migrator.oldestSupportedVersion

    /** Serializes [value] with `schemaVersion` first. Throws [StorageException.SerializationFailure]. */
    fun encode(value: T): ByteArray {
        val element = try {
            json.encodeToJsonElement(spec.serializer, value)
        } catch (e: SerializationException) {
            throw StorageException.SerializationFailure(spec.typeLabel, e::class.simpleName.orEmpty())
        } catch (e: IllegalArgumentException) {
            throw StorageException.SerializationFailure(spec.typeLabel, e::class.simpleName.orEmpty())
        }
        val obj = element as? JsonObject
            ?: throw StorageException.SerializationFailure(spec.typeLabel, "NotAJsonObject")
        return encodeDocument(obj)
    }

    private fun encodeDocument(obj: JsonObject): ByteArray {
        val versioned = buildJsonObject {
            put(SCHEMA_VERSION_FIELD, JsonPrimitive(spec.currentVersion))
            for ((key, value) in obj) if (key != SCHEMA_VERSION_FIELD) put(key, value)
        }
        return try {
            json.encodeToString(JsonObject.serializer(), versioned).encodeToByteArray()
        } catch (e: SerializationException) {
            throw StorageException.SerializationFailure(spec.typeLabel, e::class.simpleName.orEmpty())
        }
    }

    fun decode(bytes: ByteArray): DecodeOutcome<T> {
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            return DecodeOutcome.Corrupt(CorruptionKind.INVALID_ENCODING)
        }
        if (text.isBlank()) return DecodeOutcome.Corrupt(CorruptionKind.EMPTY)

        val element = try {
            json.parseToJsonElement(text)
        } catch (_: SerializationException) {
            // Message intentionally discarded: it can quote the input.
            return DecodeOutcome.Corrupt(CorruptionKind.MALFORMED_JSON)
        } catch (_: IllegalArgumentException) {
            return DecodeOutcome.Corrupt(CorruptionKind.MALFORMED_JSON)
        }
        val document = element as? JsonObject ?: return DecodeOutcome.Corrupt(CorruptionKind.NOT_AN_OBJECT)

        val versionElement = document[SCHEMA_VERSION_FIELD]
            ?: return DecodeOutcome.Corrupt(CorruptionKind.MISSING_SCHEMA_VERSION)
        val version = (versionElement as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: return DecodeOutcome.Corrupt(CorruptionKind.INVALID_SCHEMA_VERSION)
        if (version < 1) return DecodeOutcome.Corrupt(CorruptionKind.INVALID_SCHEMA_VERSION)

        val current = spec.currentVersion
        if (version > current || version < spec.migrator.oldestSupportedVersion) {
            return DecodeOutcome.UnsupportedVersion(version)
        }

        val migrated = version < current
        val ready = if (migrated) {
            try {
                spec.migrator.migrate(document, version)
            } catch (e: StorageException.MigrationFailed) {
                return DecodeOutcome.MigrationFailed(e.fromVersion, e.toVersion, e.reason)
            }
        } else {
            document
        }

        val value = try {
            json.decodeFromJsonElement(spec.serializer, ready)
        } catch (e: MissingFieldException) {
            val detail = "missing required field(s): ${e.missingFields.joinToString()}"
            return if (migrated) {
                DecodeOutcome.MigrationFailed(version, current, "migrated content invalid ($detail)")
            } else {
                DecodeOutcome.Corrupt(CorruptionKind.SCHEMA_MISMATCH, detail)
            }
        } catch (e: SerializationException) {
            return mismatch(migrated, version, current, e)
        } catch (e: IllegalArgumentException) {
            return mismatch(migrated, version, current, e)
        }

        val canonical = if (migrated) encodeDocument(ready) else bytes
        return DecodeOutcome.Ok(value, if (migrated) version else null, canonical)
    }

    private fun mismatch(migrated: Boolean, from: Int, to: Int, e: Exception): DecodeOutcome<Nothing> {
        val detail = "content does not match model (${e::class.simpleName})"
        return if (migrated) {
            DecodeOutcome.MigrationFailed(from, to, "migrated content invalid ($detail)")
        } else {
            DecodeOutcome.Corrupt(CorruptionKind.SCHEMA_MISMATCH, detail)
        }
    }
}
