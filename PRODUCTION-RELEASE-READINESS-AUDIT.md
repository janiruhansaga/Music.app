# JH Music — Production Release Readiness Audit

**Audit Type:** Strictly Read-Only Production Release Gate Audit  
**Application:** PulseFlow Music / JH Music (`com.aistudio.hidaramusic.vqmtxr`, `versionCode = 47`, `versionName = "2.1.1"`)  
**Scope:** Independent verification of Ed25519 update signing, CI/CD release signing, Firebase production deployment readiness, physical-device QA requirements, and release-gate checklist.  
**Read-Only Attestation:** Zero modifications were made to application source code, `firestore.rules`, Git history, GitHub Secrets, Firebase production resources, or release artifacts. Zero private keys, passwords, API keys, or signing credentials were accessed, printed, or exposed.

---

## 1. Current Release Verdict

### **Verdict: `NO-GO / HOLD RELEASE`**

**Rationale:**  
Although all four residual code-level security gaps have been verified in source code and automated test suites (55/55 Android unit/Robolectric tests passing, 25/25 Firestore Emulator tests passing with `0` expression-limit errors, release Kotlin compilation and full build passing), **the application is NOT ready for public production release today** due to concrete, uncompleted external blockers and operational risks:

1. **`update/version.json` is currently unsigned (`"sha256": ""`, `"signature": ""`).** A production APK with `UPDATE_MANIFEST_PUBLIC_KEY` configured will reject this manifest.
2. **GitHub Actions release secrets and CI release build execution are `NOT VERIFIED`** in the live repository (`RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, `RELEASE_SIGNING_CERT_SHA256`, `UPDATE_MANIFEST_PUBLIC_KEY`).
3. **Production `firestore.rules` have NOT been deployed** to Firebase project `gen-lang-client-0592005039` / named database `ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad`.
4. **Firebase Console release certificate fingerprints (SHA-1/SHA-256) and App Check release attestation** (`recaptcha` vs `play_integrity`) have not been verified against the production-signed APK.
5. **Physical-device QA has NOT been executed**, including critical compatibility verification of Android's JCA `Ed25519` provider on Android 7–12 (`API 24–32`) devices and end-to-end encrypted chat backup/restore.
6. **Two CI/BuildConfig operational hazards were identified during this audit** that require careful operator handling during release execution:
   - **`UPDATE_MANIFEST_PUBLIC_KEY` MUST be single-line Base64** (not multi-line PEM) because `app/build.gradle.kts:32,43` injects it verbatim into a Java string literal in `BuildConfig`.
   - **CI auto-publish trigger loop:** `.github/workflows/build-apk.yml:4-6,183-200` builds and publishes a GitHub Release on every push to `main`/`master`, so committing a signed `update/version.json` directly to `main` after building the APK will trigger a second CI rebuild (changing the APK's SHA-256) unless skipped with `[skip ci]` or managed intentionally.

---

## 2. Verified Code-Level Controls

### 2.1 Ed25519 Update Manifest Signing & Verification
Inspected: `UpdateManifestVerifier.kt`, `AppUpdateChecker.kt`, `SafeUrlValidator.kt`, `AppUpdateDialog.kt`, `PlayerExtrasSheets.kt`, `SettingsScreen.kt`, `update/version.json`.

| Control | Audit Finding | Code Reference |
|---|---|---|
| **Public Key Format Expected by Android Verifier** | Base64-encoded 44-byte X.509 SPKI DER Ed25519 public key (12-byte ASN.1 prefix `302a300506032b6570032100` + 32-byte raw public key). `UpdateManifestVerifier.decodeBase64Flexible()` strips PEM headers and whitespace, decodes Base64, and loads `X509EncodedKeySpec` via `KeyFactory.getInstance("Ed25519")` / `"EdDSA"`. **IMPORTANT:** Because `app/build.gradle.kts:32,43` writes `UPDATE_MANIFEST_PUBLIC_KEY` directly into `BuildConfig.java` as `"$updateManifestPublicKey"`, **the secret value MUST be stored as single-line Base64 (no newline characters)** so `BuildConfig.java` compiles cleanly. | `UpdateManifestVerifier.kt:150-188`, `app/build.gradle.kts:32,43`, `SecureEndpointVault.kt:30-31` |
| **GitHub Actions Secret Name & Format Validation** | Secret name: `UPDATE_MANIFEST_PUBLIC_KEY`. CI validates Base64 decoding, exact 44-byte DER length, and exact Ed25519 SPKI prefix `302a300506032b6570032100` before starting Gradle, exiting with code `1` on failure. | `.github/workflows/build-apk.yml:57,67,80-96,156` |
| **Canonical Payload Construction** | Exact UTF-8 bytes of 4 LF-separated lines with **no trailing newline**: `<versionCode>\n<versionName.trim()>\n<downloadUrl.trim()>\n<sha256.trim().lowercase()>`. | `UpdateManifestVerifier.kt:58-74` |
| **Signature Format & Enforcement** | Base64-encoded raw 64-byte Ed25519 signature verified via `Signature.getInstance("Ed25519")`. Production builds (`!BuildConfig.DEBUG`) unconditionally fail closed (`isUnsignedDevModeAllowed()` always returns `false`). Whenever `UPDATE_MANIFEST_PUBLIC_KEY` is non-blank (even in debug builds), every source (`evaluateCloudRelease()`, `fetchFromVersionJson()`, `fetchFromGitHubReleases()`, `pickHighestUpdate()`) rejects missing, empty, or invalid signatures. | `UpdateManifestVerifier.kt:113-175`, `AppUpdateChecker.kt:80-178,186-190,337-350,422-438` |
| **Feed Allowlisting, Redirects & Size Caps** | `SafeUrlValidator.fetchAllowlistedUpdateFeed()` disables automatic redirects (`followRedirects(false)`, `followSslRedirects(false)`), validates every redirect hop (max 5) against `ALLOWED_UPDATE_FEED_HOSTS` + public DNS, enforces `Content-Length` and streaming byte caps (`128 KiB` for `version.json`, `256 KiB` for GitHub API) via `readBoundedUtf8OrThrow()`. Untrusted download URLs are rejected without falling back. | `SafeUrlValidator.kt:44-57,94-118,269-355`, `AppUpdateChecker.kt:312-357,396-449,479-480` |
| **`update/version.json` Required Fields** | Required schema: `latestVersionCode` (Int > 0), `latestVersionName` (non-empty String), `releaseNotes` (String), `downloadUrl` (allowlisted HTTPS URL, e.g. `https://janiruhansaga.com`), `sha256` (64-hex lowercase SHA-256), `signature` (Base64 64-byte Ed25519 signature). **Current state on disk:** `sha256` and `signature` are empty `""` (**BLOCKED** until populated after release APK build). | `update/version.json:1-8` |
| **APK SHA-256 Verification Flow** | **Manifest-level SHA-256 validation is enforced:** 64-hex format is validated and cryptographically signed into the Ed25519 canonical payload. **Runtime APK download clarification:** `UpdateManifestVerifier.verifyApkSha256(apkBytes, expectedSha256)` (`UpdateManifestVerifier.kt:48-56`) is implemented and unit-tested, **but the app does not download or sideload APKs in-app** (`REQUEST_INSTALL_PACKAGES` is intentionally omitted for Play Policy compliance). Instead, `AppUpdateDialog.kt:472` and `SettingsScreen.kt:1649` open the verified `https://janiruhansaga.com` URL in the system browser via `openUrlInBrowser()`. Therefore, end-user APK integrity during installation relies on HTTPS transport from `janiruhansaga.com` + Android OS package signing key matching on upgrades (plus optional user/operator checksum verification if published). | `UpdateManifestVerifier.kt:37-56`, `AppUpdateDialog.kt:84-93,470-475`, `SettingsScreen.kt:1649`, `PlayerExtrasSheets.kt:101-115` |
| **Key Rotation Considerations** | **Single-key pin only:** `UpdateManifestVerifier` verifies against a single `BuildConfig.UPDATE_MANIFEST_PUBLIC_KEY` with no key-ID (`kid`) or multi-key fallback list. Rotating to a new Ed25519 key without a bridge release (or adding multi-key support) will cause older installed APKs pinned to Key V1 to reject manifests signed with Key V2. The Ed25519 private key must be stored offline in encrypted backup storage with strict custody. | `UpdateManifestVerifier.kt:82,110-147` |
| **Android API 24–32 Compatibility Risk (CRITICAL AUDIT FINDING)** | `minSdk = 24` (`app/build.gradle.kts:18`), while JCA `"Ed25519"` / `"EdDSA"` in standard Android Conscrypt was introduced in **Android 13 (API 33)**. On stock Android 7–12 (`API 24–32`) devices lacking an updated Conscrypt provider for Ed25519, `KeyFactory.getInstance("Ed25519")` / `"EdDSA"` will throw `NoSuchAlgorithmException`, which `verifyEd25519SignatureBytes()` catches and returns `false`. This **fails closed** (secure — never accepts unverified updates), but **will prevent in-app update notifications from succeeding on affected API 24–32 devices**. Must be tested on an Android <= 12 physical device during QA (or mitigated in a follow-up by bundling pure-Kotlin/Tink Ed25519 verification if API 24–32 in-app update prompts are required). | `app/build.gradle.kts:18`, `UpdateManifestVerifier.kt:159-174` |

#### Verified Offline Signing Procedure (Reference Only — Do Not Run Private Key Ops in CI/Repo)
1. **Key generation (one-time, offline trusted machine):**
   - Generate an Ed25519 private key (`openssl genpkey -algorithm ED25519 -out jh_update_private.pem` — keep offline, never commit).
   - Export X.509 SPKI public key as **single-line Base64** (required for `BuildConfig.java`):
     `openssl pkey -in jh_update_private.pem -pubout -outform DER | base64 | tr -d '\n'`
   - Confirm decoded length is exactly 44 bytes starting with `302a300506032b6570032100`.
2. **Per-release manifest signing (after downloading the CI-built release APK):**
   - Compute lowercase 64-hex APK SHA-256: `sha256sum JH-Music-v2.1.1.apk`
   - Construct exact canonical UTF-8 payload with LF endings and **no trailing newline**:
     `printf '%s\n%s\n%s\n%s' "47" "2.1.1" "https://janiruhansaga.com" "<64_hex_lowercase_sha256>" > payload.bin`
   - Sign offline with Ed25519:
     `openssl pkeyutl -sign -inkey jh_update_private.pem -rawin -in payload.bin | base64 | tr -d '\n'`
   - Verify offline against the SPKI public key before updating `update/version.json` (and any Firestore `/app_config/latest_release` document).

### 2.2 Runtime Signing Integrity & App Check Separation
- **Release signing cert runtime pin:** `SecurityIntegrityManager.kt:67-75, 206-214` compares the installed APK's signing certificate SHA-256 against `BuildConfig.RELEASE_SIGNING_CERT_SHA256`; mismatch sets `isTampered = true` and `shouldBlockInRelease = true`.
- **Debug App Check provider stripped from release:** `app/src/release/java/com/example/security/AppCheckProviderInstaller.kt` contains zero references to `DebugAppCheckProviderFactory` and installs either `RecaptchaAppCheckProviderFactory` or `PlayIntegrityAppCheckProviderFactory` based on `BuildConfig.APPCHECK_RELEASE_PROVIDER` (defaulting to `recaptcha` when `R.string.recaptcha_site_key` is present).

### 2.3 Encrypted Backup & Fresh-Device Metadata Controls
- **Client-side cryptography & legacy support:** `JHE2` (AES-256-GCM + PBKDF2-HMAC-SHA256 + `ownerUid` AAD) with read compatibility preserved for `JHE1`/`JHB1`.
- **Server-side anti-downgrade:** `firestore.rules:702` enforces `(!('encrypted' in existing()) || existing().encrypted != true || incoming().encrypted == true)` on `/users/{userId}/backups/{backupId}`.
- **Fresh-device cloud metadata:** `GoogleDriveChatBackupManager.inspectRemoteBackup()` reads lightweight `/users/{uid}/backups/chat_archive_meta` without downloading `payloadBase64` or relying on local DataStore; `ChatRestoreAvailableDialog.kt:158-180` displays backup date, size, encryption mode, backup version (`schemaVersion • backupFormatVersion`), and message/media counts.

---

## 3. Outstanding External Configuration

All items below live outside this workspace and **cannot be verified by source inspection alone**:

| External System | Required Configuration | Current Audit Status |
|---|---|---|
| **GitHub Actions Secrets** | `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, `RELEASE_SIGNING_CERT_SHA256`, `UPDATE_MANIFEST_PUBLIC_KEY` (single-line Base64 SPKI), and `GOOGLE_SERVICES_JSON` (if not committed in remote repo) | `NOT VERIFIED` |
| **GitHub Actions Repository Variables** | `APPCHECK_RELEASE_PROVIDER` (`recaptcha` default or `play_integrity`) aligned with Firebase Console App Check provider | `NOT VERIFIED` |
| **Offline Ed25519 Signing Key & Manifest** | Offline Ed25519 keypair generated; `update/version.json` updated with real release APK `sha256` and valid Ed25519 `signature` (and mirrored to `https://janiruhansaga.com/version.json` if hosted there) | `BLOCKED` (`sha256` & `signature` are currently `""`) |
| **Firebase Console — Project `gen-lang-client-0592005039`** | Production release keystore's **SHA-1 and SHA-256** registered on Android app `com.aistudio.hidaramusic.vqmtxr` (required for Google Sign-In Credential Manager & Play Integrity). Note: `app/google-services.json` currently lists 3 Android client entries (`com.aistudio.apeecon.xkmqvr`, `com.aistudio.hidaramusic.vqmtxr`, `com.aistudio.jhmusic.xkrtvm`) — confirm the production keystore hash is specifically bound to `com.aistudio.hidaramusic.vqmtxr`. | `NOT VERIFIED` |
| **Firebase Console — App Check** | Confirm `com.aistudio.hidaramusic.vqmtxr` is registered and active for the chosen release provider (`reCAPTCHA Enterprise` matching `recaptcha_site_key` OR `Play Integrity` with production SHA-256) so Firebase AI Logic (Auto Lyrics) does not fail attestation. | `NOT VERIFIED` |
| **Firebase Console — Firestore Rules Deployment** | Deploy verified `firestore.rules` to project `gen-lang-client-0592005039`, named database `ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad`. | `BLOCKED` (not yet deployed) |
| **Official Download Website (`https://janiruhansaga.com`)** | Host the CI-signed `JH-Music-v2.1.1.apk` (and its SHA-256 checksum) over HTTPS so `AppUpdateDialog` links resolve to the exact signed APK. | `NOT VERIFIED` |

---

## 4. Firebase Deployment Readiness

### 4.1 Expected Production Project & Database
- **Firebase Project ID:** `gen-lang-client-0592005039` (`app/google-services.json` `project_info.project_id`)
- **Firebase Project Number:** `345319511153` (`app/google-services.json` `project_info.project_number`)
- **Android Application ID:** `com.aistudio.hidaramusic.vqmtxr` (`app/build.gradle.kts:17`)
- **Named Firestore Database ID:** `ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad` (`app/src/main/res/values/firebase_applet_config.xml:3`, `firebase.json:4`)
- **Rules Source File:** `firestore.rules` (1,152 lines, `rules_version = '2'`)
- **Note on `firebase-applet-config.json`:** The root `firebase-applet-config.json` is currently `{}` (empty). Deployment via Firebase CLI must rely on `firebase.json` (which explicitly binds `"database": "ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad"` to `"rules": "firestore.rules"`) and explicit `--project gen-lang-client-0592005039`.

### 4.2 Production Rules Readiness Assessment
- **Authorization Integrity:** **READY.** Default-deny catch-all (`match /{document=**}`), strict `isOwner(userId)` isolation on `/users/{userId}/**`, verified email check on `isDeveloperUser()` (`email_verified == true`), live membership checks (`isLiveRoomMember`) on chat messages, server-side backup anti-downgrade (`firestore.rules:702`), and payload-free `chat_archive_meta` validation (`firestore.rules:87-100, 689-693, 710-713`).
- **Expression Budget Safety:** **READY.** Refactored `isChatRoomActionAllowed` (`firestore.rules:194-223`) and `isJamActionAllowed` (`firestore.rules:225-355`) produced **`0` hits** for `1000 expressions` across all 25 emulator tests (down from 14 hits prior to remediation).
- **Backward Compatibility:** **READY.** Existing `chat_archive` documents without `photoGifCount`, `voiceCount`, or `backupFormatVersion` remain valid because those fields are optional in `isValidUserCloudBackup` (`firestore.rules:72, 80-81`).

### 4.3 Required Indexes & Configuration Dependencies
- **Composite Indexes:** **NONE REQUIRED (`NOT APPLICABLE`).** All Firestore queries across `app/src/main/java` (`GroupJamRepository`, `CloudLibraryRepository`, `ChatRepository`, `ChatNotificationMonitor`) use single-field `whereEqualTo` or `whereArrayContains` predicates with zero `orderBy()` clauses, covered by Firestore's automatic single-field indexes. No `firestore.indexes.json` is needed.
- **Configuration Dependencies:**
  - Every repository (`ChatRepository`, `CloudLibraryRepository`, `CloudLyricsRepository`, `GoogleDriveChatBackupManager`, `GoogleDriveMusicBackupManager`, `ChatNotificationMonitor`, `JHMusicRootScreen`) uses `R.string.firestore_database_id` (`ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad`). Deploying rules to `(default)` instead of this named database would leave production unprotected — **must verify the named database target during deployment**.
  - Developer email hardcoded in `firestore.rules:119` (`janiruhansaga2025@gmail.com`) requires Google Sign-In with `email_verified == true`.

### 4.4 Emulator Test Coverage of Modified Authorization Paths
- **25 / 25 tests passing in `firestore.test.js` (`0` failures, `0` skips, `0` expression-limit hits):**
  - **Test 24** covers `/users/{userId}/backups/{backupId}` anti-downgrade (encrypted→encrypted allowed, encrypted→plaintext rejected on both `chat_archive` and `chat_archive_meta`, plaintext→encrypted allowed, cross-user read/write/delete rejected, unauthorized create/delete rejected, `chat_archive_meta` schema/isolation).
  - **Test 25** covers refactored `chat_rooms` and `jam_sessions` positive and negative update paths without hitting the 1,000-expression limit.
  - **Tests 1–23** cover all remaining collections (`users`, `favorites`, `playlists`, `chat_users`, `friend_requests`, `friendships`, `chat_rooms`, `messages`, `shared_lyrics`, `public_playlists`, `listening_presence`, `app_presence`, `app_config`, `backups`, `devices`, `jam_sessions`).
  - **Minor coverage gap noted:** Test 15 validates `/app_config/latest_release` without the newly added optional `sha256` and `signature` fields; if Firestore cloud release broadcasts are used in production, verify a developer write including `sha256` and `signature` succeeds after deployment.

---

## 5. CI/CD Signing Readiness

Inspected: `.github/workflows/build-apk.yml`, `app/build.gradle.kts`, `SecurityIntegrityManager.kt`.

| Check | Status | Audit Evidence & Findings |
|---|---|---|
| **Required GitHub Actions Secrets Defined in Workflow** | `VERIFIED` (in YAML) / `NOT VERIFIED` (in GitHub repo settings) | Workflow requires `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, `RELEASE_SIGNING_CERT_SHA256`, `UPDATE_MANIFEST_PUBLIC_KEY` (plus `GOOGLE_SERVICES_JSON` or `GOOGLE_SERVICES_JSON_BASE64` if `app/google-services.json` is untracked). |
| **Release Keystore Configuration** | `VERIFIED` | `app/build.gradle.kts:51-77` binds `buildTypes.release` to `signingConfigs.release` (`keyAlias = "upload"`, `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) with `isMinifyEnabled = true`, `isShrinkResources = true`, `isDebuggable = false`. Keystore is written with `0o600` permissions in `RUNNER_TEMP` and deleted in an `if: always()` step (`build-apk.yml:107, 160-162`). |
| **Pre-Build Certificate SHA-256 Verification** | `VERIFIED` | `build-apk.yml:112-137` runs `keytool -list -v -alias upload` and fails closed if the extracted SHA-256 differs from `RELEASE_SIGNING_CERT_SHA256`. |
| **Workflow Fail-Closed Enforcement** | `VERIFIED` (in YAML) | Workflow aborts (`sys.exit(1)`) on any missing secret, invalid Base64, non-44-byte / non-Ed25519 SPKI public key, wrong keystore alias/password, SHA-256 mismatch, or failing `:app:testDebugUnitTest`. |
| **Post-Build Independent APK Verification** | `PARTIAL / MANUAL REQUIRED` | Workflow uploads `JH-Music-v2.1.1.apk` as artifact `JH-Music-release-apk`, allowing independent local verification via `apksigner verify --verbose --print-certs JH-Music-v2.1.1.apk` and `sha256sum JH-Music-v2.1.1.apk`. **Advisory improvement for a future release:** add an explicit post-build `apksigner verify` + `sha256sum` step in CI before artifact upload. |
| **BuildConfig Multi-Line PEM Hazard** | `RISK IDENTIFIED` | `app/build.gradle.kts:32,43` injects `UPDATE_MANIFEST_PUBLIC_KEY` directly into a Java string literal. Operator **MUST** store `UPDATE_MANIFEST_PUBLIC_KEY` as a **single-line Base64 string** (no newlines) in GitHub Secrets. |
| **Push Trigger / SHA-256 Rebuild Hazard** | `RISK IDENTIFIED` | Because `build-apk.yml:4-5` triggers on every push to `main`/`master` and auto-publishes a GitHub Release (`lines 183-200`), pushing the signed `update/version.json` to `main` *after* the build will re-trigger CI and overwrite the GitHub Release APK with a newly built APK whose SHA-256 differs from what was just signed! **Mitigation during release:** include `[skip ci]` in the commit message when updating `update/version.json` after signing (or do not rebuild after signing). |

