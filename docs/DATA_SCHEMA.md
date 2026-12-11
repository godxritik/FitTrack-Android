# FitTrack — Data Schema

Status: Draft v0.5 (2026-12-11). M2 domain fields, M3 profile, weight and settings files, and M4 food files reconciled (§2, §2.1, §2.2). Examples are illustrative.

## 1. Directory layout
```
fittrack/
├── meta.json                   // repository id, created, app version, global schema info
├── profile.json                // user profile, targets, units
├── foods.json                  // food library (user + AI-saved + seed overrides)
├── favourites.json             // explicit favourite food ids (independent of frequent foods, which are derived)
├── exercises.json              // exercise library (custom + overrides); seed table is a read-only asset
├── ai_providers.json           // non-secret provider config
├── secrets.json                // Keystore-encrypted credentials (ciphertext only; device-bound, NEVER copied into backups)
├── food_log/
│   └── 2026-12-11.json         // entries for that day
├── workout_log/
│   └── 2026-12-11.json
└── weight_log.json             // body weight history
```
Temp/aux: `*.tmp`, `*.bak`, `*.corrupt-<ts>`, `swap.journal` (transient). Excluded from backups. `secrets.json` is device-bound ciphertext and is never copied into a backup; credentials travel only as plaintext inside the encrypted backup payload (§3.4).

## 2. Files

### meta.json
```json
{
  "schemaVersion": 1, "repositoryId": "uuid", "createdAt": "…Z", "lastOpenedAppVersion": "0.1.0",
  "onboarding": { "completed": true, "completedAt": "…Z", "origin": "SCRATCH|RESTORED", "aiSetup": "CONFIGURED|SKIPPED" }
}
```
A missing `meta.json` means first launch (onboarding shown). `completed` is written only after the profile exists (scratch) or after a successful atomic restore.

### favourites.json
```json
{ "schemaVersion": 1, "favourites": [ { "foodId": "uuid", "addedAt": "…Z" } ] }
```
Explicit user list. Never derived from, merged with, or auto-populated from log frequency. Contains no quantities or units (so selecting a favourite cannot prefill anything).

### profile.json
```json
{
  "schemaVersion": 1, "id": "uuid", "name": "Ravi",
  "birthDate": "1996-12-11", "sex": "MALE|FEMALE|OTHER", "heightCm": 178.0, "weightKg": 80.0,
  "activityLevel": "SEDENTARY|LIGHT|MODERATE|ACTIVE|VERY_ACTIVE",
  "goal": "LOSE|MAINTAIN|GAIN", "goalWeightKg": 72.0,
  "calorieMode": "AUTO|MANUAL", "manualCalorieTarget": null,
  "goalAdjustmentKcal": null,
  "macroOverrides": { "proteinG": null, "carbsG": null, "fatG": null, "fibreG": null },
  "manualTargetExcludesExercise": false,
  "remainingIncludesExercise": false,
  "workoutCalorieMode": "GROSS|NET",
  "createdAt": "…Z", "updatedAt": "…Z"
}
```
M3 notes:
- `weightKg` is the starting weight recorded at creation. It is not updated when new measurements arrive; the effective current weight comes from `weight_log.json` (ARCHITECTURE §5.9).
- `goalAdjustmentKcal` is the user's deficit or surplus (always positive). `null` means the policy default (400 or 300 kcal). Range 0–1000 (M3 proposal, `TargetPolicy.goalAdjustmentRangeKcal`). Ignored for MAINTAIN.
- `manualTargetExcludesExercise` is a declaration the user makes; it is never assumed. It is required for the exercise add-back.
- `remainingIncludesExercise` is `false` by default. It is effective only when `exerciseAddBackEffective` holds (manual mode, declared exclusion, and the toggle on).
- `unitSystem` (M2 draft) is removed. Display units live in `settings.json`, because they are presentation preferences, not profile data.
- The nested `targets` object from v0.2 stays removed (see M2 notes).

