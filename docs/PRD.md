# FitTrack — Product Requirements

Status: Draft v0.5 (2026-12-11). M0, M1 and M2 accepted. M3 implemented, not yet accepted (section 8).

## 1. Vision
A private, offline-capable Android app to track food, nutrients, workouts and progress. AI is an optional assistant for looking up nutrition data and parsing meal text; all math and all data stay on the device.

## 2. Non-goals
Backend/cloud sync, accounts, social features, Firebase, wearables integration, barcode scanning (candidate for later), iOS, tablet-specific layouts (v1), meal-plan generation, cleartext (HTTP) AI endpoints.

## 3. User & profile
Single local user. Profile: sex, age/birth date, height, weight (current, with history), activity level, goal (lose/maintain/gain) with optional goal weight and target date, unit system (metric/imperial display). Daily calorie target either computed locally (Mifflin–St Jeor × activity ± goal adjustment) or manually overridden. Macro targets (protein, carbs, fat, fibre) computed from percentage/g-per-kg defaults or manually set.

## 4. Functional requirements

### 4.0 First-launch onboarding
On first launch (no data repository) a welcome screen offers exactly two paths:
1. **Start from scratch.** A guided flow: AI provider choice → API key entry → model selection → connection test → profile creation → dashboard. **The AI steps can be skipped** ("Use offline without AI"); the profile step cannot (targets need it). AI can be configured later in Settings.
2. **Load progress from a backup ZIP.** Pick ZIP → enter backup password → validate → preview summary → restore atomically. Restores profile, settings, food library, favourites, food logs, workout logs, weight/progress history and AI configuration, **including credentials** when the correct password is supplied. Failure leaves the app in its first-launch state (nothing partially imported).
Onboarding completion is persisted; it is not shown again. A restored backup counts as completed onboarding.

### 4.1 Dashboard (per selected day, default today)
- Daily calorie target
- Calories consumed
- Calories burned through exercise
- Remaining allowance (formula configurable: see Decision D-07)
- Progress bars: protein, carbohydrates, fat, fibre (consumed / target)
- Daily history: chronological food entries (grouped by meal) and workout entries; tap to edit/delete
- Day navigation (previous/next/date picker); works fully offline

### 4.2 Food logging
- "Add food" screen shows, in order: **Favourites** (explicit, user-curated), **Frequent foods** (ranked by log count with recency decay, computed locally from the log), search over the local food library, manual create, AI lookup and natural-language entry (when online and configured).
- **Favourites and frequent are separate concepts.** Favourites are an explicit user list (star/unstar), persisted independently of the log; frequent foods are derived. A food may be in both; the lists are never merged or auto-populated from each other.
- **Selecting any food (favourite, frequent, search result, AI result, copy) always opens a quantity + unit prompt. Quantity field is empty; no default, no remembered value, no autofill; unit selection is mandatory when more than one choice exists and is never silently defaulted.** Confirm is disabled until valid.
- **Natural-language input** (AI-assisted, optional): the user types e.g. "2 eggs, a bowl of oatmeal and 200 ml milk". The parser returns candidate items with the food name and **only the quantity and unit the user explicitly wrote** (otherwise `null`). The app never infers or defaults a missing quantity ("a bowl" with no gram weight is an unresolved unit, not a guess). Items lacking quantity/unit are shown with empty required fields the user must fill. **Nothing is saved until the user reviews and confirms every item.** Nutrition for each item is resolved from the library or per-100 g AI lookup; totals are computed locally.
- Units: grams, ml (only if density known), and food-specific verified serving units (e.g. 1 medium, 1 cup, 1 slice, 1 tbsp), each with a gram weight.
- Cooked/raw: a food has distinct **states** (raw, cooked, plus others like dry/boiled/fried where relevant). Nutrition per 100 g is stored per state. The prompt requires choosing the state when a food has more than one; it is not silently defaulted. Units appropriate to the state are offered.
- Meal category (breakfast/lunch/dinner/snack) per entry; defaults by time of day are allowed (this is not a quantity).
- Entry stores a **snapshot** of per-100 g values used, so later edits to a food don't rewrite history.
- Daily calorie and nutrient totals (calories, protein, carbs, fat, fibre; also sugar, sodium, saturated fat as optional extended nutrients) are maintained and recomputed locally.
- Edit/delete entries; copy entry to another day/meal (copy requires confirming quantity, never silently reused).

