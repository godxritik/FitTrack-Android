# FitTrack — Implementation Roadmap

Status legend: ⬜ not started · 🟨 in progress · ✅ done. Each milestone is independently testable and ends with green tests plus doc updates. Work starts only on user approval. Milestones were renumbered 2026-12-11 (M0–M15); old M12/M13 became M14/M15, and onboarding (M12) and analytics (M13) were added.

| # | Milestone | Status |
|---|---|---|
| M0 | Project scaffold and security configuration | ✅ (accepted by user 2026-12-11) |
| M1 | JSON storage foundation | ✅ accepted (approval of M2 follows the M1 report) |
| M2 | Domain models and calculators | ✅ accepted 2026-12-11 (C-01 and C-02 changes applied) |
| M3 | Profile, calorie targets, weight and UI foundation | 🟨 implemented; manual verification incomplete; NOT accepted |
| M4 | Food library, favourites and manual logging | 🟨 implemented; automated tests pass; manual checks pending; NOT accepted |
| M5 | Dashboard | 🟨 implemented; automated tests pass; device checks pending; NOT accepted |
| M6 | Workout logging and progressive overload | 🟨 implemented; automated tests pass; C-03 spot-check and device checks pending; NOT accepted |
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

## M1 — JSON storage foundation (✅)
Delivered (see ARCHITECTURE §5): `StoragePaths`, `FileOps`/`JvmFileOps`, `AtomicFileWriter`, `FileLocks`, `DocumentSpec`/`DocumentCodec`, `SchemaMigrator`/`SequentialSchemaMigrator`, `JsonFileStore<T>` (read, readOrInitialize, write, update, delete, observe), typed `StorageException`s, `StorageEnvironment`, `core.DispatcherProvider`, manual DI `AppContainer` + `FitTrackApp`. Dependencies added: kotlinx-serialization-json 1.9.0 (+ plugin 2.2.10), kotlinx-coroutines-core/test 1.10.2 (DECISIONS A-17). No feature repositories, calculators, UI or backup code.
**Verified 2026-12-11:** `assembleDebug`, `testDebugUnitTest` (103 tests, 1 skipped, 0 failed), `lintDebug` (0 errors, 20 warnings), `connectedDebugAndroidTest` on emulator API 37 (9 tests, 0 failed); app still launches (no crash, no disk I/O at startup).
**Not covered / known limitations:** in-process locking only; durability against power loss is best-effort (directory sync); real power-loss/process-kill and OEM filesystem behaviour not tested (crashes are simulated); disk-full detection is message-based; observable state is per file and keyed by canonical path; the symlink test is skipped on this Windows host; no performance benchmark yet (M14).
**Tests:** see TESTING_STRATEGY §3 "Storage (M1)". Covers AC-5 (simulated).

## M2 — Domain models and calculators (✅ accepted 2026-12-11)
Delivered (ARCHITECTURE §4, §6; DATA_SCHEMA §2.1; DECISIONS A-19, C-01…C-08, P-01): pure-Kotlin models, `UnitConverter`, `NutritionCalculator` with sanity policy, `MetCalorieEstimator` with the versioned `planning-v1` table, `TargetCalculator` (BMR/TDEE/manual), `MacroTargetCalculator`, `DailyTotalsCalculator`, `FrequentFoodsRanker`, `ExercisePerformanceCalculator`, `WorkoutEntryFactory`, validators, and `@Serializable` persistence compatible with the M1 store. No UI, repositories, AI or backup code. No new dependencies.
**Conditional approval resolved (2026-12-11):**
- **C-01 resolved:** formula changed to `MET × 3.5 × kg / 200 × minutes` (gross) and `max(0, MET − 1) × 3.5 × kg / 200 × minutes` (net). MET 5.0, 78 kg, 45 min → 307.125 gross, 245.7 net. PRD AC-4 and AC-18 amended.
- **C-02 approved with changes:** default `remainingIncludesExercise` is now `false` (model and schema). The add-back needs an explicit toggle and a declared exercise-excluding baseline. Workout calories are always reported.
- **C-03 open, blocking M6:** planning-v1 MET values are not verified. M6 AC-21 gate added.
- **C-06 approved:** estimated 1RM deferred to M6 (AC-25).
- **C-08 approved:** sex OTHER requires a manual target. Explained in M3 UI (AC-22).
- **P-01 approved:** configurable planning defaults (see DECISIONS P-01).
**Verified 2026-12-11 (after the changes):** `assembleDebug` ✅; `testDebugUnitTest` 256 tests, 0 skipped, 0 failed; `lintDebug` 0 errors, 20 warnings (recorded in DECISIONS O-07, not suppressed); `connectedDebugAndroidTest` see §Regression below.
**Also fixed during this review (M1 code):** containment now uses real paths, so Windows junctions are resolved (DECISIONS O-09). The link test runs on Windows and no longer skips.
**Known limitations carried forward:** MET values unverified (C-03); no UI consumer yet; `FoodLogIntegrity` not yet on the load path (AC-24, M4); `FileLocks` keys still use `canonicalPath` (O-09).

