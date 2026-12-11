package com.fittrack.app.domain.serialization

import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull

/**
 * Encodes only known nutrients as a flat object (`{"kcal": 350, "proteinG": 8.1}`), matching
 * DATA_SCHEMA. Unknown values are omitted. On decode:
 * - `null` and absent keys mean unknown (never zero);
 * - keys from a newer build that this build does not recognise are ignored;
 * - a non-numeric or non-finite value is a serialization failure (file is treated as corrupted).
 */
object NutrientProfileSerializer : KSerializer<NutrientProfile> {
    private val objectSerializer = JsonObject.serializer()

    override val descriptor: SerialDescriptor = objectSerializer.descriptor

    override fun serialize(encoder: Encoder, value: NutrientProfile) {
        val json = buildJsonObject {
            for ((id, amount) in value.known) put(id.wireKey, JsonPrimitive(amount))
        }
        encoder.encodeSerializableValue(objectSerializer, json)
    }

    override fun deserialize(decoder: Decoder): NutrientProfile {
        val json = decoder.decodeSerializableValue(objectSerializer)
        val known = LinkedHashMap<NutrientId, Double>()
        for ((key, element) in json) {
            val id = NutrientId.fromWireKey(key) ?: continue
            if (element is JsonNull) continue
            val primitive = element as? JsonPrimitive
                ?: throw SerializationException("nutrient value must be a number or null")
            val amount = if (primitive.isString) null else primitive.doubleOrNull
            if (amount == null || !amount.isFinite()) {
                throw SerializationException("nutrient value must be a finite number")
            }
            known[id] = amount
        }
        return NutrientProfile(known)
    }
}
