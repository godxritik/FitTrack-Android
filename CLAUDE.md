# FitTrack — Project Guide for Claude

Native Android calorie, nutrition and workout tracker. Kotlin + Jetpack Compose, MVVM + repository pattern.
Fully local: no backend, no cloud database, no Firebase, no accounts, no Room/SQLite.

## Current status
- **Phase: M0, M1 and M2 accepted. M3, M4 and M5 implemented and automatically tested (not accepted). M6 (workout logging, Compendium MET verification for C-03, progressive overload, dashboard workout integration) implemented and automatically tested, not accepted; C-03 is verified for the mapped codes but awaits your spot-check (DECISIONS C-03). Do not start M7 without explicit approval.** Last automated run: unit 380 tests, 0 failed (M6 run); instrumented 28 tests (M3 run); lint not re-run.
- Toolchain (read from build files): AGP 9.5.3, Gradle 9.6.0, Kotlin 2.2.10, Compose BOM 2026.02.01, compileSdk/targetSdk 37, **minSdk 29** (approved, D-03), Java 11 source/target, JDK 25 for the daemon. Single module `:app`, package `com.fittrack.app`. Details: `docs/ARCHITECTURE.md` §1. Re-read from the files before quoting; do not trust this line if they changed.
- Approved decisions (`docs/DECISIONS.md` A-10…A-19): manual DI, kotlinx.serialization, OkHttp, Keystore AES-256-GCM, PBKDF2-HMAC-SHA256, HTTPS-only, single module, no Room/Firebase/backend. **Installed so far:** kotlinx-serialization-json 1.9.0 (+ plugin), kotlinx-coroutines-core/test 1.10.2 (M1); no new dependencies in M2. OkHttp, Navigation, ViewModel libs are not installed yet; add each only in the milestone that needs it, with a DECISIONS entry.
- Roadmap progress is tracked in `docs/IMPLEMENTATION_ROADMAP.md`. Update it when a milestone changes state.

## Documents (source of truth)
| File | Purpose |
|---|---|
| `docs/PRD.md` | Requirements and acceptance criteria |
| `docs/ARCHITECTURE.md` | Layers, modules, packages, storage, security, AI integration |
| `docs/DATA_SCHEMA.md` | JSON file layouts, fields, schema versioning, backup format |
| `docs/IMPLEMENTATION_ROADMAP.md` | Milestones, each independently testable |
| `docs/DECISIONS.md` | ADR log: accepted decisions A-xx/D-xx and remaining open proposals |
| `docs/TESTING_STRATEGY.md` | Test pyramid, required tests per area |

## Working rules
1. Implement one milestone at a time, only after the user approves it. Do not start features unprompted.
2. Do not add or upgrade dependencies without need; justify each new dependency in `docs/DECISIONS.md`.
3. No backend, no database. Persistence = JSON files in app-private storage (`context.filesDir`).
4. Any change that affects architecture, requirements, schema or progress must update the matching doc **in the same change**.
5. Docs must match actual project configuration. If they disagree, fix the docs or raise it.
6. Report test failures and skipped steps plainly.

