# FitTrack — Architecture

Status: Draft v0.4 (2026-12-11) — M1 storage foundation implemented; §5 documents the implementation.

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

## 4. Package structure (M1 parts exist; the rest is planned)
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
│   ├── model/       (Food, FoodState, ServingUnit, FoodEntry, Workout, ExerciseSet, DaySummary, Profile, ...)
│   ├── calc/        (NutritionCalculator, MetCalorieEstimator, TargetCalculator, OverloadCalculator (volume, top set, e1RM), TrendCalculator (weekly/monthly averages, macro trends, workout frequency), GoalProgressCalculator)
│   ├── repository/  (interfaces)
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
| `StoragePaths(root)` | Only place that builds paths. Root = `filesDir/fittrack` (given by `AppContainer`; any directory in JVM tests). `topLevel(name)` (`[a-z][a-z0-9_]*.json`), `dayShard(FOOD_LOG/WORKOUT_LOG, LocalDate)`, `resolve(relative)`; auxiliary names (`.tmp`, `.bak`, `.bak.tmp`, unique `.corrupt-<UTC stamp>[-n]`); reserved resolvers for staging/replaced/journal locations next to the root (M10/M11). Every result is verified inside the root by canonical path (blocks `..`, absolute paths, drive letters, backslashes, NUL, hidden segments, symlink escapes). |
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

## 6. Calculation
- `entryNutrients = per100g[state] × (grams / 100)`; `grams = quantity × unit.gramsPerUnit` (ml → grams via density; unit without verified gram weight is not offered).
- Entry snapshot stores the resolved per-100 g values + unit conversion used, so history is immutable to later food edits.
- Day totals = sum of entry snapshots. Remaining = target − consumed (+ burned depending on D-07).
- Workout kcal = `MET × weightKg × hours` (gross) or `(MET − 1) × weightKg × hours` (net, default per D-08, avoids double counting with the activity factor already in the target). Mode is stored with each entry. MET from bundled exercise table keyed by exercise category × intensity. Duration is `MEASURED` (user-entered/timed) or `ESTIMATED` (`Σ sets × (reps × secPerRep + restSec)`), flagged in data and UI. Result carries an `explanation` object rendered in UI.
- Progressive overload (derived, never stored): per session top set, volume `Σ reps × weight(kg)`, estimated 1RM (Epley `w × (1 + reps/30)`, shown as an estimate, reps ≤ 12 only); previous-performance lookup = latest earlier session of the same exercise; comparison flags are informational and never prefill inputs.
- Analytics: all series computed from logs/profile by pure functions over day files (weekly/monthly averages count only days that have entries; unlogged days are gaps), aggregated incrementally and cached in memory.
- Target: Mifflin–St Jeor BMR × activity factor ± goal delta, overridable.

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

## 10. Navigation & UI
Single activity, Navigation Compose. Start destination is decided by repository state: no `meta.json` (or `onboarding.completed=false`) → **Onboarding graph** (Welcome: "Start from scratch" / "Load progress from a backup ZIP"; scratch flow: AI provider → API key → model → connection test → profile, with skip for the AI steps; restore flow reuses the M11 importer). Otherwise main graph with bottom bar: Dashboard · Add (food/workout) · Progress · History · Settings. Quantity prompt is a modal bottom sheet shared by all food entry points (favourites, frequent, search, AI, NL-parse items, copy) so the "never prefill" rule lives in one component with a test.

## 11. Dependencies
Approved set (D-02, D-04, D-05, D-06): single module, **manual DI**, kotlinx-serialization-json (+ plugin, **installed M1**), kotlinx-coroutines (**installed M1**; test artifact too), OkHttp, Navigation Compose, lifecycle-viewmodel-compose. Crypto (Keystore AES-GCM, PBKDF2, AES-GCM chunking) uses platform JCE only — no crypto dependency. Charts (M13): decision pending (D-18; Compose Canvas custom vs a library). Test: JUnit, kotlinx-coroutines-test, Turbine (optional), MockWebServer, Compose UI test, AndroidX test. No Room, Retrofit, Firebase, analytics. **Nothing in this list is installed yet; each is added in the milestone that first needs it, with a DECISIONS entry (CLAUDE rule 2).**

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

## 13. Open items
See `DECISIONS.md` for still-open proposals (D-07…D-09, D-12…D-15, D-17, D-18).
