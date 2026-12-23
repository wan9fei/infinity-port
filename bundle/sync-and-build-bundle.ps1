# Sync latest code (or download latest GitHub Release), build all 3 mods, and package bundle.
#
# Usage:
#   .\bundle\sync-and-build-bundle.ps1                       # pull origin/main, run tests, build bundle
#   .\bundle\sync-and-build-bundle.ps1 -SkipTests            # faster local build (assemble only)
#   .\bundle\sync-and-build-bundle.ps1 -SkipPull -AllowDirty # build from current uncommitted files
#   .\bundle\sync-and-build-bundle.ps1 -FromGitHubRelease    # download latest GitHub bundle-latest release
#   .\bundle\sync-and-build-bundle.ps1 -SyncToPcl            # also update local PCL single-mod jars

param(
    [switch]$SkipPull,
    [switch]$AllowDirty,
    [switch]$SkipTests,
    [switch]$FromGitHubRelease,
    [switch]$SyncToPcl,
    [string]$RelayDir   = "",
    [string]$PclModsDir = "D:\.MinecraftJHJack\PCL.PCL2\.minecraft\versions\26.3-Fabric-hsds\mods",
    [string]$Output     = "$PSScriptRoot\dist\JH$([char]0x221E)Infinity-0.1.15+mc26.3.jar",
    [string]$ClientOutput = ""
)

$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$distDir = Split-Path -Parent $Output
New-Item -ItemType Directory -Force -Path $distDir | Out-Null

$bingoUrl = 'https://cdn.modrinth.com/data/mHeNceaH/versions/2tozmqV3/bingo-2.15.1%2Bmc26.3.jar'
$bingoSha512 = 'b345517cb935cb758b87602e7d9be2a5d73ca4284b9ef5d65fb60bd3ecd86d8787ee0c607f98ca750af22591dfa1d93d7439827381712805cea1cf34a89783d1'
$pingWheelUrl = 'https://github.com/LukenSkyne/Minecraft-Ping-Wheel/releases/download/v1.12.2-fabric-26.3/Ping-Wheel-1.12.2-fabric-26.3.jar'
$pingWheelSha512 = '7195d283a6fda15da5c9c3c09c2a687bb7ecac9fb477989d38e474c7fd8860b72a39d0796442da9b1b9073e2527ed43395d46b2b690086b512a922df726d9e1c'

function Get-GradleProperty([string]$Dir, [string]$Key) {
    $file = Join-Path $Dir 'gradle.properties'
    if (-not (Test-Path -LiteralPath $file)) { return $null }
    foreach ($line in (Get-Content -LiteralPath $file -Encoding UTF8)) {
        $t = $line.Trim()
        if ($t -and -not $t.StartsWith('#') -and $t -match "^$([regex]::Escape($Key))\s*=\s*(.+)$") {
            return $Matches[1].Trim()
        }
    }
    return $null
}

function Find-BuiltJar([string]$ProjectDir) {
    $base = Get-GradleProperty $ProjectDir 'archives_base_name'
    $ver = Get-GradleProperty $ProjectDir 'mod_version'
    if ($base -and $ver) {
        $exact = Join-Path $ProjectDir "build\libs\$base-$ver.jar"
        if (Test-Path -LiteralPath $exact) { return (Resolve-Path -LiteralPath $exact).Path }
    }
    $libs = Join-Path $ProjectDir 'build\libs'
    $jar = Get-ChildItem -LiteralPath $libs -Filter '*.jar' -File |
        Where-Object { $_.Name -notmatch '-(sources|dev|javadoc|shadow)\.jar$' } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
    if (-not $jar) { throw "No built jar found under $libs" }
    return $jar.FullName
}

