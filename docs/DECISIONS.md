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
- **A-19** (2026-12-11, M2) **Domain layer decisions.** Pure Kotlin under `com.fittrack.app.domain`, no Android, Compose, file or network imports. No new dependencies (kotlinx-serialization already present from M1). Canonical units: kcal, g, mg, ml, kg, cm (ARCHITECTURE §6.1). Calculators are deterministic and take time via `Clock` or explicit dates. Unknown nutrients are explicit (absent or null) and never zero. Unit conversion never assumes a density or a serving weight. Recorded conflicts and open choices are in C-01 to C-08 below.

### Conflicts found while implementing M2 (for your decision)
- **C-01 (MET formula) — RESOLVED 2026-12-11 (approved).** Formula switched to the M2 brief's form: gross kcal = MET × 3.5 × bodyWeightKg / 200 × durationMinutes; net kcal = max(0, MET − 1) × 3.5 × bodyWeightKg / 200 × durationMinutes. Full precision internally, rounded only for display. Reference: MET 5.0, 78 kg, 45 min → gross 307.125 kcal, net 245.7 kcal. This amends PRD AC-4 and AC-18 (see PRD §6). The earlier MET × kg × h form is superseded and no longer used.
- **C-02 (exercise calorie accounting) — APPROVED 2026-12-11 with changes.** The baseline-aware rule stands. Default `remainingIncludesExercise` changed from `true` to **`false`** (profile model and schema). Automatic TDEE-based targets never receive an automatic exercise add-back. Exercise calories are added to the remaining allowance only when the user explicitly enables the setting **and** the target baseline is declared as excluding that exercise (`USER_DECLARED_EXCLUDES_EXERCISE`). Workout calories remain available independently (`DailyTotals.workouts`) for display and reporting. M3 must provide the UI for the explicit toggle and baseline declaration.
- **C-03 (MET reference values) — OPEN, BLOCKING M6 ACCEPTANCE.** The `planning-v1` values are **not** scientifically verified and are not claimed to be. No verification was performed in M2. M6 gains a mandatory acceptance criterion (ROADMAP M6, PRD AC-21): verify the table against an appropriate published Adult Compendium of Physical Activities and record its source, publication version, activity identifiers, intensity assumptions and every mapping from FitTrack categories to published activities. No references were fabricated.
- **C-04 (packaged-label source) — schema extended.** Added `LABEL` to the food `source` enum (DATA_SCHEMA §2.1).
- **C-05 (units) — schema extended.** Added `KG`, `MG`, `L`, `OZ` to the unit enum, and `label` on serving units.
- **C-06 (estimated 1RM) — APPROVED: deferred to M6.** Documented as part of progressive overload and exercise performance (ROADMAP M6). The formula choice is to be approved at M6 start.
- **C-07 (profile fields) — schema reconciled.** Added `id`, `name` (optional) and timestamps. Replaced the nested `targets` object with flat fields and `macroOverrides`. Removed the v0.2 `goalRateKgPerWeek`, `goalStartWeightKg`, `goalStartDate`, `goalTargetDate` (not needed by M2; progress start comes from weight history).
- **C-08 (sex OTHER) — APPROVED.** An applicable BMR equation has not been selected for `OTHER`, so a manual calorie target is required for that value. Future profile UI (M3) must explain this clearly and respectfully. Users with manual targets are not blocked from any other functionality (PRD AC-22).

### Policy defaults introduced in M2 (all configurable; proposals awaiting approval)
- Fat-loss deficit 400 kcal, weight-gain surplus 300 kcal (from the brief).
- Automatic adult range 18–80 years; height 100–250 cm; weight 30–300 kg; manual target 500–10000 kcal.
- Review floor for "excessively restrictive" targets: 1500 kcal (male), 1200 kcal (female). Flagged, not rejected.
- Protein g/kg 1.8 / 1.4 / 1.6 (LOSE / MAINTAIN / GAIN); fat 25 % of calories; fibre 14 g per 1000 kcal (from the brief).
- Exercise duration estimate: 3 s per repetition; rest counted between sets only; no rest after the final set.
- Frequent-food ranking: 90-day window, 30-day half-life recency decay, limit 20, ids only.
- Nutrition sanity: ±15 % Atwater tolerance, 900 kcal per 100 g maximum, 105 g macro sum per 100 g maximum. All warnings only.
- Intensity from RPE: 1–4 light, 5–7 moderate, 8–10 vigorous.

