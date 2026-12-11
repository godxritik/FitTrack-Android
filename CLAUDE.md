# FitTrack — Project Guide for Claude

Native Android calorie, nutrition and workout tracker. Kotlin + Jetpack Compose, MVVM + repository pattern.
Fully local: no backend, no cloud database, no Firebase, no accounts, no Room/SQLite.

## Current status
- **Phase: M0 done (accepted). M1 (JSON storage foundation) implemented and verified 2026-12-11, awaiting user acceptance. No feature code exists (no repositories, calculators, UI).** Verified: `./gradlew.bat assembleDebug`, `testDebugUnitTest` (103 tests, 1 skipped on Windows, 0 failed), `lintDebug` (0 errors, 20 warnings), `connectedDebugAndroidTest` (9 tests, 0 failed, emulator API 37). Do not start M2 without explicit approval.
- Toolchain (read from build files): AGP 9.5.3, Gradle 9.6.0, Kotlin 2.2.10, Compose BOM 2026.02.01, compileSdk/targetSdk 37, **minSdk 29** (approved, D-03), Java 11 source/target, JDK 25 for the daemon. Single module `:app`, package `com.fittrack.app`. Details: `docs/ARCHITECTURE.md` §1. Re-read from the files before quoting; do not trust this line if they changed.
- Approved decisions (`docs/DECISIONS.md` A-10…A-18): manual DI, kotlinx.serialization, OkHttp, Keystore AES-256-GCM, PBKDF2-HMAC-SHA256, HTTPS-only, single module, no Room/Firebase/backend. **Installed so far:** kotlinx-serialization-json 1.9.0 (+ plugin), kotlinx-coroutines-core/test 1.10.2 (M1). OkHttp, Navigation, ViewModel libs are not installed yet; add each only in the milestone that needs it, with a DECISIONS entry.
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

## Storage rules (implemented in M1, package `com.fittrack.app.data.storage`)
- Persist only through `JsonFileStore<T>` obtained from `StorageEnvironment.store(file, DocumentSpec)`; get files only from `StoragePaths` (`topLevel`, `dayShard`, `resolve`). Never use `java.io.File` writes, `Context.filesDir` or hand-built paths elsewhere. Never call a store from inside another store's `update` transform on the same file (non-reentrant lock).
- New persistent documents: `@Serializable` immutable model (no `schemaVersion` field), a `DocumentSpec` with a `SequentialSchemaMigrator` (add a `Migration` for every schema change; never edit shipped migrations), tests with golden files.
- Handle `StorageException` subtypes explicitly in repositories (`Corrupted` → ask the user; `write` replaces after quarantine; `UnsupportedSchemaVersion` → tell the user to update the app, never overwrite). Do not put document content in logs or messages.
- Anything that changes files outside the stores (restore swap) must hold `FileLocks.withLocks` and call `FileLocks.invalidate`.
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
- JVM tests: `./gradlew.bat testDebugUnitTest` (verified; 103 tests, 1 skipped)
- Lint: `./gradlew.bat lintDebug` (verified)
- Instrumented: `./gradlew.bat connectedDebugAndroidTest` (verified on emulator `Medium_Phone_API_37.0`; 9 tests). It uninstalls the app afterwards; reinstall with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Start the emulator first: `$ANDROID_SDK/emulator/emulator.exe -avd Medium_Phone_API_37.0` (SDK path in `local.properties`).

