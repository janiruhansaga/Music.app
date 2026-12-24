# JH Music (PulseFlow Music) — Final Security Verification & Release Gate Audit

- **Audit Date:** 2026-12-24
- **Application:** JH Music (`com.aistudio.hidaramusic.vqmtxr`, `versionCode = 47`, `versionName = "2.1.1"`)
- **Audit Mode:** Strictly Read-Only Independent Verification (zero modifications made to source code, `firestore.rules`, credentials, Git history, or production Firebase)
- **Environment Constraints:** Cloud build container with JVM, Gradle 9.3.1, Firebase CLI + Firestore Emulator, `apksigner`, and `aapt2`. **No physical Android device, Android Emulator, ADB, live Google Sign-In, or live Google Drive/Firebase production testing is possible in this environment.** All device/live-account runtime scenarios are explicitly marked as **NOT EXECUTED ON DEVICE**.

---

## Executive Release Gate Verdict

| Gate | Verdict | Rationale |
|---|---|---|
| **Safe for Internal Testing?** | **YES (Conditional)** | All 43/43 JVM/Robolectric tests, 23/23 Firestore Emulator tests, and debug + release Kotlin builds pass. Release classpath contains zero `firebase-appcheck-debug` and zero `GEMINI_API_KEY`. Safe for internal QA using isolated test accounts. |
| **Safe for Public Production Release?** | **NO — HOLD RELEASE** | Blocked by: **(1)** Required external configuration (GitHub Actions release secrets, Ed25519 manifest signing key, Firebase/Play Console SHA-256 & App Check binding, Git history secret purge); **(2)** Four concrete residual code/rule gaps identified during this independent audit (Section 8); and **(3)** Unexecuted physical-device E2E & regression testing (Sections 2 & 7). |

---

## 1. Finding-by-Finding Independent Verification

Classification legend:
- **VERIFIED FIXED** — Confirmed directly in current source code / compiled artifacts / automated test output.
- **PARTIALLY FIXED** — Core remediation exists, but concrete residual gaps or platform constraints remain.
- **NOT FIXED** — Remediation absent or ineffective.
- **REQUIRES EXTERNAL CONFIGURATION** — Source code / CI scaffolding exists, but production enforcement depends on external console/CI/Git actions outside the codebase.

### High-Severity Findings

