# JH Music — Residual Security Gap Remediation Report

**Project:** PulseFlow Music (JH Music) (`com.aistudio.hidaramusic.vqmtxr`, `versionCode = 47`, `versionName = "2.1.1"`)  
**Scope:** Strictly limited to the four independently verified residual gaps from `FINAL-VERIFICATION-REPORT.md` (GAP 1 HIGH, GAP 2 MEDIUM, GAP 3 MEDIUM, GAP 4 MEDIUM).  
**Production Environment Impact:** None — no production Firebase rules were deployed, no production Firestore/Auth/Storage resources were modified, and no Git history rewrite or force-push was performed.

---

## Executive Summary

| Gap | Severity | Status | Verification Evidence |
|---|---|---|---|
| **GAP 1** — Update Manifest Enforcement | **HIGH** | **REMEDIATED (Code & CI Verified; External Signing Secret Pending)** | `UpdateManifestVerifierTest` (5/5 passed), `AppUpdateCheckerTest` (9/9 passed), CI SPKI validator dry-run passed, `:app:compileReleaseKotlin` passed |
| **GAP 2** — Firestore 1,000-Expression Limit | **MEDIUM** | **REMEDIATED & VERIFIED** | Firestore Emulator suite 25/25 passed with **`0` `1000 expressions` hits** (down from 14 hits) |
| **GAP 3** — Server-Side Backup Anti-Downgrade | **MEDIUM** | **REMEDIATED & VERIFIED** | Firestore Emulator Test 24 passed (all 5 positive/negative cases verified) |
| **GAP 4** — Fresh-Device Backup Metadata | **MEDIUM** | **REMEDIATED & VERIFIED** | `FreshDeviceBackupMetadataTest` (4/4 passed), Firestore Emulator Test 24 (`chat_archive_meta` rules) passed |

---

## 1. Original Issues

### GAP 1 — HIGH: Update Manifest Enforcement
In the previous release-gate audit (`FINAL-VERIFICATION-REPORT.md`), the in-app update pipeline had five residual security defects:
1. `evaluateCloudRelease()` and `fetchFromGitHubReleases()` in `AppUpdateChecker.kt` bypassed `UpdateManifestVerifier`, allowing unsigned cloud broadcasts or unsigned GitHub Releases to win in `pickHighestUpdate()`.
2. `AppUpdateChecker.kt` silently fell back to `OFFICIAL_UPDATE_URL` when a manifest contained an untrusted download URL instead of rejecting the tampered candidate.
3. `fetchFromGitHubReleases()` did not bound the HTTP response body size or enforce manual redirect host allowlisting.
4. `update/version.json` lacked `sha256` and `signature` fields.
5. Production builds and the CI release workflow (`.github/workflows/build-apk.yml`) did not fail closed when `UPDATE_MANIFEST_PUBLIC_KEY` was missing or malformed.

### GAP 2 — MEDIUM: Firestore 1,000-Expression Limit
During the previous Firestore Emulator verification run, `chat_rooms` and `jam_sessions` update rules triggered Firestore's 1,000-expression per-request evaluation ceiling (`Maximum of 1000 expressions to evaluate has been reached`) 14 times across negative-path security tests, risking unexpected denials or brittle evaluation on valid room/jam updates.

### GAP 3 — MEDIUM: Server-Side Backup Anti-Downgrade
Encrypted chat backup anti-downgrade protection (`encrypted: true` cannot be overwritten by `encrypted: false`) was previously enforced only client-side in `GoogleDriveChatBackupManager.kt`. A modified or compromised client could directly update `/users/{uid}/backups/chat_archive` in Firestore to downgrade an encrypted archive to plaintext.

### GAP 4 — MEDIUM: Fresh-Device Backup Metadata
On a fresh device or reinstall (empty local DataStore), `GoogleDriveChatBackupManager.inspectRemoteBackup()` relied on local DataStore counts for photos/GIFs and voice messages and read the full `chat_archive` document (including `payloadBase64`) just to render the "Restore Available" dialog, while also omitting backup schema/format version display.

