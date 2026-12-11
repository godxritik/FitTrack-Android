# FitTrack — Testing Strategy

Status: Draft v0.5. M1 (§9) and M2 (§10) test inventories implemented; see §7 for counts.

## 1. Pyramid
| Level | Tooling | Scope | Share |
|---|---|---|---|
| Unit (JVM) | JUnit, kotlinx-coroutines-test, (Turbine) | domain calculators, validators, ViewModels with fake repos, storage on temp dirs | ~70 % |
| Integration (JVM) | JUnit + `TemporaryFolder`, MockWebServer | file stores + repositories, backup export/import, AI adapters | ~15 % |
| Instrumented | AndroidX Test, Compose UI test | Keystore crypto, SAF/file behavior, key UI flows | ~15 % |
Pure-Kotlin domain and file stores take `java.io.File`/`Path`, not `Context`, so most tests run on the JVM.

## 2. Principles
- Inject `Clock`, dispatchers, `StoragePaths`, `SecretCipher`, `HttpClient` base URL: no real time/network in tests.
- Fakes over mocks for repositories; MockWebServer for HTTP.
- Table-driven tests for all calculations; golden files for JSON schemas (one per schema version) to catch accidental format changes.
- Every bug fix adds a regression test.
- No test touches real API keys or the network.

## 3. Required tests by area
**Nutrition calculator (M2):** per-100 g × grams; unit→grams; ml with/without density; zero/very large; rounding only at display; raw vs cooked different results (AC-2); 150 g @ 200 kcal/100 g = 300 (AC-3).
**MET estimator (M2/M6):** MET × kg × h exact (AC-4); gross vs net; duration estimated vs provided and labelled; missing weight → clear error; intensity mapping.
**Targets:** Mifflin–St Jeor reference values; manual override; macro defaults.
**Quantity rule (M4):** UI test for every entry point (frequent, search, AI result, copy) asserting quantity empty, confirm disabled, no default unit when multiple units/states exist (AC-1). Unit test that `QuantityViewModel` initial state has `quantity = null`.
**Frequent foods:** ranking by count + recency; ties; archived foods excluded; empty log.
**Storage (M1) — implemented:** see inventory below.
**Dashboard (M5):** state derivation (consumed, burned, remaining under both D-07 modes, progress clamping/over-target); day navigation; empty day; offline.
**Secrets (M7, instrumented):** round-trip; tampered ciphertext fails; key removed → recoverable "re-enter" state; no plaintext in `filesDir`, logs (AC-8); `Secret.toString()` redacted.
**AI (M8/M9):** per adapter via MockWebServer — request shape (headers, auth placement, model), happy path, malformed JSON, schema violation, Atwater violation, 401/403, 429 with Retry-After, 5xx, timeout, cancellation; HTTPS enforcement; logs contain no key/body; provider-swap leaves domain tests unchanged (fake provider contract test suite run against all adapters).
**Backup export (M10):** outer ZIP contains exactly `backup.header.json` + `payload.enc`; decrypted inner ZIP lists exactly the expected files; inner manifest hashes correct; sentinel API key/food names absent from ZIP bytes; KDF params recorded in header; fresh salt/nonce each export; wrong password fails GCM authentication.
**Backup import (M11):** corpus of hostile archives (zip-slip `../`, absolute path, duplicate names, oversized/zip-bomb ratio, unlisted file, missing file, hash mismatch, bad JSON, future schema, wrong date in filename); wrong password → no change (whole payload unreadable; no partial import); crash injection at each swap stage + startup recovery restores a consistent repo; export→wipe→import equality incl. working credentials (AC-6); import preserves live data on any failure.
**Offline (M14):** repositories and dashboard operate with network disabled; AI actions show offline state; no network call is triggered by non-AI flows (assert via MockWebServer request count / blocking client).
**Accessibility/perf (M14):** semantics labels, 48 dp targets, font scale 200 % no clipping; benchmark: 5 years of day files, dashboard load < 200 ms (JVM approximation + on-device macrobenchmark optional).

## 4. Quality gates (per milestone)
1. All unit/integration tests green; new code has tests per §3.
2. `lintDebug` clean (no new warnings).
3. Instrumented tests for the milestone run on at least one emulator (min API) and one recent API level.
4. Docs updated (architecture/schema/roadmap/decisions).
5. Manual smoke checklist for the milestone recorded in the PR/notes.