### 4.3 Workout logging
Collect:
- Body part (chest, back, shoulders, biceps, triceps, legs, glutes, core, calves, forearms, full body, cardio)
- Exercise name (library + custom + frequent)
- Sets; **each set stored individually** with its own reps and weight (unit kg/lb); sets are never collapsed into averages.
- Optional: workout duration (measured), rest time, intensity (light/moderate/vigorous or RPE 1–10 mapped)
- **Previous performance:** when an exercise is selected, show its most recent session (date, per-set weight × reps) and best set as reference. Reference only — never auto-filled into the new sets.
- **Progressive overload tracking:** per exercise, compare sessions by per-set data and derived metrics (top-set weight, total volume = Σ reps × weight, estimated 1RM, best reps at a weight). The workout screen flags when a set/volume exceeds the previous session. Metrics are computed locally.
- **Calories burned:** MET-based, using current body weight. Method and inputs displayed ("gross = MET 5.0 × 3.5 × 78 kg ÷ 200 × 45 min = 307.1 kcal; net = (5.0 − 1) × 3.5 × 78 ÷ 200 × 45 = 245.7 kcal", DECISIONS C-01). **Duration is labelled `Measured` (user-entered or timed) or `Estimated` (from sets, reps, rest)**; the UI and stored data always distinguish them.
- **No double counting:** the activity-level multiplier in the calorie target already includes habitual exercise. Workout calories are therefore shown **net** of resting metabolism by default (D-08), and the remaining-allowance rule (D-07) is explicit about whether burned calories are added back; the UI explains this next to the figure.
- Edit/delete.

### 4.4 AI integration
- Providers: OpenAI, Google Gemini, Anthropic, and custom OpenAI-compatible endpoint (base URL, model, headers). **All endpoints must be HTTPS; cleartext HTTP is not supported anywhere**, including custom endpoints.
- Use cases: (a) nutrition lookup for a food name/description → structured per-100 g data per state + verified serving units; (b) natural-language meal parsing into candidate foods (see §4.2; user confirms every quantity).
- Output must be strict JSON validated against a schema and sanity-checked locally (macro kcal ≈ 4P+4C+9F within tolerance; non-negative; per-100 g bounds). AI never returns or computes daily totals. Invalid output is rejected with a retry/manual-edit path. User can review/edit before saving to the library.
- API keys entered by user, stored encrypted by Android Keystore (AES-256-GCM). Test-connection action. Model selection (fetched from provider if supported, else typed). Keys can be deleted.
- AI is never required; app is fully usable without it.

### 4.5 Progress analytics
A dedicated Progress area, computed locally from logs (works offline), with selectable ranges (week / month / 3 months / year / all):
- **Weight history** (line chart, with goal weight line when set).
- **Calorie trends:** weekly and monthly average intake vs target; consumed vs burned.
- **Macronutrient trends:** protein/carbs/fat/fibre per day and period averages; macro split.
- **Workout frequency:** sessions per week, per body part.
- **Exercise performance history:** per exercise, per-set weights/reps over time.
- **Progressive overload charts:** top-set weight, volume, estimated 1RM over time.
- **Goal progress:** progress toward goal weight/target (start → current → goal), pace vs planned rate.
Charts have accessible text summaries and handle empty/sparse data. Days with no food logged are shown as gaps, never as zero intake.