### foods.json
```json
{
  "schemaVersion": 1,
  "foods": [{
    "id": "uuid", "name": "दाल (तूर)", "alternativeNames": ["Toor dal", "Arhar"],
    "category": "GRAIN|PULSE|DAIRY|EGG|MEAT|FISH|VEGETABLE|FRUIT|NUT_OR_SEED|FAT_OIL|SWEET|BEVERAGE|SNACK|MIXED_DISH|OTHER",
    "brand": null, "source": "MANUAL|AI|SEED|IMPORTED|LABEL", "sourceDetail": null,
    "states": [{
      "preparation": "RAW|COOKED|DRY|BOILED|FRIED|GRILLED|BAKED|OTHER", "otherLabel": null,
      "per100g": { "kcal": 350, "proteinG": 8.1, "carbsG": 77, "fatG": 0.6, "fiberG": 1.3, "sugarG": 0.2, "sodiumMg": 5, "satFatG": 0.2 },
      "densityGPerMl": null,
      "servingUnits": [ { "unit": "CUP", "label": null, "gramsPerUnit": 185, "verified": true } ]
    }],
    "archived": false, "createdAt": "…Z", "updatedAt": "…Z"
  }]
}
```
Rules: at least one state; each preparation (with its `otherLabel` for OTHER) appears once; `servingUnits` may contain only serving-based units (PIECE, SLICE, CUP, TBSP, TSP, SERVING, CUSTOM); a `CUSTOM` unit needs a label; `gramsPerUnit` is positive and finite. `densityGPerMl` is positive and finite when present. Only `verified: true` serving units convert. Kcal inconsistent with Atwater is a warning, and the stored value is never changed.

### food_log/{date}.json
```json
{
  "schemaVersion": 1, "date": "2026-12-11",
  "entries": [{
    "id": "uuid", "loggedAt": "…Z", "zoneId": "Asia/Kolkata", "meal": "BREAKFAST|LUNCH|DINNER|SNACK",
    "foodId": "uuid|null", "foodName": "Basmati rice", "state": "COOKED",
    "quantity": 1.5, "unit": "CUP", "unitLabel": null, "grams": 237.0,
    "per100gSnapshot": { "kcal": 130, … },
    "nutrients": { "kcal": 308.1, "proteinG": 6.4, … },
    "notes": null
  }]
}
```
`quantity` is always user-entered. `nutrients` = snapshot × grams/100, stored for fast display and verified on load (recomputed if mismatch; D-09). Totals are derived by summing `nutrients`.

### workout_log/{date}.json
```json
{
  "schemaVersion": 1, "date": "2026-12-11",
  "workouts": [{
    "id": "uuid", "startedAt": "…Z|null", "zoneId": "…",
    "bodyPart": "CHEST",
    "exercise": { "exerciseId": "uuid|seed-key|null", "name": "Bench press" },
    "sets": [ { "index": 1, "reps": 10, "weight": 60.0, "weightUnit": "KG" }, … ],   // every set kept individually, as entered
    "durationMin": 45,          // optional
    "restSec": 90,              // optional
    "intensity": "LIGHT|MODERATE|VIGOROUS|null",
    "rpe": null,
    "calories": {
      "method": "MET", "met": 5.0, "weightKg": 78.0, "durationHours": 0.75,
      "durationSource": "MEASURED|ESTIMATED", "grossKcal": 307.125, "netKcal": 245.7, "mode": "GROSS|NET", "kcal": 245.7
    },
    "notes": null
  }]
}
```
Body weight used is stored in the entry so recomputation/history is stable. `durationMin` is present only for `MEASURED`; for `ESTIMATED` the estimated hours live in `calories.durationHours` together with the estimation inputs (sets, reps, secPerRep, restSec). Previous-performance and progressive-overload metrics (top set, volume Σ reps×weight, estimated 1RM) are **derived on read, not stored**; weights are normalised to kg only when computing them.
`calories.mode` records which of gross/net produced `kcal` (D-08), so history is stable if the profile toggle changes.

### exercises.json
Custom exercises: `{ id, name, bodyPart, metLight, metModerate, metVigorous, archived }`. The seed table (bundled asset `assets/seed/exercises.json`, based on the Compendium of Physical Activities; source/year recorded in DECISIONS) is read-only.

### weight_log.json
```json
{ "schemaVersion": 1, "entries": [
  { "id": "uuid", "date": "2026-12-11", "weightKg": 78.0, "createdAt": "…Z", "updatedAt": "…Z" }
] }
```
- `date` is the local calendar date of the measurement. One entry per date; a second entry for the same date is refused, never merged.
- `weightKg` is canonical kilograms. The UI converts pounds on input and output only.
- Future dates are refused. The last remaining entry cannot be deleted (it can be edited).
- Current weight, starting weight and change are derived (ARCHITECTURE §5.9). Only entries are stored.
- Changed in M3: entries gained `id`, `createdAt` and `updatedAt`. Earlier entries with only `date` and `weightKg` are not valid under this schema. No such data existed before M3.