---

## 2. Root Causes

- **GAP 1:** Update signature verification was only wired into `fetchFromVersionJson()` with a permissive empty-key fallback, while `evaluateCloudRelease()` and `fetchFromGitHubReleases()` returned `AppUpdateInfo` directly without invoking `UpdateManifestVerifier`. HTTP requests also relied on OkHttp's default automatic redirect following and unbounded `body?.string()`.
- **GAP 2:** `isChatRoomActionAllowed(ex, inc)` and `isJamActionAllowed(ex, inc)` in `firestore.rules` evaluated six sequential `||` branches on every update and recomputed `diff(...).affectedKeys()` repeatedly (including three `next.diff(prev)` calls inside `isInviteOnlyMemberNamesChange`). On negative-path checks where all branches evaluated false, cumulative CEL expression evaluation exceeded 1,000 expressions.
- **GAP 3:** The `/users/{userId}/backups/{backupId}` `allow update` rule checked document schema validity (`isValidBackupRecord`), but did not compare `resource.data.encrypted` against `request.resource.data.encrypted`.
- **GAP 4:** Chat backup metadata was not stored in a dedicated lightweight cloud document separate from `payloadBase64`, so `inspectRemoteBackup()` had to fetch `chat_archive` and fall back to local DataStore (`chat_backup_prefs`) for media counts.

---

## 3. Files Modified

### Production Application Code
- `app/src/main/java/com/example/security/SafeUrlValidator.kt`
- `app/src/main/java/com/example/data/update/UpdateManifestVerifier.kt`
- `app/src/main/java/com/example/data/cloud/CloudModels.kt`
- `app/src/main/java/com/example/data/update/AppUpdateChecker.kt`
- `app/src/main/java/com/example/chat/archive/GoogleDriveBackupCrypto.kt`
- `app/src/main/java/com/example/chat/archive/GoogleDriveChatBackupManager.kt`
- `app/src/main/java/com/example/ui/screens/chat/ChatRestoreAvailableDialog.kt`

### Configuration, Manifest & Security Rules
- `update/version.json`
- `.github/workflows/build-apk.yml`
- `firestore.rules` (local file only — **NOT deployed to production**)

### Tests Added / Expanded
- `app/src/test/java/com/example/security/UpdateManifestVerifierTest.kt` (new)
- `app/src/test/java/com/example/data/update/AppUpdateCheckerTest.kt` (expanded)
- `app/src/test/java/com/example/security/FreshDeviceBackupMetadataTest.kt` (new)
- `firestore.test.js` (expanded with Tests 24 & 25)

---

## 4. Exact Code Changes

### GAP 1 — Update Manifest Enforcement
1. **`SafeUrlValidator.kt` (lines 269–361):**
   - Added `readBoundedUtf8OrThrow(stream, maxBytes)` which streams up to `maxBytes` and throws `IOException` if the body exceeds the cap (preventing silent truncation or OOM on oversized GitHub API responses).
   - Added `fetchAllowlistedUpdateFeed(client, initialUrl, maxBodyBytes, maxRedirects = 5)` using `client.newBuilder().followRedirects(false).followSslRedirects(false).build()`, validating every hop against `isTrustedUpdateFeedUrl(...)` + public DNS resolution, rejecting oversized `Content-Length`, and bounding streamed response bodies.
2. **`UpdateManifestVerifier.kt` (lines 20–129):**
   - Restricted verification strictly to Ed25519 (`64`-byte signature, `"Ed25519"` / `"EdDSA"` `Signature` & `KeyFactory`).
   - Verified canonical payload `"$versionCode\n$versionName\n$downloadUrl\n$sha256"`.
   - Added `isValidSha256()`, `computeSha256Hex()`, and constant-time `verifyApkSha256()` (`MessageDigest.isEqual`).
   - Enforced fail-closed behavior via `allowUnsignedInDev: Boolean = false`: if `configuredPublicKeyBase64` is blank and `!allowUnsignedInDev`, returns `false`; if `configuredPublicKeyBase64` is configured, unconditionally requires valid 64-hex `sha256` and valid Ed25519 signature (never bypassed even in debug builds).
