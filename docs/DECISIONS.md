# FitTrack — Decision Log

Format: ID · Status (Accepted / **Proposed – needs approval** / Superseded) · Context · Decision · Consequences.

## Accepted (from project brief)
- **A-01** Native Android, Kotlin, Jetpack Compose, MVVM + repository.
- **A-02** No backend, cloud DB, Firebase or accounts. No database; data in separate JSON files in app-private storage.
- **A-03** API credentials encrypted with Android Keystore-backed keys.
- **A-04** Providers: OpenAI, Gemini, Anthropic, custom compatible; behind an interface, independent of business logic.
- **A-05** Nutrition computed locally from AI-provided per-100 g / verified serving data.
- **A-06** Workout calories via transparent local MET method.
- **A-07** ZIP export/import including password-protected encrypted credentials; validated, atomic import.
- **A-08** Offline-usable for history and manual/cached logging.
- **A-09** Quantity never assumed/prefilled; frequent foods shown on add.
- **A-10** (2026-12-11) Keep the Android Studio-generated project and its verified versions (AGP 9.5.3, Gradle 9.6.0, Kotlin 2.2.10, Compose BOM 2026.02.01); no Gradle/dependency changes in M0. Companion to D-01, D-02, D-03 (minSdk 29), D-16.
- **A-11** (2026-12-11) Manual dependency injection (D-04); kotlinx.serialization for all JSON (D-05); OkHttp for AI HTTP (D-05). Libraries are installed only in the milestone that first needs them, each with a DECISIONS entry — none installed in M0.
- **A-12** (2026-12-11) Local credential encryption: Android Keystore-backed AES-256-GCM (M7). Backup KDF: PBKDF2-HMAC-SHA256 (D-06; ≥600k iterations, bounds enforced on import).
- **A-13** (2026-12-11) **HTTPS only** for all external AI communication. Network security config denies cleartext globally; code additionally rejects non-HTTPS endpoints; no HTTP opt-in (supersedes D-10; `allowCleartext` removed from schema). Consequence: local HTTP servers (e.g. plain Ollama) are unsupported unless fronted by HTTPS.
- **A-14** (2026-12-11) Backup = ZIP with plaintext non-personal header + one password-encrypted payload covering all personal data and credentials; chunked AES-256-GCM, fresh salt/nonces, authenticated header, versioned (`DATA_SCHEMA.md` §3). Portable; does not use the device Keystore. Replaces credentials-only encryption.
- **A-15** (2026-12-11) No Room/SQLite/Firebase/backend/cloud storage (reaffirms A-02). `allowBackup=false` + rules excluding all domains (CLAUDE.md invariant) — implemented in M0.
- **A-16** (2026-12-11) Added requirements (PRD v0.2): first-launch onboarding (scratch with skippable AI setup / restore from ZIP incl. credentials), explicit favourites distinct from frequent foods, natural-language multi-item food input (explicit quantities only, never inferred, confirm before save), previous-performance + progressive overload, duration MEASURED vs ESTIMATED, no double-counted exercise calories, Progress analytics. Roadmap renumbered to M0–M15.
- **A-17** (2026-12-11, M1) **Dependencies added for M1** (all via the version catalog; no existing version changed):
  - `org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0` — approved in D-05; JSON for every persisted document. Version chosen as the 1.9 line built for Kotlin 2.2 (project Kotlin is 2.2.10). Lint reports newer releases (1.13.0); not adopted because they were not verified against Kotlin 2.2.10 and "no unnecessary upgrades" applies — revisit with the Kotlin upgrade (M15).
  - `org.jetbrains.kotlin.plugin.serialization:2.2.10` — compiler plugin required by the above, pinned to the existing `kotlin` catalog version; works with AGP 9.5.3 built-in Kotlin (verified by build + tests).
  - `org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2` — suspend APIs, `Mutex`, `Flow`, injected dispatchers (CLAUDE conventions). Transitive effect: `kotlinx-coroutines-android` (via Compose) resolved from 1.8.1/1.9.0 up to 1.10.2.
  - `org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2` (`testImplementation` only) — deterministic coroutine tests.
  - Nothing else added (no OkHttp, Navigation, ViewModel, MockWebServer, Turbine yet).
- **A-18** (2026-12-11, M1) **Storage design decisions.** (a) Flat versioned envelope with the version injected/read by the store, not declared by models. (b) A single `FileOps` interface is the only failure-injection seam; tests simulate process death with a non-`IOException` `Error` so no cleanup code runs. (c) No atomic-move fallback: unsupported atomic rename fails the write. (d) Backup (`.bak`) is made only from a known-valid primary, before the replace. (e) Unrecoverable corruption never deletes or replaces the file: it is copied to quarantine (deduped per distinct content) and surfaces as `Corrupted`; `write()` is the explicit "replace it" action. (f) Unsupported schema versions are never treated as corruption. (g) Disk work runs `NonCancellable` once started so commit and state publication cannot diverge. (h) Per-file lock registry holds weak references so it cannot grow unbounded. (i) Exception messages never contain document content. (j) `AppContainer`/`FitTrackApp` added (manual DI, lazy, no I/O at startup); this is the only change outside the storage package besides the manifest `android:name`.