### Status of open decisions after M2
- **D-07** ACCEPTED 2026-12-11 with default `remainingIncludesExercise = false` (C-02). Exercise add-back only with an explicit toggle and a declared exercise-excluding baseline. UI in M3.
- **D-08** Implemented: NET default, mode stored with each estimate. Needs confirmation.
- **D-09** Implemented: entries store snapshots and `nutrients`. `FoodLogIntegrity.verify` exists. Wiring it into the load path is an M3/M4 task.
- **D-12** OPEN, blocking M6 acceptance (C-03). The planning-v1 values are not verified; no source has been cited yet.
- **D-15** Implemented for workout sets: the entered weight and unit are kept, and kg is derived for calculations.
- **D-13, D-14, D-17, D-18, D-19** unchanged.

## Decision log (D-xx). Status is given on each line: ACCEPTED / RESOLVED / SUPERSEDED, otherwise still Proposed and needs approval
- **D-01 Project origin — RESOLVED (2026-12-11).** User created the project in Android Studio (option a); versions come from the official template. See ARCHITECTURE §1.
- **D-02 Module structure — ACCEPTED 2026-12-11 (single `app` module).** Single `app` module with package boundaries vs multi-module. **Recommend single module** for v1; split later if needed.
- **D-03 minSdk — ACCEPTED 2026-12-11: minSdk 29.** Actual project has **minSdk 29** (Android 10), not the 26 recommended earlier. Higher minSdk is compatible with every feature planned (java.time, Keystore AES-GCM, SAF) and simplifies things (scoped storage default); cost is excluding Android 8–9 devices. Recommend **keeping 29** unless you need older devices. Not changed.
- **D-04 Dependency injection — ACCEPTED 2026-12-11: manual DI.** Options: manual DI (container in `Application`), Hilt, Koin. **Recommend manual DI** to avoid kapt/KSP and an extra dependency; revisit if graph grows. (Hilt is fine if you prefer the standard.)
- **D-05 HTTP + JSON libs — ACCEPTED 2026-12-11: OkHttp + kotlinx.serialization.** OkHttp + kotlinx.serialization (also used for storage). Avoids Retrofit and vendor SDKs. Recommend accepting.
- **D-06 Backup KDF — ACCEPTED 2026-12-11: PBKDF2-HMAC-SHA256.** PBKDF2-HMAC-SHA256 (600k+ iterations; built-in JCE, no dependency) vs Argon2id (stronger vs GPUs; needs third-party lib). **Recommend PBKDF2 for v1**, with KDF id in file so Argon2id can be added later.
- **D-07 "Remaining calories" formula.** (Status 2026-12-11: see C-02; the exercise add-back is constrained to a declared exercise-excluding baseline.) `target − consumed + burned` (eat back exercise) vs `target − consumed` (burn shown separately). **Recommend a profile toggle, default ON (`+ burned`)** since the brief lists burned calories alongside remaining allowance; confirm.
- **D-08 Workout calories gross vs net.** Gross MET×kg×h includes resting metabolism already counted in the target; net subtracts 1 MET. **Recommend default NET to avoid double counting**, with toggle and displayed formula. Confirm.
- **D-09 Persisted derived totals.** Store entry `nutrients` (convenience) and verify/recompute on load; do **not** store authoritative day totals. Accept?
- **D-10 Custom endpoint cleartext — SUPERSEDED 2026-12-11: no cleartext anywhere; all AI endpoints HTTPS-only (see A-13).** Original proposal (rejected): HTTPS-only by default; per-provider explicit "allow HTTP" for LAN/local servers (e.g. Ollama). Needs a network-security-config exception strategy. Accept?
- **D-11 Backup confidentiality — RESOLVED 2026-12-11: the entire payload (all personal data + credentials) is password-encrypted, mandatory (see A-14).** Original text: Brief requires only credentials be password-protected. Health data in the ZIP would be plaintext. Option: encrypt entire archive with the same password. **Recommend offering "encrypt entire backup" as an option, default ON** — confirm scope.
- **D-12 MET source.** (Status: planning-v1 table implemented in M2; values NOT yet verified, see C-03.) Bundle a curated subset of the Compendium of Physical Activities for resistance training/cardio (cite in-app and in docs; confirm licensing/attribution wording) vs a hand-made table. Need to confirm intensity mapping (light/moderate/vigorous ↔ RPE).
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
- **P-01 (planning policies) — APPROVED 2026-12-11 as configurable planning defaults.** These are planning estimates, not universal medical recommendations. Each remains configurable in its policy object (`TargetPolicy`, `MacroPolicy`, `EstimationPolicy`, `RankingPolicy`, `NutritionSanityPolicy`, `MetReferenceTable`).
  - Fat-loss deficit 400 kcal; weight-gain surplus 300 kcal.
  - Goal-specific protein targets: 1.8 g/kg (lose), 1.4 g/kg (maintain), 1.6 g/kg (gain).
  - Fat allocation 25 % of calories.
  - Fibre 14 g per 1,000 kcal.
  - Calorie target review thresholds: 1500 kcal (male), 1200 kcal (female); flagged, not rejected.
  - Automatic calculation age range 18–80.
  - RPE bands: 1–4 light, 5–7 moderate, 8–10 vigorous.
  - Estimated repetition timing: 3 s per repetition; rest counted between sets only; no rest after the final set.
  - Frequent food ranking: 90-day window, 30-day half-life, ids only.
  - Supporting values approved with the set: Mifflin–St Jeor and activity multipliers, sanity limits (±15 % Atwater, 900 kcal/100 g, 105 g macros/100 g), manual target range 500–10000 kcal.
