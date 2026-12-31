<#
Safe reproduction wrapper for the Round 14 Holograph run.

It only reads inputs inside this tool directory or the R14 run directory, and
only writes inside target-round14/E/run-001/outputs/reproduce/<Name>/ plus the
R14 run's caches. All paths used for file operations are checked before any
directory is created or copied to. It never installs software.
#>
param(
    [Parameter(Mandatory = $true)][string]$InputPath,
    [Parameter(Mandatory = $true)][ValidatePattern('^[A-Za-z0-9._-]+$')][string]$Name,
    [ValidateSet('ipad', 'pdf', 'photo', 'scan', 'scanapp')][string[]]$Look = @('pdf'),
    [int]$Seed = 20261231,
    [string]$Hand = 'preset:neat',
    [string]$Paper = 'ruled_cream',
    [int]$Pages = 0
)

$ErrorActionPreference = 'Stop'

function Test-UnderRoot {
    param([string]$Path, [string]$Root)
    $full = [System.IO.Path]::GetFullPath($Path)
    $rootFull = [System.IO.Path]::GetFullPath($Root).TrimEnd('\') + '\'
    return $full.StartsWith($rootFull, [System.StringComparison]::OrdinalIgnoreCase)
}

function Assert-UnderRoot {
    param([string]$Path, [string]$Root, [string]$Label)
    if (-not (Test-UnderRoot -Path $Path -Root $Root)) {
        throw "$Label is outside the allowed R14 run directory; refusing file operations."
    }
    return [System.IO.Path]::GetFullPath($Path)
}

function Ensure-Dir {
    param([string]$Path, [string]$Root, [string]$Label)
    $full = Assert-UnderRoot -Path $Path -Root $Root -Label $Label
    if (-not (Test-Path -LiteralPath $full -PathType Container)) {
        New-Item -ItemType Directory -Path $full | Out-Null
    }
    return $full
}

$repoRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..\..')).Path
$runRoot = (Resolve-Path -LiteralPath (Join-Path $repoRoot 'target-round14\E\run-001')).Path
$sourceRoot = (Resolve-Path -LiteralPath (Join-Path $runRoot 'source\holograph')).Path
$toolInputRoot = (Resolve-Path -LiteralPath (Join-Path $repoRoot 'tools\p0\holograph-r14')).Path

if (-not (Test-UnderRoot -Path $runRoot -Root $repoRoot)) {
    throw 'Run directory is outside the repository; refusing to continue.'
}

$inputFull = (Resolve-Path -LiteralPath $InputPath).Path
if (-not ((Test-UnderRoot -Path $inputFull -Root $sourceRoot) -or
          (Test-UnderRoot -Path $inputFull -Root $runRoot) -or
          (Test-UnderRoot -Path $inputFull -Root $toolInputRoot))) {
    throw 'Input is outside the allowed public sample/tool/run directories; refusing to read it.'
}

$python = Assert-UnderRoot -Path (Join-Path $runRoot 'venv\Scripts\python.exe') -Root $runRoot -Label 'Python'
$texBin = Assert-UnderRoot -Path (Join-Path $runRoot 'tex\TinyTeX\bin\windows') -Root $runRoot -Label 'TeX bin'
$texHome = Assert-UnderRoot -Path (Join-Path $runRoot 'tex\texhome') -Root $runRoot -Label 'TEXMFHOME'
foreach ($required in @($python, $texBin, $texHome, $sourceRoot)) {
    if (-not (Test-Path -LiteralPath $required)) {
        throw "Required R14 environment item is missing: $required"
    }
}

$outputRoot = Assert-UnderRoot -Path (Join-Path $runRoot 'outputs\reproduce') -Root $runRoot -Label 'Output root'
$outDir = Ensure-Dir -Path (Join-Path $outputRoot $Name) -Root $runRoot -Label 'Output directory'
$prefix = Join-Path $outDir $Name

$cacheDirs = @(
    'tmp\reproduce-texmfcache',
    'tmp\reproduce-temp',
    'tmp\reproduce-mpl',
    'tmp\reproduce-xdg-cache',
    'tmp\reproduce-xdg-config',
    'tmp\reproduce-xdg-data'
)
$envPaths = @{
    HOLOGRAPH_HOME  = $sourceRoot
    FN_TEXBIN       = $texBin
    TEXMFHOME       = $texHome
    TEXMFCONFIG     = (Assert-UnderRoot -Path (Join-Path $runRoot 'tex\texmf-config') -Root $runRoot -Label 'TEXMFCONFIG')
    TEXMFVAR        = (Assert-UnderRoot -Path (Join-Path $runRoot 'tex\texmf-var') -Root $runRoot -Label 'TEXMFVAR')
    TEXMFCACHE      = (Assert-UnderRoot -Path (Join-Path $runRoot 'tex\texmf-cache') -Root $runRoot -Label 'TEXMFCACHE')
    TEMP            = (Ensure-Dir -Path (Join-Path $runRoot $cacheDirs[1]) -Root $runRoot -Label 'TEMP')
    TMP             = (Ensure-Dir -Path (Join-Path $runRoot $cacheDirs[1]) -Root $runRoot -Label 'TMP')
    MPLCONFIGDIR    = (Ensure-Dir -Path (Join-Path $runRoot $cacheDirs[2]) -Root $runRoot -Label 'MPLCONFIGDIR')
    XDG_CACHE_HOME  = (Ensure-Dir -Path (Join-Path $runRoot $cacheDirs[3]) -Root $runRoot -Label 'XDG_CACHE_HOME')
    XDG_CONFIG_HOME = (Ensure-Dir -Path (Join-Path $runRoot $cacheDirs[4]) -Root $runRoot -Label 'XDG_CONFIG_HOME')
    XDG_DATA_HOME   = (Ensure-Dir -Path (Join-Path $runRoot $cacheDirs[5]) -Root $runRoot -Label 'XDG_DATA_HOME')
}
foreach ($entry in $envPaths.GetEnumerator()) {
    if (-not (Test-UnderRoot -Path $entry.Value -Root $runRoot)) {
        throw "Environment path for $($entry.Key) is outside the R14 run directory; refusing to continue."
    }
    Set-Item -Path ("Env:" + $entry.Key) -Value $entry.Value
}
$env:PYTHONDONTWRITEBYTECODE = '1'
$env:PYTHONUTF8 = '1'

$arguments = @('-m', 'holograph', 'render', $inputFull, '--hand', $Hand, '--paper', $Paper,
               '--look') + $Look + @('--out', $prefix, '--seed', "$Seed")
if ($Pages -gt 0) {
    $arguments += @('--pages', "$Pages")
}

$clock = [System.Diagnostics.Stopwatch]::StartNew()
$previousErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
$pushed = $false
try {
    Push-Location $sourceRoot
    $pushed = $true
    & $python @arguments
    $exitCode = $LASTEXITCODE
} finally {
    if ($pushed) { Pop-Location }
    $ErrorActionPreference = $previousErrorAction
}
$clock.Stop()
if ($exitCode -ne 0) {
    throw "Holograph exited with code $exitCode; inspect its console output. No files outside the R14 run were written."
}

Write-Output ("OK: {0:F2} s; outputs in {1}" -f $clock.Elapsed.TotalSeconds, $outDir)
Get-ChildItem -LiteralPath $outDir -File | Sort-Object Name | ForEach-Object {
    Write-Output ("{0}`t{1}" -f $_.Name, $_.Length)
}
