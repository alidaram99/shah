#Requires -Version 7
<#
.SYNOPSIS
  One-command release of Shah to GitHub Releases (docs/RELEASE.md).

.DESCRIPTION
  secret guard -> version (bump/verify) -> changelog -> remote checks -> testDebugUnitTest ->
  :app:assembleRelease (signed, arm64-v8a) -> apksigner verify + pinned signer -> aapt2 badging ->
  sha256 -> dist/vX.Y.Z/{shah.apk, update.json, SOURCE.txt} -> gh release create.

  -DryRun does everything except changing git (no bump commit) and the `gh release create` call.
  The script never reads or prints the signing passwords; Gradle reads signing.properties itself.

.EXAMPLE
  pwsh tools/release/publish.ps1 -DryRun
  pwsh tools/release/publish.ps1 -Bump patch     # bumps + commits locally; push, then run again without -Bump
  pwsh tools/release/publish.ps1                 # publishes the version in version.properties
#>
[CmdletBinding()]
param(
    [ValidateSet('none', 'patch', 'minor', 'major')]
    [string]$Bump = 'none',
    [switch]$DryRun,
    [string]$Repo = 'alidaram99/shah',
    # Path to signing.properties. Default: <repo>/private/signing, then <main checkout>/private/signing.
    [string]$SigningProperties,
    [string]$JavaHome,
    # Let Gradle use the network (default: --offline, the toolchain cache is complete).
    [switch]$Online,
    # Skip the GitHub read-only checks (no network at all). Only allowed with -DryRun.
    [switch]$NoNetwork
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$PSNativeCommandUseErrorActionPreference = $false

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$Mode = if ($DryRun) { 'DRY RUN' } else { 'PUBLISH' }
$script:Warnings = [System.Collections.Generic.List[string]]::new()

function Step([string]$m) { Write-Host "`n==> $m" -ForegroundColor Cyan }
function Info([string]$m) { Write-Host "    $m" }
function Warn([string]$m) { $script:Warnings.Add($m); Write-Host "    WARNING: $m" -ForegroundColor Yellow }
function Fail([string]$m) { Write-Host "`nREFUSED: $m" -ForegroundColor Red; exit 1 }
function Invoke-Git { & git.exe -C $RepoRoot @args }

if ($NoNetwork -and -not $DryRun) { Fail '-NoNetwork is only allowed with -DryRun.' }
if ($DryRun -and $Bump -ne 'none') { Warn "-Bump $Bump is not applied in a dry run; building the current version." }

# ----------------------------------------------------------------------------------------------- secrets
function Assert-NoSecrets {
    Step 'Secret guard (tracked, untracked-not-ignored, and history)'
    $tracked = @(Invoke-Git ls-files)
    $untracked = @(Invoke-Git ls-files --others --exclude-standard)
    $history = @(Invoke-Git log --all --pretty=format: --name-only | Where-Object { $_ } | Sort-Object -Unique)
    $badPath = '(^|/)private/|\.(jks|keystore|p12|pfx|pem|key|dpapi)$|(^|/)signing\.properties$|(^|/)keystore\.properties$'
    $hits = @()
    $hits += $tracked | Where-Object { $_ -match $badPath } | ForEach-Object { "tracked: $_" }
    $hits += $untracked | Where-Object { $_ -match $badPath } | ForEach-Object { "untracked, NOT ignored: $_" }
    $hits += $history | Where-Object { $_ -match $badPath } | ForEach-Object { "in git history: $_" }
    foreach ($f in @($tracked + $untracked) | Where-Object { $_ -like '*.properties' }) {
        $p = Join-Path $RepoRoot $f
        if ((Test-Path $p) -and (Select-String -Path $p -Pattern '^\s*(storePassword|keyPassword)\s*[=:]' -Quiet)) {
            $hits += "password key in properties file: $f"
        }
    }
    # The ignore rules themselves must cover the signing material.
    foreach ($probe in 'private/signing/signing.properties', 'private/signing/shah-release.jks', 'x/any.jks') {
        Invoke-Git check-ignore -q --no-index $probe
        if ($LASTEXITCODE -ne 0) { $hits += ".gitignore does not ignore $probe" }
    }
    if ($hits.Count -gt 0) { Fail ("secrets would be in the repo:`n  " + ($hits -join "`n  ")) }
    Info "OK: $($tracked.Count) tracked + $($untracked.Count) untracked files and history checked; private/, *.jks and signing.properties are ignored."
}

# ----------------------------------------------------------------------------------------------- version
$VersionFile = Join-Path $RepoRoot 'version.properties'
function Read-Version {
    $map = @{}
    foreach ($line in Get-Content $VersionFile) {
        if ($line -match '^\s*([A-Za-z]+)\s*=\s*(.*?)\s*$') { $map[$Matches[1]] = $Matches[2] }
    }
    if ($map['versionName'] -notmatch '^\d+\.\d+\.\d+$') { Fail "version.properties: versionName '$($map['versionName'])' is not MAJOR.MINOR.PATCH" }
    if ($map['versionCode'] -notmatch '^\d+$' -or [long]$map['versionCode'] -le 0) { Fail 'version.properties: versionCode must be a positive integer' }
    [pscustomobject]@{ Name = $map['versionName']; Code = [long]$map['versionCode'] }
}
function Get-BumpedName([string]$name, [string]$kind) {
    $a = $name.Split('.') | ForEach-Object { [int]$_ }
    switch ($kind) {
        'major' { "$($a[0] + 1).0.0" }
        'minor' { "$($a[0]).$($a[1] + 1).0" }
        'patch' { "$($a[0]).$($a[1]).$($a[2] + 1)" }
    }
}

# ----------------------------------------------------------------------------------------------- changelog
function Read-Changelog([string]$version) {
    $path = Join-Path $RepoRoot 'CHANGELOG.md'
    if (-not (Test-Path $path)) { Fail 'CHANGELOG.md is missing' }
    $lines = Get-Content $path -Encoding utf8
    $notes = @{ ar = [System.Collections.Generic.List[string]]::new(); en = [System.Collections.Generic.List[string]]::new() }
    $inVersion = $false; $lang = $null; $found = $false
    foreach ($l in $lines) {
        if ($l -match '^##\s+(\d+\.\d+\.\d+)\b') { $inVersion = ($Matches[1] -eq $version); if ($inVersion) { $found = $true }; $lang = $null; continue }
        if (-not $inVersion) { continue }
        if ($l -match '^###\s+(ar|en)\s*$') { $lang = $Matches[1]; continue }
        if ($l -match '^###\s') { $lang = $null; continue }
        if ($lang -and $l -match '^\s*[-*]\s+(.+?)\s*$') { $notes[$lang].Add($Matches[1]) }
    }
    if (-not $found) { Fail "CHANGELOG.md has no '## $version' section" }
    foreach ($k in 'ar', 'en') {
        if ($notes[$k].Count -lt 1) { Fail "CHANGELOG.md ## $version has no '### $k' bullets" }
        if ($notes[$k].Count -gt 5) { Fail "CHANGELOG.md ## $version '### $k' has $($notes[$k].Count) bullets; the update sheet shows at most 5" }
    }
    $notes
}

# ----------------------------------------------------------------------------------------------- toolchain
function Resolve-Toolchain {
    Step 'Toolchain'
    $jh = if ($JavaHome) { $JavaHome } elseif ($env:JAVA_HOME) { $env:JAVA_HOME } else { Join-Path $env:LOCALAPPDATA 'Chesskey\toolchain\jdk-17.0.21.1+2' }
    if (-not (Test-Path (Join-Path $jh 'bin\java.exe'))) { Fail "JDK not found at $jh (pass -JavaHome)" }
    $env:JAVA_HOME = $jh
    $env:PATH = (Join-Path $jh 'bin') + [IO.Path]::PathSeparator + $env:PATH

    $sdk = $env:ANDROID_HOME
    $lp = Join-Path $RepoRoot 'local.properties'
    if (-not $sdk -and (Test-Path $lp)) {
        $line = Select-String -Path $lp -Pattern '^sdk\.dir=(.*)$' | Select-Object -First 1
        if ($line) { $sdk = $line.Matches[0].Groups[1].Value -replace '\\:', ':' -replace '\\\\', '\' }
    }
    if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Chesskey\toolchain\android-sdk' }
    $bt = Get-ChildItem (Join-Path $sdk 'build-tools') -Directory | Sort-Object { [version]($_.Name -replace '-.*$', '') } | Select-Object -Last 1
    if (-not $bt) { Fail "no Android build-tools under $sdk" }
    $script:ApkSigner = Join-Path $bt.FullName 'apksigner.bat'
    $script:Aapt2 = Join-Path $bt.FullName 'aapt2.exe'
    foreach ($t in $script:ApkSigner, $script:Aapt2) { if (-not (Test-Path $t)) { Fail "missing $t" } }
    Info "JAVA_HOME=$jh"
    Info "build-tools $($bt.Name)"
}

function Resolve-Signing {
    if ($SigningProperties) { $p = $SigningProperties }
    else {
        $p = Join-Path $RepoRoot 'private\signing\signing.properties'
        if (-not (Test-Path $p)) {
            $common = (Invoke-Git rev-parse --path-format=absolute --git-common-dir).Trim()
            $p = Join-Path (Split-Path $common -Parent) 'private\signing\signing.properties'
        }
    }
    if (-not (Test-Path $p)) { Fail "signing.properties not found ($p). Refusing to build an unsigned release." }
    (Resolve-Path $p).Path
}

function Invoke-Gradle([string[]]$tasks, [string[]]$extra = @()) {
    $gradleArgs = @('--no-daemon') + $(if ($Online) { @() } else { @('--offline') }) + $tasks + $extra
    Push-Location $RepoRoot
    try {
        & (Join-Path $RepoRoot 'gradlew.bat') @gradleArgs 2>&1 | ForEach-Object {
            $s = "$_"
            if ($s -match 'BUILD (SUCCESSFUL|FAILED)|FAILED|tests completed|error:|^e: |What went wrong|Shah:') { Info $s }
        }
        if ($LASTEXITCODE -ne 0) { Fail "gradle $($tasks -join ' ') failed (exit $LASTEXITCODE)" }
    } finally { Pop-Location }
}

# =============================================================================================== main
Write-Host "Shah release ($Mode) - repo $Repo - $RepoRoot"
Assert-NoSecrets

Step 'Version'
$v = Read-Version
if ($Bump -ne 'none') {
    $newName = Get-BumpedName $v.Name $Bump
    $newCode = $v.Code + 1
    if ($DryRun) {
        Info "would bump $($v.Name) ($($v.Code)) -> $newName ($newCode) [not applied]"
    } else {
        if (Invoke-Git status --porcelain) { Fail 'working tree is not clean; commit or stash before -Bump' }
        (Get-Content $VersionFile) -replace '^versionName=.*$', "versionName=$newName" -replace '^versionCode=.*$', "versionCode=$newCode" |
            Set-Content $VersionFile -Encoding utf8NoBOM
        Invoke-Git add version.properties | Out-Null
        Invoke-Git commit -q -m "Release v$newName" | Out-Null
        if ($LASTEXITCODE -ne 0) { Fail 'could not commit the version bump' }
        Info "bumped to $newName ($newCode) and committed locally"
        $v = Read-Version
    }
}
$Tag = "v$($v.Name)"
Info "versionName=$($v.Name) versionCode=$($v.Code) tag=$Tag"

$dirty = Invoke-Git status --porcelain
if ($dirty) {
    if ($DryRun) { Warn 'working tree has uncommitted changes (a real publish refuses this)' }
    else { Fail "working tree is not clean:`n$dirty" }
}
$Commit = (Invoke-Git rev-parse HEAD).Trim()
Info "commit $Commit"

Step 'Changelog'
$notes = Read-Changelog $v.Name
Info "ar: $($notes.ar.Count) bullet(s), en: $($notes.en.Count) bullet(s)"

Step 'Remote checks (read-only)'
if (Invoke-Git tag -l $Tag) { Fail "tag $Tag already exists locally" }
if ($NoNetwork) {
    Warn 'skipped GitHub checks (-NoNetwork)'
} else {
    $gh = Get-Command gh -ErrorAction SilentlyContinue
    if (-not $gh) { if ($DryRun) { Warn 'gh CLI not found' } else { Fail 'gh CLI not found' } }
    $repoJson = if ($gh) { gh repo view $Repo --json visibility,defaultBranchRef 2>$null } else { $null }
    if ($LASTEXITCODE -ne 0 -or -not $repoJson) {
        if ($DryRun) { Warn "GitHub repo $Repo not found or not accessible (expected before the first release)" }
        else { Fail "GitHub repo $Repo not found. Create it (public) and push this commit first." }
    } else {
        $repoInfo = $repoJson | ConvertFrom-Json
        if ($repoInfo.visibility -ne 'PUBLIC') { Fail "repo $Repo is $($repoInfo.visibility); the stable download link needs a PUBLIC repo" }
        gh release view $Tag --repo $Repo *> $null
        if ($LASTEXITCODE -eq 0) { Fail "release $Tag already exists on $Repo" }
        gh api "repos/$Repo/commits/$Commit" --silent *> $null
        if ($LASTEXITCODE -ne 0) {
            if ($DryRun) { Warn "commit $Commit is not on GitHub yet (a real publish refuses this)" }
            else { Fail "commit $Commit is not on $Repo. Push it first (the GPL source link must point at it), then run again." }
        }
    }
    try {
        $prev = Invoke-RestMethod -Uri "https://github.com/$Repo/releases/latest/download/update.json" -TimeoutSec 20
        Info "latest published: $($prev.versionName) ($($prev.versionCode))"
        if ([long]$prev.versionCode -ge $v.Code) { Fail "versionCode $($v.Code) is not above the published $($prev.versionCode); use -Bump" }
    } catch {
        $code = $null
        try { $code = [int]$_.Exception.Response.StatusCode } catch { }
        if ($code -eq 404) { Info 'no published update.json yet (first release)' }
        elseif ($DryRun) { Warn "could not read the published update.json: $($_.Exception.Message)" }
        else { Fail "could not read the published update.json: $($_.Exception.Message)" }
    }
}

Resolve-Toolchain
$Signing = Resolve-Signing
Info "signing.properties: $Signing (contents not read by this script)"

Step 'Tests: testDebugUnitTest (all modules)'
Invoke-Gradle @('testDebugUnitTest')

Step 'Build: :app:assembleRelease (arm64-v8a, signed)'
$out = Join-Path $RepoRoot 'app\build\outputs\apk\release'
Remove-Item (Join-Path $out '*.apk') -ErrorAction SilentlyContinue
Invoke-Gradle @(':app:assembleRelease') @("-Pshah.signing=$Signing")
$built = Join-Path $out 'app-release.apk'
if (-not (Test-Path $built)) {
    if (Test-Path (Join-Path $out 'app-release-unsigned.apk')) { Fail 'Gradle produced an UNSIGNED APK; check signing.properties' }
    Fail "no APK at $built"
}

Step 'apksigner verify'
$sigOut = & $script:ApkSigner verify --verbose --print-certs $built 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -notmatch '^WARNING: META-INF' }
$sigExit = $LASTEXITCODE
$sigOut | Where-Object { $_ -match '^Verifies|Verified using v[23] |Number of signers|certificate DN|certificate SHA-256|key size' } | ForEach-Object { Info $_ }
if ($sigExit -ne 0 -or -not ($sigOut -match '^Verifies$')) { Fail 'apksigner verify failed' }
if (-not ($sigOut -match 'Verified using v2 scheme \(APK Signature Scheme v2\): true')) { Fail 'APK is not v2-signed' }
if (-not ($sigOut -match 'Number of signers: 1')) { Fail 'expected exactly one signer' }
$certLine = $sigOut | Where-Object { $_ -match 'Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})' } | Select-Object -First 1
$SignerSha = ([regex]::Match($certLine, '([0-9a-f]{64})')).Value
$pinFile = Join-Path $PSScriptRoot 'signer-sha256.txt'
$pinned = ((Get-Content $pinFile | Where-Object { $_ -match '^[0-9a-f]{64}$' }) | Select-Object -First 1)
if (-not $pinned) { Fail "no pinned certificate digest in $pinFile" }
if ($SignerSha -ne $pinned) { Fail "signer $SignerSha != pinned $pinned. Updates must be signed with the same key; refusing." }
Info "signer matches pinned certificate ($pinFile)"

Step 'aapt2 badging'
$badging = & $script:Aapt2 dump badging $built 2>&1 | ForEach-Object { "$_" }
$pkgLine = $badging | Where-Object { $_ -like 'package:*' } | Select-Object -First 1
$abiLine = $badging | Where-Object { $_ -like 'native-code:*' } | Select-Object -First 1
Info $pkgLine; Info $abiLine
if ($pkgLine -notmatch "name='io\.miro\.shah'") { Fail 'applicationId is not io.miro.shah' }
if ($pkgLine -notmatch "versionCode='$($v.Code)'") { Fail 'APK versionCode differs from version.properties' }
if ($pkgLine -notmatch "versionName='$([regex]::Escape($v.Name))'") { Fail 'APK versionName differs from version.properties' }
if ($abiLine -ne "native-code: 'arm64-v8a'") { Fail "expected arm64-v8a only, got: $abiLine" }

Step "Assets -> dist\$Tag"
$dist = Join-Path $RepoRoot "dist\$Tag"
if (Test-Path $dist) { Remove-Item $dist -Recurse -Force }
New-Item -ItemType Directory -Force $dist | Out-Null
$apk = Join-Path $dist 'shah.apk'
Copy-Item $built $apk
$size = (Get-Item $apk).Length
$sha = (Get-FileHash $apk -Algorithm SHA256).Hash.ToLowerInvariant()
$apkUrl = "https://github.com/$Repo/releases/download/$Tag/shah.apk"
$manifest = [ordered]@{
    schema                  = 1
    applicationId           = 'io.miro.shah'
    versionName             = $v.Name
    versionCode             = $v.Code
    minSupportedVersionCode = 0
    minSdk                  = 26
    publishedAt             = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
    apk                     = [ordered]@{ url = $apkUrl; size = $size; sha256 = $sha; signerSha256 = $SignerSha }
    notes                   = [ordered]@{ ar = @($notes.ar); en = @($notes.en) }
    source                  = "https://github.com/$Repo/tree/$Tag"
}
$utf8 = [System.Text.UTF8Encoding]::new($false)
[IO.File]::WriteAllText((Join-Path $dist 'update.json'), ($manifest | ConvertTo-Json -Depth 5) + "`n", $utf8)

# Mirror of UpdateManifestParser's rules, so a bad manifest never ships.
$check = Get-Content (Join-Path $dist 'update.json') -Raw -Encoding utf8 | ConvertFrom-Json
if ($check.apk.sha256 -cnotmatch '^[0-9a-f]{64}$' -or $check.apk.size -le 0 -or $check.apk.url -notlike 'https://*' -or
    $check.versionCode -ne $v.Code -or $check.applicationId -ne 'io.miro.shah') { Fail 'update.json failed self-check' }

$sourceNote = @"
Shah (شاه) $Tag - free software, GNU General Public License v3.0 or later.

Corresponding source for this build:
  https://github.com/$Repo/tree/$Tag   (commit $Commit)
  GitHub also attaches "Source code (zip)" and "Source code (tar.gz)" of that tag to this release.

Includes Stockfish 15.1 (GPLv3): vendored source in core/engine/src/main/cpp/stockfish/src/,
licence and authors in third_party/stockfish/ (the NNUE network file is documented there).
Other third-party licences: third_party/.

Build: :app:assembleRelease, arm64-v8a, versionCode $($v.Code).
shah.apk SHA-256: $sha
Signing certificate SHA-256: $SignerSha
"@
[IO.File]::WriteAllText((Join-Path $dist 'SOURCE.txt'), $sourceNote + "`n", $utf8)

$releaseNotes = @"
## شاه $($v.Name)
$(($notes.ar | ForEach-Object { "- $_" }) -join "`n")

## Shah $($v.Name)
$(($notes.en | ForEach-Object { "- $_" }) -join "`n")

**Install / تثبيت:** https://github.com/$Repo/releases/latest/download/shah.apk (Android 8+, arm64)

- SHA-256: ``$sha``
- Signing certificate SHA-256: ``$SignerSha``
- Source (GPL-3.0-or-later): see SOURCE.txt
"@
$notesFile = Join-Path $dist 'RELEASE-NOTES.md'   # used for the release body, not uploaded
[IO.File]::WriteAllText($notesFile, $releaseNotes + "`n", $utf8)

$assets = @('shah.apk', 'update.json', 'SOURCE.txt') | ForEach-Object { Join-Path $dist $_ }
foreach ($a in $assets) { if ((Split-Path $a -Leaf) -match '\.(jks|keystore|properties|p12|pem|key)$') { Fail "asset $a looks like a secret" } }

Info ("shah.apk    {0:N0} bytes ({1:N1} MiB)" -f $size, ($size / 1MB))
Info "sha256      $sha"
Info "update.json $(Join-Path $dist 'update.json')"
Info "SOURCE.txt  $(Join-Path $dist 'SOURCE.txt')"

$ghArgs = @('release', 'create', $Tag) + $assets + @('--repo', $Repo, '--title', "Shah $($v.Name)", '--notes-file', $notesFile, '--target', $Commit, '--latest')
Step 'GitHub release'
if ($DryRun) {
    Info ('DRY RUN - would run: gh ' + (($ghArgs | ForEach-Object { if ($_ -match '\s') { "`"$_`"" } else { $_ } }) -join ' '))
} else {
    Assert-NoSecrets
    & gh @ghArgs
    if ($LASTEXITCODE -ne 0) { Fail 'gh release create failed' }
    Start-Sleep -Seconds 3
    $live = Invoke-RestMethod -Uri "https://github.com/$Repo/releases/latest/download/update.json" -TimeoutSec 30
    if ($live.apk.sha256 -ne $sha) { Warn 'latest/download/update.json does not show the new release yet (CDN delay?)' }
    else { Info "live: https://github.com/$Repo/releases/latest/download/shah.apk -> $Tag" }
}

Write-Host ''
if ($script:Warnings.Count) { Write-Host "Finished with $($script:Warnings.Count) warning(s):" -ForegroundColor Yellow; $script:Warnings | ForEach-Object { Write-Host "  - $_" -ForegroundColor Yellow } }
Write-Host "$Mode OK: Shah $($v.Name) ($($v.Code))" -ForegroundColor Green