- **O-07** (M2, re-run 2026-12-11) Lint: 0 errors, 20 warnings, not suppressed. Breakdown: 7 UnusedResources (template `values/colors.xml`: purple_200, purple_500, purple_700, teal_200, teal_700, black, white); 6 GradleDependency and 5 NewerVersionAvailable (catalog pins, including the M1 additions kotlinx-serialization-json 1.9.0 → 1.13.0, kotlinx-coroutines 1.10.2 → 1.11.0, and the plugins); 1 RedundantLabel (manifest); 1 ObsoleteLintCustomCheck (lifecycle-runtime library lint). Resolution scheduled for M15 (see ROADMAP M15).
- **O-08** (M2) `DomainFixtures` (test-only) and `required()` replace the `!!` operator in tests; production code has no `!!`.
- **O-09** (2026-12-11, M2 review) **Windows junctions and containment (M1 fix).** `File.canonicalPath` does not resolve Windows directory junctions, so a junction inside the storage root that pointed outside it passed the containment check. `StoragePaths` now resolves real paths (`toRealPath` on the nearest existing ancestor). The formerly skipped link test now runs on Windows via a junction (no elevation needed) and on platforms that allow symlinks. Remaining limitation: `FileLocks` still keys locks by `File.canonicalPath`, so two different spellings of one file that resolve only through a junction could receive separate locks. FitTrack never creates junctions or links inside its storage root, and the app sandbox keeps it that way. Accepted for v1; revisit if external file access is introduced.

## M3 decisions (2026-12-11 — implemented; not yet accepted)
- **A-20 Dependencies added in M3.** `androidx.navigation:navigation-compose:2.9.8` (type-safe routes, the approved navigation library); `androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4` and `androidx.lifecycle:lifecycle-runtime-compose:2.9.4` (ViewModel and lifecycle-aware state collection; 2.9.4 matches the lifecycle runtime already resolved). Test only: `androidx.test.espresso:espresso-core` 3.5.1 → 3.7.0. The 3.5.1 version crashed Compose UI tests on this emulator (`InputManager.getInstance` lookup). No other dependency changed. The Compose BOM and the main application classpath are unchanged. The version catalog was used for everything.
- **A-21 Calculation preferences live in the profile.** Exercise add-back and workout calorie mode are stored in `profile.json`. They are not duplicated in `settings.json`, so each value has one source. The Settings screen edits the profile for these.
- **A-22 Weight synchronisation.** The effective current weight is derived from `weight_log.json`. The profile's `weightKg` is the starting weight only. No cross-file transaction is claimed. Creation writes the profile first, then the history if it is missing. A startup repair records a missing initial measurement. Details: ARCHITECTURE §5.9.
- **A-23 Temporary start routing.** M3 only: no profile → profile setup; readable profile → temporary home; unreadable profile → startup problem screen. Replaced by onboarding in M12. A failed or damaged profile is never silently replaced.
- **A-24 Display units in settings.** `unitSystem` is removed from the profile model. Weight and height display units are in `settings.json`. Stored values are always kg and cm.
- **A-25 Settings file.** `settings.json` (theme, weight unit, height unit) is new. Missing means defaults and is not written until changed. Damaged or newer files are reported, never overwritten.
- **D-17 updated (deviation).** The earlier decision said "Material 3 with dynamic colour where available". M3 uses a fixed brand palette and does not apply dynamic colour, so the FitTrack identity is consistent on every device. Light, dark and follow-system themes are supported. The change is recorded here as a deliberate deviation from D-17.
- **C-08 implementation.** A `sex OTHER` profile gets no automatic values, no BMR or TDEE, and a manual-target requirement with respectful wording. Other features still work.
- **C-02 implementation.** The exercise add-back switch is disabled and off unless the target is manual and the user declared it excludes exercise. Workout calories stay visible.
- **P-01 implementation.** Goal adjustment range 0–1000 kcal (M3 proposal). Defaults unchanged (400 deficit, 300 surplus).
- **Weight rules (M3 proposal).** One measurement per date (a conflict is reported, never merged). No future dates. The last measurement cannot be deleted. Historical entries do not change the current weight.
- **Open after M3:** manual checks in ROADMAP M3 are incomplete (see roadmap). The `sex OTHER` UI wording and the review thresholds should be reviewed by the owner.
- **O-10** (M3) Lint after M3: 0 errors, 15 warnings (8 GradleDependency including the three M3 libraries, 5 NewerVersionAvailable, 1 ObsoleteLintCustomCheck, 1 RedundantLabel). Resolved during M3: 7 template UnusedResources (purple colours removed) and 1 PluralsCandidate (profile age now uses plurals).