3. **`CloudModels.kt`:**
   - Added `val sha256: String = ""` and `val signature: String = ""` to `CloudAppRelease`.
4. **`AppUpdateChecker.kt` (lines 47–455):**
   - Added `val sha256: String = ""` to `AppUpdateInfo` and an internal constructor for isolated testing while keeping `@Inject constructor(okHttpClient: OkHttpClient)` intact.
   - Implemented `isUnsignedDevModeAllowed()` (line 80): returns `true` **only** when `isDebugBuildProvider() && configuredPublicKeyProvider().isBlank() && allowUnsignedDevUpdatesForTest`; production builds (`!isDebugBuildProvider()`) **always** fail closed.
   - Updated `evaluateCloudRelease()` (line 90), `fetchFromVersionJson()` (line 312), `fetchFromGitHubReleases()` (line 396), and `pickHighestUpdate()` (line 158) so every candidate must pass strict download URL allowlisting (`isTrustedUpdateUrl`), 64-hex SHA-256 validation, and `UpdateManifestVerifier.verifyManifest(...)`.
   - Removed the silent fallback to `OFFICIAL_UPDATE_URL` for untrusted download URLs — untrusted URLs are now rejected outright.
   - Bounded `fetchFromGitHubReleases()` via `SafeUrlValidator.fetchAllowlistedUpdateFeed(..., maxBodyBytes = 256 * 1024)` and rejected unsigned GitHub Releases whenever signature enforcement is active.
   - Short-circuited `checkForUpdate()` to fail closed when signature enforcement is active and `UPDATE_MANIFEST_PUBLIC_KEY` is blank.
5. **`update/version.json`:**
   - Added `"sha256": ""` and `"signature": ""` schema fields (left blank until populated by the offline release-signing pipeline; no private key or synthetic hash embedded).
6. **`.github/workflows/build-apk.yml` (lines 57–156):**
   - Added `UPDATE_MANIFEST_PUBLIC_KEY` to `required_secrets` so release builds fail closed if missing.
   - Added Python SPKI validation asserting valid Base64/PEM decoding and the exact 44-byte X.509 Ed25519 SPKI DER header (`302a300506032b6570032100`).
   - Passed `UPDATE_MANIFEST_PUBLIC_KEY` into the Gradle `assembleRelease` environment.

### GAP 2 — Firestore 1,000-Expression Limit
- **`firestore.rules` (lines 221–355, 852, 1145):**
  - Refactored `isChatRoomActionAllowed(ex, inc)` and `isJamActionAllowed(ex, inc)` to compute `let changed = inc.diff(ex).affectedKeys();` once and route through mutually exclusive ternary role/field dispatchers (`isChatRoomLastMessageUpdate`, `isChatRoomAdminUpdate`, `isChatRoomPublicSelfJoin`, `isChatRoomMemberInfoEdit`, `isChatRoomMemberSelfLeaveOrSync`, `isChatRoomMemberInvite`, `isMapDiffInviteOnly`, `isJamHostUpdate`, `isJamSelfJoin`, `isJamGuestLeave`, `isJamGuestQueueEdit`, `isJamGuestReaction`, `isJamGuestPlaybackControl`, `isJamGuestUpdate`).
  - Eliminated redundant `diff()` recomputation in `isMapDiffInviteOnly` without removing or weakening any role, membership, ban, immutability, or field-allowlist check.