function Ensure-GitRepoUpdated([string]$Dir, [string]$CloneUrl, [string]$Name) {
    if (-not (Test-Path -LiteralPath $Dir)) {
        if ($SkipPull) { throw "$Name directory missing and -SkipPull specified: $Dir" }
        Write-Host "[sync] Cloning $Name -> $Dir"
        git clone $CloneUrl $Dir
        if ($LASTEXITCODE -ne 0) { throw "git clone failed for $Name" }
        return
    }
    if ($SkipPull) {
        Write-Host "[sync] Skipping pull for $Name ($Dir)"
        return
    }
    $dirty = git -C $Dir status --porcelain
    if ($dirty) {
        if (-not $AllowDirty) {
            throw "$Name has uncommitted changes ($Dir). Commit/stash them or pass -AllowDirty / -SkipPull."
        }
        Write-Warning "[sync] $Name has uncommitted changes; skipping git pull (-AllowDirty active)."
        return
    }
    Write-Host "[sync] Fetching and fast-forwarding $Name..."
    git -C $Dir fetch origin
    if ($LASTEXITCODE -ne 0) { throw "git fetch failed for $Name" }
    $branch = (git -C $Dir rev-parse --abbrev-ref HEAD).Trim()
    git -C $Dir merge --ff-only "origin/$branch"
    if ($LASTEXITCODE -ne 0) { throw "git ff-only merge failed for $Name ($branch)" }
}

function Ensure-VerifiedJar([string]$TargetPath, [string]$Url, [string]$ExpectedSha512, [string]$LocalFallback, [string]$Label) {
    if (Test-Path -LiteralPath $TargetPath) {
        $h = (Get-FileHash -LiteralPath $TargetPath -Algorithm SHA512).Hash.ToLowerInvariant()
        if ($h -eq $ExpectedSha512) {
            Write-Host "[$Label] Verified cached $TargetPath"
            return
        }
        Write-Warning "[$Label] Checksum mismatch on $TargetPath; re-downloading..."
    }
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $TargetPath) | Out-Null
    if ($LocalFallback -and (Test-Path -LiteralPath $LocalFallback)) {
        $hPcl = (Get-FileHash -LiteralPath $LocalFallback -Algorithm SHA512).Hash.ToLowerInvariant()
        if ($hPcl -eq $ExpectedSha512) {
            Copy-Item -LiteralPath $LocalFallback -Destination $TargetPath -Force
            Write-Host "[$Label] Copied verified jar from PCL mods"
            return
        }
    }
    Write-Host "[$Label] Downloading $(Split-Path -Leaf $TargetPath)..."
    Invoke-WebRequest -Uri $Url -OutFile $TargetPath -UseBasicParsing
    $h = (Get-FileHash -LiteralPath $TargetPath -Algorithm SHA512).Hash.ToLowerInvariant()
    if ($h -ne $ExpectedSha512) {
        Remove-Item -LiteralPath $TargetPath -Force -ErrorAction SilentlyContinue
        throw "Downloaded $Label jar failed SHA-512 verification: $h"
    }
    Write-Host "[$Label] Verified SHA-512"
}

function Ensure-BingoJar([string]$TargetPath) {
    Ensure-VerifiedJar $TargetPath $bingoUrl $bingoSha512 (Join-Path $PclModsDir 'bingo-2.15.1+mc26.3.jar') 'bingo'
}

function Ensure-PingWheelJar([string]$TargetPath) {
    Ensure-VerifiedJar $TargetPath $pingWheelUrl $pingWheelSha512 (Join-Path $PclModsDir 'Ping-Wheel-1.12.2-fabric-26.3.jar') 'pingwheel'
}