## M3 — Profile, calorie targets, weight and UI foundation (🟨 implemented, NOT accepted)
Delivered: design system (Dark Athletic tokens, light/dark/system, components), Navigation Compose with centralised routes, profile setup/edit/overview, unit-aware input (cm/ft-in, kg/lb), automatic and manual calorie targets with an expandable breakdown, macro targets with overrides, weight history with add/edit/delete, settings (theme, units, calculation preferences), JSON repositories (profile, weight, settings) on the M1 store, and temporary start routing.
Acceptance criteria status:
- ✅ AC-22 (sex OTHER explanation; other features usable): instrumented `ProfileFlowUiTest.sexOtherIsGuidedToAManualTarget`; unit tests `ProfileFormViewModelTest.sexOtherRequiresAManualTargetWithGuidance`, `ProfileTargetsTest.sexOtherHasNoAutomaticValues…`.
- ✅ AC-23 (add-back off by default; explicit declaration): `TargetsWeightSettingsUiTest.exerciseAddBackIsDisabledForAutomaticTargets`; `ProfileTargetsTest.exerciseAddBackIsEffectiveOnly…`; `SettingsViewModelTest`-equivalent coverage in `WeightSettingsAppViewModelTest`.
- ⬜ Manual emulator checks not yet completed (see below).
Automated results at last run: unit tests 354 (98 new in M3), 0 failed; instrumented 28 (19 new in M3), 0 failed; lint 0 errors, 15 warnings.
**Not yet verified (required before acceptance):**
- profile editing from the overview on the device (only the automated path is covered);
- manual calorie target entry on the device (automated coverage exists);
- macro override editing and reset on the device;
- weight add, edit and delete on the device, including the same-date conflict message;
- light and dark rendering reviewed in screenshots (only three screenshots captured so far, of which the setup form and home were inspected);
- keyboard does not hide required inputs on small screens;
- logcat has no fatal exceptions after the full manual pass;
- process-kill relaunch (automated relaunch covers activity restart only).

## M4 — Food library, favourites and manual logging (offline)
**Status (2026-12-11): 🟨 implemented, NOT accepted.** Delivered: food library (search, create, edit, delete; raw, cooked and other states; per-100 g values; verified serving units and density), favourites as a separate list, manual food logging through one quantity sheet (quantity and unit start empty; density, serving weight and unit name are requested only when the unit needs them), day log with meals, totals, edit and delete, frequent foods, and `FoodLogIntegrity` on the load path (AC-24, flagged never corrected). Starter library: one food only (DECISIONS M4). Automated: `assembleDebug` succeeded; unit 364 tests, 0 failed (10 new in `FoodLoggingTest`). Instrumented tests and lint were not re-run for M4. Pending manual device checks: quantity sheet (no prefill; blocked until quantity and unit); add, edit and delete food; serving-weight and density prompts; favourites and frequent ordering; day-log totals after add, edit and delete; flagged-entry display; offline use; light and dark rendering.
`FoodRepository`, `FavouritesRepository` (explicit list, separate from derived frequent foods), `FoodLogRepository`, Add Food screen (Favourites, Frequent, search, manual create), shared **QuantitySheet** (empty, no prefill, state/unit mandatory choice), edit/delete entries, meal category.
**Tests:** AC-1 UI test across all entry points incl. favourites; AC-13; raw vs cooked; snapshot immutability; frequent ranking independent of favourites; totals update on add/edit/delete.

