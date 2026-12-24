# Rebuild the all-in-one bundle (Fabric nested jars / JiJ).
#
# Usage (from the repo root or this folder):
#   .\bundle\build-bundle.ps1
#   .\bundle\build-bundle.ps1 -Bingo "D:\path\to\bingo.jar"
#
# By default, automatically picks the latest built non-sources jar from mod, gameplay,
# relay-survival, and gameplay\run\mods, and dynamically writes META-INF/jars/* into
# the delivered fabric.mod.json via build_bundle.py.

param(
    [string]$Infinity  = "",
    [string]$Gameplay  = "",
    [string]$Relay     = "",
    [string]$Bingo     = "",
    [string]$PingWheel = "",
    [string]$DataPack  = "",
    # U+221E INFINITY SIGN is written via char code so Windows PowerShell 5.1 never mangles it.
    [string]$Output    = "$PSScriptRoot\dist\JH$([char]0x221E)Infinity-0.1.21+mc26.3.jar",
    [string]$AsciiCopy = "",
    [switch]$WriteChecksums,
    [string]$ClientOutput = ""
)

$ErrorActionPreference = 'Stop'

$py = Get-Command python -ErrorAction SilentlyContinue
if (-not $py) { $py = Get-Command python3 -ErrorAction SilentlyContinue }
if (-not $py) { throw 'python is required to run bundle/build_bundle.py' }

$cli = @((Join-Path $PSScriptRoot 'build_bundle.py'), '--output', $Output)
if ($Infinity)  { $cli += @('--infinity', $Infinity) }
if ($Gameplay)  { $cli += @('--gameplay', $Gameplay) }
if ($Relay)     { $cli += @('--relay', $Relay) }
if ($Bingo)     { $cli += @('--bingo', $Bingo) }
if ($PingWheel) { $cli += @('--pingwheel', $PingWheel) }
if ($DataPack)  { $cli += @('--datapack', $DataPack) }
if ($AsciiCopy) { $cli += @('--ascii-copy', $AsciiCopy) }
if ($ClientOutput) { $cli += @('--client-output', $ClientOutput) }
if ($WriteChecksums) { $cli += '--write-checksums' }

& $py.Source @cli
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