if ($FromGitHubRelease) {
    Write-Host "[release] Fetching bundle-latest metadata from wan9fei/infinity-port..."
    $rel = Invoke-RestMethod -Uri 'https://api.github.com/repos/wan9fei/infinity-port/releases/tags/bundle-latest' -Headers @{ 'User-Agent' = 'infinity-bundle-sync' }
    $targets = @(@{ Pattern = 'JH-Infinity-*.jar'; Path = $Output })
    if ($ClientOutput) {
        if ([IO.Path]::GetFullPath($Output) -eq [IO.Path]::GetFullPath($ClientOutput)) { throw 'Client and server outputs must differ' }
        $targets += @{ Pattern = 'Client-JH-Infinity-*.jar'; Path = $ClientOutput }
    }
    $sumAsset = $rel.assets | Where-Object { $_.name -eq 'SHA256SUMS.txt' } | Select-Object -First 1
    if (-not $sumAsset) { throw 'Missing release SHA256SUMS.txt' }
    $sumsPath = Join-Path $distDir 'SHA256SUMS.txt'
    Invoke-WebRequest -Uri $sumAsset.browser_download_url -OutFile $sumsPath -UseBasicParsing
    foreach ($target in $targets) {
        $asset = $rel.assets | Where-Object { $_.name -like $target.Pattern } | Select-Object -First 1
        if (-not $asset) { throw "No release found for $($target.Pattern)" }
        $expectedLine = Get-Content -Encoding UTF8 -LiteralPath $sumsPath | Where-Object { $_ -match "\s$([regex]::Escape($asset.name))$" } | Select-Object -First 1
        if (-not $expectedLine) { throw "Missing checksum for $($asset.name)" }
        $expectedHash = ($expectedLine -split '\s+')[0].ToUpperInvariant()
        Write-Host "[release] Downloading $($asset.name) ($($asset.size) B)..."
        $destination = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($target.Path)
        New-Item -ItemType Directory -Force -Path (Split-Path -Parent $destination) | Out-Null
        $temp = "$destination.$([guid]::NewGuid()).tmp"
        try {
            Invoke-WebRequest -Uri $asset.browser_download_url -OutFile $temp -UseBasicParsing
            $actualHash = (Get-FileHash -LiteralPath $temp -Algorithm SHA256).Hash.ToUpperInvariant()
            if ($actualHash -ne $expectedHash) { throw "Bundle SHA-256 mismatch: $actualHash != $expectedHash" }
            Move-Item -LiteralPath $temp -Destination $destination -Force
            Write-Host "[release] Verified bundle SHA-256: $actualHash"
        } finally {
            if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp }
        }
    }
    if ($SyncToPcl) {
        Write-Warning "[release] -FromGitHubRelease only downloads the bundle jar; extracting single jars to PCL..."
        New-Item -ItemType Directory -Force -Path $PclModsDir | Out-Null
        $bak = Join-Path (Split-Path -Parent $PclModsDir) ("mods-backup-" + (Get-Date -Format 'yyyyMMdd-HHmmss'))
        New-Item -ItemType Directory -Force -Path $bak | Out-Null
        Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
        $z = [System.IO.Compression.ZipFile]::OpenRead($Output)
        try {
            foreach ($entry in $z.Entries) {
                if ($entry.FullName -match '^META-INF/jars/(infinity-.*\.jar|relay-survival-.*\.jar)$') {
                    $leaf = $Matches[1]
                    $dst = Join-Path $PclModsDir $leaf
                    foreach ($old in (Get-ChildItem -LiteralPath $PclModsDir -File | Where-Object { $_.Name -like ($leaf.Split('-')[0] + '*.jar') })) {
                        Move-Item -LiteralPath $old.FullName -Destination (Join-Path $bak $old.Name) -Force
                    }
                    [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $dst, $true)
                    Write-Host "[pcl] Installed $leaf -> $dst"
                }
            }
        } finally { $z.Dispose() }
    }
    exit 0
}

# Resolve sibling relay-survival repo
if (-not $RelayDir) {
    $candidates = @(
        (Join-Path (Split-Path -Parent $repoRoot) 'relay-survival'),
        (Join-Path (Split-Path -Parent (Split-Path -Parent $repoRoot)) 'relay-survival')
    )
    foreach ($c in $candidates) {
        if (Test-Path -LiteralPath $c) { $RelayDir = $c; break }
    }
    if (-not $RelayDir) { $RelayDir = $candidates[0] }
}

Ensure-GitRepoUpdated -Dir $repoRoot -CloneUrl 'https://github.com/wan9fei/infinity-port.git' -Name 'infinity-port'
Ensure-GitRepoUpdated -Dir $RelayDir -CloneUrl 'https://github.com/wan9fei/relay-survival.git' -Name 'relay-survival'
$RelayDir = (Resolve-Path -LiteralPath $RelayDir).Path

$bingoPath = Join-Path $repoRoot 'gameplay\run\mods\bingo-2.15.1+mc26.3.jar'
Ensure-BingoJar -TargetPath $bingoPath
$pingWheelPath = Join-Path $repoRoot 'bundle\work\Ping-Wheel-1.12.2-fabric-26.3.jar'
Ensure-PingWheelJar -TargetPath $pingWheelPath

