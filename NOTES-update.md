# NOTES — `:core:update` + release tooling (wave 2, branch `wave2/update`)

Distribution = GitHub Releases on the public repo `alidaram99/shah` (not created yet — CTO does the first release).
Full procedure and rationale: [`docs/RELEASE.md`](docs/RELEASE.md).

## What is here

| Path | What |
|---|---|
| `core/update/…/UpdateManifest.kt` | `update.json` model (schema 1), `UpdateManifestParser` (strict validation), `VersionName`, `VersionPolicy`. |
| `core/update/…/UpdateState.kt` | `UpdateState` (Idle, Disabled, Checking, UpToDate, Available(update, shouldPrompt), Downloading(progress), Verifying, ReadyToInstall(needsInstallPermission), Installing, Failed(reason, update, userInitiated)), `UpdateInfo` (`notesFor(lang)`), `UpdateFailure` with `kind` NETWORK/SAFETY/STORAGE/OTHER → SCREENS.md §9 copy. |
| `core/update/…/ManifestClient.kt` | OkHttp GET of `releases/latest/download/update.json` (follows the CDN redirect). 404 → no release (= up to date); 429 / 403+`X-RateLimit-Remaining: 0` → `RateLimited(retryAt)` from Retry-After / X-RateLimit-Reset / 1 h; IOException → Offline; 64 KiB cap. |
| `core/update/…/ApkDownloader.kt` | Streams to `cacheDir/updates/shah-<code>.apk.part` hashing as it goes; resumes with Range (re-hashes the prefix; falls back to a full download if the server ignores/rejects Range); free-space check (+30 MB); renames to `.apk` only when size **and** SHA-256 match, else deletes. `cleanup()` drops APKs ≤ installed version. |
| `core/update/…/UpdateController.kt` | The state machine. Non-suspending API for a ViewModel: `state`, `whatsNew`, `onAppStart()`, `checkNow()`, `startDownload()`, `cancelDownload()`, `install()`, `later()`, `onResume()`, `acknowledgeWhatsNew()`, `autoCheckEnabled`. Suspend twins (`check`, `downloadAndVerify`, `installNow`) for tests. Rules from SCREENS.md §9: auto check ≤ every 24 h, "Later" snoozes that version 3 days, required (`minSupportedVersionCode`) cannot be dismissed, "what's new" once after the update. |
| `core/update/…/android/PackageInstallerApkInstaller.kt` | Archive check before install (package, versionCode, **signer == installed app's signer** and == manifest `signerSha256`), PackageInstaller session install, status via the manifest-declared **non-exported** `InstallStatusReceiver` (no spoofed status / intent injection from other apps), `USER_ACTION_NOT_REQUIRED` on 31+, ACTION_VIEW + FileProvider fallback. `InstallPermission.settingsIntent()` for the "Install unknown apps" step. |
| `core/update/…/android/AndroidUpdates.kt` | Factory + `SharedPrefsUpdateStore`. |
| `core/update/src/main/res/values{,-ar}/strings.xml` | All U1/U2 copy from SCREENS.md §9 (AR+EN), incl. the permission explainer. |
| `app/…/update/AppUpdates.kt` | Process-wide controller (debug builds: disabled, their id is `io.miro.shah.debug`). `MainActivity` calls `onAppStart()` (first create) and `onResume()`. |
| `app/src/main/AndroidManifest.xml` | `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, FileProvider `${applicationId}.updates` → `res/xml/update_paths.xml` (`cache/updates/` only). |
| `version.properties` | **Single source** of versionName/versionCode (Gradle + publish script). |
| `app/build.gradle.kts` | Reads version.properties; BuildConfig `RELEASE_APPLICATION_ID`, `UPDATE_MANIFEST_URL` (override `-Pshah.updateManifestUrl`); release signing from signing.properties (`-Pshah.signing` › `SHAH_SIGNING` › `<repo>/private/signing/` › main checkout's `private/signing/` for worktrees), v2+v3 only; unsigned + warning if absent. |
| `tools/release/publish.ps1` | One command; `-DryRun`. See docs/RELEASE.md. |
| `tools/release/signer-sha256.txt` | Pinned **public** certificate digest; publish refuses another signer. |
| `CHANGELOG.md` | Per-version `### ar` / `### en` bullets → update.json notes + release body. |

## Decisions

- **update.json asset, not the GitHub REST API** — the API's 60 req/h/IP unauthenticated limit breaks behind carrier
  NAT, and it has no place for SHA-256 / signer / bilingual notes / min-supported. Asset downloads go through the CDN.
- **OkHttp, not DownloadManager** — app-private cache, hashing while streaming, Range resume, fully testable with
  MockWebServer. Consequence: the download lives as long as the process (see "Not done").
- **No androidx in `:core:update`** — the offline Gradle cache can't resolve androidx.core's transitive deps for a
  library alone; framework APIs are enough, FileProvider URIs are injected from `:app`.

## Tests (JVM, `:core:update:testDebugUnitTest`) — 46

- `VersionAndManifestTest` (8): version-name ordering, versionCode policy, required updates, parsing (unknown fields
  ignored, round-trip), 13 rejection cases (package, sha format/case, http, size, schema, minSupported…), notes fallback/cap.
- `NetworkTest` (18, MockWebServer): redirect, 404, 429 Retry-After, 403 X-RateLimit-Reset, default cooldown, 5xx,
  offline, dropped connection, invalid/oversized manifest; download OK + progress, **SHA mismatch rejected and file
  deleted**, oversize body, truncated → `.part` kept → Range resume, server ignoring Range, stale wrong prefix,
  storage, reuse verified file, cleanup.
- `UpdateControllerTest` (20): full happy path to Installing, progress states, up-to-date/no-release, quiet offline
  launch check, rate-limit pause, 24 h auto interval + switch, Later 3-day snooze per version, required undismissable,
  SHA mismatch → SAFETY and never installs, foreign signer rejected pre-install, system signature conflict, permission
  flow resuming on `onResume`, cancelled install, retry after failure, minSdk, what's-new once, disabled build, the
  non-suspending API.

## Not done / for later

- **No UI** (U1 sheet, Settings row, Today "what's new" card) — UI wave; strings and API are ready.
- "Continue in background" with a system notification needs a foreground worker (WorkManager `setForeground`);
  today the download continues while the process lives, and a killed download resumes from `.part` next time.
- Not exercised on a device: PackageInstaller session, permission round-trip, signer read of an archive. Needs two
  signed builds (0.1.0 → 0.1.1) on the phone/emulator after the first release.
- **Repo root has no `LICENSE`/`COPYING`** (GPL-3.0-or-later per ARCHITECTURE) — add before the repo goes public.
- `CHANGELOG.md` 0.1.0 bullets are a draft — the CTO should edit them to match what 0.1.0 actually ships.
- Release APK is ~37 MiB (ARCHITECTURE estimates ≈35 MiB).

## Dry run (2026-12-06, commit 2c7e4ee, `pwsh tools/release/publish.ps1 -DryRun`) — DRY RUN OK

- Secret guard OK (211 tracked files + history; a planted untracked `leak.p12` was refused in a separate check).
- `testDebugUnitTest` (all modules): BUILD SUCCESSFUL. `:app:assembleRelease`: BUILD SUCCESSFUL.
- apksigner: `Verifies`; v2 true, v3 true; 1 signer `CN=Shah, O=Miro`, RSA 4096,
  cert SHA-256 `798662f530c3a5ed42bd1df9072c8b59162a552b248d63361a8c068087c771f3` = pinned.
- aapt2: `io.miro.shah` versionCode 1 / 0.1.0, native-code `arm64-v8a` only.
- `shah.apk` 39,209,361 bytes (37.4 MiB), SHA-256 `42f1b4e3a1246e27188e097519d1c60dc0af65db262c1bada7ab2fe8da548d42`.
- Only warning: repo `alidaram99/shah` does not exist yet (expected). The `gh release create` call was printed, not run.
