# FitTrack — Implementation Roadmap

Status legend: ⬜ not started · 🟨 in progress · ✅ done. Each milestone is independently testable and ends with green tests plus doc updates. Work starts only on user approval. Milestones were renumbered 2026-12-11 (M0–M15); old M12/M13 became M14/M15, and onboarding (M12) and analytics (M13) were added.

| # | Milestone | Status |
|---|---|---|
| M0 | Project scaffold and security configuration | ✅ (accepted by user 2026-12-11) |
| M1 | JSON storage foundation | ✅ implemented and verified 2026-12-11 — awaiting your acceptance |
| M2 | Domain models and calculators | ⬜ |
| M3 | Profile and calorie targets | ⬜ |
| M4 | Food library, favourites and manual logging | ⬜ |
| M5 | Dashboard | ⬜ |
| M6 | Workout logging and progressive overload | ⬜ |
| M7 | Secure credential storage | ⬜ |
| M8 | AI provider integration | ⬜ |
| M9 | AI nutrition lookup and natural language logging | ⬜ |
| M10 | Backup export | ⬜ |
| M11 | Backup import | ⬜ |
| M12 | First-launch onboarding | ⬜ |
| M13 | Progress analytics and charts | ⬜ |
| M14 | Offline, accessibility and performance | ⬜ |
| M15 | Hardening and release preparation | ⬜ |

## M0 — Project scaffold and security configuration (✅)
Project created by the user in Android Studio (Empty Activity, Compose); retained, not recreated; versions unchanged (AGP 9.5.3, Gradle 9.6.0, Kotlin 2.2.10, Compose BOM 2026.02.01, minSdk 29 / target+compile 37).
**Acceptance criteria and status (2026-12-11):**
- ✅ `./gradlew.bat assembleDebug`, `testDebugUnitTest`, `lintDebug` pass (lint: 0 errors, 16 warnings — 16 warnings: 7 UnusedResources, 6 GradleDependency, 1 NewerVersionAvailable, 1 ObsoleteLintCustomCheck, 1 RedundantLabel — template/dependency-version items, not triaged; M15).
- ✅ Merged manifest (`app/build/intermediates/merged_manifests/debug/…/AndroidManifest.xml`): `allowBackup="false"`, `dataExtractionRules`, `fullBackupContent`, `networkSecurityConfig` present; no `INTERNET` or other permission.
- ✅ `backup_rules.xml` and `data_extraction_rules.xml` (cloud-backup + device-transfer) exclude all domains; `network_security_config.xml` denies cleartext.
- ✅ Runtime on emulator `Medium_Phone_API_37.0` (API 37): app installs and launches to the template "Hello Android!" screen without crash; `connectedDebugAndroidTest` ran 1 test (template `ExampleInstrumentedTest`), 0 failures.
- ✅ Docs reconciled (CLAUDE.md, PRD, ARCHITECTURE, DATA_SCHEMA, ROADMAP, DECISIONS, TESTING_STRATEGY) and decisions A-10…A-16 recorded.
- ⬜ Not verified at runtime: that Auto Backup / device transfer actually exclude data (`adb shell bmgr`/`dumpsys backup` on a device) and that cleartext is blocked on the wire — the latter cannot be tested until M8 adds `INTERNET` and a network call. Both are tracked as M8/M14 tests and in the manual checklist.
- ⬜ Package skeleton (`domain/`, `data/`, …) intentionally not created in M0; created with M1/M2 when real code lands.
Left in 🟨 until you confirm acceptance.

## M1 — JSON storage foundation (implemented; awaiting acceptance)
Delivered (see ARCHITECTURE §5): `StoragePaths`, `FileOps`/`JvmFileOps`, `AtomicFileWriter`, `FileLocks`, `DocumentSpec`/`DocumentCodec`, `SchemaMigrator`/`SequentialSchemaMigrator`, `JsonFileStore<T>` (read, readOrInitialize, write, update, delete, observe), typed `StorageException`s, `StorageEnvironment`, `core.DispatcherProvider`, manual DI `AppContainer` + `FitTrackApp`. Dependencies added: kotlinx-serialization-json 1.9.0 (+ plugin 2.2.10), kotlinx-coroutines-core/test 1.10.2 (DECISIONS A-17). No feature repositories, calculators, UI or backup code.
**Verified 2026-12-11:** `assembleDebug`, `testDebugUnitTest` (103 tests, 1 skipped, 0 failed), `lintDebug` (0 errors, 20 warnings), `connectedDebugAndroidTest` on emulator API 37 (9 tests, 0 failed); app still launches (no crash, no disk I/O at startup).
**Not covered / known limitations:** in-process locking only; durability against power loss is best-effort (directory sync); real power-loss/process-kill and OEM filesystem behaviour not tested (crashes are simulated); disk-full detection is message-based; observable state is per file and keyed by canonical path; the symlink test is skipped on this Windows host; no performance benchmark yet (M14).
**Tests:** see TESTING_STRATEGY §3 "Storage (M1)". Covers AC-5 (simulated).

## M2 — Domain models and calculators
Pure-Kotlin models; `NutritionCalculator` (per-100 g × grams, unit→grams, density), `DailyTotalsCalculator`, `MetCalorieEstimator` (gross/net, duration MEASURED vs ESTIMATED, explanation), `TargetCalculator` (BMR/TDEE), `FrequentFoodsRanker`, `OverloadCalculator` (volume, top set, e1RM, previous-session lookup), `TrendCalculator`, `GoalProgressCalculator`.
**Tests:** table-driven unit tests (AC-2, AC-3, AC-4, AC-16, AC-17, AC-18, AC-19 fixtures), rounding, edge cases (0, huge, missing density, single data point, gaps).