$gradleTask = if ($SkipTests) { 'assemble' } else { 'build' }

Write-Host "`n[build 1/3] Building relay-survival ($gradleTask)..."
Push-Location $RelayDir
try {
    & .\gradlew.bat $gradleTask --console=plain
    if ($LASTEXITCODE -ne 0) { throw "relay-survival Gradle $gradleTask failed" }
} finally { Pop-Location }
$relayJar = Find-BuiltJar $RelayDir
Write-Host "[build 1/3] relay jar = $relayJar"

$modDir = Join-Path $repoRoot 'mod'
Write-Host "`n[build 2/3] Building infinity ($gradleTask)..."
Push-Location $modDir
try {
    & .\gradlew.bat $gradleTask --console=plain
    if ($LASTEXITCODE -ne 0) { throw "mod Gradle $gradleTask failed" }
} finally { Pop-Location }
$infinityJar = Find-BuiltJar $modDir
$infinityVer = Get-GradleProperty $modDir 'mod_version'
Write-Host "[build 2/3] infinity jar = $infinityJar"

$gameplayDir = Join-Path $repoRoot 'gameplay'
Write-Host "`n[build 3/3] Building infinity-gameplay ($gradleTask)..."
Push-Location $gameplayDir
try {
    $relayProp = $relayJar.Replace('\', '/')
    $argsList = @($gradleTask, "-Prelay_jar_path=$relayProp", '--console=plain')
    if ($infinityVer) { $argsList += "-Pinfinity_mod_version=$infinityVer" }
    & .\gradlew.bat @argsList
    if ($LASTEXITCODE -ne 0) { throw "gameplay Gradle $gradleTask failed" }
} finally { Pop-Location }
$gameplayJar = Find-BuiltJar $gameplayDir
Write-Host "[build 3/3] gameplay jar = $gameplayJar"

Write-Host "`n[bundle] Packaging bundle jar..."
$py = Get-Command python -ErrorAction SilentlyContinue
if (-not $py) { $py = Get-Command python3 -ErrorAction SilentlyContinue }
if (-not $py) { throw 'python is required to run bundle/build_bundle.py' }
$extraArgs = @()
if ($ClientOutput) { $extraArgs += @('--client-output', $ClientOutput) }
& $py.Source (Join-Path $PSScriptRoot 'build_bundle.py') `
    --infinity $infinityJar `
    --gameplay $gameplayJar `
    --relay $relayJar `
    --bingo $bingoPath `
    --pingwheel $pingWheelPath `
    --output $Output `
    --write-checksums @extraArgs
if ($LASTEXITCODE -ne 0) { throw 'bundle packaging failed' }

if ($SyncToPcl) {
    if (-not (Test-Path -LiteralPath $PclModsDir)) { throw "PCL mods directory not found: $PclModsDir" }
    $bak = Join-Path (Split-Path -Parent $PclModsDir) ("mods-backup-" + (Get-Date -Format 'yyyyMMdd-HHmmss'))
    New-Item -ItemType Directory -Force -Path $bak | Out-Null
    foreach ($pair in @(
        @{ Prefix = 'infinity-0.*'; Jar = $infinityJar },
        @{ Prefix = 'infinity-gameplay-*'; Jar = $gameplayJar },
        @{ Prefix = 'relay-survival-*'; Jar = $relayJar }
    )) {
        foreach ($old in (Get-ChildItem -LiteralPath $PclModsDir -Filter '*.jar' -File | Where-Object { $_.Name -like $pair.Prefix })) {
            Move-Item -LiteralPath $old.FullName -Destination (Join-Path $bak $old.Name) -Force
        }
        $dst = Join-Path $PclModsDir (Split-Path -Leaf $pair.Jar)
        Copy-Item -LiteralPath $pair.Jar -Destination $dst -Force
        $h = (Get-FileHash -LiteralPath $dst -Algorithm SHA256).Hash
        Write-Host "[pcl] Installed $(Split-Path -Leaf $pair.Jar) SHA256=$h"
    }
}