### 4.6 Backup & restore
- **Export:** a single ZIP whose personal data **and** API credentials are inside one **password-encrypted payload** (authenticated encryption; PBKDF2-HMAC-SHA256; fresh random salt and nonces; versioned format). Only a minimal non-personal header (format version, KDF/cipher parameters, salt, archive id) is readable without the password.
- **Portable:** decryption depends only on the password, never on the original device's Android Keystore key. On import, credentials are re-encrypted with the new device's Keystore key.
- **Import:** pick ZIP, enter password, validate (header, authentication tags, inner manifest, checksums, schema versions, zip-slip/size limits), preview summary, then replace data atomically. Wrong password or tampering → nothing is imported and existing data is unchanged.
- Warn that a lost password cannot be recovered.
- Export entry point in Settings; import entry points in Settings and first-launch onboarding.

### 4.7 Offline behaviour
History, dashboard, progress analytics, library search, manual and cached-food logging, workout logging, export/import all work offline. Only AI lookups, natural-language parsing, model listing and connection tests require network; they show a clear offline state.

### 4.8 Settings
Profile and targets, units, AI providers, backup/restore, data reset (confirmed), about/version.

## 5. Non-functional requirements
- Min performance: dashboard for a day renders < 200 ms from cached data on mid-range devices; no whole-history load for a single-day view (day-sharded files). Analytics over 5 years use aggregation and must not block the UI.
- Data integrity: no partial writes; survives process death mid-write.
- Privacy: no analytics, no telemetry, no third-party network calls except user-configured AI endpoints, which must be HTTPS (enforced in code and by a network security config with cleartext denied). The `INTERNET` permission is added only in the AI milestone (M8).
- Platform: minSdk 29; no cloud/device backup of app data (`allowBackup=false`, extraction rules exclude everything).
- Accessibility: TalkBack labels, ≥48 dp touch targets, dynamic font scaling, contrast AA, chart text alternatives.
- Localisation-ready strings (English v1).

## 6. Acceptance criteria
Existing (preserved; AC-6 and AC-8 tightened for the encrypted-payload backup):
- AC-1: Tapping any food in any list (favourite, frequent, search, AI result, NL-parse item, copy) opens a quantity/unit sheet with an empty quantity field; confirm disabled until a positive number and unit chosen.
- AC-2: Same food in raw vs cooked state produces different calories for the same grams, using each state's per-100 g data.
- AC-3: Logging 150 g of a food with 200 kcal/100 g adds exactly 300 kcal to the day total; deleting the entry restores the total.
- AC-4 (amended 2026-12-11, DECISIONS C-01): workout calorie estimate equals MET × 3.5 × kg ÷ 200 × minutes (gross), with displayed inputs. Example MET 5.0, 78 kg, 45 min → 307.125 kcal gross, 245.7 kcal net.
- AC-5: Kill the app mid-write (simulated): files are either old or new, never corrupt.
- AC-6: Export → wipe → import restores identical data and working API credentials (with correct password, on a device with a different Keystore key); wrong password or tampered archive restores nothing and changes nothing.
- AC-7: With airplane mode on, dashboard, history, progress, manual logging and export work.
- AC-8: No API key appears in logs or in any plaintext file on the device; the backup ZIP exposes neither keys nor personal data outside its encrypted payload.