| ID | Finding | Status | Exact File & Line References | Independent Audit Findings |
|---|---|---|---|---|
| **HIGH 1** | Exposed secrets / `.env` & Git hygiene (`GEMINI_API_KEY`, keystores, credentials) | **REQUIRES EXTERNAL CONFIGURATION** *(repo hygiene **VERIFIED FIXED**)* | `.gitignore:19-37`, `.env.example:1-7`, `app/build.gradle.kts:3-10,23-45` | `.env.example` no longer contains `GEMINI_API_KEY`; Secrets Gradle Plugin removed; `.gitignore` ignores `.env*`, `*.jks`, `*.keystore`, `*.keystore.base64`, `*.p12`, `*.pem`, `*.key`, and service accounts. Zero `GEMINI_API_KEY` or `AIza` hits across 2,041 compiled release `.class` files and 21 debug DEX files. **External gap:** `.git` is not present locally; historical secret removal and credential rotation must be performed externally. |
| **HIGH 2** | Debug keystore committed / release signing configuration | **PARTIALLY FIXED** + **REQUIRES EXTERNAL CONFIGURATION** | `.github/workflows/build-apk.yml:51-142`, `app/build.gradle.kts:49-83`, `SecurityIntegrityManager.kt:206-214` | CI workflow fails closed if `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`, or `RELEASE_SIGNING_CERT_SHA256` are missing, writes `$RUNNER_TEMP/upload-release.jks` (`0600`), verifies alias `upload` SHA-256, runs `:app:testDebugUnitTest`, and deletes the file in `if: always()`. **Gaps:** (1) `app/build.gradle.kts:51-65` retains platform-managed `signingConfigs` (`debugConfig` with standard Android debug credentials and `release` falling back to `my-upload-key.jks`); (2) locally built `release/BuildConfig.java:21` has `RELEASE_SIGNING_CERT_SHA256 = ""`, and `SecurityIntegrityManager.kt:209` skips signing verification when empty; (3) no signed `app-release.apk` exists locally. |
| **HIGH 3** | Debug App Check provider bundled in release builds | **VERIFIED FIXED** *(client)* / **REQUIRES EXTERNAL CONFIGURATION** *(Firebase/Play Console)* | `app/build.gradle.kts:181-184`, `app/src/debug/java/com/example/security/AppCheckProviderInstaller.kt:24-71`, `app/src/release/java/com/example/security/AppCheckProviderInstaller.kt:23-82`, `AppCheckInit.kt:47-85`, `app/src/main/res/raw/keep.xml:3` | `firebase-appcheck-debug` is scoped strictly to `debugImplementation` (`app/build.gradle.kts:184`). Confirmed via `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` (zero debug App Check artifacts) and scanning 2,041 compiled release `.class` files (`0` hits for `DebugAppCheckProviderFactory`). `res/raw/keep.xml:3` protects `@string/recaptcha_site_key` and `@string/firestore_database_id` from R8 shrinking. **Minor note:** `AppCheckInit.kt:87-101` (`persistDebugSecretSynchronously`) lives in `src/main` but is unreferenced in release and stripped by R8. **External gap:** Firebase Console SHA-256 & Play Integrity / reCAPTCHA Enterprise binding must be verified externally. |
| **HIGH 4** | Plaintext local chat archive & cross-account leakage | **PARTIALLY FIXED** *(strong field encryption & per-UID DB isolation **VERIFIED FIXED**; metadata columns unencrypted)* | `ChatArchiveDatabase.kt:54-106,202-282,446-461`, `ChatFieldCipher.kt:22-107`, `AccountSessionLifecycleManager.kt:19-38`, `JHMusicRootScreen.kt:1155-1159` | Room databases are isolated per UID (`jhmusic_chat_archive_<10-byte-sha256>.db` at `ChatArchiveDatabase.kt:202-208`). `senderName`, `text`, `replyToSenderName`, `replyToText`, `mediaBase64`, and `mediaUrl` are encrypted at rest with per-UID Android Keystore AES-256-GCM + `ownerUid` AAD (`ChatFieldCipher.kt:32-45,66-67,87-102`). Legacy DB migration copies rows encrypted and deletes legacy DB when empty (`ChatArchiveDatabase.kt:244-282`). Sign-out closes all open DB handles (`AccountSessionLifecycleManager.kt:33`). **Residual gaps:** (1) Non-content metadata columns (`roomId`, `senderId`, `senderTag`, `memberUidsCsv`, `mentionedUidsCsv`, `reactionsJson`, `createdAtMs`) remain unencrypted SQLite columns; (2) `ChatFieldCipher.kt:34` skips encryption if plaintext literally starts with `"ENC1:"`; (3) `.fallbackToDestructiveMigration(dropAllTables = true)` at `ChatArchiveDatabase.kt:221,257` could drop local tables if a future schema bump omits a migration. |
| **HIGH 5** | Weak backup crypto, plaintext downgrade & GZIP bomb | **PARTIALLY FIXED** *(crypto & client anti-downgrade **VERIFIED FIXED**; server-side anti-downgrade missing)* | `Pbkdf2Sha256.kt:16-92`, `GoogleDriveBackupCrypto.kt:89-376`, `GoogleDriveChatBackupManager.kt:298-316`, `ChatViewModel.kt:1309`, `firestore.rules:640-648` | `JHE2` uses 16-byte CSPRNG salt, 12-byte CSPRNG IV, RFC 2898 PBKDF2-HMAC-SHA256 (`120,000` iterations with pure HMAC-SHA256 fallback on API 24–25), AES-256-GCM with `ownerUid` AAD, 8-char min passphrase, and 8 MiB decompressed GZIP cap. Client anti-downgrade guard (`GoogleDriveChatBackupManager.kt:300-316`) blocks overwriting encrypted cloud backups with plaintext. **Residual gaps:** (1) `firestore.rules:640-648` does **not** enforce `(!existing().encrypted || incoming().encrypted == true)` server-side, so a modified client could downgrade `encrypted: true` to `false`; (2) `GoogleDriveBackupCrypto.kt:199-221` still permits creating a new unencrypted `JHB1` backup when passphrase is blank; (3) `GoogleDriveBackupCrypto.kt:344-350` does not zero `raw` key bytes after constructing `SecretKeySpec`. |
| **HIGH 6** | Firestore authorization, impersonation, spam & data integrity gaps | **PARTIALLY FIXED** *(23/23 emulator tests pass; 1000-expression ceiling warning on negative paths & missing backup anti-downgrade rule)* | `firestore.rules:96-189,191-277,279-311,372-449,513-522,628-650,679-697,750-865,980-1085` | Independently verified all hardened rules in `firestore.rules` and ran live emulator suite (23/23 passed): `email_verified == true` for developer (`L96-102`), `hideEmail -> emailLower == ''` & token email binding (`L290-304`), Official Community developer-only create/delete (`L768-770,788-792`), `lastSenderId == auth.uid` & self-only/invite-only map diffs (`L110-189`), live room membership checks on message get/list/update/delete (`L279-288,796-864`), strict GIF regex (`L387`), `savedByUids` deduplication (`L946-956`), `kickedUids` + guest queue protection + `lastReactionByUid == auth.uid` (`L191-277,1032-1082`), and `app_config/latest_release` download URL allowlist (`L518`). **Residual gaps:** (1) Live emulator execution emitted `Unable to evaluate the expression as the maximum of 1000 expressions to evaluate has been reached` on non-matching `update` evaluations at `L783` (`chat_rooms`) and `L1076` (`jam_sessions`) — currently fails closed, but leaves zero headroom for rule growth and risks false denials on late branches; (2) `/users/{userId}/backups/{backupId}` update rule (`L640-648`) lacks server-side anti-downgrade check. |
| **HIGH 7** | Unsigned app update manifests & unsafe download URLs | **PARTIALLY FIXED** + **REQUIRES EXTERNAL CONFIGURATION** | `UpdateManifestVerifier.kt:24-147`, `AppUpdateChecker.kt:58-77,128-192,235-292,347-378`, `AppUpdateDialog.kt:84-101,453-458`, `.github/workflows/build-apk.yml:51-75,135`, `update/version.json:1-7` | `UpdateManifestVerifier` correctly implements Ed25519 + ECDSA P-256 verification over canonical `"$versionCode\n$versionName\n$downloadUrl\n$sha256"`, download URL allowlist, and SHA-256 format check; `fetchFromVersionJson` (`AppUpdateChecker.kt:249-274`) uses 128 KiB bounded read and rejects failed verifications. **Residual gaps:** (1) `AppUpdateChecker.kt:58-77` (`evaluateCloudRelease`) and `L347-378` (`fetchFromGitHubReleases`) bypass `UpdateManifestVerifier` and return `isSignatureVerified = false` candidates into `validUpdates`, and `pickHighestUpdate` (`L106-116,189`) does not require signed manifests even when `UPDATE_MANIFEST_PUBLIC_KEY` is configured (though download destinations are still allowlisted/routed to `https://janiruhansaga.com`); (2) `fetchFromGitHubReleases` (`L359`) uses unbounded `response.body?.string()`; (3) `.github/workflows/build-apk.yml` does not fail closed if `UPDATE_MANIFEST_PUBLIC_KEY` secret is missing; (4) `update/version.json` currently has no `sha256` or `signature` fields. |

### Medium-Severity Findings