---

## 6. Physical-Device QA Plan

**Prerequisites:**
- Two isolated test Google accounts (**Test Account A** and **Test Account B** — never real user accounts).
- Two physical Android devices (or one device with full uninstall/reinstall between fresh-device steps): ideally **one Android 13+ (API 33+)** device and **one Android 10–12 (API 29–32)** device (specifically to test JCA Ed25519 compatibility on `< API 33`).
- The CI-built, production-signed `JH-Music-v2.1.1.apk` independently verified via `apksigner verify --print-certs`.
- Production `firestore.rules` deployed to the target database and `UPDATE_MANIFEST_PUBLIC_KEY` embedded in the release APK.

### Test Case Matrix

| ID | Scenario | Exact Step-by-Step Procedure | Pass Criteria |
|---|---|---|---|
| **QA-01** | **Fresh Installation & Integrity Check** | 1. Uninstall any prior JH Music build. 2. Install CI-built `JH-Music-v2.1.1.apk`. 3. Launch app and observe startup + Settings → Security/Integrity status. | App launches cleanly without tamper block; `isDebugBuild == false`; `isSigningVerified == true`; active cert SHA-256 matches production upload cert. |
| **QA-02** | **Login & App Check Attestation (AI Lyrics)** | 1. Sign in with **Test Account A** via Google Sign-In. 2. Open Story & Status Studio → Auto-Generate Timed Lyrics on a track. | Google Sign-In succeeds; App Check attestation succeeds without "Could not verify this app build with Firebase security" error; AI lyrics generate cleanly. |
| **QA-03** | **Chat Media & Encrypted Backup Creation** | 1. As **Test Account A**, send text messages, at least 1 photo/GIF, 1 voice note, and 1 View-Once photo in a chat with **Test Account B**. 2. Open Settings → Chat Backup. 3. Enable passphrase encryption, enter a strong passphrase, and trigger **Back Up Now**. | Backup completes without error; Firestore console (non-content metadata check) shows both `chat_archive` (`encrypted: true`) and `chat_archive_meta` (`encrypted: true`, `backupFormatVersion: "JHE2"`, accurate `itemCount`, `photoGifCount`, `voiceCount`). View-Once photo is excluded. |
| **QA-04** | **Sign-Out & Cross-Account Isolation** | 1. Sign out **Test Account A**. 2. Sign in as **Test Account B** on the same device. 3. Inspect Chat tab and Settings → Chat Backup. | Zero messages, photos, or voice notes from Account A are visible locally; no restore prompt for Account A appears; Account B cannot read or overwrite Account A's cloud backup. |
| **QA-05** | **Sign-Out & Re-Login + Automatic Restore Prompt ("Not Now")** | 1. Sign out **Test Account B**. 2. Clear app data (or uninstall/reinstall) to simulate a clean state. 3. Sign in as **Test Account A**. 4. Observe Automatic Restore dialog (`ChatRestoreAvailableDialog`). 5. Verify metadata shown (date, size, `AES-256-GCM Encrypted`, `v... • JHE2`, message/photo/voice counts). 6. Tap **Not Now**. 7. Force-close and relaunch app. | Restore dialog appears automatically with accurate cloud metadata from `chat_archive_meta`; tapping **Not Now** keeps cloud backup untouched and suppresses repeated prompts for the same backup timestamp on relaunch. |
| **QA-06** | **Encrypted Backup Wrong Passphrase Rejection** | 1. Open Settings → Chat Backup → **Restore**. 2. Enter an **incorrect** passphrase and tap **Restore Now**. | Decryption fails cleanly with a clear error message; local chat DB is NOT corrupted; retry remains possible. |
| **QA-07** | **Manual Restore & Deduplication** | 1. Enter the **correct** passphrase and tap **Restore Now**. 2. Verify all original text messages, photos/GIFs, and voice notes reappear (and View-Once photo did not restore). 3. Trigger manual Restore a second time with the same passphrase. | All messages and media restore accurately and play/render properly; second restore creates **zero duplicate messages**. |
| **QA-08** | **Fresh-Device Restore (Second Physical Device)** | 1. Install `JH-Music-v2.1.1.apk` on a **second physical device** with zero prior JH Music data. 2. Sign in as **Test Account A**. 3. Verify `ChatRestoreAvailableDialog` shows exact message, photo/GIF, voice counts, size, encryption status, and `JHE2` version immediately from cloud metadata. 4. Restore with passphrase. | Fresh device displays accurate counts with empty local DataStore and restores full chat history + media cleanly. |
| **QA-09** | **Anti-Downgrade & Legacy Compatibility Check** | 1. While an encrypted backup exists for Account A, attempt to run a backup with encryption disabled (if UI permits) or verify UI locks encryption on. 2. If a test account with a legacy `JHE1`/`JHB1` backup exists, test restoring it. | Encrypted cloud backup cannot be overwritten with plaintext (rejected both client-side and server-side); legacy `JHE1`/`JHB1` backups remain restorable. |
| **QA-10** | **Signed Update Installation & Invalid Signature Rejection (API 33+ AND API ≤ 32)** | 1. **Valid signed update test:** Temporarily test against a signed staging manifest (`versionCode = 48`, `versionName = "2.1.2"`, valid `sha256` & Ed25519 `signature`) from an allowlisted test feed — tap Check for Updates on both API 33+ and API ≤ 32 devices. 2. Confirm dialog displays `"Signed official release • janiruhansaga.com"` and tapping Update opens `https://janiruhansaga.com`. 3. **Invalid signature test:** Tamper 1 character in `signature`, `sha256`, or `versionCode` — tap Check for Updates. | Valid signed update is accepted and shows update dialog; tampered/unsigned manifest is strictly rejected with an error/no-update state. **Specifically record API ≤ 32 result** to confirm whether JCA `Ed25519` is supported on target Android 7–12 devices. |
| **QA-11** | **Core Music, Chat, Media & Notification Regressions** | 1. Stream online tracks, seek, background playback, lock-screen Media3 controls, and offline cache playback. 2. Send/receive real-time DM + Group Chat + Community messages and verify incoming chat notifications. 3. Start and join a Group Jam session between Account A and Account B (queue add, reaction, playback sync, leave). | Audio playback, background service, notifications, chat messaging, and Group Jam all operate smoothly with zero crashes or Firestore `PERMISSION_DENIED` errors in Logcat. |