### GAP 3 — Server-Side Backup Anti-Downgrade
- **`firestore.rules` (lines 675–717):**
  - Enforced server-side anti-downgrade on `/users/{userId}/backups/{backupId}` `allow update`:
    `(!('encrypted' in existing()) || existing().encrypted != true || incoming().encrypted == true)`
  - Preserved strict owner-only access (`isOwner(userId) && isValidId(userId)`), immutable `uid` / `backupType`, and allowlisted backup document IDs (`['music_history', 'chat_archive', 'chat_archive_meta']`).
  - Added optional `sha256` and `signature` fields to `isValidAppReleaseConfig` for `/app_config/latest_release`.

### GAP 4 — Fresh-Device Backup Metadata
1. **`firestore.rules` (lines 87–115, 675–717):**
   - Added `isValidChatBackupMetadata(data)` validating lightweight owner-only `/users/{uid}/backups/chat_archive_meta` documents (`backupType == 'chat_archive_meta'`, `schemaVersion`, `backupFormatVersion` in `['JHE2', 'JHE1', 'JHB1']`, `sizeBytes`, `itemCount`, `photoGifCount`, `voiceCount`, `encrypted`, `integrityVerified`, `createdAt`, `updatedAt`, and forbidding `payloadBase64`).
2. **`GoogleDriveBackupCrypto.kt` (lines 113–123):**
   - Added `detectBackupFormatVersion(bytes: ByteArray): String` returning `"JHE2"`, `"JHE1"`, `"JHB1"`, or `""`.
3. **`GoogleDriveChatBackupManager.kt` (lines 176–675):**
   - Added `backupFormatVersion: String = ""` and `hasMediaCountsMetadata: Boolean = true` to `RemoteDriveBackupInfo`.
   - Added internal `RemoteChatBackupStore` interface with production `FirestoreRemoteChatBackupStore` implementation (preserving the public `GoogleDriveChatBackupManager(appContext: Context)` constructor and `R.string.firestore_database_id` database resolution).
   - Updated `inspectRemoteBackup()` (line 318) to fetch **only** `/users/{uid}/backups/chat_archive_meta` first — zero download of `payloadBase64` and zero reliance on local DataStore. If `chat_archive_meta` does not exist yet (older pre-migration backups), falls back cleanly to legacy `chat_archive` inspection with `hasMediaCountsMetadata = false` when media count fields are absent.
   - Updated `uploadBackup()` (line 448) to write both `chat_archive` and `chat_archive_meta` (recording `photoGifCount`, `voiceCount`, `backupFormatVersion`, `schemaVersion`, `sizeBytes`, `encrypted`, `integrityVerified`) and enforced anti-downgrade against both documents.
   - Updated `deleteRemoteBackup()` (line 659) to remove both `chat_archive` and `chat_archive_meta`.
4. **`ChatRestoreAvailableDialog.kt`:**
   - Added a `Backup Version` metadata row (`v${backupInfo.schemaVersion} • ${backupInfo.backupFormatVersion}`) and graceful handling when legacy backups omit media count metadata.

---

## 5. Tests Added

1. **`app/src/test/java/com/example/security/UpdateManifestVerifierTest.kt` (5 tests):**
   - Valid Ed25519 signature over canonical `versionCode\nversionName\ndownloadUrl\nsha256` payload.
   - Missing signature, invalid/corrupted signature, and wrong-key signature rejected.
   - Missing public key fails closed in production; isolated dev opt-in works only when explicitly allowed and no key is configured.
   - Modified `versionCode`, modified `downloadUrl`, missing/malformed/incorrect `sha256`, and `verifyApkSha256` constant-time verification.
   - Untrusted download host rejected even with a valid signature; SHA-256 tamper rejected.
2. **`app/src/test/java/com/example/data/update/AppUpdateCheckerTest.kt` (9 Robolectric tests):**
   - Highest signed candidate selection and SemVer precedence.
   - Filtering invalid signature, untrusted URL, and missing SHA-256 candidates.
   - Production missing-key fail-closed even if dev test flag is set.
   - `evaluateCloudRelease()` signed acceptance vs unsigned/tampered rejection.
   - `fetchFromGitHubReleases()` unsigned release rejection and oversized (`> 256 KiB`) GitHub API response throwing `IOException`.
   - `fetchFromVersionJson()` signed acceptance, untrusted redirect host rejection, and tampered `versionCode` rejection.
   - Isolated debug-only unsigned mode vs debug build with configured public key (key always enforced when present).