| ID | Finding | Status | Exact File & Line References | Independent Audit Findings |
|---|---|---|---|---|
| **MED 1** | SSRF & arbitrary redirects in Google Maps / update / GIF fetchers | **VERIFIED FIXED** *(with minor DNS TOCTOU note)* | `SafeUrlValidator.kt:26-262`, `PlaceSearchClient.kt:207-244`, `ChatEmojiGifPicker.kt:61-62,265`, `ChatMessageBubbles.kt:597,816`, `AppUpdateChecker.kt:63,228,304` | Canonical `HttpUrl` parsing enforces HTTPS port 443, rejects userinfo, enforces strict host+path allowlists, blocks private/loopback/link-local/CGNAT/ULA/multicast/IPv4-mapped IPv6 ranges (`SafeUrlValidator.kt:120-184`), manually follows max 5 redirects (`followRedirects(false)`), and caps Maps reads to 24 KiB. **Minor hardening opportunity:** `PlaceSearchClient.kt:94,165` (Nominatim search/reverse) still uses `.string()` without a byte cap, and `SafeUrlValidator.kt:216` checks DNS before OkHttp connects instead of via a custom OkHttp `Dns` hook. |
| **MED 2** | Exported `MediaSessionService` IPC hijack & arbitrary URI playback | **VERIFIED FIXED** | `JHMusicPlaybackService.kt:144-199,244-259`, `AndroidManifest.xml:65-73` | `onConnect` (`L144-162`) strips `COMMAND_SET_MEDIA_ITEM` and `COMMAND_CHANGE_MEDIA_ITEMS` for external UIDs (`controller.uid != Process.myUid()`). `onAddMediaItems` (`L164-198`) rejects non-self UIDs and enforces `isValidMediaId` (`^[A-Za-z0-9_-]{1,64}$`) and `isAllowedPlaybackUri` (`https`, `content`, `android.resource`, `jhmusic://yt/`). |
| **MED 3** | Unpinned / standalone Coil `ImageLoader` instances | **VERIFIED FIXED** | `JHMusicApp.kt:45-70`, `grep` across `app/src/main/` | Singleton `JHMusicApp.newImageLoader()` attaches injected hardened `okHttpClient` (`JHMusicApp.kt:47`). Zero standalone `ImageLoader(...)` instantiations remain in `app/src/main/`. Note: `SecureNetworkConfig.kt:24-32` pins GTS Root R1/R2/R4 on `www.googleapis.com`, `youtubei.googleapis.com`, `music.youtube.com`, and `www.youtube.com` (other HTTPS hosts use TLS 1.2/1.3 + system CAs via `network_security_config.xml`). |
| **MED 4** | Plaintext `SharedPreferences` fallback in `SecureStorageFactory` | **VERIFIED FIXED** | `SecureStorageFactory.kt:26-87` | On real Android devices, failed Keystore recovery throws `SecureStorageUnavailableException` (`L58-61`). Plaintext fallback is gated strictly behind `Build.FINGERPRINT.equals("robolectric", ignoreCase = true)` (`L55,67-69`). |
| **MED 5** | Chat vault PIN brute-force, missing current PIN check & weak biometrics | **VERIFIED FIXED** *(minor persistence nuance)* | `ChatLockManager.kt:80-110,192-325,341-454`, `ChatViewModel.kt:382-417,454-483` | Per-UID encrypted prefs (`L88-96`), PBKDF2-HMAC-SHA256 (`120k`), persistent exponential lockout (`5->30s`, `8->2m`, `10+->5m`), `savePasscode` rejects overwrite if passcode exists (`L195-199`), `changePasscode` verifies current PIN (`L206-229`), `BIOMETRIC_STRONG` only bound to Keystore AES-256-GCM `CryptoObject` (`L341-445`), and `onAppBackgrounded()` locks vault & clears passphrase (`ChatViewModel.kt:477-483`). **Minor note:** `recordFailedAttempt` (`L314`) uses `.apply()` rather than `.commit()`, creating a tiny crash-kill race on the last failed attempt. |
| **MED 6** | Chat notification preview leakage & sign-out residue | **VERIFIED FIXED** | `ChatNotificationMonitor.kt:59,116-129,190-198,226-285`, `ChatLockManager.kt:41,123,170` | `hideNotificationPreview` defaults to `true` per UID (`ChatLockManager.kt:41,123,170`); notifications always set `VISIBILITY_PRIVATE` with a generic redacted `publicVersion` (`ChatNotificationMonitor.kt:260-279`); `clearAllForSignOut()` cancels only tracked chat notification IDs and clears seen state (`L116-129`). |
| **MED 7** | Incomplete `FLAG_SECURE` coverage on sensitive screens | **VERIFIED FIXED** | `ScreenProtectionController.kt:85`, `ChatHubScreen.kt:146`, `ChatRoomScreen.kt:148`, `ChatLockScreen.kt:200,477`, `ChatDriveBackupDialog.kt:100`, `ChatRestoreAvailableDialog.kt:74`, `OneTimePhotoViewer.kt:80`, `MainActivity.kt:146` | Reference-counted `SecureScreenEffect(enabled = true)` confirmed on all private chat, lock, backup, restore, and view-once screens, plus optional app-wide toggle in `MainActivity.kt:146`. |
| **MED 8** | View-Once photo persistence on backgrounding / unhandled decode failure | **VERIFIED FIXED** | `OneTimePhotoViewer.kt:67-102,116-138` | `AtomicBoolean` idempotent consumption triggered on Close, `BackHandler`, `Lifecycle.Event.ON_STOP`, and `onDispose` (`L68-95`). Explicit unavailable/expired fallback rendered when bitmap decode returns `null` (`L128-136`). |
| **MED 9** | PII & secret leakage in crash logs & Firestore errors | **VERIFIED FIXED** *(minor third-party error log note)* | `CrashLogStore.kt:24-91`, `FirestoreErrorHandler.kt:32-74`, `app/proguard-rules.pro:15-20` | `CrashLogStore.redactSensitiveText()` scrubs emails, Bearer/OAuth/JWT tokens, sensitive query params/key-value pairs, and `users/`/`chat_users/` UIDs on both write (`L76`) and read (`L84`). `FirestoreErrorHandler` strips emails/UIDs in release (`L38-51,68-73`) and logs only operation + code in release (`L71-72`). R8 strips `Log.v/d/i` (`proguard-rules.pro:15-20`). **Minor note:** `GroupJamRepository.kt:85,104` and `CloudLyricsRepository.kt:140` still log `Log.w(..., "${error.message}")` in release (no user email/token, low risk, but could include Firestore document paths). |
| **MED 10** | Orphaned unencrypted voice cache files | **VERIFIED FIXED** | `ChatMediaHelper.kt:180-211,269,277,291,358`, `JHMusicApp.kt:34`, `AccountSessionLifecycleManager.kt:36` | Zero-overwrite `secureDeleteFile()` (`L193-211`) called on stop/cancel/failure/player-stop; `sweepOrphanedVoiceCache()` sweeps `jh_voice_*.m4a` and `jh_play_voice_*.m4a` on startup (`JHMusicApp.kt:34`) and sign-out (`AccountSessionLifecycleManager.kt:36`). |
| **MED 11** | Sensitive clipboard exposure & misleading security status UI | **VERIFIED FIXED** | `SensitiveClipboardHelper.kt:15-27`, `ChatRoomScreen.kt:1055`, `GroupJamSheet.kt:1602`, `SettingsScreen.kt:1528-1569,1747` | Copied chat messages, Group Jam invite codes, and crash diagnostics set `ClipDescription.EXTRA_IS_SENSITIVE = true` on API 33+. Settings `SecurityStatusRow` accurately reflects `isHardwareBackedEncryptionActive`, `isRooted`, `isEmulator`, and `isSigningVerified` / `"Cert Pin Unconfigured"`. |

