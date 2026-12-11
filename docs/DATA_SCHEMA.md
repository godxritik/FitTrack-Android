# FitTrack — Data Schema

Status: Draft v0.2 (backup format redesigned: whole-payload password encryption; favourites, onboarding state, goal fields added). All persistence is JSON under `filesDir/fittrack/`. Every file has `"schemaVersion": <int>`. Dates: `"2026-12-11"` (local date). Instants: ISO-8601 UTC. IDs: UUID strings. Nutrients per 100 g unless stated. Examples are illustrative.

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
  "schemaVersion": 1,
  "sex": "MALE|FEMALE|OTHER", "birthDate": "1990-04-02", "heightCm": 178.0,
  "activityLevel": "SEDENTARY|LIGHT|MODERATE|ACTIVE|VERY_ACTIVE",
  "goal": "LOSE|MAINTAIN|GAIN", "goalRateKgPerWeek": -0.5,
  "goalWeightKg": 72.0, "goalStartWeightKg": 78.0, "goalStartDate": "2026-12-11", "goalTargetDate": null,
  "unitSystem": "METRIC|IMPERIAL",
  "targets": {
    "calories": { "mode": "AUTO|MANUAL", "value": 2200 },
    "proteinG": { "mode": "AUTO|MANUAL", "value": 140 },
    "carbsG": {…}, "fatG": {…}, "fiberG": {…}
  },
  "remainingIncludesExercise": true,
  "workoutCalorieMode": "GROSS|NET"
}
```

### foods.json
```json
{
  "schemaVersion": 1,
  "foods": [{
    "id": "uuid", "name": "Basmati rice", "brand": null,
    "source": "MANUAL|AI|SEED|IMPORTED", "aiProvider": "openai", "createdAt": "…", "updatedAt": "…",
    "states": [
      { "state": "RAW",    "per100g": { "kcal": 350, "proteinG": 8.1, "carbsG": 77, "fatG": 0.6, "fiberG": 1.3, "sugarG": 0.2, "sodiumMg": 5, "satFatG": 0.2 },
        "densityGPerMl": null,
        "units": [ { "unit": "G", "gramsPerUnit": 1 }, { "unit": "CUP", "gramsPerUnit": 185, "verified": true } ] },
      { "state": "COOKED", "per100g": { … }, "densityGPerMl": null,
        "units": [ { "unit": "G", "gramsPerUnit": 1 }, { "unit": "CUP", "gramsPerUnit": 158, "verified": true } ] }
    ],
    "archived": false
  }]
}
```
Rules: ≥1 state; a unit appears only with a positive `gramsPerUnit`; `ML` unit allowed only if `densityGPerMl` set; `verified` = from authoritative source or confirmed by the user; kcal consistent with Atwater ±15 % (warning, not error, for manual).
Unit enum: `G, ML, OZ, PIECE, SLICE, CUP, TBSP, TSP, SERVING, CUSTOM(label)`.
States: `RAW, COOKED, DRY, BOILED, FRIED, GRILLED, BAKED, OTHER(label)`.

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
      "durationSource": "MEASURED|ESTIMATED", "grossKcal": 292.5, "netKcal": 250.0, "mode": "GROSS|NET", "kcal": 250.0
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
`{ "schemaVersion":1, "entries":[ {"date":"2026-12-11","weightKg":78.0} ] }`
Weight history for Progress analytics. Calorie/macro/workout trends and goal progress are **derived from the logs and profile** on demand (optionally cached in memory); no analytics data is persisted as authoritative.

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