3. **`app/src/test/java/com/example/security/FreshDeviceBackupMetadataTest.kt` (4 Robolectric tests):**
   - Fresh device with empty local DataStore inspects `chat_archive_meta` only (`archiveFetchCount == 0`) and populates message, photo/GIF, voice, size, timestamp, encryption, and `JHE2` format version.
   - Stale local DataStore counts are ignored in favor of authoritative cloud metadata.
   - Legacy `JHE1` backup lacking `chat_archive_meta` and media count fields falls back gracefully without crashing.
   - Cross-UID isolation and encrypted-to-plaintext anti-downgrade enforcement.
4. **`firestore.test.js` (Tests 24 & 25 added; 25 tests total):**
   - **Test 24:** Encrypted→encrypted update allowed; encrypted→plaintext downgrade rejected (for both `chat_archive` and `chat_archive_meta`); plaintext→encrypted upgrade allowed; cross-user read/update/delete rejected; unauthorized create/delete rejected; `chat_archive_meta` payload-free schema validated.
   - **Test 25:** `chat_rooms` and `jam_sessions` positive and negative update regression suite verifying authorization integrity with zero 1,000-expression ceiling hits.

---

## 6. Test Commands and Actual Results

### 6.1 Firestore Emulator Security Rules Test Suite
Command executed:
```bash
firebase emulators:exec --only firestore --project jh-music-sec-test "node --test firestore.test.js"
```
Actual result:
- **25 / 25 tests PASSED**, `0` failed, `0` skipped (`duration_ms: 19265.95`)
- **Expression limit grep (`1000 expressions`) on emulator log:** **`0` hits** (down from 14 hits prior to remediation)

### 6.2 Android Unit / Robolectric Tests & Release Kotlin Compilation
Command executed:
```bash
./gradlew :app:testDebugUnitTest :app:compileReleaseKotlin --no-daemon
```
Actual result: **`BUILD SUCCESSFUL in 49s`** — **55 / 55 tests PASSED**, `0` failures, `0` errors, `0` skipped:
- `com.example.ExampleRobolectricTest`: 1 passed
- `com.example.ExampleUnitTest`: 1 passed
- `com.example.ai.FirebaseAiErrorMapperTest`: 6 passed
- `com.example.data.update.AppUpdateCheckerTest`: 9 passed
- `com.example.player.Media3QueueAutoplayTest`: 2 passed
- `com.example.player.SongDeduplicatorTest`: 4 passed
- `com.example.security.AppCheckInitTest`: 4 passed
- `com.example.security.BackupCryptoAndDowngradeTest`: 5 passed
- `com.example.security.ChatLockSecurityTest`: 3 passed
- `com.example.security.CrashLogAndStorageSecurityTest`: 3 passed
- `com.example.security.FreshDeviceBackupMetadataTest`: 4 passed
- `com.example.security.Pbkdf2Sha256Test`: 2 passed
- `com.example.security.SafeUrlValidatorTest`: 6 passed
- `com.example.security.UpdateManifestVerifierTest`: 5 passed

### 6.3 Full Applet Build Verification
Tool executed: `compile_applet`  
Actual result: **`Build succeeded - the applet is compiled`**

### 6.4 CI `UPDATE_MANIFEST_PUBLIC_KEY` Validator Dry-Run
Actual result:
- `case=empty` -> `ok=False, reason=empty` (fails closed)
- `case=invalid_b64` -> `ok=False, reason=invalid_base64` (fails closed)
- `case=wrong_alg` -> `ok=False, reason=invalid_spki_len_44` (fails closed)
- `case=valid_spki` -> `ok=True, reason=valid_ed25519_spki` (passes)

