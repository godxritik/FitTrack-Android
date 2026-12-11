# FitTrack — Architecture

Status: Draft v1.0 (2026-12-11). M1 and M2 accepted; M3 to M6 implemented, not yet accepted. §10.3 describes M6 workout logging. §5.9 and §10 describe M3; §10.1 describes M4 food logging; §10.2 describes M5 dashboard and navigation.

## 1. Toolchain (actual project configuration)
Verified 2026-12-11 from `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, `app/build.gradle.kts`, `gradle/gradle-daemon-jvm.properties`, and a successful `./gradlew.bat assembleDebug testDebugUnitTest lintDebug`.

| Item | Actual | Source |
|---|---|---|
| Android Gradle Plugin | 9.5.3 | `libs.versions.toml` (`agp`) |
| Gradle | 9.6.0 | `gradle-wrapper.properties` |
| Kotlin | 2.2.10 (`kotlin` catalog entry; resolved `kotlin-stdlib` 2.2.10). AGP 9 built-in Kotlin: no `kotlin-android` plugin is applied, only `kotlin-compose` | `libs.versions.toml`, dependency report |
| Compose | BOM 2026.02.01 (resolves `ui` 1.10.4), Material 3 via BOM, Compose compiler via `org.jetbrains.kotlin.plugin.compose` 2.2.10 | `libs.versions.toml`, dependency report |
| compileSdk / targetSdk | 37 / 37 | `app/build.gradle.kts` |
| minSdk | **29** (Android 10). Differs from earlier 26 proposal — see D-03 | `app/build.gradle.kts` |
| Java source/target | 11 | `app/build.gradle.kts` |
| Gradle daemon JVM | JDK 25 (criteria in `gradle-daemon-jvm.properties`, foojay resolver plugin 1.0.0 in `settings.gradle.kts`); machine JDK is Oracle 25.0.5 | daemon properties, `java -version` |
| Android SDK | present, path in git-ignored `local.properties` (`ANDROID_HOME` unset) | `local.properties` |
| Application id / namespace | `com.fittrack.app` | `app/build.gradle.kts` |
| App version | 1.0 (code 1) | `app/build.gradle.kts` |
| Gradle flags | configuration cache ON, build cache ON, parallel ON, 2 GB daemon heap | `gradle.properties` |
| Repositories | `FAIL_ON_PROJECT_REPOS`; google + mavenCentral only | `settings.gradle.kts` |

Current dependencies. **Template-provided:** activity-compose 1.8.0, core-ktx 1.10.1, lifecycle-runtime-ktx 2.6.1 (resolves to 2.9.4 via BOM/transitives), Compose UI/graphics/tooling-preview/Material3 (BOM), JUnit 4.13.2, androidx-junit 1.1.5, Espresso 3.5.1, Compose UI test (junit4, manifest), `ui-tooling` (debug).
Observation (not changed): activity-compose / core-ktx / lifecycle / junit / espresso pins are old template defaults; bump only when a milestone needs it, with a note in `DECISIONS.md`.

**Added in M1 (2026-12-11, see DECISIONS A-17):** `org.jetbrains.kotlinx:kotlinx-serialization-json` 1.9.0, `org.jetbrains.kotlin.plugin.serialization` 2.2.10 (same version as the Kotlin catalog entry; applies on top of AGP 9 built-in Kotlin without issues), `kotlinx-coroutines-core` 1.10.2, `kotlinx-coroutines-test` 1.10.2 (test only). Resolving coroutines 1.10.2 upgraded the transitive `kotlinx-coroutines-android` from 1.8.1/1.9.0 to 1.10.2.
Not yet present (approved in principle, installed only when a milestone needs them): `lifecycle-viewmodel-compose`, Navigation Compose, OkHttp, MockWebServer, Turbine. See §11.

### Security configuration status (M0, verified in merged manifest 2026-12-11)
- `android:allowBackup="false"` ✅
- `backup_rules.xml` (API 29–30) and `data_extraction_rules.xml` (API 31+ cloud-backup and device-transfer) exclude all domains ✅
- `network_security_config.xml` with `cleartextTrafficPermitted="false"`, referenced from the manifest ✅
- No `INTERNET` permission and no other permission (the merged manifest only shows the AndroidX-generated `com.fittrack.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, which is app-internal) ✅
- Runtime verification of these on a device: see ROADMAP M0.
## 2. Principles
Local-first, privacy-first, pure-Kotlin domain, unidirectional data flow, atomic storage, AI as replaceable adapter.

## 3. Layers
```
ui (Compose screens, ViewModels, UiState)
   │ calls
domain (models, use cases, calculators, repository interfaces, AiProvider interface)  ← pure Kotlin
   ▲ implemented by
data (JSON file stores, repositories, crypto, backup, AI adapters, HTTP)
```
- **ui**: Composables are stateless where possible; ViewModel exposes `StateFlow<UiState>`; one-shot events via `Channel`/`SharedFlow`.
- **domain**: `NutritionCalculator`, `MetCalorieEstimator`, `TargetCalculator`, `DailyTotalsCalculator`, `FrequentFoodsRanker`, use cases (`LogFoodEntry`, `LogWorkout`, `GetDaySummary`, `LookupFoodViaAi`, `ExportBackup`, `ImportBackup`). No Android imports.
- **data**: repositories implement domain interfaces over `JsonFileStore`.

## 4. Package structure (M1, M2 and M3 parts exist; the rest is planned)
Single Gradle module `app` (confirmed by the actual project: only `:app` included) initially (small team, fast iteration); packages enforce boundaries. Split into modules later only if build times or boundary leaks justify it (D-02).