## Hard invariants (never violate)
- **Quantity is never assumed or prefilled.** Selecting a food always opens a quantity+unit prompt with empty quantity. No "default 100 g", no "last used amount", no serving autofill. Log button disabled until the user enters a valid quantity and picks a unit.
- **Nutrition math is local.** AI returns per-100 g values (and verified serving-unit gram weights); the app computes all totals. AI never returns or computes daily totals.
- **Workout calories are local and transparent:** MET-based; formula and inputs shown to the user.
- **AI providers sit behind an interface** (`AiProvider`). No provider SDK types or JSON shapes leak into domain/ViewModels.
- **API keys are never stored in plaintext**, never logged, never in plain JSON, never in crash reports. Keystore-backed AES-GCM.
- **All file writes are atomic** (temp file + fsync + rename) and serialized per file.
- **Import is all-or-nothing:** validate fully in a staging dir, then swap atomically; failure leaves existing data untouched.
- **Offline-first for core flows:** history viewing and manual/cached food logging need no network.
- Manifest: `android:allowBackup="false"` and data-extraction rules excluding everything (Keystore keys don't survive device restore; our ZIP backup is the only supported path).  **Implemented in M0.**
- **HTTPS only** for all AI endpoints; cleartext denied by network security config and in code; no HTTP opt-in. `INTERNET` permission is added only in M8.
- **Backup = one password-encrypted payload** (all personal data + credentials; PBKDF2-HMAC-SHA256, AES-256-GCM chunked, fresh salt/nonces, authenticated versioned header). Independent of the device Keystore. Details: `docs/DATA_SCHEMA.md` §3.
- **Favourites are explicit and separate from frequent foods.** Natural-language food input extracts only user-stated quantities/units (null otherwise), never infers, and requires confirmation before saving.
- **Workout duration is labelled MEASURED vs ESTIMATED**; calories net of resting by default to avoid double counting with the activity factor; overload metrics are derived locally from per-set data.

## Domain rules (implemented in M2, package `com.fittrack.app.domain`)
- Domain code is pure Kotlin: no `android.*`, no Compose, no file or network I/O, no AI SDKs. Calculators are deterministic; time comes from an injected `Clock` or an explicit date.
- Quantities and units: a quantity is always user-entered and needs an explicit unit. No default quantity, unit, serving or body weight is ever assumed. Volume converts to grams only with a verified density. Serving units convert only when verified. Otherwise the result is a `MISSING_REQUIRED_DATA` or `UNSUPPORTED_CONVERSION` failure.
- Nutrient amounts are unknown unless stated. Unknown is never zero. Stored values are never overwritten by calculation; inconsistencies are warnings.
- Workout calories use the formula from DECISIONS C-01 (2026-12-11): gross = MET × 3.5 × kg ÷ 200 × minutes; net = max(0, MET − 1) × 3.5 × kg ÷ 200 × minutes. Duration is MEASURED or ESTIMATED and labelled. Missing inputs leave `calories = null` rather than guessing. Exercise is never added automatically: automatic targets use the activity-multiplier baseline, and the exercise add-back defaults to off and needs an explicit toggle plus a declared exercise-excluding baseline (C-02).
- DECISIONS C-03: MET values verified against the 2024 Compendium web tables for the mapped codes; limits and spot-check requirement in DECISIONS. Blocks M6 acceptance until you confirm. Deferred: C-06 (estimated 1RM, M6). Approved: C-08 (sex OTHER requires a manual target), P-01 (planning policies, configurable).
- Detail: `docs/ARCHITECTURE.md` §6.

## UI rules (implemented in M3, package `com.fittrack.app.ui`)
- Composables receive state and callbacks only. They never call repositories, calculators or the file system. ViewModels hold orchestration and expose immutable `StateFlow` state.
- Calculations are never repeated in UI code. Targets and weight-dependent values come from `ProfileTargetsCalculator` and the M2 calculators.
- User-visible text lives in `res/values/strings.xml`. Colours and sizes come from theme tokens (`FitTrack.colors`, `FitTrack.spacing`), not hard-coded in screens.
- Routes are defined only in `ui/navigation/Routes.kt`. Future routes are declared, not registered, until their milestone.
- The current weight is the latest weight history entry. The profile's `weightKg` is only the starting weight. Manual calorie targets never change with weight.
- The exercise add-back needs a manual target and a declared exclusion. Never assume it.

## Storage rules (implemented in M1, package `com.fittrack.app.data.storage`)
- Persist only through `JsonFileStore<T>` obtained from `StorageEnvironment.store(file, DocumentSpec)`; get files only from `StoragePaths` (`topLevel`, `dayShard`, `resolve`). Never use `java.io.File` writes, `Context.filesDir` or hand-built paths elsewhere. Never call a store from inside another store's `update` transform on the same file (non-reentrant lock).
- New persistent documents: `@Serializable` immutable model (no `schemaVersion` field), a `DocumentSpec` with a `SequentialSchemaMigrator` (add a `Migration` for every schema change; never edit shipped migrations), tests with golden files.
- Handle `StorageException` subtypes explicitly in repositories (`Corrupted` → ask the user; `write` replaces after quarantine; `UnsupportedSchemaVersion` → tell the user to update the app, never overwrite). Do not put document content in logs or messages.
- Anything that changes files outside the stores (restore swap) must hold `FileLocks.withLocks` and call `FileLocks.invalidate`.
- Path containment uses real paths (`toRealPath`), so symlinks and Windows junctions are resolved (DECISIONS O-09).
- Doc: `docs/ARCHITECTURE.md` §5.

## Conventions (apply as code is added)
- Kotlin only; Compose UI; single-activity; Navigation Compose.
- Unidirectional data flow: `UiState` (immutable) exposed via `StateFlow`; user intents as functions on the ViewModel.
- Layers: `ui` → `domain` ← `data`. Domain is pure Kotlin (no Android imports) so it is JVM-unit-testable.
- Repositories expose `Flow`/suspend functions; no file I/O outside `data`.
- Time: inject a `Clock`; store dates as ISO-8601 local date strings, timestamps as UTC instants.
- Money-like precision: nutrition in `Double`, rounded only for display.
- No `!!`; no `GlobalScope`; inject dispatchers.

## Build/test commands
Run from repo root. In Git Bash use `./gradlew.bat`; in cmd/PowerShell `gradlew.bat`.
- Build: `./gradlew.bat assembleDebug` (verified)
- JVM tests: `./gradlew.bat testDebugUnitTest` (verified; 372 tests, 0 skipped)
- Lint: `./gradlew.bat lintDebug` (verified)
- Instrumented: `./gradlew.bat connectedDebugAndroidTest` (verified on emulator `Medium_Phone_API_37.0`; 28 tests, last run after M3). It uninstalls the app afterwards; reinstall with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Start the emulator first: `$ANDROID_SDK/emulator/emulator.exe -avd Medium_Phone_API_37.0` (SDK path in `local.properties`).


## Development guidelines (apply to every future milestone)
- Prioritise functional implementation, development speed and token efficiency.
- Implement only the requested functionality. Do not modify existing application behaviour unless the milestone requires it.
- Add roughly 8–10 high-value automated tests per milestone. Cover critical business logic, data integrity and primary functionality only.
- Do not write exhaustive edge-case tests, mutation tests, redundant tests or unnecessary UI automation.
- Keep existing tests. Do not rewrite or delete them unless they are wrong or the behaviour they check has intentionally changed.
- Run the build and unit tests once after implementation. Repeat only if failures require a fix.
- Leave routine visual and functional verification to the user. Report it as pending rather than performing it.
- Update only the documentation sections relevant to the milestone.
- Avoid overengineering, premature abstractions and unnecessary refactoring.
- Do not re-read unchanged documentation when the context is already known.
- Keep completion reports concise: implemented features, test results, build status and known issues.
- Keep all security requirements and architectural invariants (see Hard invariants and Domain/Storage/UI rules above).
- Stop after the requested milestone is complete and wait for user approval before starting another.