## M3 — Profile and calorie targets
`ProfileRepository`, weight log, goal fields, profile/settings UI, auto vs manual targets, D-07/D-08 toggles with explanatory text.
**Tests:** repo tests; ViewModel tests; target computation; UI test for editing profile.

## M4 — Food library, favourites and manual logging (offline)
`FoodRepository`, `FavouritesRepository` (explicit list, separate from derived frequent foods), `FoodLogRepository`, Add Food screen (Favourites, Frequent, search, manual create), shared **QuantitySheet** (empty, no prefill, state/unit mandatory choice), edit/delete entries, meal category.
**Tests:** AC-1 UI test across all entry points incl. favourites; AC-13; raw vs cooked; snapshot immutability; frequent ranking independent of favourites; totals update on add/edit/delete.

## M5 — Dashboard
Day navigation, calorie summary, macro/fibre progress, day history list (food + workout placeholder), empty states.
**Tests:** ViewModel state from fake repos; Compose semantics tests; offline (no network permission present).

## M6 — Workout logging and progressive overload
Exercise library (seed asset + custom), body part → exercise picker, per-set reps/weight editor (each set kept), optional duration/rest/intensity, **previous performance** display (reference only), overload indicators, MET estimate with visible explanation and Measured/Estimated label, net-by-default, history, dashboard "burned" integration.
**Tests:** estimator unit tests; AC-15, AC-16, AC-17, AC-18; set editor UI tests; calories stored with inputs and mode; edit recompute rules.

## M7 — Secure credential storage
`SecretStore` over Keystore AES-256-GCM; key-invalidated handling; redacting `Secret` type; secrets UI shell.
**Tests (instrumented):** encrypt/decrypt, tamper detection, key deletion → graceful "re-enter key"; no plaintext in files/logs (AC-8).

## M8 — AI provider integration
Adds `INTERNET` permission and OkHttp. `AiProvider` interface (`lookupNutrition`, `listModels`, `testConnection`), request/response schema, validator, adapters for OpenAI, Gemini, Anthropic, custom-compatible; provider config UI; **HTTPS-only enforcement**; error normalisation.
**Tests:** MockWebServer contract tests per adapter (success, malformed, 401, 429, timeout); validator tests (Atwater, bounds); AC-10 (http:// rejected at config and call time; instrumented check that cleartext is blocked by network security config); no secret in logs.

## M9 — AI nutrition lookup and natural language logging
"Look up with AI" in Add Food; `parseMealText` and multi-item natural-language entry with review screen; save to library with `source=AI`; every item goes through QuantitySheet rules; offline/not-configured states.
**Tests:** AC-14 (missing quantities stay null; AI totals ignored; nothing persisted before confirm); ViewModel tests with fake provider; UI flow; invalid AI JSON path; AC-1 for NL items.

## M10 — Backup export
`BackupExporter`, `PasswordKdf` (PBKDF2), `ChunkedAeadCipher`, inner manifest/hashes, optional credentials (D-19), SAF create-document, UI with password confirm and warnings.
**Tests:** AC-20 (no readable personal data/credentials in ZIP bytes; fresh salt/nonce per export); header-as-AAD tamper tests; truncation/reorder detection; KDF bounds; password round-trip; inner manifest verification.

## M11 — Backup import
`ArchiveValidator`, staging, outer/inner zip-slip/size limits, schema migration in staging, credentials re-encrypted with local Keystore, atomic swap + journal + startup recovery, preview summary.
**Tests:** malicious ZIP corpus; tampered header/ciphertext/hash; wrong password → no change; crash injection at each swap step; export→wipe→import equality incl. working credentials on a different Keystore key (AC-6, AC-20).

## M12 — First-launch onboarding
Welcome screen with exactly two paths; scratch flow (AI provider → key → model → connection test → profile) with skippable AI steps; restore path reuses M11; onboarding state in `meta.json`; start-destination routing.
**Tests:** AC-11, AC-12; skip-AI leaves app fully usable offline; restore failure leaves first-launch state; onboarding never reappears; instrumented end-to-end.

## M13 — Progress analytics and charts
Progress area: weight history, weekly/monthly calorie trends, macro trends, workout frequency, exercise performance history, progressive-overload charts, goal progress; range selector; accessible text summaries; chart approach per D-18.
**Tests:** AC-19 fixtures for every series; empty/one-point/gap handling; ViewModel tests; semantics/a11y tests; performance on 5 years of data.

## M14 — Offline, accessibility and performance
Airplane-mode verification, TalkBack/semantics, font scale, large-data benchmark (5 years incl. Progress), startup time.
**Tests:** AC-7, perf thresholds, a11y checks.

## M15 — Hardening and release preparation
R8/ProGuard rules, signing, lint clean (triage the 16 baseline warnings), dependency review/bumps (O-01), privacy review, README/user docs, full regression.

## Dependencies
M0→M1→M2→(M3,M4)→M5→M6; M7→M8→M9; M1+M7→M10→M11→M12 (onboarding needs M3, M8 and M11); M13 after M6 (and M3/M4/M5 data); M14/M15 last. M7–M9 can proceed in parallel with M5–M6 if desired.