## 5. Test data
Builders/fixtures for `Food`, `FoodEntry`, `Workout`; golden JSON per schema version under `src/test/resources/golden/`; hostile ZIPs generated programmatically in tests (not committed binaries).

## 6. Not tested / accepted gaps
Real vendor API behavior (covered by recorded-shape contract tests only); OEM-specific Keystore bugs (manual device checks in M13).

## 7. Commands (verified 2026-12-11, Windows, from repo root)
| Purpose | Command |
|---|---|
| Debug build | `./gradlew.bat assembleDebug` (cmd/PowerShell: `gradlew.bat assembleDebug`) — passes |
| JVM unit tests | `./gradlew.bat testDebugUnitTest` — passes: 256 tests, 0 skipped, 0 failed |
| Lint | `./gradlew.bat lintDebug` — passes |
| Instrumented | `./gradlew.bat connectedDebugAndroidTest` — passes on emulator `Medium_Phone_API_37.0`: 9 tests, 0 failed |
Note: in Git Bash invoke `./gradlew.bat`; bare `gradlew.bat` is not found.
Test locations: JVM `app/src/test/java/com/fittrack/app/data/storage`, instrumented `app/src/androidTest/java/com/fittrack/app/data/storage`. Reports: `app/build/reports/tests`, `app/build/outputs/androidTest-results`. Emulator: `emulator.exe -avd Medium_Phone_API_37.0` from the SDK `emulator` dir; Auto Backup exclusion and cleartext blocking are not yet runtime-verified (see §8).

## 8. Additional required tests for requirements added 2026-12-11
Cross-reference: PRD AC-9…AC-20.
- **Manifest/security (M0, AC-9):** after each build inspect the merged manifest: `allowBackup="false"`, both XML rules reference, `networkSecurityConfig`, no `INTERNET`. A JVM test (M1+) parses `app/src/main/res/xml/*.xml` and asserts every domain is excluded and `cleartextTrafficPermitted="false"` so regressions fail CI. Manual: `adb shell bmgr backupnow com.fittrack.app` reports the package is not eligible; M8 instrumented test asserts an `http://` request throws `Cleartext not permitted`.
- **HTTPS (M8, AC-10):** validator rejects `http://`, `ftp://`, missing scheme, userinfo tricks, redirects to http (OkHttp `followSslRedirects=false` for downgrade); no code path builds a cleartext `ConnectionSpec`.
- **Favourites/frequent (M4, AC-13):** star/unstar affects only favourites; logging affects only frequent; deleting a food removes it from favourites; both open an empty QuantitySheet.
- **Natural language (M9, AC-14):** fixture inputs ("2 eggs and some rice", "a bowl of oatmeal", "200 ml milk and 3 slices bread"): quantities/units equal what the text states, otherwise `null`; validator rejects responses that fill an unstated quantity (contract test with a fake provider that tries to); AI-provided totals are ignored; no repository write before confirm; cancel leaves no entries.
- **Workout (M2/M6, AC-15…AC-18):** previous-performance lookup (latest earlier session, ignores later dates, none → empty state), never prefilled; volume/top set/e1RM table tests; per-set round-trip (no averaging, order kept); Measured vs Estimated flag persisted and displayed; net vs gross formulas; remaining-allowance rule never adds burned calories twice.
- **Analytics (M13, AC-19):** hand-computed fixtures for weekly/monthly averages (unlogged days excluded, not zero), macro trends, workout frequency, goal progress; empty and single-point series; large-range performance.
- **Onboarding (M12, AC-11/12):** start destination routing from repository state; skip-AI path; scratch flow cannot finish without profile; restore success, wrong password (nothing written, still first-launch), tampered ZIP; onboarding flag survives restart and restore.
- **Backup privacy (M10/M11, AC-6/AC-20):** search ZIP bytes for sentinel strings (food name, API key) → none; header tamper (iterations, salt, archiveId) fails authentication; chunk drop/reorder/truncate/final-flag removal fails; two exports of the same data differ; decrypt succeeds with the Keystore alias deleted/replaced; KDF bound checks run before any PBKDF2; KDF known-answer vector test.