### settings.json
```json
{ "schemaVersion": 1, "theme": "SYSTEM|LIGHT|DARK", "weightUnit": "KG|LB", "heightUnit": "CM|FT_IN" }
```
- Missing file means defaults (`SYSTEM`, `KG`, `CM`). Nothing is written until a setting is changed.
- Units affect display only. Stored values stay canonical.
- Calculation preferences (workout calorie mode, exercise add-back) are stored in `profile.json`, not here, so each value has one source.
- Damaged or newer-version files are reported and never overwritten. Reset to defaults is an explicit user action, and refused for newer-version files.

### ai_providers.json (no secrets)
```json
{
  "schemaVersion": 1, "activeProviderId": "uuid|null",
  "providers": [{
    "id": "uuid", "type": "OPENAI|GEMINI|ANTHROPIC|CUSTOM", "displayName": "My OpenAI",
    "baseUrl": null, "model": "…", "extraHeaders": {}, "secretRef": "secret-uuid"
  }]
}
```
`baseUrl` (CUSTOM, or overrides) must be an `https://` URL; any other scheme is rejected on save, on load and on call. There is no cleartext option (the former `allowCleartext` field was removed; D-10 superseded).
`extraHeaders` must not contain credentials; credential-bearing headers are stored in secrets.

### secrets.json (device-bound)
```json
{
  "schemaVersion": 1, "keyAlias": "fittrack_secrets_v1", "cipher": "AES/GCM/NoPadding",
  "secrets": { "secret-uuid": { "iv": "base64", "ct": "base64" } }
}
```
Plaintext payload per secret: `{ "apiKey": "…", "headers": {…} }`. Never leaves device in this form.

### 2.1 M2 additions (domain layer, 2026-12-11)
- **Unit enum** (`quantity.unit`, `servingUnits[].unit`): `G, KG, MG, OZ, ML, L, PIECE, SLICE, CUP, TBSP, TSP, SERVING, CUSTOM`. `KG, MG, L, OZ` were added to the original schema list. Fixed units (G, KG, MG, OZ) convert directly; ML and L need a density; the rest need a verified serving weight.
- **Nutrient keys** (`per100g`, `nutrients`, `per100gSnapshot`): `kcal, proteinG, carbsG, fatG, fiberG, sugarG, addedSugarG, satFatG, transFatG, cholesterolMg, sodiumMg, potassiumMg, calciumMg, ironMg, magnesiumMg`. **A missing key or `null` means unknown; zero must be written as `0`.** Unknown keys from newer builds are ignored.
- **Food log entry** adds: `conversion` `{ "method": "FIXED_MASS|FIXED_VOLUME_WITH_DENSITY|VERIFIED_SERVING", "gramsPerEnteredUnit": 1.0, "densityGPerMl": null, "servingLabel": null }` (how quantity became grams), `preparationLabel`, `unitLabel`. The entry's `date` is the local date. `loggedAt` is UTC.
- **Workout set**: `weightUnit` may be `KG` or `LB`. The entered value and unit are stored and never silently converted. Repetitions are required for WEIGHTED, BODYWEIGHT and ASSISTED. CARDIO sets have no reps or load.
- **Workout entry** adds: `measuredDurationMin` (exercise block) and `sessionDurationMin` (informational only, never summed with exercise durations), `exercise` snapshot `{exerciseId, name, category: WEIGHTED|BODYWEIGHT|ASSISTED|CARDIO, equipment}`.
- **`calories` object** adds: `metTableVersion`, `category`, `intensity`, `formula`, `assumptions[]`, `warnings[]`. Formula (DECISIONS C-01): `grossKcal = met × 3.5 × weightKg / 200 × durationMin`, `netKcal = max(0, met − 1) × 3.5 × weightKg / 200 × durationMin`; `durationHours` is stored for reference. Example (MET 5.0, 78 kg, 45 min): gross 307.125, net 245.7. `durationSource` is `MEASURED|ESTIMATED`. `calories` is `null` when no estimate could be made. The entry is still saved, with a warning.
- **`weight_log.json`** entries: `{ "date": "2026-12-11", "weightKg": 78.0 }`. One entry per date. Weight must be 20–400 kg.
- **Favourite** `{ "foodId", "addedAt" }` is an explicit list, separate from frequent foods (unchanged).
- **Food `source: LABEL`** is new, for packaged-food labels.

