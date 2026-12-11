# FitTrack — Testing Strategy

Status: Draft v0.4. M1 tests implemented (§3 "Storage (M1)", §7 counts).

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
| JVM unit tests | `./gradlew.bat testDebugUnitTest` — passes: 103 tests, 1 skipped (Windows symlink), 0 failed |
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
| `StoragePathsTest` | 13 (1 skipped on Windows: symlink) | traversal, absolute/backslash/NUL/hidden/drive paths, bad names, lookalike dirs, root containment, day shards, aux names, quarantine uniqueness/Windows-safe names, staging ids, no absolute paths in messages |
| `AtomicFileWriterTest` | 15 | replace, backup preservation, failure at PREPARE / temp creation / mid-temp-write / backup / replace, simulated crash + orphan cleanup (orphan never promoted), no non-atomic fallback, disk full → `InsufficientStorage`, 3 MB payload, delete semantics, out-of-root refusal |
| `JsonFileStoreTest` | 29 | round trip, nested data, flat on-disk shape, Unicode/Hindi, missing vs empty vs invalid JSON/UTF-8/type errors, no content leakage in errors, unknown/absent fields, persistence across instances and restarts, failed serialization leaves data, `readOrInitialize`/`update`/`delete`, failing transform writes nothing, cache avoids disk reads, `observe` emissions, failed write/update publish nothing |
| `JsonFileStoreConcurrencyTest` | 8 (real threads) | 200 concurrent updates no loss, 8 store instances same file, critical sections never overlap, different files concurrent, same-file waits, cancelled waiter, cancellation during disk work (commits fully, state agrees), cancellation not swallowed. Coordination via latches/deferreds, no `sleep`. |
| `CorruptionRecoveryTest` | 17 | restore from backup + quarantine, observable state after recovery, corrupt+corrupt backup, missing backup, no repeated quarantine copies, `write` over corruption quarantines first, valid backup not poisoned, unique quarantine names under identical timestamps, no silent loss, schema-mismatch recovery, newer schema never "recovered"/overwritten, newer-schema backup unused, I/O failure during restore/quarantine, orphan temp sweep, crash-then-restart |
| `SchemaMigrationTest` | 14 | chained/mid-chain/deterministic migrations, invalid chains rejected, throwing step (no message leak), persisted migration + `.bak`, newer / too-old rejected untouched, failed migration preserves original (no quarantine, no backup fallback), invalid migrated content rejected, current version stamped on write, persist failure still returns value |
| `FileLocksTest` | 6 | canonical sharing, distinct files, registry shrinks when unused, in-use entries never dropped, opposite-order multi-lock no deadlock, duplicate files |
Totals at last run: **103 unit tests (incl. 1 template), 1 skipped, 0 failures**.
Mutation check (manual, one-off): replacing the store's mutex with a no-op made 4 concurrency tests fail, so they do detect lost updates.
Instrumented (`app\src\androidTest\...\StorageAndroidTest`, emulator API 37): 8 tests — root is under `filesDir/fittrack` and not external storage, directories creatable, atomic replace + backup on Android FS, JSON/Hindi round trip incl. new instance, day-shard file, concurrent updates, corruption recovery, manifest requests no storage/INTERNET permission. Plus the template test: 9 instrumented tests, 0 failures.
Known gaps: real process-kill / power-loss (only simulated), OEM filesystems, cross-process access, performance at scale (M14), symlink test skipped on Windows.