### Low-Severity & Hygiene Findings

| Area | Status | Exact File & Line References | Independent Audit Findings |
|---|---|---|---|
| R8 minification, resource shrinking & `isDebuggable = false` in release | **VERIFIED FIXED** | `app/build.gradle.kts:70-73`, `app/proguard-rules.pro:1-156` | `isMinifyEnabled = true`, `isShrinkResources = true`, `isDebuggable = false`, `Log.v/d/i` stripped. |
| Android Auto Backup & Device Transfer disabled | **VERIFIED FIXED** | `AndroidManifest.xml:36-38`, `backup_rules.xml:3-9`, `data_extraction_rules.xml:3-18` | Confirmed both in XML source and compiled APK manifest (`aapt2`: `allowBackup=false`). |
| Network Security Config (`cleartextTrafficPermitted="false"`, system CAs only) | **VERIFIED FIXED** | `AndroidManifest.xml:41,45`, `network_security_config.xml:8-14` | Confirmed both in XML source and compiled APK manifest (`aapt2`: `usesCleartextTraffic=false`, `networkSecurityConfig=@0x7f130005`). |
| Background service App Check initialization | **VERIFIED FIXED** | `JHMusicPlaybackService.kt:73` | Calls `ensureAppCheckConfigured(applicationContext)` during `onCreate()`. |
| Exported component surface | **VERIFIED FIXED** | `AndroidManifest.xml:47-116` & `aapt2 dump xmltree` | Only `MainActivity` (launcher/share) and `JHMusicPlaybackService` (hardened MediaSessionService) are exported among app components. `JHMusicDownloadService`, `CommuteAlarmService`, `FileProvider`, and `JHMusicWidgetProvider` are all `exported=false`. |

---

## 2. Chat Backup & Restore End-to-End Verification (15 Scenarios)

> **CRITICAL ARCHITECTURAL FINDING:** Despite class names (`GoogleDriveChatBackupManager`, `GoogleDriveBackupCrypto`) and UI copy referencing "Google Drive", the actual cloud storage backend in `GoogleDriveChatBackupManager.kt:78-108` is **owner-isolated Firebase Firestore** at `/users/{uid}/backups/chat_archive`, capped at `MAX_BASE64_CHARS = 650_000` (~487 KB raw compressed bytes) under Firestore's 1 MiB document limit. Large photo/voice histories are pruned oldest-media-first by `encodeChatWithinLimit` (`L501-578`).
>
> **DEVICE EXECUTION DISCLOSURE:** Live multi-account, multi-device, and reinstall flows **were NOT executed on a physical Android device or Android Emulator** (unavailable in this cloud environment). The table below strictly distinguishes **Code + Automated Test Verification** from **Device Runtime Status**.