```
com.fittrack.app
├── FitTrackApp.kt (exists: Application, lazy AppContainer), MainActivity.kt (exists; template Greeting screen)
├── core/                       // exists: DispatcherProvider
├── di/                         // exists: AppContainer (manual DI, D-04)
├── ui/
│   ├── theme/ (exists: Color.kt, Theme.kt, Type.kt) navigation/ components/
│   ├── dashboard/   (DashboardScreen, DashboardViewModel, DashboardUiState)
│   ├── food/        (AddFoodScreen, QuantitySheet, FoodEditor, ...)
│   ├── workout/     (AddWorkoutScreen, SetEditor, ...)
│   ├── onboarding/ (WelcomeScreen, AiSetupFlow, ProfileSetup, RestoreFlow)  progress/ (charts, range selector, goal progress)
│   ├── history/ profile/ settings/ backup/ ai/ (incl. natural-language meal entry + review)
├── domain/
│   ├── common/      (EXISTS, M2: CalcResult, DomainIssue, Checks, fixed-point formatting)
│   ├── model/       (EXISTS, M2: food/ log/ workout/ profile/ progress/ models)
│   ├── calc/        (EXISTS, M2: MetCalorieEstimator, TargetCalculator, MacroTargetCalculator, DailyTotalsCalculator, FrequentFoodsRanker, ExercisePerformanceCalculator, WorkoutEntryFactory; TrendCalculator and GoalProgressCalculator planned for M13)
│   ├── nutrition/   (EXISTS, M2: NutrientId, NutrientProfile, NutritionCalculator)
│   ├── units/       (EXISTS, M2: MeasurementUnit, UnitConverter, ServingUnit, ConversionSnapshot)
│   ├── validation/  (EXISTS, M2: Profile, Food, Workout and Weight validators)
│   ├── serialization/ (EXISTS, M2: java.time and NutrientProfile serializers)
│   ├── repository/  (EXISTS, M3: ProfileRepository, WeightRepository, SettingsRepository, DataResult, DocumentState)
│   ├── usecase/     (EXISTS, M3: CreateProfile, RepairInitialWeight, IdGenerator)
│   ├── usecase/
│   └── ai/          (AiProvider, NutritionLookupRequest/Result, validators)
└── data/
    ├── storage/     (EXISTS, M1: StoragePaths, FileOps, AtomicFileWriter, FileLocks, DocumentCodec/DocumentSpec, SchemaMigrator, JsonFileStore, StorageEnvironment, StorageError)
    ├── repository/  (File*Repository implementations)
    ├── crypto/      (KeystoreSecretCipher, PasswordCipher)
    ├── backup/      (BackupExporter, BackupImporter, ChunkedAeadCipher, PasswordKdf, ArchiveValidator, Manifest)
    ├── ai/          (OpenAiProvider, GeminiProvider, AnthropicProvider, CompatibleProvider, HttpClientFactory, ProviderRegistry)
    └── seed/        (bundled exercise/MET table, starter foods — read-only assets)
```

## 5. Storage (implemented in M1 — `com.fittrack.app.data.storage`)

### 5.1 Components
| Class | Responsibility |
|---|---|
| `StoragePaths(root)` | Only place that builds paths. Root = `filesDir/fittrack` (given by `AppContainer`; any directory in JVM tests). `topLevel(name)` (`[a-z][a-z0-9_]*.json`), `dayShard(FOOD_LOG/WORKOUT_LOG, LocalDate)`, `resolve(relative)`; auxiliary names (`.tmp`, `.bak`, `.bak.tmp`, unique `.corrupt-<UTC stamp>[-n]`); reserved resolvers for staging/replaced/journal locations next to the root (M10/M11). Every result is verified inside the root by real path, with symlinks and Windows junctions resolved (blocks `..`, absolute paths, drive letters, backslashes, NUL, hidden segments, symlink and junction escapes; O-09). |
| `FileOps` / `JvmFileOps` | The only file-system seam: read, `writeSynced` (`FileChannel.force`), `copySynced` (never overwrites), `moveAtomic` (`Files.move(ATOMIC_MOVE)`, **no fallback**), delete, best-effort `syncDirectory`. Tests wrap it to inject failures/crashes. |
| `AtomicFileWriter` | tmp write+sync → optional backup (copy to `.bak.tmp`, sync, atomic rename to `.bak`) → atomic rename tmp→primary → best-effort directory sync. The primary is never opened for writing. Cleans orphan temps first. Typed errors with the failing stage. |
| `FileLocks` | One coroutine `Mutex` per canonical file (+ shared cache/observable state and quarantine bookkeeping), `withLock`, `withLocks` (sorted acquisition), `invalidate`. Weak-reference registry. |
| `DocumentSpec` / `DocumentCodec` / `FitTrackJson` | Model serializer + `SchemaMigrator`; encode/decode between model and bytes with `schemaVersion` handling and corruption classification. |
| `SchemaMigrator` / `SequentialSchemaMigrator` / `Migration` | Pure JSON-tree migrations `vN → vN+1`; chain validated at construction. |
| `JsonFileStore<T>` | Typed store: `read`, `readOrInitialize`, `write`, `update` (atomic read-modify-write), `delete`, `observe`. Created via `StorageEnvironment.store(file, spec)`. |
| `StorageEnvironment` | Bundle of paths, dispatchers, clock, locks, file ops, JSON config, writer. Built by `AppContainer` (manual DI). |
| `StorageException` hierarchy | `FileNotFound`, `InvalidPath`, `SerializationFailure`, `Corrupted`, `UnsupportedSchemaVersion`, `MigrationFailed`, `ReadFailed`, `WriteFailed`, `InsufficientStorage`, `RecoveryFailed`. |
| `core.DispatcherProvider` | Injected `io`/`default` dispatchers. |
| `di.AppContainer` / `FitTrackApp` | Lazy manual DI; building it does no I/O (verified: no `files/` directory exists after a plain launch). |