---

## 7. Final Release Checklist

| # | Release Gate Item | Classification | Evidence Required to Mark `VERIFIED` |
|---|---|---|---|
| 1 | Ed25519 manifest verification & fail-closed update logic in code | **`VERIFIED`** | Confirmed in `UpdateManifestVerifier.kt`, `AppUpdateChecker.kt`, `SafeUrlValidator.kt`; 14/14 update security tests passing (`UpdateManifestVerifierTest` 5/5, `AppUpdateCheckerTest` 9/9). |
| 2 | Firestore 1,000-expression budget optimization (`chat_rooms` & `jam_sessions`) | **`VERIFIED`** | Confirmed in `firestore.rules:194-355`; Firestore Emulator suite 25/25 passing with `0` hits for `1000 expressions`. |
| 3 | Server-side backup anti-downgrade rule (`encrypted: true -> false` blocked) | **`VERIFIED`** | Confirmed in `firestore.rules:702`; verified in Firestore Emulator Test 24. |
| 4 | Fresh-device cloud backup metadata (`chat_archive_meta`) without payload download | **`VERIFIED`** | Confirmed in `GoogleDriveChatBackupManager.kt`, `ChatRestoreAvailableDialog.kt`, `firestore.rules:87-100`; `FreshDeviceBackupMetadataTest` 4/4 passing. |
| 5 | Full Android unit/Robolectric test suite & release Kotlin compilation | **`VERIFIED`** | `./gradlew :app:testDebugUnitTest :app:compileReleaseKotlin --no-daemon` passed (55/55 tests, 0 failures) and `compile_applet` succeeded. |
| 6 | No private keys, passwords, or API keys committed in modified files | **`VERIFIED`** | Secret scan across all 14 modified/new files returned `0` hits; no `GEMINI_API_KEY` embedded in APK. |
| 7 | Firestore composite index requirements | **`NOT APPLICABLE`** | Audited all Firestore queries across `app/src/main/java`; zero compound `where` + `orderBy` queries exist (single-field auto-indexes cover all queries). |
| 8 | GitHub Actions Secrets configured (`RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, `RELEASE_SIGNING_CERT_SHA256`, single-line Base64 `UPDATE_MANIFEST_PUBLIC_KEY`) | **`NOT VERIFIED`** | Successful GitHub Actions run of `Build JH Music APK` logging `"Verified dedicated production release keystore (alias 'upload') and Ed25519 UPDATE_MANIFEST_PUBLIC_KEY."` and completing `:app:assembleRelease` cleanly. |
| 9 | Independent verification of CI-built production APK (`apksigner` + `sha256sum`) | **`BLOCKED`** | Run `apksigner verify --verbose --print-certs JH-Music-v2.1.1.apk` confirming V2/V3 valid signature matching `RELEASE_SIGNING_CERT_SHA256` (not debug cert) and record `sha256sum JH-Music-v2.1.1.apk`. |
| 10 | `update/version.json` populated with real release APK `sha256` and valid offline Ed25519 `signature` | **`BLOCKED`** | Committed `update/version.json` (and `https://janiruhansaga.com/version.json`) containing non-empty 64-hex `sha256` matching the shipped APK and Ed25519 `signature` verified offline against `UPDATE_MANIFEST_PUBLIC_KEY` (committed with `[skip ci]` so CI does not rebuild and alter the APK hash). |
| 11 | Production `firestore.rules` deployed to `gen-lang-client-0592005039` / `ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad` | **`BLOCKED`** | `firebase deploy --only firestore:rules --project gen-lang-client-0592005039` completion output confirming rules deployed to database `ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad`, plus Firebase Console Rules tab timestamp confirmation. |
| 12 | Firebase Console release SHA-1/SHA-256 registration & App Check release attestation | **`NOT VERIFIED`** | Firebase Console confirmation that production upload cert SHA-1/SHA-256 are registered on `com.aistudio.hidaramusic.vqmtxr`, App Check provider matches `APPCHECK_RELEASE_PROVIDER`, and QA-02 passes on a physical device. |
| 13 | Official website (`https://janiruhansaga.com`) hosting verified `JH-Music-v2.1.1.apk` | **`NOT VERIFIED`** | Download APK from `https://janiruhansaga.com` and verify `sha256sum` matches `update/version.json` identically. |
| 14 | Physical-device QA execution (QA-01 through QA-11, including Android ≤ 12 Ed25519 check) | **`NOT VERIFIED`** | Completed QA sign-off table with Pass status for QA-01..QA-11 on physical hardware, including explicit API ≤ 32 result for QA-10. |

---

## 8. Risks and Rollback Considerations

### Key Operational Risks
1. **Android 7–12 (`API 24–32`) JCA Ed25519 Provider Availability (Medium–High UX Risk, Fail-Closed Security):** If Android ≤ 12 test devices lack Conscrypt Ed25519 support, in-app update verification will fail closed on those OS versions (no security bypass, but users on Android ≤ 12 will not receive in-app update prompts). Decide after QA-10 whether to accept this limitation for `v2.1.1` or bundle a pure-JVM/Tink Ed25519 verifier before rollout.
2. **CI Rebuild Hash Drift (High Operational Risk):** Pushing `update/version.json` to `main` after signing without `[skip ci]` will trigger `.github/workflows/build-apk.yml` again, producing a new `JH-Music-v2.1.1.apk` with a different SHA-256 than the signed manifest.
3. **Single-Key Ed25519 Pinning (Medium Long-Term Risk):** Losing the offline Ed25519 private key breaks future signed in-app updates for existing `v2.1.1` installs until users manually reinstall from `janiruhansaga.com`. Maintain encrypted, geographically redundant offline backups of both the Android upload keystore and the Ed25519 private key.
4. **App Check Provider Mismatch (High Feature Risk):** If `APPCHECK_RELEASE_PROVIDER` (`recaptcha` by default) is not properly registered for the production APK certificate in Firebase Console, Firebase AI Logic (Auto Lyrics) will show verification errors on physical devices.
5. **Multi-Line PEM Secret in `BuildConfig` (Immediate Build Failure Risk):** Pasting a multi-line PEM into `UPDATE_MANIFEST_PUBLIC_KEY` will pass the CI Python check but fail Gradle compilation when generating `BuildConfig.java`.

### Rollback Plan
- **Firestore Rules Rollback:** Firebase Console → Firestore → Database `ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad` → **Rules** → **Version history** → restore the previous ruleset immediately if unexpected `PERMISSION_DENIED` spikes occur. Note: rolling back rules does NOT delete user data or backups, but temporarily removes server-side anti-downgrade until re-deployed.
- **Update Feed Rollback:** Revert `update/version.json` (and `https://janiruhansaga.com/version.json` / Firestore `/app_config/latest_release`) to the prior signed manifest (or remove the new release broadcast) so users are not prompted to download a faulty APK. Note: Android OS prevents downgrading `versionCode` in-place without uninstalling.
- **APK Rollback:** Never reuse a shipped `versionCode`; to roll back client code after distribution, publish a hotfix build with incremented `versionCode = 48` (`2.1.2`), re-sign, and issue a new signed manifest.

---

## 9. Exact Ordered Release Procedure

Execute these steps **in exact order**. Do not skip a gate.

1. **Generate & Secure Offline Ed25519 Update Keypair (Offline Machine)**
   - Generate Ed25519 private key offline and store it in an encrypted vault with offline backup (never commit to Git or upload to GitHub Secrets).
   - Export the 44-byte X.509 SPKI public key as **single-line Base64** (no `BEGIN/END` newlines).
2. **Configure GitHub Actions Secrets & Variables**
   - Set `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, `RELEASE_SIGNING_CERT_SHA256`, and single-line Base64 `UPDATE_MANIFEST_PUBLIC_KEY` (plus `GOOGLE_SERVICES_JSON` if not committed in the remote repo).
   - Confirm repository variable `APPCHECK_RELEASE_PROVIDER` matches your configured Firebase Console App Check provider (`recaptcha` or `play_integrity`).
3. **Verify Firebase Console Configuration (`gen-lang-client-0592005039`)**
   - Verify the production upload keystore's **SHA-1** and **SHA-256** are registered under Android app `com.aistudio.hidaramusic.vqmtxr`.
   - Verify App Check is enabled and configured for `com.aistudio.hidaramusic.vqmtxr` matching `APPCHECK_RELEASE_PROVIDER`.
4. **Deploy Verified `firestore.rules` to Production Named Database**
   - Run `firebase deploy --only firestore:rules --project gen-lang-client-0592005039` and verify CLI output confirms deployment to database `ai-studio-android-pulseflo-8396c4ce-e6a1-4847-8603-9e8f016baaad`.
5. **Run CI Production Release Build**
   - Trigger `Build JH Music APK` via GitHub Actions (`workflow_dispatch` or branch push).
   - Confirm CI logs show `"Verified dedicated production release keystore (alias 'upload') and Ed25519 UPDATE_MANIFEST_PUBLIC_KEY."`, all 55 tests pass, and `JH-Music-release-apk` (`JH-Music-v2.1.1.apk`) is uploaded.
6. **Independently Verify the Built Release APK Locally**
   - Download `JH-Music-v2.1.1.apk` from GitHub Actions artifacts.
   - Run `apksigner verify --verbose --print-certs JH-Music-v2.1.1.apk` and confirm the certificate SHA-256 equals `RELEASE_SIGNING_CERT_SHA256` (and is NOT the debug certificate).
   - Compute `sha256sum JH-Music-v2.1.1.apk` (64-hex lowercase).
7. **Publish APK to `https://janiruhansaga.com` & Sign `update/version.json` Offline**
   - Upload the verified `JH-Music-v2.1.1.apk` to `https://janiruhansaga.com` and re-verify the downloaded file's `sha256sum`.
   - Construct the exact canonical payload `47\n2.1.1\nhttps://janiruhansaga.com\n<64_hex_sha256>` (no trailing newline), sign offline with the Ed25519 private key, and verify the signature offline against the public key.
   - Update `update/version.json` (and `https://janiruhansaga.com/version.json`) with the `sha256` and `signature`, committing with **`[skip ci]`** in the commit message so CI does not rebuild and alter the APK hash.
8. **Execute Physical-Device QA Plan (QA-01 through QA-11)**
   - Run every test case on physical Android hardware (including both API 33+ and API ≤ 32) using isolated test accounts.
   - Confirm zero blockers, zero App Check attestation failures, and verified backup/restore + update signature acceptance/rejection.
9. **Final Release Sign-Off & Gradual Rollout**
   - Once all checklist items #8–#14 are moved to `VERIFIED` with recorded evidence, update the release verdict to `GO FOR PUBLIC RELEASE`, publish any optional signed Firestore `/app_config/latest_release` broadcast, and monitor Firebase Auth, Firestore, App Check, and crash metrics during initial rollout.