**Acceptance added 2026-12-11 (M2 review):** AC-24 — `FoodLogIntegrity.verify` runs on the food log repository load path; an entry whose nutrients do not match its snapshot is flagged to the user and never silently corrected.

## M5 — Dashboard
**Status (2026-12-11): 🟨 implemented, NOT accepted.** Delivered: daily dashboard (date navigation, date picker, return to today; target, consumed, burned (not tracked until M6), remaining with over-target display; calorie ring; protein, carbohydrate, fat and fibre progress; weight and goal), meal sections with totals, add, edit and delete (reusing the M4 quantity sheet and picker), expandable nutrition details with unknown values marked, bottom navigation (Home, Food, Profile) with a Log food action, and DashboardViewModel on StateFlow. Automated: unit 372 tests, 0 failed (8 new in DashboardViewModelTest); assembleDebug succeeded. Not run: instrumented tests and lint. Pending manual checks: layout in light and dark themes; date picker; tab switching keeps the selected date; Log food meal chooser; over-target display; offline use; edit and delete refresh the totals.
Day navigation, calorie summary, macro/fibre progress, day history list (food + workout placeholder), empty states.
**Tests:** ViewModel state from fake repos; Compose semantics tests; offline (no network permission present).

## M6 — Workout logging and progressive overload
**Status (2026-12-11): 🟨 implemented, NOT accepted.** Delivered: exercise library (about 40 starter exercises by body part and cardio, custom exercises, equipment, search, editing, deletion); workout logging with per-set reps and weight (kg or lb), add, remove and duplicate sets, multiple exercises per date, cardio duration, distance, speed and incline, weighted, bodyweight and assisted types; WorkoutRepository on day-sharded JSON; calorie estimates from MetCalorieEstimator using Compendium 2024 codes, gross and net, measured versus estimated duration; previous-session comparison, volume, personal records and Epley e1RM (1–10 reps, labelled as estimate); workout tab and bottom navigation tab; dashboard burned, duration, exercises completed and workout card. C-03: MET values verified against the 2024 Compendium web tables for the mapped codes (limits in DECISIONS). Automated: unit 380 tests, 0 failed (8 new). assembleDebug succeeded. Not run: instrumented tests and lint. Pending: spot-check at least five codes against the PDF; device checks (logging flow, set editing, cardio fields, previous and PR display, dashboard refresh after changes, light and dark themes).
Exercise library (seed asset + custom), body part → exercise picker, per-set reps/weight editor (each set kept), optional duration/rest/intensity, **previous performance** display (reference only), overload indicators, MET estimate with visible explanation and Measured/Estimated label, net-by-default, history, dashboard "burned" integration.
**Tests:** estimator unit tests; AC-15, AC-16, AC-17, AC-18; set editor UI tests; calories stored with inputs and mode; edit recompute rules.

**Acceptance added 2026-12-11 (M2 review) — MANDATORY GATE:** AC-21 — the workout MET reference table is verified against an appropriate published Adult Compendium of Physical Activities, with source, publication version, activity identifiers, intensity assumptions and every FitTrack-category-to-activity mapping recorded. **M6 cannot be accepted until this is done (DECISIONS C-03, D-12).** Do not claim verification that has not been performed. AC-25 — estimated one-rep maximum is in scope as part of progressive overload and exercise performance (DECISIONS C-06); its formula is approved at M6 start.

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

## Outstanding items (as of 2026-12-11)
| Item | Owner / milestone | Status |
|---|---|---|
| MET reference verification (C-03, D-12) | M6 gate (AC-21) | Verified for mapped codes against 2024 Compendium web tables; PDF spot-check and your confirmation pending |
| Estimated 1RM formula (C-06) | M6 start | Deferred, scope approved |
| D-08 gross/net default (NET) | Your confirmation | Implemented, not explicitly confirmed |
| Exercise add-back UI and baseline declaration (C-02) | M3 (AC-23) | Implemented; device check pending |
| Sex OTHER manual-target explanation (C-08) | M3 (AC-22) | Implemented; device check pending |
| `FoodLogIntegrity` on the load path (D-09) | M4 (AC-24) | Implemented; flagged on load; device check pending |
| Lint warnings (20, O-07) | M15 | Recorded, not suppressed |
| FileLocks canonical-path keys (O-09) | Revisit if external file access is added | Accepted limitation |
| Power-loss and OEM filesystem testing | M14 / M15 | Not tested |