| # | Scenario | Code & Automated Test Evidence | Device / Live Account Runtime Status | Identified Nuances / Gaps |
|---|---|---|---|---|
| 1 | User A creates messages, photos, and voice notes | Verified in `ChatArchiveDatabase.kt:382-431` (encrypts text/mediaBase64/mediaUrl via `ChatFieldCipher`, excludes `one_time_photo`). | **NOT EXECUTED ON DEVICE** | Media size caps enforced (`ChatMediaHelper.kt:24-26`). |
| 2 | User A creates an encrypted cloud backup | Verified in `GoogleDriveBackupCrypto.kt:120-229` (`JHE2` AES-256-GCM + PBKDF2 120k + `ownerUid` AAD) & `BackupCryptoAndDowngradeTest` (5/5 passed). | **NOT EXECUTED ON DEVICE** | Stored in Firestore `/users/{uid}/backups/chat_archive` (`MAX_BASE64_CHARS = 650,000`), not Google Drive REST API. |
| 3 | User A signs out | Verified in `JHMusicRootScreen.kt:1148-1164` -> `AccountSessionLifecycleManager.kt:21-37` (locks vault, wipes passphrase, cancels chat notifications, closes DB handles, sweeps voice cache; cloud backup untouched). | **NOT EXECUTED ON DEVICE** | Preserves User A's encrypted local DB file on disk isolated by UID hash. |
| 4 | User B signs in and cannot access User A's local or cloud data | Local: separate DB file per UID (`ChatArchiveDatabase.kt:202-208`) + per-UID Keystore key & `ownerUid` AAD (`ChatFieldCipher.kt:66-102`). Cloud: `firestore.rules:628-650` (`isOwner(userId)`) + `GoogleDriveChatBackupManager.kt:109-118,225-230` + `JHE2` `ownerUid` AAD verified in `BackupCryptoAndDowngradeTest` & `firestore.test.js`. | **NOT EXECUTED ON DEVICE** | Local metadata columns in User A's SQLite file remain unencrypted to root/adb attackers, though inaccessible to User B inside the app. |
| 5 | User A signs in again | Verified in `ChatViewModel.kt:251-281` (`ensureLegacyMigrated` + `checkForAvailableCloudRestoreOnSignIn`). | **NOT EXECUTED ON DEVICE** | On the **same device** (data not cleared), User A's local DB still has `localCount > 0`, so local chats load immediately without nagging with a restore dialog. |
| 6 | Automatic Restore Available prompt appears when appropriate | Verified in `ChatViewModel.kt:257-281`, `JHMusicRootScreen.kt:1923-1933`, `ChatRestoreAvailableDialog.kt:66-271` (triggers when `localCount == 0 && !dismissed && remote.integrityVerified && remote.messageCount > 0`). | **NOT EXECUTED ON DEVICE** | **Gap:** On a fresh device/reinstall, `inspectRemoteBackup` (`GoogleDriveChatBackupManager.kt:246-248`) reads `includedPhotoGifCount` & `includedVoiceCount` from *local* DataStore (which is empty), so the dialog displays date, size, encryption status, and total `messageCount`, but omits photo/voice sub-counts until after restore. |
| 7 | User selects Not Now | Verified in `ChatViewModel.kt:283-297` & `GoogleDriveChatBackupManager.kt:173-182` (stores `drive_dismissed_restore_ts_<uid>` = `backup.updatedAtMs`, preserves remote backup). | **NOT EXECUTED ON DEVICE** | Same backup timestamp will not re-prompt; a newer backup timestamp will prompt again if `localCount == 0`. |
| 8 | Manual Restore works from Settings | Verified in `JHMusicRootScreen.kt:1936-1950` (`ChatGoogleDriveBackupDialog` launched from Settings -> `chatViewModel::restoreChatsFromGoogleDrive`). | **NOT EXECUTED ON DEVICE** | Accessible anytime regardless of automatic prompt dismissal. |
| 9 | Correct passphrase restores original messages & media | Verified cryptographically in `BackupCryptoAndDowngradeTest` (round-trip with `ownerUid` & passphrase) and `ChatArchiveDatabase.kt:446-461`. | **NOT EXECUTED ON DEVICE** | Media items exceeding the 650k Base64 Firestore snapshot cap during backup would have been stripped oldest-first (`GoogleDriveChatBackupManager.kt:523-547`). |
| 10 | Wrong passphrase is rejected | Verified in `GoogleDriveBackupCrypto.kt:336-340` (`AEADBadTagException` -> `DriveBackupWrongPassphraseException`) and `BackupCryptoAndDowngradeTest` (passed). | **NOT EXECUTED ON DEVICE** | Error rendered inline in `ChatRestoreAvailableDialog.kt:210-223`. |
| 11 | Encrypted backup cannot be overwritten by plaintext | Client-side guard verified in `GoogleDriveChatBackupManager.kt:300-316`, `ChatViewModel.kt:1309`, and `BackupCryptoAndDowngradeTest` (passed). | **NOT EXECUTED ON DEVICE** | **Server-side gap:** `firestore.rules:640-648` does not yet reject `existing().encrypted == true && incoming().encrypted == false`. |
| 12 | Duplicate messages are not created | Verified in `ChatArchiveDatabase.kt:56,173-174,446-461` (`primaryKeys = ["ownerUid", "messageId"]` + `OnConflictStrategy.REPLACE`). | **NOT EXECUTED ON DEVICE** | Safe idempotent merge preserving existing local messages with different IDs. |
| 13 | Interrupted restore does not corrupt existing chats | Verified in `ChatViewModel.kt:319-349,1554-1579` & `ChatArchiveDatabase.kt:446-461`: download & full AES-GCM + GZIP + JSON decoding complete in memory before Room's single-transaction `upsertMessages(sanitized)` runs; failures leave existing DB untouched. | **NOT EXECUTED ON DEVICE** | Safe against network drops, bad passphrases, and truncated payloads. |
| 14 | Legacy `JHE1`/`JHB1` backups remain restorable | Verified in `GoogleDriveBackupCrypto.kt:254-271` & `BackupCryptoAndDowngradeTest` (passed for both `JHE1` 100k iterations and `JHB1` GZIP). | **NOT EXECUTED ON DEVICE** | Full backward compatibility confirmed by unit tests. |
| 15 | New device and reinstall restoration work correctly | Verified in `ChatViewModel.kt:257-281` (`localCount == 0` -> prompts automatically) & `GoogleDriveChatBackupManager.kt:210-280,386-457`. | **NOT EXECUTED ON DEVICE** | Requires manual QA on fresh install / second device to verify end-to-end Google Sign-In + Firestore restore. |

---

## 3. Cryptographic Implementation Audit