New:
- AC-9 (manifest/security, M0): merged manifest has `allowBackup="false"`, data-extraction and backup rules excluding all domains, a network security config with cleartext denied, and no `INTERNET` permission until M8.
- AC-10 (HTTPS): an AI endpoint with `http://` is rejected at configuration and at call time; no code path or config permits cleartext.
- AC-11 (onboarding): first launch shows exactly "Start from scratch" and "Load progress from a backup ZIP". The scratch flow reaches the dashboard only after profile creation; AI steps are skippable and the app then works fully offline. Onboarding does not reappear after completion or restore.
- AC-12 (restore on first launch): restoring at onboarding restores profile, settings, food/workout logs, favourites, progress history and AI config; credentials work with the correct password; wrong password leaves the first-launch state with no data written.
- AC-13 (favourites vs frequent): starring a food adds it to Favourites only; logging a food many times adds it to Frequent only; both open an empty quantity prompt.
- AC-14 (natural language): input "2 eggs and some rice" yields an egg item with quantity 2 and a rice item with empty quantity and unit; no item can be saved until each has a user-confirmed quantity and unit; nothing is persisted before the confirm action; any totals in an AI response are ignored.
- AC-15 (previous performance): selecting an exercise shows the last session's per-set weight × reps; none of it is prefilled into the new sets.
- AC-16 (progressive overload): per-set data is preserved exactly as entered; volume, top set and estimated 1RM are computed locally from the sets, and a set exceeding the previous session is indicated.
- AC-17 (duration provenance): every workout calorie figure states whether duration is Measured or Estimated; stored data carries the same flag.
- AC-18 (no double counting, amended 2026-12-11, DECISIONS C-02): in net mode calories = max(0, MET − 1) × 3.5 × kg ÷ 200 × minutes with the formula displayed; the exercise add-back defaults to off and applies only when enabled and the baseline is declared to exclude exercise; the remaining-allowance rule is shown to the user and burned calories are never added twice.
- AC-19 (analytics): each Progress chart is derived only from stored logs, handles empty/one-point data, treats unlogged days as gaps, and matches hand-computed fixtures (averages, volume, 1RM).
- AC-20 (backup privacy): the exported ZIP contains no readable personal data or credentials (searching the bytes for known test strings finds nothing); decryption works on a fresh install with a different Keystore; tampering with header, ciphertext or tags is rejected; two exports of identical data differ (fresh salt and nonces).

## 7. Implementation status and gating criteria (2026-12-11)
**M2 (domain layer): accepted 2026-12-11** after the conditional approval. Calculation rules in §4.2 to §4.5 are implemented and unit-tested. UI-level behaviour is not built yet, so the UI criteria below stay open until their milestones.

Criteria added with the M2 review (each is an acceptance criterion of the named milestone):
- **AC-21 (M6, mandatory gate, DECISIONS C-03):** the workout MET reference table is verified against an appropriate published Adult Compendium of Physical Activities. The source, publication version, activity identifiers, intensity assumptions and every mapping from FitTrack categories to published activities are recorded. Until this is done, the values are labelled planning defaults. M6 cannot be accepted without it.
- **AC-22 (M3, DECISIONS C-08):** when no applicable BMR equation is selected (sex OTHER), profile UI explains respectfully and clearly that a manual calorie target is required. Users with manual targets can use every other feature.
- **AC-23 (M3, DECISIONS C-02):** the exercise add-back toggle is off by default. Enabling it requires an explicit baseline declaration ("my target excludes exercise"). Workout calories stay visible and reported regardless of the toggle.
- **AC-24 (M4, DECISIONS D-09):** `FoodLogIntegrity.verify` runs on the food log repository load path. A stored entry whose nutrients do not match its snapshot is flagged to the user and never silently corrected.
- **AC-25 (M6, DECISIONS C-06):** estimated one-rep maximum is in scope for M6 as part of progressive overload and exercise performance. Its formula is approved at M6 start.

Policies: all calculation defaults are approved configurable planning estimates (DECISIONS P-01), not universal medical recommendations.

## 8. M3 implementation status (2026-12-11, not yet accepted)
Implemented: profile setup, editing and overview; automatic and manual calorie targets; macro targets with overrides; weight history (add, edit, delete); settings for theme, units and calculation preferences; temporary home; design system with light, dark and system themes.

Temporary behaviour (replaced in M12): no profile opens a setup form; an existing profile opens a temporary home; an unreadable profile opens a problem screen with retry and an explicit "start a new profile" option. The weight history is the single source of the current weight; the profile's stored weight is the starting weight only.

Criteria covered by automated tests: AC-22 and AC-23 (see ROADMAP M3). The manual device checks listed in ROADMAP M3 are still open, so M3 is not accepted.