### 2.2 M4 food files (implemented 2026-12-11)
- Each file is written through `JsonFileStore`. Payloads are `FoodLibrary { foods }`, `FavouriteList { favourites }` and `DayFoodLog { entries }`. The models carry no `schemaVersion`; the storage envelope holds the version (§4).
- `foods.json`: `Food` = id, name, alternativeNames, category, brand, source (MANUAL, AI, SEED, IMPORTED, LABEL), sourceDetail, states, archived, createdAt, updatedAt. `FoodState` = preparation, otherLabel, per100g, densityGPerMl, servingUnits. `ServingUnit` = unit, label, gramsPerUnit, verified.
- `per100g` holds only known nutrients, keyed by the `NutrientId` wire keys (kcal, proteinG, carbsG, fatG, fiberG, sugarG, addedSugarG, satFatG, transFatG, cholesterolMg, sodiumMg, potassiumMg, calciumMg, ironMg, magnesiumMg). An absent key is unknown, never zero.
- `favourites.json`: `Favourite` = foodId, addedAt. Nothing else.
- `food_log/{date}.json`: `FoodLogEntry` = id, date, loggedAt, zoneId, foodId (nullable), foodName, preparation, preparationLabel, quantity, unit, unitLabel, resolvedGrams, per100g (snapshot), conversion (`ConversionSnapshot`: method, gramsPerEnteredUnit, densityGPerMl, servingLabel), nutrients (snapshot × grams), meal, notes. Entries are never recalculated from the food library.
- Load path: every entry is checked with `FoodLogIntegrity.verify`; mismatches are reported as flagged ids and never corrected.
- The §2 examples above are illustrative. Where they differ (for example `grams` and `state`), this section is authoritative.

## 3. Backup archive format (`fittrack-backup-YYYYMMDD-HHmm.zip`, `formatVersion` 1)

Design goals: everything personal and every credential is inside **one password-encrypted payload**; decryption depends only on the password (portable across devices, no Android Keystore dependency); authenticated encryption; versioned and parameterised.

### 3.1 Outer ZIP (readable without the password)
```
backup.header.json     // plaintext, non-personal
payload.enc            // binary, encrypted payload (see 3.3)
```
No other entries are allowed. The outer ZIP carries no food, workout, profile or credential data, and no file names or counts of the user's data.

### 3.2 `backup.header.json`
```json
{
  "magic": "FITTRACK-BACKUP", "formatVersion": 1, "archiveId": "uuid", "createdAt": "…Z", "appVersion": "0.1.0",
  "kdf": { "alg": "PBKDF2WithHmacSHA256", "iterations": 600000, "salt": "b64(16+ bytes, random per export)" },
  "cipher": { "alg": "AES-256-GCM", "chunkSize": 65536, "noncePrefix": "b64(8 random bytes)", "tagBits": 128 }
}
```
- Key = PBKDF2-HMAC-SHA256(password, salt, iterations) → 32 bytes. Parameters are read from the header but bounded on import (iterations 100 000–5 000 000; salt ≥ 16 bytes; chunkSize 4 KiB–1 MiB); out-of-bounds → reject before any KDF work.
- The header is **authenticated** (used as AAD, see below), so tampering with KDF/cipher parameters or `archiveId` makes decryption fail. The header contains no personal data (`createdAt` and `appVersion` are accepted as low-sensitivity metadata).
- Fresh random salt and nonce prefix for **every** export; a nonce is never reused with a key.

### 3.3 `payload.enc`
Chunked AEAD (STREAM-style) so large histories are not held in memory twice and truncation/reordering is detected:
- Plaintext is split into chunks of `chunkSize`; chunk *i* is encrypted with AES-256-GCM, nonce = `noncePrefix (8 bytes) ‖ counter (4 bytes, big-endian)`, where the counter's top bit marks the **final** chunk.
- AAD for every chunk = SHA-256 of the canonical bytes of `backup.header.json` ‖ chunk index ‖ final-flag. This binds chunks to the header, their position and the end of stream; a missing final chunk (truncation), reordering or splicing fails authentication.
- Wrong password and tampering both surface as an authentication failure; the app does not distinguish them (no oracle) and imports nothing.

### 3.4 Decrypted payload = inner ZIP
```
manifest.json
data/meta.json, profile.json, foods.json, favourites.json, exercises.json, ai_providers.json, weight_log.json
data/food_log/*.json
data/workout_log/*.json
credentials.json          // optional: API credentials in plaintext, only ever inside the encrypted payload
```
`manifest.json`:
```json
{
  "innerFormatVersion": 1, "archiveId": "uuid (must equal header.archiveId)", "createdAt": "…Z", "appVersion": "0.1.0",
  "repositoryId": "uuid",
  "files": [ { "path": "data/foods.json", "size": 1234, "sha256": "hex", "schemaVersion": 1 } ],
  "credentials": { "present": true, "file": "credentials.json", "sha256": "hex" }
}
```
`credentials.json`: `{ "secrets": { "secret-uuid": { "apiKey": "…", "headers": {…} } } }`. Export: read from the Keystore-backed `secrets.json` into memory, write into the inner ZIP, never to disk unencrypted (the inner ZIP is streamed straight into the encryptor; no plaintext staging file). Import: after the whole archive validates, each secret is re-encrypted with the **new device's** Keystore key and written to `secrets.json` in staging. Users may export **without** credentials (`credentials.present=false`); providers then import as "needs key".
Note: because the whole payload is encrypted, the earlier "wrong password → import non-credential data" option no longer exists; without the password nothing is readable.