| Control | Implementation Reference | Audit Verdict | Technical Findings |
|---|---|---|---|
| **AES-GCM Nonce Generation** | `GoogleDriveBackupCrypto.kt:201`, `ChatFieldCipher.kt:36-39,99` | **PASS** | Backup uses fresh 12-byte (`96-bit`) `SecureRandom` IV per encryption. Local field cipher uses Android Keystore AES-256-GCM with `setRandomizedEncryptionRequired(true)`, delegating unique random 12-byte IV generation to Keystore. Zero nonce reuse paths identified. |
| **PBKDF2 Salt Generation** | `GoogleDriveBackupCrypto.kt:200`, `ChatLockManager.kt:238` | **PASS** | Fresh 16-byte (`128-bit`) `SecureRandom` salt generated per encrypted backup and per passcode creation/change. |
| **PBKDF2 Iteration & API 24–25 Handling** | `Pbkdf2Sha256.kt:18-91` | **PASS** | Uses `120,000` iterations (`DEFAULT_ITERATIONS`) and `100,000` for legacy `JHE1`/`v1`. Fallback on API 24–25 implements exact RFC 2898 Section 5.2 PBKDF2-HMAC-SHA256 (`deriveWithHmacSha256`), verified against RFC 6070 vectors in `Pbkdf2Sha256Test` (2/2 passed). Never downgrades to raw SHA-256. |
| **`JHE2` Format Validation** | `GoogleDriveBackupCrypto.kt:93,106-118,236-252` | **PASS** | Validates 4-byte magic (`JHE2`), minimum length (`> 4 + 16 + 12`), 128-bit GCM tag, and rejects unrecognized headers. |
| **`ownerUid` AAD Verification** | `GoogleDriveBackupCrypto.kt:205,250,320-321`, `ChatFieldCipher.kt:38,59,66-67` | **PASS** | Both `JHE2` (`"JHE2|schema=2|uid=${ownerUid.trim()}"`) and `ChatFieldCipher` (`"JHChatField|v1|$ownerUid"`) authenticate `ownerUid` via GCM AAD; cross-UID decryption fails authentication (`BackupCryptoAndDowngradeTest` & `CrashLogAndStorageSecurityTest` passed). |
| **Encryption Downgrade Rejection** | `GoogleDriveChatBackupManager.kt:300-316`, `ChatViewModel.kt:1309`, `firestore.rules:640-648` | **PARTIAL** | Enforced client-side via both remote `encrypted` boolean and raw header inspection (`isEncryptedPayloadBytes`). **Gap:** Not enforced server-side in `firestore.rules:640-648`. |
| **GZIP Decompression Limits** | `GoogleDriveBackupCrypto.kt:99,276,359-375` | **PASS** | Streaming bounded reader throws `DriveBackupSizeLimitException` immediately when decompressed bytes exceed `8 MiB` (`8,388,608` bytes), defeating zip bombs (`BackupCryptoAndDowngradeTest` passed). |
| **Legacy Compatibility (`JHE1`/`JHB1`)** | `GoogleDriveBackupCrypto.kt:254-271` | **PASS** | Decodes `JHE1` (`100,000` iterations, no AAD) and `JHB1` (plain GZIP) cleanly, while always enforcing `8 MiB` GZIP cap and stripping `one_time_photo` messages on decode (`L280-285`). |
| **Minor Crypto Hygiene Notes** | `GoogleDriveBackupCrypto.kt:344-350`, `ChatFieldCipher.kt:34`, `Pbkdf2Sha256.kt:39` | **LOW** | (1) `deriveAes256Key` does not zero `raw` byte array after constructing `SecretKeySpec`; (2) `Pbkdf2Sha256.kt:39` creates an immutable `String(password)` on API 24–25 fallback path; (3) `ChatFieldCipher.kt:34` treats any plaintext literally starting with `"ENC1:"` as already encrypted. |

---

## 4. Firebase Security Verification (Emulator Evidence)

- **Command Executed (Read-Only — NO Deploy):**
  ```bash
  firebase emulators:exec --only firestore --project demo-no-project \
    'FIRESTORE_EMULATOR_HOST="127.0.0.1:8085" node --test firestore.test.js'
  ```
- **Observed Result:** Exit code `0` — **23/23 tests passed, 0 failed, 0 skipped** (`duration_ms: 12280.51`).
- **Verified Authorization Boundaries:**
  - Global default-deny (`match /{document=**} { allow read, write: if false; }`).
  - Strict owner isolation on `/users/{uid}` and subcollections (`favorites`, `playlists`, `backups`, `devices`).
  - Unverified developer email rejected across `app_config/latest_release`, `jh_music_official_community`, and `shared_lyrics` moderation (Test 20).
  - `chat_users` enforces token email binding and empty `emailLower` when `hideEmail == true` (Test 21).
  - Kicked chat members immediately lose read, list, reaction, archive, and View-Once consumption access even on historical messages; untrusted GIF URLs and `lastSenderId`/map spoofing blocked (Test 22).
  - Group Jam blocks kicked-user rejoin, guest queue wipe, forged `addedByUid`, reaction UID spoofing, and map overwrite (Test 23).
- **Important Emulator Findings Requiring Follow-Up:**
  1. **1,000-Expression Evaluation Limit Hit on Negative Paths (`firestore.rules:783`, `firestore.rules:1076`):** During Tests 22 and 23, unauthorized `update` attempts on `chat_rooms` and `jam_sessions` triggered `Unable to evaluate the expression as the maximum of 1000 expressions to evaluate has been reached`. While Firestore fails closed (denying the write), this indicates near-ceiling rule complexity; future rule additions could break legitimate Action 5/6 updates. Recommend refactoring `isChatRoomActionAllowed` and `isJamActionAllowed` to dispatch earlier on `changed` keys.
  2. **Backup Encryption Anti-Downgrade Not Enforced Server-Side (`firestore.rules:640-648`):** Add `(!existing().encrypted || incoming().encrypted == true)` to `/users/{userId}/backups/{backupId}` `allow update` so downgrade protection holds even against a tampered client.

---

## 5. Android Release Security & APK Artifact Inspection