## Decision log (D-xx). Status is given on each line: ACCEPTED / RESOLVED / SUPERSEDED, otherwise still Proposed and needs approval
- **D-01 Project origin — RESOLVED (2026-12-11).** User created the project in Android Studio (option a); versions come from the official template. See ARCHITECTURE §1.
- **D-02 Module structure — ACCEPTED 2026-12-11 (single `app` module).** Single `app` module with package boundaries vs multi-module. **Recommend single module** for v1; split later if needed.
- **D-03 minSdk — ACCEPTED 2026-12-11: minSdk 29.** Actual project has **minSdk 29** (Android 10), not the 26 recommended earlier. Higher minSdk is compatible with every feature planned (java.time, Keystore AES-GCM, SAF) and simplifies things (scoped storage default); cost is excluding Android 8–9 devices. Recommend **keeping 29** unless you need older devices. Not changed.
- **D-04 Dependency injection — ACCEPTED 2026-12-11: manual DI.** Options: manual DI (container in `Application`), Hilt, Koin. **Recommend manual DI** to avoid kapt/KSP and an extra dependency; revisit if graph grows. (Hilt is fine if you prefer the standard.)
- **D-05 HTTP + JSON libs — ACCEPTED 2026-12-11: OkHttp + kotlinx.serialization.** OkHttp + kotlinx.serialization (also used for storage). Avoids Retrofit and vendor SDKs. Recommend accepting.
- **D-06 Backup KDF — ACCEPTED 2026-12-11: PBKDF2-HMAC-SHA256.** PBKDF2-HMAC-SHA256 (600k+ iterations; built-in JCE, no dependency) vs Argon2id (stronger vs GPUs; needs third-party lib). **Recommend PBKDF2 for v1**, with KDF id in file so Argon2id can be added later.
- **D-07 "Remaining calories" formula.** `target − consumed + burned` (eat back exercise) vs `target − consumed` (burn shown separately). **Recommend a profile toggle, default ON (`+ burned`)** since the brief lists burned calories alongside remaining allowance; confirm.
- **D-08 Workout calories gross vs net.** Gross MET×kg×h includes resting metabolism already counted in the target; net subtracts 1 MET. **Recommend default NET to avoid double counting**, with toggle and displayed formula. Confirm.
- **D-09 Persisted derived totals.** Store entry `nutrients` (convenience) and verify/recompute on load; do **not** store authoritative day totals. Accept?
- **D-10 Custom endpoint cleartext — SUPERSEDED 2026-12-11: no cleartext anywhere; all AI endpoints HTTPS-only (see A-13).** Original proposal (rejected): HTTPS-only by default; per-provider explicit "allow HTTP" for LAN/local servers (e.g. Ollama). Needs a network-security-config exception strategy. Accept?
- **D-11 Backup confidentiality — RESOLVED 2026-12-11: the entire payload (all personal data + credentials) is password-encrypted, mandatory (see A-14).** Original text: Brief requires only credentials be password-protected. Health data in the ZIP would be plaintext. Option: encrypt entire archive with the same password. **Recommend offering "encrypt entire backup" as an option, default ON** — confirm scope.
- **D-12 MET source.** Bundle a curated subset of the Compendium of Physical Activities for resistance training/cardio (cite in-app and in docs; confirm licensing/attribution wording) vs a hand-made table. Need to confirm intensity mapping (light/moderate/vigorous ↔ RPE).
- **D-13 Seed food data.** Ship a small starter food list (e.g. common foods from a public-domain source such as USDA FoodData Central) vs empty library + AI/manual only. Recommend small seed; source/licence to be confirmed.
- **D-14 Sharding granularity.** Per-day files for logs (recommended) vs per-month. Per-day chosen for simplicity of single-day reads; many small files acceptable at this scale.
- **D-15 Unit system.** Store canonical metric internally; display metric/imperial. Workout weights stored with entered unit and kg-normalised on read.
- **D-16 Package name / app id — RESOLVED.** `com.fittrack.app` (namespace and applicationId) as created.
- **D-17 UI language/theme.** English only v1; Material 3 with dynamic color where available; dark mode supported.

## Superseded (see D-10; also the earlier "credentials-only backup encryption" and "wrong password → import without credentials" behaviour, replaced by A-14)
(none)

## Observations from project initialization (2026-12-11)
- **O-01** Template dependency pins (activity-compose 1.8.0, core-ktx 1.10.1, lifecycle-runtime-ktx 2.6.1, Espresso 3.5.1) are older than the Compose BOM; Gradle already upgrades lifecycle to 2.9.4 transitively. Left unchanged per "no unnecessary dependency changes"; bump when a milestone needs a newer API.
- **O-02** `kotlinx-serialization` needs its Gradle plugin and `kotlinx-coroutines`, Navigation Compose, `lifecycle-viewmodel-compose` are not yet present (D-04/D-05 dependencies). Each is added in the milestone that first needs it, with a justification entry here.
- **O-03** AGP 9 uses built-in Kotlin support; the project applies only `kotlin-compose`. Do not add `kotlin-android` without checking AGP 9 guidance.
- **O-04** (resolved in M0, 2026-12-11) Manifest was `allowBackup="true"` with sample backup rules; now `false` with all-domain exclusions and a cleartext-denying network security config.
- **D-18 Chart implementation (M13).** Proposed: custom Compose Canvas charts (no dependency; full control of accessibility/gaps) vs a third-party chart library. Recommend Canvas for v1; decide at M13 start. Not needed before then.
- **D-19 Backup export without credentials.** Proposed option "Include API credentials" (default ON) in export. Whole payload remains encrypted either way.
- **O-05** (M1) Lint now reports 20 warnings (was 16): the extra four are `NewerVersionAvailable` for the new catalog entries and the serialization plugin. Intentionally not upgraded.
- **O-06** (M1) The Windows host cannot create symlinks without privileges, so the one symlink-escape unit test is skipped (`Assume`) here; the canonical-path containment it exercises is also covered by the `..`/lookalike-directory tests. Run the suite on Linux/macOS or with developer mode to execute it.