## M4 decisions (2026-12-11 — implemented; not yet accepted)
- **Starter library (D-13 partly implemented).** The library ships ONE food: "White rice, cooked" from USDA FoodData Central SR Legacy (fdcId 168878). Values were taken from the raw API response. The other planned starter foods (lentils 172421, whole egg 171287, whole milk 171265, potato 170438, banana 173944, onion 170000, chicken breast 171477) are NOT included: the public DEMO_KEY returned OVER_RATE_LIMIT for them. Indian tables (IFCT 2017) were not used. SR Legacy is a generic US dataset, and its values are labelled as USDA. Follow-up decision: no further USDA requests and no library expansion in M4. Expansion is deferred to M9.
- **D-09 implemented.** `FoodLogIntegrity.verify` runs on every day load (`JsonFoodLogRepository.observeDay`). Mismatched entries are flagged and marked "Review". They are never corrected silently.
- **Edit prefill (interpretation).** Creating an entry never prefills quantity or unit. Editing an existing entry starts from that entry's recorded quantity, unit, preparation and snapshot values, not from the current food. The date does not change.
- **Missing conversions.** Density, serving weight or unit name is requested only when the chosen unit needs it. A density or serving weight typed in the sheet applies to that entry. If "Remember for future use" is checked, it is also saved to the matching preparation state of the food (user-entered, verified) before the entry is saved. Past entries are never changed.
- **Deleting a food** leaves past entries unchanged (snapshots). Favourites are filtered to foods that still exist.
- **Frequent foods** use `FrequentFoodsRanker` over logged entries with a food reference (limit 10). Favourites are not consulted.
- **Categories.** Foods created or edited in the editor choose a category from the domain list (default OTHER).

## M5 decisions (2026-12-11 — implemented; not yet accepted)
- **Home is the dashboard.** The M3 temporary home and the M4 day-log screen are replaced by one daily dashboard. It shows the selected date (default today), date navigation, a date picker and a return-to-today action.
- **Calculation is not duplicated.** Consumed, remaining, macro progress and the exercise-adjusted allowance come from `DailyTotalsCalculator`, `ProfileTargetsCalculator` and the M2 calculators. The ViewModel only passes inputs and maps results to state.
- **Over target is shown, not clamped.** A negative remainder appears as "Over by X kcal". The ring fills and changes colour when the target is exceeded.
- **Burned calories are not tracked yet.** No workout records exist until M6, so the dashboard shows "Not tracked yet". `DashboardViewModel` passes an empty workout list, which keeps M6 a data change only. No calories are invented.
- **Exercise policy (C-02, D-07) unchanged.** Workouts are added back only when the add-back is effective: manual target, declared exclusion and the toggle. Automatic targets never add exercise back (test `exerciseIsNotAddedBackToAutomaticTargets`).
- **Unknown is not zero.** Nutrient totals show "Unknown" when no value is known and "At least X" when some entries are unknown. Zero appears only when nothing is logged or every entry is known.
- **Navigation.** Bottom bar: Home (dashboard), Food (food library), Profile. Tabs keep their state (saveState and restoreState). The bar is hidden on pushed screens. The Log food action asks which meal first, then opens the M4 picker for that date and meal. Workout and Progress tabs are added in their milestones.
- **Refresh.** Totals update from the repository flows after add, edit or delete. No manual refresh is needed.
- **Removed.** `DayLogRoute`/`DayLogScreen`, `DayLogViewModel` and `HomeScreen` are replaced by the dashboard. The `Route.DayLog` and `Route.Dashboard` placeholders are gone; `Route.Home` is the dashboard.