### 5.2 On-disk layout
`filesDir/fittrack/` with the documents from DATA_SCHEMA §1 (flat JSON, `schemaVersion` first). Day-sharded logs in `food_log/` and `workout_log/` (`yyyy-MM-dd.json`). Auxiliary files beside each primary: `<name>.tmp`, `<name>.bak`, `<name>.bak.tmp`, `<name>.corrupt-<yyyyMMdd'T'HHmmssSSS'Z'>[-n]`. No other locations, no external storage, no permissions.

### 5.3 Atomic write guarantees and limits
- **Atomic visibility:** a reader sees the complete old or complete new file. The new bytes are `force`d to disk before the rename; the rename is atomic (`rename(2)` semantics). If the platform cannot rename atomically the write **fails**; there is no copy-and-delete fallback.
- **Failure before the rename** (serialization, temp creation/write, backup, I/O error, disk full) leaves the primary byte-for-byte unchanged and removes temps. Serialization happens before any file is touched.
- **Durability is weaker than atomicity.** The directory entry is synced best-effort (not possible on every platform/FS). After a power loss the previous complete version may reappear; a half-written primary cannot. We do not promise the latest commit survives power loss.
- **Crash leftovers:** orphaned `.tmp`/`.bak.tmp` may remain; they are never promoted (they can be partial) and are deleted before the next write and on first access.
- **Backup (`.bak`)** = the previous *valid* version, taken only when the caller knows the primary is valid. A corrupt primary is never copied over a good backup.
- Disk-full is detected from the OS error text (`No space left`, `not enough space`) — best effort.