### Import validation checklist
1. Outer ZIP: exactly the two allowed entry names; no `..`, absolute paths, duplicates, symlinks; size limits before reading.
2. Header parses; `magic`/`formatVersion` supported; KDF/cipher parameters in bounds.
3. Derive key; decrypt and authenticate every chunk including the final-flag chunk (stream to a staging inner ZIP in the app cache dir, encrypted-at-rest is not required but the cache dir is app-private and wiped after).
4. Inner ZIP limits: entry count, per-entry and total uncompressed size, compression ratio; names match allow-list regex (`data/(food_log|workout_log)/\d{4}-\d{2}-\d{2}\.json`, fixed names); no unlisted files.
5. `manifest.json`: `archiveId` equals header's; every listed file present with matching size and SHA-256.
6. Each JSON parses; `schemaVersion` ≤ supported (older migrated in staging).
7. Semantic checks: date in filename equals `date` field; non-negative nutrients; sets ≥ 1; unique IDs per file; `favourites` reference existing foods (dangling ones dropped with a warning); `secretRef` in providers exists in credentials (else provider flagged "needs key").
8. Preview summary shown (counts, date range), user confirms.
9. Only after all pass: swap (see ARCHITECTURE §9). Any earlier failure deletes staging and leaves live data untouched.

## 4. Versioning & migration
Implemented in M1 (`data/storage`, ARCHITECTURE §5):
- **Envelope:** each document is one flat JSON object whose first field is `"schemaVersion": <int ≥ 1>`; model fields follow. Models do not declare `schemaVersion`; the store writes the current version and reads it before decoding.
- **Migration:** per-document `SchemaMigrator` chain `vN → vN+1` operating on the raw `JsonObject` before decoding; applied on read; the migrated document is persisted and the old file kept as `.bak`. A failing step, or migrated content that does not decode, aborts with `MigrationFailed` and leaves the stored file untouched.
- **Never write a lower version than was read; newer-than-supported (or older than the oldest supported) → `UnsupportedSchemaVersion`**: the file is not read, restored from backup, quarantined, or overwritten (`write`/`update` refuse).
- **JSON rules:** unknown keys ignored on read (and therefore dropped when a file is rewritten by an older build of the same schema version — mitigated by refusing newer versions), absent nullable fields decode to `null` and are not written (`explicitNulls=false`), defaults are written (`encodeDefaults`), parsing is strict, text is UTF-8.
- **Auxiliary files per document** (never part of backups): `<name>.tmp` and `<name>.bak.tmp` (transient, deleted if orphaned), `<name>.bak` (previous valid version), `<name>.corrupt-<yyyyMMdd'T'HHmmssSSS'Z'>[-n]` (quarantined corrupt copies; kept until the user/app decides, never auto-deleted).
- Backup `formatVersion` (outer header) and `innerFormatVersion` are independent of file schema versions.

### 2.3 M6 workout and exercise files (implemented 2026-12-11)
- `workout_log/{date}.json`: `DayWorkoutLog { entries }`. Each entry = `WorkoutEntry`: id, date, loggedAt, zoneId, bodyPart, exercise (`ExerciseRef`: exerciseId, name, category, equipment, compendium), sets, measuredDurationMin, sessionDurationMin, restSec, intensity, rpe, calories (`CalorieEstimate`), notes.
- `WorkoutSet` = index, reps, weight, weightUnit (KG or LB, kept as entered), durationMin, distanceKm, speedKmh, inclinePercent (cardio only).
- `CompendiumActivity` = code, description, met, assumesRestIncluded. It is stored as a snapshot in the exercise, the block and the calorie estimate (`activityCode`, `metTableVersion` = `compendium-2024-web`).
- `exercises.json`: `ExerciseLibrary { exercises }`. Each exercise = id, name, primaryBodyPart, secondaryBodyParts, category (WEIGHTED, BODYWEIGHT, ASSISTED, CARDIO), equipment, compendium (nullable), archived.
- Totals are not stored. `WorkoutTotals` (gross, net, duration, estimated-duration count) is calculated on load.