## C-03 resolution (M6, 2026-12-11) — verified for the mapped codes, limits stated; awaiting your confirmation
- **Source.** Compendium of Physical Activities, 2024 (Adult Compendium, Ainsworth et al., J Sport Health Sci 2024), public web tables at pacompendium.com. The PDF and Excel copies were not used. The tables were read through a web text extraction on 2026-12-11.
- **Limits.** (1) The red "estimated MET" marking on the site could not be seen in the extracted text, so the codes are not checked against that flag. (2) The values come from the web text, not the PDF. Spot-check at least five codes against the PDF before release. (3) The rest-inclusion basis (resistance = includes rest; cardio = active time only) is a mapping assumption that the Compendium does not state for these codes.
- **Mapping used (code — description — MET — basis).** Resistance: 02054 multiple exercises 8–15 reps — 3.5 (rest incl.); 02050 power lifting/bodybuilding vigorous — 6.0; 02052 squats/deadlift — 5.0; 02055 circuit supersets — 5.8; 02058 kettlebell swings — 9.8; 02035 circuit moderate — 5.0; 02020 calisthenics vigorous (pull-ups, burpees) — 7.5; 02022 calisthenics moderate (push-ups, pull-ups, lunges, dips) — 3.8; 02024 calisthenics light (crunches, plank) — 2.8; 02056 bodyweight general — 3.0; 02210 HIIT moderate — 7.0. Cardio (active time only): 12030 running 5.0–5.2 mph — 8.5; 12020 jogging — 7.5; 01200 stationary bicycle general — 6.8; 01220 stationary bicycle 90–100 W — 6.0; 17355 treadmill walk 3.0–3.4 mph — 3.8; 17361 treadmill walk 4.0–4.4 mph — 5.8; 02048 elliptical moderate — 5.0; 02071 rowing <100 W moderate — 5.0; 02068 rope skipping — 11.0; 02065 stair treadmill — 9.3.
- **Use.** The calorie formula is unchanged (C-01). Each exercise stores its code, description and MET as a snapshot in the library and in every block, so history keeps its own MET. Calories never come from load, sets or reps alone; those only set the duration estimate.
- **Status.** Resolved for the mapped codes, with the limits above. D-12 and the M6 acceptance gate (AC-21) stay open until you confirm the spot-check.

## M6 decisions (2026-12-11 — implemented; not yet accepted)
- **Session = date.** A session is the set of exercise blocks on one local date (`workout_log/{date}.json`). Multiple exercises are multiple blocks on the same date.
- **Per-set data.** Each set stores its own reps, weight and unit. Cardio blocks store duration, distance, speed and incline per set. Assisted sets record the assistance weight and do not count toward volume.
- **Duration.** The measured block duration is used when given (cardio: the sum of set durations when no block duration is given). Otherwise the duration is estimated from reps (3 s each) and rest between sets. Each calorie estimate records MEASURED or ESTIMATED.
- **Calories.** Gross and net are both stored and shown. The profile's workout calorie mode (net by default) selects the figure on the dashboard. Burned calories never reduce the food allowance (baseline-aware policy, C-02).
- **Progressive overload.** Previous session = latest earlier session of the same exercise (same-day excluded). Shown with individual sets and deltas. Records: heaviest load, best session volume, best Epley e1RM (weighted exercises, 1–10 reps only, labelled as an estimate). Nothing is increased automatically.
- **Exercise library.** `exercises.json` holds starter exercises (about 40, by body part and cardio) and custom exercises. A custom exercise chooses its calorie reference from the verified list or none. Deleting an exercise does not change logged blocks.
- **Dashboard.** Burned, workout duration, exercises completed and a workout card come from `DailyTotalsCalculator` (workouts passed in from the workout log). The workout tab shows gross and net totals.