## 9. Storage (M1) test inventory — implemented (2026-12-11)
JVM unit tests in `app\src\test\java\com\fittrack\app\data\storage\` (JUnit4 + `TemporaryFolder`, kotlinx-coroutines-test; no Android needed):
| Class | Tests | Covers |
|---|---|---|
| `StoragePathsTest` | 13 (link test runs on Windows via a directory junction; 0 skipped) | traversal, absolute/backslash/NUL/hidden/drive paths, bad names, lookalike dirs, root containment, day shards, aux names, quarantine uniqueness/Windows-safe names, staging ids, no absolute paths in messages |
| `AtomicFileWriterTest` | 15 | replace, backup preservation, failure at PREPARE / temp creation / mid-temp-write / backup / replace, simulated crash + orphan cleanup (orphan never promoted), no non-atomic fallback, disk full → `InsufficientStorage`, 3 MB payload, delete semantics, out-of-root refusal |
| `JsonFileStoreTest` | 29 | round trip, nested data, flat on-disk shape, Unicode/Hindi, missing vs empty vs invalid JSON/UTF-8/type errors, no content leakage in errors, unknown/absent fields, persistence across instances and restarts, failed serialization leaves data, `readOrInitialize`/`update`/`delete`, failing transform writes nothing, cache avoids disk reads, `observe` emissions, failed write/update publish nothing |
| `JsonFileStoreConcurrencyTest` | 8 (real threads) | 200 concurrent updates no loss, 8 store instances same file, critical sections never overlap, different files concurrent, same-file waits, cancelled waiter, cancellation during disk work (commits fully, state agrees), cancellation not swallowed. Coordination via latches/deferreds, no `sleep`. |
| `CorruptionRecoveryTest` | 17 | restore from backup + quarantine, observable state after recovery, corrupt+corrupt backup, missing backup, no repeated quarantine copies, `write` over corruption quarantines first, valid backup not poisoned, unique quarantine names under identical timestamps, no silent loss, schema-mismatch recovery, newer schema never "recovered"/overwritten, newer-schema backup unused, I/O failure during restore/quarantine, orphan temp sweep, crash-then-restart |
| `SchemaMigrationTest` | 14 | chained/mid-chain/deterministic migrations, invalid chains rejected, throwing step (no message leak), persisted migration + `.bak`, newer / too-old rejected untouched, failed migration preserves original (no quarantine, no backup fallback), invalid migrated content rejected, current version stamped on write, persist failure still returns value |
| `FileLocksTest` | 6 | canonical sharing, distinct files, registry shrinks when unused, in-use entries never dropped, opposite-order multi-lock no deadlock, duplicate files |
Totals at last run: **256 JVM tests, 0 skipped, 0 failed** = template 1 + M1 storage 102 + M2 domain 153.
Mutation check (manual, one-off): replacing the store's mutex with a no-op made 4 concurrency tests fail, so they do detect lost updates.
Instrumented (`app\src\androidTest\...\StorageAndroidTest`, emulator API 37): 8 tests — root is under `filesDir/fittrack` and not external storage, directories creatable, atomic replace + backup on Android FS, JSON/Hindi round trip incl. new instance, day-shard file, concurrent updates, corruption recovery, manifest requests no storage/INTERNET permission. Plus the template test: 9 instrumented tests, 0 failures.
Known gaps: real process-kill / power-loss (only simulated), OEM filesystems, cross-process access, performance at scale (M14), link test skipped on Windows.

## 10. Domain (M2) test inventory — implemented (2026-12-11)
JVM tests in `app\src\test\java\com\fittrack\app\domain\` (JUnit4, deterministic: fixed `Clock`, fixed dates, `Random(42)` for shuffle tests, no sleeps). Shared data in `DomainFixtures`.
| Class | Tests | Covers |
|---|---|---|
| `UnitConverterTest` | 13 | mass conversions (g/kg/mg/oz), volume with density, no 1 ml = 1 g, pieces via verified weight (3 × 50 g = 150 g), fractions, missing and unverified serving weights, CUSTOM label rules, NaN/∞/zero/negative quantities, overflow, large valid quantity, original quantity and unit preserved |
| `NutritionCalculatorTest` | 14 | brief example (150 g of 200 kcal/100 g → 300 kcal, 15 g protein, 37.5 g carbs, 10.5 g fat), unknown preserved as unknown, explicit zero, fractional/large/zero quantities, negative grams programming error, negative/NaN/∞ rejected, Atwater warning without overwriting kcal, tolerance boundary, macro sum, subset warnings, configurable limits |
| `FoodLogTest` | 15 | snapshot values, raw vs cooked distinct (AC-2), egg pieces, missing conversion creates no entry, ml without density, invalid quantity, historical snapshot after food edit, explicit preparation for multi-state foods, OTHER label matching, Hindi/Unicode names, integrity check detects tampered values, unknown nutrients stay unknown |
| `MetCalorieEstimatorTest` | 20 | PRD-amended formula 307.125 / 245.7 kcal (DECISIONS C-01), net never negative, measured vs estimated sources, estimated duration (3 sets × 10 reps, 90 s rest = 4.5 min; no rest after the last set), transition time, missing reps/rest/sets, cardio without measured duration, missing or invalid body weight, out-of-range duration, load does not change calories directly, bodyweight without load, rest-basis assumption, full MET table coverage, RPE bands, workout factory with and without body weight |
| `TargetCalculatorTest` | 16 | Mifflin–St Jeor male/female values, all five activity multipliers, goal adjustments (configurable), BMR/TDEE/target separate, explanation labels, manual override and reference values, manual missing/out-of-range/NaN, OTHER sex refused for automatic, adult age bounds 17/18/80/81, future birth date, invalid height/weight, age at a date boundary, review floor warning (not rejection), configurable age range |
| `MacroTargetCalculatorTest` | 11 | automatic maintenance targets (109.2 g protein, 61.1 g fat, 303.3 g carbs, 30.8 g fibre), macro energy sums to target, goal protein values, manual overrides with sources, manual carbs within and beyond budget, protein+fat above budget, carbohydrate never negative, fibre default and override, invalid inputs, configurable policy |
| `DailyTotalsCalculatorTest` | 13 | empty day, multiple entries summed from snapshots, local-date filtering, missing micronutrients (PARTIAL with known subtotal), exceeded target negative and unclamped, exercise add-back off by default (C-02), automatic baseline never adds exercise even when enabled (AC-18), declared baseline adds net kcal, workout calories still reported with the add-back off, gross/net kept separate with missing-estimate count, macro progress ratios, no target → null, order independence, snapshot-based aggregation |
| `FrequentFoodsRankerTest` | 11 | frequency ordering, recency beats older use, tie-break by last use then id, window and future exclusion, result limit, deleted food references ignored and counted, entries without reference ignored, empty history, input-order independence (20 shuffles), decay 0.5 at half-life, ids only |
| `ExercisePerformanceTest` | 9 | set and rep totals, weighted volume and best set, lb-to-kg conversion without changing stored sets, best-set tie-breaks, variable weights kept per set, bodyweight volume not computed and added-load only, assisted and cardio have no load or volume, previous session (strictly earlier, same exercise, name fallback) |
| `ValidationTest` | 19 | profile (future birth date, manual value rules, goal-direction warning), food (states, duplicates, OTHER label, fixed unit as serving unit, CUSTOM label, density NaN, suspicious warning keeps value), workout (weighted load and unit, bodyweight negative load, cardio reps/load, rep bounds, duplicate indexes, duration bounds), weight (range, duplicate dates), `flatMap` warning order |
| `DomainSerializationTest` | 12 | round trips for Food (Hindi, nested states, serving units), FoodLogEntry (unknown nutrient stays absent), WorkoutEntry, Profile, WeightEntry, Favourite; unknown fields and nutrient keys ignored; explicit `null` nutrient = unknown; non-numeric values rejected; only known nutrients written; invalid ISO dates rejected; Profile and FoodLogEntry stored through the M1 `JsonFileStore` (schemaVersion first; day-sharded path) |

**M2 total: 153 JVM tests** (added to the M1 tests → **256 JVM tests, 0 skipped, 0 failed**). Reviewed in the 2026-12-11 M2 acceptance pass (C-01, C-02 changes applied; see §11). Instrumented tests unchanged: 9 (0 failed) on emulator API 37, since M2 adds no Android code beyond the existing storage tests.

Known gaps for M2: no mutation testing run on the domain code; MET values and the review thresholds are planning defaults, so their correctness is unverified; no performance benchmark; the M2 code is not yet called from any screen, so UI-level acceptance (AC-1, AC-14, AC-15) is still to be verified in M4, M6 and M9.

## 11. Acceptance-review test requirements (2026-12-11)
- **Windows link containment (M1, O-09):** `StoragePathsTest.linkEscapingTheRootIsRejected` creates a symlink, falling back to a directory junction on Windows, and asserts that a path through it is rejected. It runs on Windows without elevation. It is not skipped.
- **Exercise add-back (C-02):** the default profile flag is `false`; a profile without the stored flag decodes to `false`; with the add-back off, workout gross and net remain reported; automatic baselines never add exercise even when enabled.
- **MET formula (C-01):** gross and net values for MET 5.0, 78 kg and 45 min (307.125 / 245.7) are asserted exactly, and the stored estimate formula text matches the approved formula.
- **Gated items, required before their milestone is accepted:**
  - **M3 (AC-22, AC-23):** UI tests that the manual-target explanation appears for sex OTHER, that manual-target users can open other screens, and that the add-back toggle is off by default with a baseline declaration step.
  - **M4 (AC-24):** repository load test that a tampered food log entry is flagged by `FoodLogIntegrity.verify` and not silently corrected.
  - **M6 (AC-21, AC-25):** a verification record (source, version, activity identifiers, mappings) checked in review, plus estimated 1RM tests once the formula is approved.
- **Lint:** the 20 warnings are recorded in DECISIONS O-07. The lint task is not configured to fail on warnings, and warnings are not suppressed.

## 12. M3 test inventory — implemented (2026-12-11, not yet accepted)
Totals at last run: **unit 354 tests (0 skipped, 0 failed; 98 new in M3)** and **instrumented 28 tests (0 failed; 19 new in M3)** on emulator `Medium_Phone_API_37.0` (API 37).

JVM tests (`app\src\test\...`):
| Area | Classes | Covers |
|---|---|---|
| Profile and targets | `ProfileTargetsTest` | effective weight from history (not the starting weight), newest-first ordering, manual target independent of weight, sex OTHER refusal, age-range pre-check, goal-adjustment range, exercise add-back eligibility, future-date rule, unit conversions (ft/in round trip, carry at 12 in, lb round trip) |
| Repositories | `ProfileRepositoryTest` | create, get, persistence across restarts, conflict on second create, invalid rejection (nothing written), update preserves id/createdAt/starting weight, write failure keeps data, disk full, corruption with and without backup, explicit replacement with quarantine, newer-version refusal, observe sequence, retry |
| Repositories | `WeightAndSettingsRepositoryTest` | add/edit/delete across restart, same-date conflict never overwrites, future date and invalid weight, historical entries do not become current, last-entry delete refused, initialise-if-missing once, concurrent adds lose nothing, corrupted history never overwritten, settings defaults and persistence, unreadable settings reset only explicitly, newer settings never overwritten |
| Consistency | `ProfileWeightConsistencyTest` | creation writes history, failed history write leaves a valid profile with starting-weight fallback, crash between writes repaired on the creation date, repair idempotent and never touches unreadable history, creation keeps existing history, new measurement changes automatic target by the expected amount and never manual |
| Form ViewModel | `ProfileFormViewModelTest` | empty initial state, units from settings, valid save, imperial input stored canonically, unit switching converts text, inline errors and blocked save, inches ≥ 12 rejected, sex OTHER and minor guidance, duplicate submissions create one profile, failed save keeps input, edit mode preserves identity, replace mode after explicit choice |
| Targets and overview ViewModels | `TargetsAndOverviewViewModelTest` | automatic preview from calculator, custom deficit and range, manual save and switch-back, low target flagged but allowed, macro override and incompatible-allocation blocking, add-back eligibility, new weight recalculates automatic only, duplicate save writes once, overview from latest weight, sex OTHER without fabricated values, recovery notices |
| Weight, settings, app ViewModels | `WeightSettingsAppViewModelTest` | history start, add in lb stores kg, same-date, invalid and future-date errors, edit and delete with confirmation, last-entry refusal, failed save keeps dialog, theme and units persist without rewriting measurements, calculation preferences in profile, unreadable and newer settings, app start routing, theme fallback, startup repair |
| Parsing and formatting | `NumberTextTest` | `.` and `,` decimals without rounding, invalid text rejected, sanitising, locale formatting, signed change display |

Instrumented (`app\src\androidTest\...\ui\`):
| Class | Tests | Covers |
|---|---|---|
| `ProfileFlowUiTest` | 8 | missing profile opens setup; existing profile opens home with target; creating a profile saves and goes home; inline validation blocks saving; activity and goal selection; sex OTHER guidance and manual target; editing updates overview; back navigation and double tap does not stack screens |
| `TargetsWeightSettingsUiTest` | 8 | manual target switch and save, stored manual value kept; automatic breakdown expandable; incompatible macro blocked; adding weight recalculates target; same-date rejection; manual target unchanged by weight; theme and units persist without changing measurements; add-back disabled for automatic targets |
| `AppRelaunchIntegrationTest` | 3 | profile restored after activity relaunch; theme choice persists; no INTERNET permission and existing data loads |

Test support: `testing/TestGraph.kt` (real repositories over a temp directory, fixed clock in Asia/Kolkata, sequential ids), `ui/UiTestSupport.kt` (isolated storage per test, waiting helpers, matchers for merged accessibility descriptions).

Known gaps for M3: no screenshot tests; no process-kill test (relaunch is an activity restart with a new container); no accessibility scanner run; light theme and font-scale behaviour are not automated; manual device checks are listed in ROADMAP M3.

## 13. M4 test inventory — implemented (2026-12-11, not yet accepted)
Totals at last JVM run: **unit 364 tests (0 skipped, 0 failed; 10 new in M4)**. Instrumented and lint were not re-run for M4.

| Class | Tests | Covers |
|---|---|---|
| `food/FoodLoggingTest` | 10 | library persistence across restart and starter seeding once; search over names and alternative names; entry calculation from quantity and unit; missing serving weight requested, not guessed; snapshots unchanged after food edits (D-09 flag not set); entry edit and delete; favourite persistence and frequent ranking; daily totals and integrity flagging of a tampered entry; (follow-up) remembered density saved to the matching preparation state without changing past entries; category persisted with the food |

Not automated (manual device checks, see ROADMAP M4): food picker, quantity sheet and day-log flows; light/dark rendering; keyboard behaviour in the editor.

## 14. M5 test inventory — implemented (2026-12-11, not yet accepted)
Totals at last JVM run: **unit 372 tests (0 skipped, 0 failed; 8 new in M5)**. Instrumented and lint were not re-run for M5.

| Class | Tests | Covers |
|---|---|---|
| `ui/DashboardViewModelTest` | 8 | empty-day target and zero totals; calorie and macro aggregation with unknowns kept distinct from zero; remaining calories negative when the target is exceeded; dashboard updates after adding food; after editing and deleting food; selected-date filtering and day navigation; target recalculated after a weight change; automatic targets never add exercise back |

Not automated: the dashboard layout, bottom navigation, date picker and the Log food meal chooser (manual checks, see ROADMAP M5).

## 15. M6 test inventory — implemented (2026-12-11, not yet accepted)
Totals at last JVM run: **unit 380 tests (0 skipped, 0 failed; 8 new in M6)**. Instrumented and lint were not re-run for M6.

| Class | Tests | Covers |
|---|---|---|
| `data/repository/WorkoutRepositoryTest` | 3 | exercise library persistence and single seeding; session persistence with different weights and repetitions per set; editing and deleting a block |
| `domain/calc/WorkoutMetAndOverloadTest` | 4 | gross and net calories from the Compendium MET and duration; measured versus estimated duration, and lifted weight not changing calories; previous session retrieval; volume, personal records and e1RM |
| `ui/DashboardViewModelTest` (added) | 1 | workout burn counted once in the dashboard totals and never subtracted from the food allowance |

Not automated: the workout tab, picker, exercise editor and block screen (manual checks, see ROADMAP M6).
