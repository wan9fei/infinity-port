# Rebuild the all-in-one bundle (Fabric nested jars / JiJ).
#
# Usage (from the repo root or this folder):
#   .\bundle\build-bundle.ps1
#   .\bundle\build-bundle.ps1 -Bingo "<path\to\bingo.jar>"
#
# The four inputs default to the current build outputs of this workspace.
# Requires a JDK 17+ `jar` executable (JDK 25 is fine; the Minecraft runtime works too).

param(
    [string]$Infinity  = "$PSScriptRoot\..\mod\build\libs\infinity-0.1.1+mc26.3.jar",
    [string]$Gameplay  = "$PSScriptRoot\..\gameplay\build\libs\infinity-gameplay-0.9.34.jar",
    [string]$Relay     = "$PSScriptRoot\..\..\relay-survival\build\libs\relay-survival-1.48.1.jar",
    [string]$Bingo     = "$PSScriptRoot\..\gameplay\run\mods\bingo-2.15.1+mc26.3.jar",
    [string]$DataPack  = "$PSScriptRoot\..\gameplay\datapacks\infinity-bingo.zip",
    # The delivered file name. Fabric Loader identifies a mod by the `id` in fabric.mod.json, never
    # by the jar name, so this is free to change; the `id` stays `infinity-all`.
    # U+221E INFINITY SIGN is written as a char code on purpose: Windows PowerShell 5.1 reads a
    # BOM-less script as ANSI, and a literal (e.g. copied from the docs) would be mangled there.
    [string]$Output    = "$PSScriptRoot\dist\JH$([char]0x221E)Infinity-0.1.0+mc26.3.jar"
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

foreach ($f in @($Infinity, $Gameplay, $Relay, $Bingo, $DataPack)) {
    if (-not (Test-Path -LiteralPath $f)) { throw "missing input: $f" }
}

$jarTool = $null
$candidates = @(
    (Join-Path $env:JAVA_HOME 'bin\jar.exe'),
    "$env:APPDATA\.minecraft\runtime\java-runtime-epsilon\bin\jar.exe",
    'C:\Program Files\Java\jdk-25\bin\jar.exe'
)
foreach ($c in $candidates) { if ($c -and (Test-Path $c)) { $jarTool = $c; break } }
if (-not $jarTool) {
    $cmd = Get-Command jar.exe -ErrorAction SilentlyContinue
    if ($cmd) { $jarTool = $cmd.Source }
}
if (-not $jarTool) { throw 'jar.exe not found; set JAVA_HOME to a JDK 17+ installation' }

$work = Join-Path $PSScriptRoot 'work'
if (Test-Path $work) { Remove-Item $work -Recurse -Force }
New-Item -ItemType Directory -Force (Join-Path $work 'META-INF\jars') | Out-Null

# Keep the original file names: fabric.mod.json (and therefore the delivered jar) lists them verbatim.
Copy-Item $Infinity (Join-Path $work ('META-INF\jars\' + (Split-Path $Infinity -Leaf)))
Copy-Item $Gameplay (Join-Path $work ('META-INF\jars\' + (Split-Path $Gameplay -Leaf)))
Copy-Item $Relay    (Join-Path $work ('META-INF\jars\' + (Split-Path $Relay -Leaf)))
Copy-Item $Bingo    (Join-Path $work ('META-INF\jars\' + (Split-Path $Bingo -Leaf)))

Copy-Item (Join-Path $PSScriptRoot 'fabric.mod.json') $work
Copy-Item (Join-Path $PSScriptRoot 'THIRD-PARTY-LICENSES.md') $work

# Embed the Bingo datapack as built-in mod data (auto-enabled in every world).
$zip = [IO.Compression.ZipFile]::OpenRead($DataPack)
try {
    foreach ($entry in $zip.Entries) {
        if ($entry.FullName -like 'data/*') {
            $dest = Join-Path $work $entry.FullName
            New-Item -ItemType Directory -Force (Split-Path $dest -Parent) | Out-Null
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $dest, $true)
        }
    }
} finally { $zip.Dispose() }

New-Item -ItemType Directory -Force (Split-Path $Output -Parent) | Out-Null
if (Test-Path $Output) { Remove-Item $Output -Force }

# Must use the JDK jar tool: .NET's ZipFile writes entry names with backslashes on Windows,
# which Fabric Loader will not treat as nested jars.
Push-Location $work
try { & $jarTool --create --file $Output --no-manifest . } finally { Pop-Location }

Write-Host "built: $Output"
Write-Host ("size : {0:N0} bytes" -f (Get-Item $Output).Length)



