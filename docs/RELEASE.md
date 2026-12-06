# Releasing Shah

Distribution is **GitHub Releases on the public repo `alidaram99/shah`**: no store, no server we run.

| | |
|---|---|
| First install (stable link) | https://github.com/alidaram99/shah/releases/latest/download/shah.apk |
| In-app update manifest | https://github.com/alidaram99/shah/releases/latest/download/update.json |
| Per-release APK (in the manifest) | `https://github.com/alidaram99/shah/releases/download/vX.Y.Z/shah.apk` |

Every release has three assets: `shah.apk`, `update.json`, `SOURCE.txt` (GPL note: where this build's source is).

## One command

```powershell
pwsh tools/release/publish.ps1 -DryRun           # everything except git changes and `gh release create`
pwsh tools/release/publish.ps1 -Bump patch       # bump version.properties + local commit "Release vX.Y.Z"
git push                                         # the GPL source link must point at a pushed commit
pwsh tools/release/publish.ps1                   # publish the version in version.properties
```

What it does, in order (any failure stops it with `REFUSED: …`):

1. **Secret guard.** Refuses if `private/`, `*.jks`/`*.keystore`/`*.p12`/`*.pem`/`*.key`, `signing.properties`, or a
   `.properties` file with `storePassword`/`keyPassword` is tracked, untracked-but-not-ignored, or anywhere in git
   history; and checks that `.gitignore` still ignores the signing files. Runs again right before upload.
2. **Version.** `version.properties` is the single source (Gradle reads it too). `-Bump patch|minor|major` raises
   versionName and versionCode+1. Checks: tree clean, tag not taken, `CHANGELOG.md` has `## X.Y.Z` with `### ar` and
   `### en` (1–5 bullets each), the published `update.json` has a lower versionCode, the repo is **public**, and the
   commit exists on GitHub.
3. `testDebugUnitTest` (all modules).
4. `:app:assembleRelease -Pshah.signing=<signing.properties>` → arm64-v8a, v2+v3 signed.
5. `apksigner verify --print-certs`: must verify with one signer whose certificate SHA-256 equals
   `tools/release/signer-sha256.txt` (signature continuity: a different key would strand every installed copy).
6. `aapt2 dump badging`: package `io.miro.shah`, versionCode/Name = `version.properties`, native code `arm64-v8a` only.
7. Writes `dist/vX.Y.Z/` (gitignored): `shah.apk`, `update.json` (sha256, size, url, notes ar/en, signer), `SOURCE.txt`,
   `RELEASE-NOTES.md` (release body).
8. `gh release create vX.Y.Z shah.apk update.json SOURCE.txt --repo alidaram99/shah --target <commit> --latest`, then
   reads `latest/download/update.json` back.

Options: `-Repo`, `-SigningProperties <path>`, `-JavaHome <jdk>`, `-Online` (let Gradle download), `-NoNetwork`
(dry run without GitHub reads).

## First release (CTO, once)

1. Make sure a GPL `LICENSE`/`COPYING` file is at the repo root (not there as of wave 2) and `CHANGELOG.md` `## 0.1.0`
   says what 0.1.0 really contains.
2. `gh repo create alidaram99/shah --public --source C:\projects\shah --push` (code only: `private/` is gitignored and the
   guard checks history). Check on github.com that no personal data is in the tree.
3. `pwsh tools/release/publish.ps1 -DryRun`, read the output, then `pwsh tools/release/publish.ps1`.
4. Open the stable link on the phone; install; Settings › Install unknown apps is asked once by Android.

## Signing

- Keystore: `C:\projects\shah\private\signing\shah-release.jks` (PKCS12, RSA 4096, alias `shah`, CN=Shah, O=Miro,
  valid until 2056-12-06). Passwords only in `private\signing\signing.properties`
  (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`; `storeFile` relative to that file).
- Backup copy (both files): `C:\Users\PREDATOR\AppData\Local\mirokey\default\work\own\chess-academy\private-backup\`.
  Both copies are on the same disk: copy them to a second place you control (USB / password manager). **If the key
  is lost, no existing install can ever be updated** — users would have to uninstall (losing local data) and reinstall.
- Gradle looks for signing.properties at `-Pshah.signing=<path>` › env `SHAH_SIGNING` › `<repo>/private/signing/` ›
  `<main checkout>/private/signing/` (so git worktrees sign too). If none is found, release builds are **unsigned**
  and Gradle prints `Shah: no signing.properties found…`; `publish.ps1` refuses unsigned APKs.
- Never use chesskey's keys. Never commit or print the passwords.

## Why `update.json` (not the GitHub API)

The app reads `releases/latest/download/update.json`, a release asset, instead of `api.github.com/repos/…/releases/latest`:

- **Rate limits.** The REST API allows 60 unauthenticated requests/hour **per IP**; on mobile carrier NAT many phones
  share one IP, so update checks would randomly fail. Release-asset downloads are served by GitHub's CDN and are
  not counted against the API limit. The client still treats 403/429 (Retry-After / X-RateLimit-Reset) as
  "rate limited" and pauses automatic checks until then.
- **Integrity data.** The API has no field for the APK's SHA-256, the signing certificate, `minSupportedVersionCode`
  or Arabic/English notes; `update.json` carries all of them, written by the same script that built the APK.
- **Portability.** The same file can later be served from Cloudflare (or anywhere) by changing one URL
  (`-Pshah.updateManifestUrl=…` at build time).

### `update.json` schema 1

```json
{
  "schema": 1,
  "applicationId": "io.miro.shah",
  "versionName": "0.2.0",
  "versionCode": 2,
  "minSupportedVersionCode": 0,
  "minSdk": 26,
  "publishedAt": "2026-12-12T10:00:00Z",
  "apk": {
    "url": "https://github.com/alidaram99/shah/releases/download/v0.2.0/shah.apk",
    "size": 39209413,
    "sha256": "<64 lowercase hex>",
    "signerSha256": "<64 lowercase hex, certificate>"
  },
  "notes": { "ar": ["…"], "en": ["…"] },
  "source": "https://github.com/alidaram99/shah/tree/v0.2.0"
}
```

The client (`UpdateManifestParser`) rejects: another applicationId, a schema newer than it knows, non-https URL,
size ≤ 0, malformed SHA-256, `minSupportedVersionCode` > `versionCode`. Unknown extra fields are ignored, so new
optional fields can be added without breaking old clients. Set `minSupportedVersionCode` by hand in a release only
when old versions must stop (the sheet then has no "Later").

## How the app updates (`:core:update`)

- Launch check at most every 24 h (Settings › Check automatically), plus Settings › Check for updates.
- `Available` → download with OkHttp into `cacheDir/updates/shah-<code>.apk.part` (resumes with HTTP Range) while
  hashing; renamed to `.apk` only if size and SHA-256 match the manifest, otherwise deleted.
- Before offering Install: the archive must be `io.miro.shah`, the manifest's versionCode, and signed by the
  **same certificate as the installed app** (and the manifest's `signerSha256`).
- Install through a `PackageInstaller` session; status returns to a non-exported receiver. If the
  "Install unknown apps" switch is off, the sheet explains it and opens the setting; on return it continues.
  Fallback: `ACTION_VIEW` + FileProvider (`${applicationId}.updates`, `cache/updates/` only).
- Debug builds (`io.miro.shah.debug`) have the updater disabled.