### 6.5 Secret / Private Key Leak Scan
Scanned all 14 modified/added source, workflow, manifest, rules, and test files for private key headers (`BEGIN ... PRIVATE KEY`) and hardcoded API keys (`AIza...`):
- Actual result: **`SECRET_SCAN_HITS=0`**

---

## 7. Any Remaining Limitations

1. **External Ed25519 Key Provisioning & Release Manifest Signing (Operator Action Required):**
   - `update/version.json` now carries the `"sha256"` and `"signature"` fields as empty strings so no fake hash or private key is committed.
   - Before shipping a public release, the maintainer must:
     1. Generate an offline Ed25519 keypair outside the repository (keeping the private key offline / in a secure release-signing vault).
     2. Add the Base64/PEM X.509 SPKI Ed25519 public key to GitHub Actions Secrets as `UPDATE_MANIFEST_PUBLIC_KEY`.
     3. Populate `update/version.json` (and any Firestore `/app_config/latest_release` broadcasts) with the real release APK SHA-256 hex digest and the Ed25519 signature over `"$versionCode\n$versionName\n$downloadUrl\n$sha256"`.
2. **Legacy Pre-Migration Backups:**
   - Existing users whose latest backup was uploaded before this change will not yet have a `chat_archive_meta` document. On first inspection, `inspectRemoteBackup()` gracefully falls back to reading `chat_archive` once and displays `hasMediaCountsMetadata = false` until the user performs a subsequent backup (which populates `chat_archive_meta`).
3. **Production Firestore Rules Deployment (Operator Action Required):**
   - The hardened `firestore.rules` (GAP 2 expression-budget optimization, GAP 3 server-side anti-downgrade, GAP 4 `chat_archive_meta` schema) has been verified locally in the Firestore Emulator only and has **not** been deployed to production per instructions.
4. **Physical Device / Live Release APK QA:**
   - No physical Android device or ADB emulator is available in this container; end-to-end verification of signed release APK installation, Google Sign-In/App Check Play Integrity enforcement, and fresh-device restore UI must still be confirmed on a physical test device before broad rollout.

---

## 8. Confirmation: Production Firebase Resources Untouched

- Confirmed: **No** `firebase deploy` or `deploy_firebase` command was executed.
- Confirmed: **No** production Firestore rules, documents, collections, Firebase Auth users, App Check settings, or Cloud Storage buckets were modified. All rules verification ran strictly against the local ephemeral Firebase Firestore Emulator (`project: jh-music-sec-test`).

---

## 9. Confirmation: No Secrets or Private Keys Exposed

- Confirmed: **Zero** Ed25519 private keys, signing keystores, keystore passwords, Firebase/Gemini API keys, OAuth client secrets, or user credentials were embedded, logged, or committed in any file (`SECRET_SCAN_HITS=0`).
- Confirmed: No Git history was rewritten and no force-push was executed.

---

## 10. Updated Public Release Readiness Verdict

- **Code & Local Rules Remediation Status:** **ALL 4 RESIDUAL GAPS REMEDIATED AND VERIFIED** (55/55 unit & Robolectric tests passing, 25/25 Firestore Emulator tests passing with 0 expression-limit errors, release Kotlin compilation and full applet build passing).
- **Public Production Release Verdict:** **CONDITIONAL GO (HOLD ONLY ON EXTERNAL OPERATOR CHECKLIST)**  
  No code-level blockers remain. Public production release should proceed once the operator completes the external deployment checklist:
  1. Configure `UPDATE_MANIFEST_PUBLIC_KEY` (and production keystore secrets) in GitHub Actions Secrets.
  2. Sign `update/version.json` with the offline Ed25519 private key and real APK SHA-256 after building the release APK.
  3. Deploy the verified `firestore.rules` to production Firebase during a controlled rollout window.
  4. Complete a smoke test of the signed release APK on a physical Android device (Play Integrity/App Check + fresh-device encrypted chat backup & restore).
