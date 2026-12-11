package com.fittrack.app.domain.serialization

import com.fittrack.app.domain.required

import com.fittrack.app.data.storage.DocumentSpec
import com.fittrack.app.data.storage.FitTrackJson
import com.fittrack.app.data.storage.ReadResult
import com.fittrack.app.data.storage.StorageFixture
import com.fittrack.app.domain.DomainFixtures
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.food.Favourite
import com.fittrack.app.domain.model.food.Food
import com.fittrack.app.domain.model.food.FoodState
import com.fittrack.app.domain.model.food.Preparation
import com.fittrack.app.domain.model.log.FoodLogEntry
import com.fittrack.app.domain.model.log.FoodLogFactory
import com.fittrack.app.domain.model.log.FoodLogRequest
import com.fittrack.app.domain.model.log.Meal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.nutrition.NutrientId
import com.fittrack.app.domain.nutrition.NutrientProfile
import com.fittrack.app.domain.units.MeasurementUnit
import com.fittrack.app.domain.units.ServingUnit
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DomainSerializationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val json: Json = FitTrackJson

    private fun food(): Food = DomainFixtures.food(
        name = "दाल (तूर) — ಕನ್ನಡ 🍛",
        states = listOf(
            DomainFixtures.rawRice(),
            FoodState(
                Preparation.OTHER, otherLabel = "pressure-cooked",
                per100g = NutrientProfile.of(NutrientId.ENERGY to 120.0, NutrientId.SODIUM to 0.0),
                densityGPerMl = 1.03,
                servingUnits = listOf(ServingUnit(MeasurementUnit.CUSTOM, label = "katori", gramsPerUnit = 120.0, verified = true)),
            ),
        ),
    ).copy(alternativeNames = listOf("Toor dal", "Arhar"), source = com.fittrack.app.domain.model.food.FoodSource.SEED)

    private fun entry(): FoodLogEntry = FoodLogFactory.create(
        FoodLogRequest(
            id = "e1", date = DomainFixtures.today, loggedAt = DomainFixtures.now, zoneId = DomainFixtures.zone,
            meal = Meal.DINNER, foodId = "food-rice", foodName = "दाल", state = DomainFixtures.rawRice(),
            quantity = 150.0, unit = MeasurementUnit.G, unitLabel = null, notes = "with ghee",
        ),
    ).getOrNull().required()

    @Test
    fun foodRoundTripsWithUnicodeNamesAndNestedStates() {
        val original = food()
        val decoded = json.decodeFromString(Food.serializer(), json.encodeToString(Food.serializer(), original))
        assertEquals(original, decoded)
    }

    @Test
    fun foodLogEntryRoundTripsAndKeepsUnknownNutrientsUnknown() {
        val original = entry()
        val text = json.encodeToString(FoodLogEntry.serializer(), original)
        val decoded = json.decodeFromString(FoodLogEntry.serializer(), text)
        assertEquals(original, decoded)
        assertNull(decoded.nutrients.knownAmount(NutrientId.FIBRE))
        assertFalse(text.contains("fiberG"))
    }

    @Test
    fun workoutEntryRoundTrips() {
        val workout = WorkoutEntry(
            id = "w1", date = DomainFixtures.today, loggedAt = DomainFixtures.now, zoneId = "Asia/Kolkata",
            bodyPart = com.fittrack.app.domain.model.workout.BodyPart.CHEST,
            exercise = DomainFixtures.exerciseRef(),
            sets = listOf(com.fittrack.app.domain.model.workout.WorkoutSet(1, 10, 60.0, com.fittrack.app.domain.model.workout.WeightUnit.KG)),
            measuredDurationMin = 45.0,
        )
        val decoded = json.decodeFromString(WorkoutEntry.serializer(), json.encodeToString(WorkoutEntry.serializer(), workout))
        assertEquals(workout, decoded)
    }

    @Test
    fun profileAndSecondaryModelsRoundTrip() {
        val profile: Profile = DomainFixtures.profile()
        assertEquals(profile, json.decodeFromString(Profile.serializer(), json.encodeToString(Profile.serializer(), profile)))
        val weight = DomainFixtures.weight(LocalDate.of(2026, 12, 1), 77.5)
        assertEquals(weight, json.decodeFromString(WeightEntry.serializer(), json.encodeToString(WeightEntry.serializer(), weight)))
        val favourite = Favourite("food-rice", Instant.parse("2026-12-01T00:00:00Z"))
        assertEquals(favourite, json.decodeFromString(Favourite.serializer(), json.encodeToString(Favourite.serializer(), favourite)))
    }

    @Test
    fun exerciseAddBackDefaultsToOffWhenNotStored() {
        // C-02: a profile without remainingIncludesExercise must decode to false (no automatic add-back).
        val text = """{"id":"p","birthDate":"1996-12-11","sex":"MALE","heightCm":178.0,"weightKg":78.0,"activityLevel":"MODERATE","goal":"MAINTAIN","createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"}"""
        assertFalse(json.decodeFromString(Profile.serializer(), text).remainingIncludesExercise)
        assertFalse(DomainFixtures.profile().remainingIncludesExercise)
    }

    @Test
    fun unknownOptionalFieldsAndNutrientKeysAreIgnored() {
        val text = """{"id":"f","name":"x","category":"GRAIN","source":"MANUAL","futureField":{"a":[1,2]},
            "states":[{"preparation":"RAW","per100g":{"kcal":100.0,"vitaminCMg":12.0},"extra":true}],
            "createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"}"""
        val food = json.decodeFromString(Food.serializer(), text)
        val profile = food.states.single().per100g
        assertEquals(100.0, profile.knownAmount(NutrientId.ENERGY).required(), 0.0)
        assertEquals(setOf(NutrientId.ENERGY), profile.known.keys)
    }

    @Test
    fun explicitNullNutrientMeansUnknown() {
        val profile = json.decodeFromString(NutrientProfileSerializer, """{"kcal":null,"proteinG":3.0}""")
        assertTrue(profile.knownAmount(NutrientId.ENERGY) == null)
        assertEquals(3.0, profile.knownAmount(NutrientId.PROTEIN).required(), 0.0)
    }

    @Test
    fun nonNumericNutrientValueIsASerializationFailure() {
        for (bad in listOf("""{"kcal":"200"}""", """{"kcal":true}""", """{"kcal":[1]}""")) {
            try {
                json.decodeFromString(NutrientProfileSerializer, bad)
                fail("expected failure for $bad")
            } catch (_: SerializationException) {
                // expected
            }
        }
    }

    @Test
    fun nutrientProfileWritesOnlyKnownValues() {
        val text = json.encodeToString(NutrientProfileSerializer, NutrientProfile.of(NutrientId.ENERGY to 200.0))
        val obj: JsonObject = json.parseToJsonElement(text).jsonObject
        assertEquals(listOf("kcal"), obj.keys.toList())
        assertEquals("200.0", obj.getValue("kcal").jsonPrimitive.content)
    }

    @Test
    fun invalidIsoDatesAreRejected() {
        val text = """{"id":"e","date":"11/12/2026","loggedAt":"2026-12-11T00:00:00Z","zoneId":"UTC","foodName":"x","preparation":"RAW","quantity":1.0,"unit":"G","resolvedGrams":1.0,"per100g":{},"conversion":{"method":"FIXED_MASS","gramsPerEnteredUnit":1.0},"nutrients":{},"meal":"SNACK"}"""
        try {
            json.decodeFromString(FoodLogEntry.serializer(), text)
            fail("expected invalid date to fail")
        } catch (_: SerializationException) {
            // expected
        }
    }

    @Test
    fun profileIsStoredThroughTheM1StoreWithSchemaVersionFirst() = runBlocking {
        val f = StorageFixture(tmp.root)
        val store = f.store("profile.json", DocumentSpec(Profile.serializer()))
        val profile = DomainFixtures.profile()
        store.write(profile)
        val text = f.paths.topLevel("profile.json").readText()
        assertTrue(text.startsWith("{\"schemaVersion\":1,"))
        assertEquals(ReadResult.Loaded(profile), f.restarted().store("profile.json", DocumentSpec(Profile.serializer())).read())
    }

    @Test
    fun foodLogEntryIsStoredInDaySharding() = runBlocking {
        val f = StorageFixture(tmp.root)
        val file = f.paths.dayShard(com.fittrack.app.data.storage.DayShardKind.FOOD_LOG, DomainFixtures.today)
        val store = f.env.store(file, DocumentSpec(FoodLogEntry.serializer()))
        val entry = entry()
        store.write(entry)
        assertEquals(ReadResult.Loaded(entry), f.restarted().env.store(file, DocumentSpec(FoodLogEntry.serializer())).read())
    }

}