| Check | Evidence & Commands Executed | Verdict |
|---|---|---|
| **Production APK Signing** | `ls app/build/outputs/apk/` confirms only `app-debug.apk` (41,514,792 bytes) exists locally (signed with `CN=Android Debug`, SHA-256 `748cf9...2ebde2`, verified via `apksigner verify --print-certs`). No `app-release.apk` exists locally. `.github/workflows/build-apk.yml:51-142` enforces dedicated `upload` release keystore + SHA-256 verification fail-closed. | **REQUIRES EXTERNAL CI BUILD** |
| **Release Certificate Fingerprint Enforcement** | `app/build/generated/source/buildConfig/release/com/example/BuildConfig.java:21` shows `RELEASE_SIGNING_CERT_SHA256 = ""` in local builds. `SecurityIntegrityManager.kt:209` enforces pin only when non-blank. CI injects `secrets.RELEASE_SIGNING_CERT_SHA256` (`build-apk.yml:134`). | **REQUIRES EXTERNAL CI SECRET** |
| **No Gemini API Key in APK / Release Bytecode** | `grep` on `app/build/generated/source/buildConfig/`, Python scan across all 21 DEX files in `app-debug.apk`, and scan of all **2,041** compiled release `.class` files under `app/build/intermediates/built_in_kotlinc/release/`: **0 hits** for `GEMINI_API_KEY` or `AIza`. | **VERIFIED FIXED** |
| **No Firebase App Check Debug Provider in Release** | `./gradlew :app:dependencies --configuration releaseRuntimeClasspath --no-daemon`: contains `firebase-appcheck-playintegrity:20.0.0` and `firebase-appcheck-recaptcha:20.0.0` ONLY — **0 debug App Check dependencies**. Bytecode scan of 2,041 release `.class` files: **0 hits** for `DebugAppCheckProviderFactory`. | **VERIFIED FIXED** |
| **No Plaintext Fallback on Real Devices** | Verified `SecureStorageFactory.kt:55-62` throws `SecureStorageUnavailableException` on real devices; plaintext fallback restricted to `Build.FINGERPRINT == "robolectric"`. | **VERIFIED FIXED** |
| **No Sensitive PII in Release Logs** | Verified `CrashLogStore.kt:51-61`, `FirestoreErrorHandler.kt:35-74`, `proguard-rules.pro:15-20`. Note: `GroupJamRepository.kt:85,104` and `CloudLyricsRepository.kt:140` still log `Log.w` exception messages without redaction (Low risk). | **VERIFIED FIXED** *(minor Low note)* |
| **Network Allowlists & TLS Config** | `aapt2 dump xmltree` on `app-debug.apk` verified `usesCleartextTraffic=false`, `networkSecurityConfig=@0x7f130005`, `res/xml/network_security_config.xml` present. `SafeUrlValidator.kt` allowlists verified via 6/6 unit tests. | **VERIFIED FIXED** |
| **Exported Component Permissions** | `aapt2 dump xmltree` verified `allowBackup=false`; `JHMusicDownloadService`, `CommuteAlarmService`, `FileProvider`, `JHMusicWidgetProvider` all `exported=false`; `JHMusicPlaybackService` (`exported=true`) hardened with UID + command + URI allowlist checks. Note: `ComponentActivity` & `PreviewActivity` appear `exported=true` in `app-debug.apk` solely from `debugImplementation(libs.androidx.compose.ui.test.manifest / tooling)` and are excluded from release builds. | **VERIFIED FIXED** |

---

## 6. External Configuration Checklist (Source Code vs. External Consoles)

### Verified in Source Code (Complete)
- [x] `firebase-appcheck-debug` isolated to `debugImplementation` and `src/debug`
- [x] `.gitignore` ignores all keystores, `.env*`, and service-account JSONs
- [x] `.github/workflows/build-apk.yml` fails closed on missing release keystore / passwords / SHA-256
- [x] `UpdateManifestVerifier` Ed25519 / ECDSA P-256 verifier implemented in client
- [x] `firestore.rules` hardened and validated (23/23 emulator tests)

### Required External Actions (NOT Verifiable from Workspace — Owner Must Complete)
- [ ] **GitHub Actions Secrets (`janiruhansaga/Music.app` -> Settings -> Secrets -> Actions):**
  - `RELEASE_KEYSTORE_BASE64` (dedicated production `.jks` with alias `upload`)
  - `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_PASSWORD`
  - `RELEASE_SIGNING_CERT_SHA256` (production upload/Play App Signing certificate SHA-256)
  - `UPDATE_MANIFEST_PUBLIC_KEY` (Base64 X.509 SPKI Ed25519 or ECDSA P-256 public key)
  - `GOOGLE_SERVICES_JSON` (if `app/google-services.json` is excluded from remote repo)
- [ ] **Release Keystore Generation & Offline Custody:** Ensure the production upload keystore is distinct from `debug.keystore`, backed up offline in an encrypted vault, and never committed to Git.
- [ ] **Update Manifest Signing:** Generate an offline Ed25519 keypair, sign `"$versionCode\n$versionName\n$downloadUrl\n$sha256"` for each release, and publish `sha256` + `signature` in `update/version.json` (and `https://janiruhansaga.com/version.json`).
- [ ] **Firebase Console SHA-256 Fingerprints:** In Firebase Console -> Project Settings -> Android App (`com.aistudio.hidaramusic.vqmtxr`), register only genuine debug and production release SHA-1/SHA-256 fingerprints; remove any stale/test fingerprints.
- [ ] **Firebase App Check Release Provider:**
  - If distributing via Google Play: link Play Integrity in Firebase Console & Google Play Console and set GitHub Actions repository variable `APPCHECK_RELEASE_PROVIDER=play_integrity`.
  - If sideloading outside Google Play: verify reCAPTCHA Enterprise / Fraud Defense site key (`recaptcha_site_key` in `firebase_applet_config.xml`) matches Firebase Console App Check and confirm verified requests > 0% in App Check metrics on a real release build.
- [ ] **Historical Git Secret Scrubbing:** Run `git-filter-repo` on a mirror clone of `janiruhansaga/Music.app` to purge any historically committed `debug.keystore`, `debug.keystore.base64`, `.jks`, or `.env` files, then force-push cleaned history.
- [ ] **Previously Exposed Credential Rotation:** Rotate any API keys, tokens, or passwords that were ever committed in Git history or `.env` files prior to remediation.