### 5.4 Concurrency
- All stores of the same canonical file share one `Mutex`; read-modify-write runs entirely inside it. Different files proceed in parallel. Multi-file operations (backup/restore later) must use `FileLocks.withLocks` (sorted order, no deadlock between opposite orders).
- Waiting for the lock is cancellable. **Once disk work starts it runs under `NonCancellable`** and the commit and the cache/state publication happen together, so a cancelled caller can find its change committed but never half-applied.
- Blocking I/O runs on the injected `io` dispatcher.
- **Limits:** in-process only (no cross-process or `adb` safety); the mutex is not reentrant (never call a store from inside another store's `update` transform on the same file); entries are weakly registered so the registry cannot grow without bound; values must be immutable; code that alters files outside the stores (M11 restore swap) must call `FileLocks.invalidate`.

### 5.5 Reads, cache and observation
- Per-file committed state (`Absent` / `Present(value)` / unknown) lives in the shared `FileLocks.Entry`. Cached reads take no lock and do no disk I/O; the cache and `observe()` change only after a successful commit (failed writes publish nothing). `observe()` emits the current state first, then each committed change; load errors surface to the collector.

### 5.6 Corruption handling (`read`)
1. Decode primary. Classified corruptions: empty/blank, invalid UTF-8, malformed JSON, not an object, missing/invalid `schemaVersion`, content not matching the model (`SCHEMA_MISMATCH`, e.g. a missing required field).
2. Corrupt → read `.bak`, validate it fully (including migration). If valid: copy the corrupt primary to a unique quarantine file (fsynced), atomically replace the primary with the backup, publish, and return `Loaded(recovery = RecoveryReport(quarantinedAs, problem))`.
3. No valid backup (missing / corrupt / newer schema): throw `Corrupted(kind, backup status, quarantinedAs)`. **The primary is left untouched** (nothing deleted or replaced); a copy is quarantined once per distinct content. The explicit way forward is `write(value)`, which quarantines the corrupt file and then replaces it. `readOrInitialize` and `update` never overwrite a corrupt file.
4. **Newer (or older-than-supported) schema is not corruption:** `UnsupportedSchemaVersion`; no recovery, no backup use, no quarantine, `write`/`update` refused; the file is never modified.
5. I/O failure during recovery → `RecoveryFailed`; originals are kept.
Error messages carry only relative file names, enum values, versions and class names — never JSON content or parser excerpts (kotlinx.serialization messages can quote input and are deliberately dropped).

### 5.7 Schema versioning and migration
- Flat envelope: `{"schemaVersion": n, ...model fields...}`. Models don't declare the field; the store writes `schemaVersion` first and reads it before decoding. JSON config: `ignoreUnknownKeys`, `explicitNulls=false`, `encodeDefaults`, strict (non-lenient) parsing.
- `SchemaMigrator` runs on the raw `JsonObject` before model decoding, one `vN→vN+1` step at a time (the framework sets the new version). Steps are pure/deterministic. A throwing step or migrated content that fails to decode → `MigrationFailed` and the stored file is untouched (no backup fallback, no quarantine).
- After a successful migration the migrated form is persisted with the pre-migration file kept as `.bak`; if persisting fails the migrated value is still returned and the migration reruns next time.
- Only a synthetic test migration exists (`SchemaMigrationTest`); real feature migrations are added with their schemas.

### 5.8 Derived data
Derived data (daily totals, frequent foods, analytics) is computed from logs, not persisted as authoritative (D-09, proposed). A `totals` snapshot, if ever stored, is verified on load.

### 5.9 Profile and weight synchronisation (M3)
`profile.json` and `weight_log.json` are separate files, and there is no cross-file transaction (none is claimed).
- **Source of truth:** the effective current weight is the latest entry in `weight_log.json`. `Profile.weightKg` is only the starting weight, used when the history is empty. Automatic targets are computed from the effective weight at display time and are never stored.
- **Creation order** (`CreateProfile`): write `profile.json` first, then create `weight_log.json` with one entry only if it does not exist (`initializeIfMissing`). An existing history is never modified by creation.
- **Repair** (`RepairInitialWeight`, run once per launch): if a profile exists but no history file exists, record the starting weight dated on the profile's creation date. An unreadable history is never touched.
- **Failure cases:** if the history write fails, the profile is still valid and its starting weight is used. If the app dies between the writes, the repair step fixes it on the next start.
- **Conflicts:** one measurement per date. A second one is a conflict, and the user edits the existing entry. Future dates are refused. The last remaining measurement cannot be deleted.
- **Manual targets** are never recalculated from weight.
- Each write is atomic and locked per file (M1). Concurrent edits to the same file do not lose entries (tested).

## 6. Calculation (implemented in M2 — `com.fittrack.app.domain`)

All policy values listed here are approved configurable planning defaults (DECISIONS P-01, 2026-12-11). They are not universal medical recommendations.

All calculators are pure Kotlin functions over immutable values. They take time through an injected `Clock` or an explicit `LocalDate`, never read files, never call the network, and never call AI providers. Every result is `CalcResult.Success(value, warnings)` or `CalcResult.Failure(issues)`. Issue messages name fields and limits only, never user values.

### 6.1 Canonical units
| Quantity | Canonical unit | Notes |
|---|---|---|
| Energy | kcal | stored as `NutrientId.ENERGY` |
| Macronutrients, sugars, fibre | g | per 100 g in profiles, consumed amounts in snapshots |
| Minerals, cholesterol | mg | |
| Food mass | g | KG, MG, OZ (28.349523125 g) convert on input |
| Volume | ml | converted to g only with a verified density (g/ml) |
| Body weight | kg | LB converts on input (0.45359237 kg); entered values are kept |
| Height | cm | |
| Time | minutes for exercise, hours in formulas | local `LocalDate` for days, UTC `Instant` for timestamps |

### 6.2 Unit conversion (`UnitConverter`)
`grams = quantity × gramsPerEnteredUnit`. Quantity must be finite and > 0 (fractions allowed). Fixed mass is exact. Volume needs a density. Serving units (PIECE, SLICE, CUP, TBSP, TSP, SERVING, CUSTOM) need a verified serving weight of the same unit (and label for CUSTOM). Missing gives `MISSING_REQUIRED_DATA`; unverified gives `UNSUPPORTED_CONVERSION`. Nothing is assumed: 1 ml is not 1 g, and there is no default weight for an egg, roti or bowl. The result keeps the original quantity, unit and a `ConversionSnapshot`.

### 6.3 Nutrition
- `nutrient consumed = nutrient per 100 g × grams / 100`, unrounded. Unknown stays unknown.
- Validation: non-finite or negative amounts are errors. These produce warnings only (`NutritionSanityPolicy`, configurable): energy above the limit, macro sum above the limit, sugar > carbohydrate, added sugar > sugar, saturated + trans fat > fat, and energy outside ±15 % of `4·P + 4·C + 9·F`. The source kcal is never overwritten.
- Snapshot: a food log entry copies the state's per-100 g values, the conversion and the calculated nutrients. Later food edits never change it. `FoodLogIntegrity.verify` recomputes from the snapshot to detect tampering.
- Preparation states are separate profiles. A food with several states requires an explicit choice (`Food.resolveState`).

### 6.4 Targets
- **BMR (Mifflin–St Jeor):** male `10·w + 6.25·h − 5·age + 5`; female `10·w + 6.25·h − 5·age − 161`. `OTHER` has no equation, so automatic calculation is refused and a manual target is required.
- **Automatic limits:** age 18–80, height 100–250 cm, weight 30–300 kg. Outside these gives `OUT_OF_SUPPORTED_RANGE`. `TargetPolicy` makes them configurable.
- **TDEE:** `BMR × activity multiplier` (SEDENTARY 1.2, LIGHT 1.375, MODERATE 1.55, ACTIVE 1.725, VERY_ACTIVE 1.9). The multiplier already includes habitual exercise.
- **Goal adjustment (configurable starting estimates):** LOSE −400 kcal, MAINTAIN 0, GAIN +300 kcal. Target = TDEE + adjustment.
- **Manual target:** 500–10000 kcal. Automatic BMR and TDEE are shown for reference only; there is no goal adjustment.
- **Review floor:** targets below 1500 kcal (male) or 1200 kcal (female) produce a `SUSPICIOUS_DATA` warning. They are not rejected.
- BMR and TDEE are always labelled as estimates, not measured expenditure.

### 6.5 Macro targets (`MacroTargetCalculator`, planning estimates)
- Protein = g/kg × weight: LOSE 1.8, MAINTAIN 1.4, GAIN 1.6 (configurable).
- Fat = 25 % of the calorie target ÷ 9 kcal/g (configurable).
- Carbohydrate = remaining calories ÷ 4 kcal/g. Protein and fat above the budget give `INCOMPATIBLE_TARGET`. Negative carbohydrate is never returned.
- Fibre = 14 g per 1000 kcal (configurable).
- Manual overrides are labelled `MANUAL`. A manual carbohydrate value that breaks the budget gives `INCOMPATIBLE_TARGET`.
- Targets are kept separate from consumption. They are planning estimates, and individual needs differ.

### 6.6 Workout calories (`MetCalorieEstimator`)
- **Formula (RESOLVED, DECISIONS C-01, 2026-12-11):** `gross kcal = MET × 3.5 × bodyWeightKg / 200 × durationMinutes`; `net kcal = max(0, MET − 1) × 3.5 × bodyWeightKg / 200 × durationMinutes`. Full precision internally; rounded only for display. Example: MET 5.0, 78 kg, 45 min → gross 307.125 kcal, net 245.7 kcal. This replaces the earlier MET × kg × h form and amends PRD AC-4 and AC-18.

- **Mode:** GROSS or NET is chosen by the profile (`workoutCalorieMode`, default NET, D-08). Both values are stored with the estimate.
- **MET table (`MetReferenceTable`, version `planning-v1`):** keyed by category and intensity only, never by exercise. These are planning defaults, **not yet verified** against the Compendium of Physical Activities (D-12).
- **Duration:**
  - A measured duration is used whenever it is given (`MEASURED`).
  - Otherwise the estimated duration (`ESTIMATED`) = Σ reps × 3 s + (sets − 1) × rest. There is no rest after the final set. Optional transition time is added only if given.
  - Missing reps, missing rest between multiple sets, no sets, or cardio without a measured duration gives `INSUFFICIENT_WORKOUT_INFO`. Nothing is guessed.
- **Rest basis:** resistance MET values include rest periods, so measured resistance durations are assumed to include rest (recorded as an assumption). Cardio is active time only.
- **Note:** the figures above depend on MET, body weight and duration only.
- **No direct load effect:** sets, reps and lifted weight affect calories only through duration. Heavier weight with the same duration gives identical calories (tested).
- **Missing body weight:** no estimate is made. The entry is saved with `calories = null` and a warning. Body weight is never defaulted.
- **Session vs exercise durations:** each exercise block carries its own duration. Session duration is informational and is never added to exercise durations.

### 6.7 Exercise double-counting prevention
- TDEE already includes habitual exercise through the activity multiplier. Logged workouts are never added to the calorie target automatically.
- `DailyTotalsCalculator` adds net workout kcal to the remaining allowance **only** when all three hold: `remainingIncludesExercise` is true (default **false**, DECISIONS C-02), the calculation is enabled by the caller, and the target's `BaselineBasis` is `USER_DECLARED_EXCLUDES_EXERCISE`. Automatic targets are always `ACTIVITY_INCLUDES_EXERCISE`, so the add-back never applies to them. Workout calories remain independently available in `DailyTotals.workouts` for display and reporting.

### 6.8 Daily totals (`DailyTotalsCalculator`)
- Filters by the stored local `date` only. Sums the stored snapshots and never recalculates from the library.
- Per nutrient: known subtotal, known entries, unknown entries and completeness (`NO_ENTRIES | COMPLETE | PARTIAL | UNKNOWN`). Unknown values are never treated as zero.
- Remaining base = target − consumed known energy. **Not clamped**, so an exceeded target is negative. Macro progress = consumed known ÷ target, also unclamped.
- Workout totals: gross and net are shown separately, plus the count of entries without an estimate.

### 6.9 Frequent foods (`FrequentFoodsRanker`)
- Usages come from actual food log entries. The window covers the last `windowDays`, including today. Future-dated and out-of-window usages are excluded and counted.
- Usages without a food reference are excluded and counted, as are usages whose food is no longer in the library.
- **Score** = Σ 0.5^(ageDays / halfLifeDays), default half-life 30 days. Order: score (descending), last use (descending), food id (ascending). Inputs are sorted first, so results do not depend on input order.
- Outputs ids only. No quantity or serving is inferred. Favourites are not consulted.

### 6.10 Exercise performance (`ExercisePerformanceCalculator`)
- Per session: sets, total reps, heaviest load, best set and volume.
- **Volume** = Σ reps × weight(kg), **only for WEIGHTED** exercises. BODYWEIGHT (added load), ASSISTED and CARDIO get no volume.
- **Best set:** heaviest load, then most reps, then lowest set index.
- **Previous session:** the latest earlier session of the same exercise, strictly before the given date. Matches by library id when both have one, otherwise by trimmed name.
- Individual sets are never replaced. M2 includes no performance predictions (no e1RM).

### 6.11 Validation (`validation/`)
Profiles, foods, workout entries and weight series are validated separately and return every issue found. Error codes: `INVALID_INPUT`, `MISSING_REQUIRED_DATA`, `UNSUPPORTED_CONVERSION`, `SUSPICIOUS_DATA` (warning), `INSUFFICIENT_WORKOUT_INFO`, `INCOMPATIBLE_TARGET`, `OUT_OF_SUPPORTED_RANGE`.

### 6.12 Serialization compatibility (M2)
Models are `@Serializable`. Enums serialize by name. `LocalDate` and `Instant` use ISO-8601 text (`domain/serialization`). `NutrientProfile` writes known values only, reads missing or `null` as unknown, ignores unknown keys, and rejects non-numeric values as a serialization failure. Documents are written through `JsonFileStore` with `schemaVersion` first (M1). Model classes never declare `schemaVersion`.

## 7. AI integration
```kotlin
interface AiProvider {
  val id: ProviderId
  suspend fun lookupNutrition(req: NutritionLookupRequest): AiResult<NutritionLookupResponse>
  suspend fun parseMealText(req: MealTextRequest): AiResult<MealTextResponse>   // M9
  suspend fun listModels(): AiResult<List<ModelInfo>>                            // onboarding model selection
  suspend fun testConnection(): AiResult<Unit>
}
```
- Domain defines request/response types and a strict JSON schema; each adapter translates to the vendor wire format (OpenAI Chat/Responses, Gemini `generateContent`, Anthropic Messages, generic OpenAI-compatible) and normalises errors (`Auth`, `RateLimit`, `Network`, `BadResponse`, `Cancelled`).
- `ProviderRegistry` builds a provider from `AiProviderConfig` (non-secret, in `ai_providers.json`) + secret fetched from `SecretStore` at call time only.
- Responses go through `NutritionResponseValidator` (schema, ranges, Atwater consistency). Nothing is saved without user confirmation.
- Prompts are versioned constants in `domain/ai`; models/URLs are configuration, not code.
- HTTP: OkHttp (+ kotlinx.serialization) — D-05. Timeouts, no logging of headers/bodies. **HTTPS only**: endpoints validated as `https://` at config time and again at call time; no cleartext path exists (D-10 superseded). Added in M8 together with `INTERNET`.
- Use cases exposed to domain: `lookupNutrition` (per-100 g per state + verified units) and `parseMealText` (candidate items with name and only user-stated quantity/unit, else null; any totals in the response are discarded). Quantity inference is forbidden in prompts, parser and validator (tests assert null stays null).
- No vendor SDKs (keeps dependency surface small and providers swappable).

## 8. Security
- **Secrets at rest (device)**: AES-256-GCM key generated in Android Keystore (non-exportable, `setUserAuthenticationRequired(false)` default; StrongBox when available). Ciphertext+IV stored in `secrets.json`. Plain key never written. (M7)
- **Backup confidentiality**: the **entire** backup payload (all personal data and credentials) is encrypted with a key derived from the user's backup password via PBKDF2-HMAC-SHA256 (≥ 600k iterations, ≥16-byte fresh random salt per export, parameters in the authenticated header; D-06), AES-256-GCM chunked with fresh nonce prefix per export, header bound as AAD. Portable: independent of the device Keystore. Argon2id is a possible future `kdf.alg` (header is versioned) but not v1. Password never stored or logged; key material zeroed after use. Supersedes the earlier "credentials-only encryption" plan (D-11 resolved).
- Manifest `allowBackup=false`; `backup_rules.xml` and `data_extraction_rules.xml` exclude every domain (cloud backup and device transfer); the ZIP export is the only way data leaves the device. `FLAG_SECURE` on key-entry and backup-password screens. Keys masked in UI, excluded from `toString`, logs and saved state.
- **Network**: `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally with system trust anchors only. In addition the app rejects any non-`https` AI endpoint in code (config validation + OkHttp `ConnectionSpec.MODERN_TLS`/`RESTRICTED_TLS`, no cleartext spec) — defence in depth. There is **no** HTTP opt-in (D-10 superseded); users with local servers need an HTTPS front.
- `INTERNET` permission is absent until M8 and added only then; no other permissions without a documented need.
- Zero secrets in `SavedStateHandle`/Compose `rememberSaveable`.

## 9. Backup / restore flow
Format details: `DATA_SCHEMA.md` §3. Key properties: outer ZIP = plaintext non-personal `backup.header.json` + `payload.enc`; payload = chunked AES-256-GCM over an inner ZIP holding all data files and optional `credentials.json`; key = PBKDF2-HMAC-SHA256(password, fresh salt, ≥600k iterations); header authenticated as AAD; nothing depends on the device Keystore.

**Export** (M10): user enters + confirms password (strength hint; warning that loss is unrecoverable) → snapshot-consistent read (hold store locks briefly or copy files to a private staging dir) → read credentials from `SecretStore` into memory → stream inner ZIP through the chunk encryptor into `payload.enc` (no plaintext inner ZIP on disk) → assemble outer ZIP in cache dir → write to user-chosen Uri via SAF (`CreateDocument`) → delete staging; zero password/key arrays after use.
**Import** (M11; also used by onboarding, M12):
1. Read via SAF `OpenDocument` into cache; enforce outer ZIP limits and allow-list (`backup.header.json`, `payload.enc`).
2. Parse header; bound-check KDF/cipher params; derive key from password; decrypt+authenticate all chunks (including final marker) into a staging inner ZIP. Authentication failure (wrong password or tampering) → stop; nothing changed, no oracle distinguishing the two.
3. Validate inner ZIP (zip-slip, size/ratio/count limits, allow-listed names), manifest `archiveId` = header's, SHA-256 of every file, JSON parse + schema validation + semantic checks; migrate older schema versions in staging.
4. Re-encrypt credentials with the **new device's** Keystore key; write `secrets.json` into staging; build `ai_providers.json` references.
5. Show preview summary; user confirms.
6. **Swap**: rename `fittrack/` → `fittrack.old-<id>/`, rename `staging-<id>/` → `fittrack/`, then delete old. A `swap.journal` marker lets startup recovery finish or roll back after a crash. All on the same filesystem so renames are atomic. On first launch there is no old directory; same journal logic applies.
7. Reload repositories; invalidate caches; mark onboarding completed (`origin=RESTORED`) inside the imported `meta.json`.
Failure at any step before 6 deletes staging and leaves live data untouched (on first launch: the app remains in onboarding with no data).

## 10. UI architecture (implemented in M3 — `com.fittrack.app.ui`)

**Shape.** Single activity (`MainActivity`) hosting Compose. Navigation Compose 2.9.8 with type-safe routes. Start destination is decided once per launch by `AppViewModel` (temporary M3 routing, replaced in M12):
- no readable profile → `ProfileSetup`;
- readable profile → `Home`;
- profile file unreadable → `StartupProblem` (never auto-replaced).

**Layers.** Composables take state and callbacks only; they never call repositories, calculators or the file system. ViewModels expose immutable `StateFlow` UI state and take user intents as functions. ViewModels call repository interfaces (`domain.repository`) and domain calculators (`domain.calc`). They contain no formulas of their own. Repository implementations live in `data.repository` and sit on the M1 `JsonFileStore`. Dependencies are wired manually in `AppContainer` (D-04) and exposed to Compose through `LocalAppContainer`; factories are in `ui/app/ViewModelFactories`.

**Routes** (`ui/navigation/Routes.kt`): `Home`, `ProfileSetup(replaceUnreadable)`, `ProfileOverview`, `EditProfile`, `Targets`, `WeightHistory`, `Settings`, `StartupProblem`. Future routes (`Dashboard`, `FoodLog`, `WorkoutLog`, `History`, `Progress`, `AiConfiguration`, `Backup`) are declared only and are not registered in the graph.

**Navigation rules.** Navigation only from the resumed destination, so repeated taps do not stack screens. Back uses the same guard. Setup and problem screens clear the back stack when leaving. Domain models hold no navigation.

**Design system** (`ui/theme`):
- Colours are semantic tokens. The Material colour roles are set from a fixed "Dark Athletic" palette (charcoal neutrals, restrained lime primary). Dynamic colour is off (DECISIONS D-17, updated in M3).
- Extra tokens (`FitTrackColors`): protein, carbohydrate, fat, warning, divider, panel.
- Spacing, elevation, motion durations and shapes are tokens (`Tokens.kt`), read through `FitTrack.spacing` and related accessors.
- Type: compact headings; large numerals for values. Text sizes are in sp, so they scale with the user's font setting.
- Components (`ui/components`): primary, secondary and tertiary buttons, text and number fields, date field (Material date picker, future dates disabled), choice list, segmented control, switch row, section header, metric display, macro split bar, panel, nav row, detail row, loading, empty and error states, notice, confirmation dialog, snackbar via `MessageEffect`, and the screen frame. Dark and light previews exist for the main screens.

**Input.** Numbers are typed as text and parsed by `NumberText`, which accepts `.` or `,` and rejects signs, grouping and exponents. Values are never rounded when parsed. Imperial inputs (ft/in, lb) are converted to canonical cm and kg before saving (`BodyMeasurements`).

**Errors.** Domain errors become `DataError` kinds and then user messages (`UiMessages.kt`). Text lives only in `strings.xml`, mapped by `Labels`. A failed save keeps the input and does not navigate away.

### 10.1 Food logging (implemented in M4 — `domain/model/food`, `domain/model/log`, `data/repository/JsonFoodRepositories.kt`, `ui/food`)
- Repositories (domain interfaces in `FoodRepositories.kt`): `FoodLibraryRepository` (`foods.json`), `FavouritesRepository` (`favourites.json`), `FoodLogRepository` (one store per local date; `allEntries()` feeds frequent-food ranking). All writes go through `JsonFileStore`.
- Logging: `QuantityDrafts.check` builds a `FoodLogRequest` and calls `FoodLogFactory.create`, so the preview equals the saved entry. The quantity sheet (`QuantityFlow`) is shared by the picker and the day log. Quantity and unit start empty; density, serving weight and unit name appear only when the chosen unit needs them.
- Editing: an entry is edited from its own snapshot (`editTargetFor`), not from the current food.
- ViewModels: `FoodLibraryViewModel`, `FoodEditorViewModel` (values typed as text, parsed on save; blank stays unknown), `FoodPickerViewModel` (favourites, frequent, search), `DayLogViewModel` (one day, totals via `DailyTotalsCalculator`, flagged entries).
- Seeding: `AppContainer.seedStarterFoods()` runs once at start through `AppViewModel` (`seedIfMissing`).
- Routes: `DayLog(date?)`, `FoodPicker(date, meal)`, `FoodLibrary`, `FoodEditor(foodId?)`. Home has rows for the food log and food library.
- Category: chosen in the food editor (default OTHER). A density or serving weight typed in the quantity sheet applies to the entry; with "Remember for future use" it is also saved to the matching preparation state, before the entry, and past entries are never changed. Starter library: one food; expansion deferred to M9.

### 10.2 Dashboard and navigation (implemented in M5 — `ui/dashboard`, `ui/navigation/BottomBar.kt`)
- `DashboardViewModel` (StateFlow, eager) combines the selected date's food log with profile, weight history, settings and recovery notices. It calls `DailyTotalsCalculator`, `ProfileTargetsCalculator` and `TargetCalculator` (through the summary). It adds no calculation of its own.
- Workouts: `DashboardViewModel.workouts` is empty until M6. Burned calories are shown as "not tracked" while there are no records.
- Editing and deleting reuse `QuantityFlow` (quantity sheet) and the repository methods. The totals refresh from the repository flows.
- Navigation: `AppBottomBar` lives in the app root (`FitTrackAppRoot`). It is shown on the three top-level destinations (`Route.Home`, `Route.FoodLibrary`, `Route.ProfileOverview`) through `TopTab`. Switching tabs uses `saveState` and `restoreState`, so each tab keeps its state. Pushed screens do not show the bar. Workout and Progress are added as tabs in their milestones.
- Layout tokens: spacing, colours and motion come from `FitTrack`. Strings are in `strings.xml`.

### 10.3 Workout logging (implemented in M6 — `ui/workout`, `domain/calc/CompendiumMet.kt`, `domain/calc/ProgressiveOverload.kt`)
- `WorkoutLogViewModel` (day, totals via `DailyTotalsCalculator`, grouped history). `ExercisePickerViewModel` and `ExerciseEditorViewModel` (exercise library). `WorkoutBlockViewModel` (one exercise): previous session, records and comparison from `ExercisePerformanceCalculator` and `ProgressiveOverload`. The calorie preview and the saved entry come from `WorkoutEntryFactory`.
- Repositories: `ExerciseLibraryRepository` (`exercises.json`) and `WorkoutRepository` (`workout_log/{date}.json`), both through `JsonFileStore`.
- Routes: `WorkoutLog` (tab), `ExercisePicker(date)`, `ExerciseEditor(exerciseId?)`, `WorkoutBlock(date, exerciseId?, entryId?)`. Saving a block returns to the workout tab.
- The dashboard reads the same workout log for the selected date. Its totals are not recalculated in the UI.

## 11. Dependencies
M2 added none. M3 added `androidx.navigation:navigation-compose` 2.9.8, `androidx.lifecycle:lifecycle-viewmodel-compose` 2.9.4 and `androidx.lifecycle:lifecycle-runtime-compose` 2.9.4, plus `espresso-core` 3.7.0 for instrumented tests only (DECISIONS A-20). The Compose BOM, Kotlin 2.2.10 and AGP are unchanged.


## 12. Architectural risks
| # | Risk | Mitigation |
|---|---|---|
| R1 | Corrupt/partial JSON writes | Atomic writes, `.bak`, quarantine, fault-injection tests |
| R2 | Concurrent writers / lost updates | Per-file mutex, repository-owned single writer, read-modify-write in lock |
| R3 | Performance as data grows | Day-sharded logs; lazy loading; cached indexes for food library; benchmark at 5 years of data |
| R4 | Keystore key lost (reinstall, device restore, biometric changes, OEM bugs) | Detect `KeyPermanentlyInvalidated`/decrypt failure → mark credentials as needing re-entry; password-encrypted backup restores credentials onto a new Keystore key |
| R5 | Backup password loss | Clear warning at export; no recovery possible (entire payload is encrypted); password confirmation; optional "test restore" prompt |
| R6 | Malicious/malformed ZIP | Zip-slip, size/count/ratio limits on outer and inner ZIP, allow-list, authenticated decryption before any parsing, hash verification, staging |
| R7 | Crash mid-import swap | Journal + startup recovery; tested by fault injection |
| R8 | AI hallucinated/inaccurate nutrition | Schema + Atwater sanity checks, user review, source label "AI estimate", editable, never auto-saved |
| R9 | Provider API drift / model deprecation | Adapter isolation, configurable model, contract tests with recorded fixtures |
| R10 | API key leakage via logs/crash/UI state | Redacting types, no body logging, saved-state exclusion, tests grepping logs |
| R11 | Snapshot vs reference semantic drift (food edits) | Entries snapshot values; editing a food affects only future entries |
| R12 | Unit ambiguity (ml vs g, raw vs cooked) | Only verified gram weights offered; state mandatory choice; density required for ml |
| R13 | Schema evolution | `schemaVersion` per file, migrator tests, refuse newer versions |
| R14 | Time zones/DST/day boundaries | Entries store local date + UTC instant + zone; day is the stored local date |
| R15 | Cleartext / downgrade of AI traffic, key leakage to untrusted host | HTTPS only (code + network security config), no HTTP opt-in; warn before sending the key to a custom host; pin to configured host only |
| R16 | Android scoped storage/SAF quirks on import/export | Use SAF contracts only; copy to cache; tested on multiple API levels |
| R17 | JDK 25 / AGP compatibility | Resolved for now: AGP 9.5.3 + Gradle 9.6.0 build cleanly on JDK 25 (verified 2026-12-11). Re-check on AGP/Gradle upgrades |
| R18 | Unverified MET reference values give inaccurate calorie estimates | Mandatory M6 acceptance criterion: verify against a published Adult Compendium with recorded source, version, activity IDs and mappings (DECISIONS C-03). Until then values are labelled planning defaults in the UI and data |
| R19 | Exercise double counting (activity multiplier plus logged workouts) | Automatic targets never add exercise; add-back requires explicit opt-in and a declared exercise-excluding baseline (DECISIONS C-02). Tested in DailyTotalsCalculatorTest |
| R20 | Tampered or corrupted stored nutrient values | `FoodLogIntegrity.verify` recomputes from the snapshot; wired into the food repository load path in M4 (acceptance criterion) |
| R21 | Path escape through Windows junctions | Containment uses real paths (`toRealPath`); tested with a junction on Windows (O-09). Residual lock-key limitation documented |
## 13. Open items
See `DECISIONS.md`. Open after M2: D-08 (NET default needs explicit confirmation), D-12 (blocks M6 acceptance, C-03), D-13, D-14, D-17, D-18, D-19; D-15 is partly implemented (workout sets).