---

## 7. Regression Testing Status

### Automated JVM / Robolectric Suite (Executed & Verified)
- **Command:** `./gradlew :app:testDebugUnitTest --no-daemon` -> **BUILD SUCCESSFUL — 43/43 tests passed across 13 suites (0 failures, 0 errors, 0 skipped)**:
  - `ExampleUnitTest` (1/1), `ExampleRobolectricTest` (1/1)
  - `FirebaseAiErrorMapperTest` (6/6), `AppCheckInitTest` (4/4)
  - `AppUpdateCheckerTest` (4/4), `UpdateManifestVerifierTest` (2/2)
  - `Media3QueueAutoplayTest` (2/2), `SongDeduplicatorTest` (4/4)
  - `Pbkdf2Sha256Test` (2/2), `BackupCryptoAndDowngradeTest` (5/5)
  - `ChatLockSecurityTest` (3/3), `SafeUrlValidatorTest` (6/6), `CrashLogAndStorageSecurityTest` (3/3)
- **Release Compilation:** `./gradlew :app:compileReleaseKotlin --no-daemon` -> **BUILD SUCCESSFUL**.

### Feature Regression Matrix (Honest Device vs. Automated Separation)

| Feature | Automated / Static Evidence | Physical Device / Emulator Runtime QA |
|---|---|---|
| Music playback & background Media3 | `Media3QueueAutoplayTest` (2/2), `SongDeduplicatorTest` (4/4), `JHMusicPlaybackService` verified | **NOT EXECUTED ON DEVICE** |
| Playlists (local & public) | `firestore.test.js` public playlist & save deduplication passed | **NOT EXECUTED ON DEVICE** |
| Search (YouTube Music / Nominatim) | Compiles cleanly; `SafeUrlValidator` & `PlaceSearchClient` verified | **NOT EXECUTED ON DEVICE** |
| Chat (DMs, photos, voice, View-Once, vault) | `ChatLockSecurityTest` (3/3), `firestore.test.js` chat tests passed | **NOT EXECUTED ON DEVICE** |
| Communities & Official Community | `firestore.test.js` Tests 9 & 20 passed | **NOT EXECUTED ON DEVICE** |
| Group Jam | `firestore.test.js` Group Jam & Test 23 passed | **NOT EXECUTED ON DEVICE** |
| Cloud Chat Backup & Restore | `BackupCryptoAndDowngradeTest` (5/5), `Pbkdf2Sha256Test` (2/2) passed | **NOT EXECUTED ON DEVICE** |
| Notifications | `ChatNotificationMonitor` code verified (`VISIBILITY_PRIVATE`, sign-out cancel) | **NOT EXECUTED ON DEVICE** |
| Authentication (Google Sign-In / Credential Manager) | Compiles cleanly; `AccountSessionLifecycleManager` wired in `JHMusicRootScreen` | **NOT EXECUTED ON DEVICE** |
| App Updates | `AppUpdateCheckerTest` (4/4), `UpdateManifestVerifierTest` (2/2) passed | **NOT EXECUTED ON DEVICE** |
| Story Studio AI / Auto Lyrics (App Check) | `FirebaseAiErrorMapperTest` (6/6), `AppCheckInitTest` (4/4) passed | **NOT EXECUTED ON DEVICE** |

---

## 8. Exact Remaining Risks (Prioritized Before Public Production Release)

1. **HIGH — Unsigned Update Fallback Paths (`AppUpdateChecker.kt:58-77,106-116,347-378` & `build-apk.yml:135`):** Even once `UPDATE_MANIFEST_PUBLIC_KEY` is configured, `evaluateCloudRelease` and `fetchFromGitHubReleases` still emit unsigned `AppUpdateInfo` candidates into `pickHighestUpdate`, `fetchFromGitHubReleases` reads the response body unbounded (`L359`), and CI does not fail closed if `UPDATE_MANIFEST_PUBLIC_KEY` is empty.
2. **MEDIUM — Firestore Rules 1,000-Expression Ceiling (`firestore.rules:783,1076`):** Negative updates on `chat_rooms` and `jam_sessions` currently hit Firestore's 1,000-expression limit. Refactoring branch dispatch is strongly recommended before adding any new fields/actions.
3. **MEDIUM — Missing Server-Side Backup Anti-Downgrade Rule (`firestore.rules:640-648`):** Add `(!existing().encrypted || incoming().encrypted == true)` to prevent a modified client from overwriting an encrypted cloud backup with plaintext.
4. **MEDIUM — Chat Backup Media Count & Size Cap UX (`GoogleDriveChatBackupManager.kt:94,246-248`):** Fresh-device restore prompts cannot display photo/voice sub-counts (read from local DataStore instead of Firestore metadata), and Firestore's 650k Base64 cap prunes older media items on large histories; UI copy also still refers to "Google Drive" though backups are stored in Firestore.
5. **LOW — Defense-in-Depth Hardening:** Local Room metadata columns (`roomId`, `senderId`, `reactionsJson`, timestamps) remain unencrypted in SQLite; `ChatFieldCipher.kt:34` skips literal `"ENC1:"`-prefixed plaintext; `GoogleDriveBackupCrypto.kt:344-350` does not zero derived key bytes; `ChatLockManager.kt:314` uses `.apply()` instead of `.commit()` on lockout updates; `PlaceSearchClient.kt:94,165` uses unbounded `.string()` on Nominatim responses; `GroupJamRepository.kt:85,104` and `CloudLyricsRepository.kt:140` log raw exception messages in `Log.w`.
6. **OPERATIONAL — External Console & Physical Device QA Gate:** Production release must remain **HELD** until Section 6 external configurations are completed and a CI-signed `app-release.apk` is tested end-to-end on physical Android devices (including all 15 Chat Backup/Restore scenarios and live Firebase App Check verified-request metrics).
