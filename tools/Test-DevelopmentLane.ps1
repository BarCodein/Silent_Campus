#requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('main','mooc','yuketang')][string]$Lane,
    [switch]$Delivery
)
# This is a working-tree check, not a sandbox or acceptance of a real account.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$Lane = $Lane.ToLowerInvariant()
$module = if ($Lane -eq 'main') { 'app' } else { "plugins/$Lane" }
$output = 'target-' + $module.Replace('/', '-')
$shared = @('pom.xml','domain','plugin-api','plugins/teaching','plugins/demo',
    ':(glob)**/pom.xml', 'tools/dev.ps1','tools/Test-DevelopmentLane.ps1','.mvn','mvnw.cmd','mvnw')

function Assert-FrozenInputs {
    $changes = @(git --no-optional-locks status --porcelain=v1 --untracked-files=all -- $shared)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect frozen inputs.' }
    if ($changes.Count) { throw 'Frozen inputs differ from HEAD. Inspect the shared changes without resetting them.' }
}

function Get-VerifiedTests([string]$Path) {
    $dir = Join-Path $Path "$output/surefire-reports"
    $total = 0
    if (Test-Path -LiteralPath $dir -PathType Container) {
        foreach ($file in Get-ChildItem -LiteralPath $dir -Filter 'TEST-*.xml' -File) {
            $suite = ([xml](Get-Content -Raw -LiteralPath $file.FullName -Encoding UTF8)).testsuite
            if ([int]$suite.failures -or [int]$suite.errors -or [int]$suite.skipped) {
                throw "Incomplete test suite for $Path"
            }
            $total += [int]$suite.tests
        }
    }
    return $total
}

Push-Location (Join-Path $PSScriptRoot '..')
try {
    if ($env:MAVEN_ARGS) { throw 'Use a fresh PowerShell process without MAVEN_ARGS.' }
    Assert-FrozenInputs
    & ./tools/dev.ps1 verify -Module $module -Offline
    Assert-FrozenInputs
    $contracts = Get-VerifiedTests 'plugin-api'
    $own = Get-VerifiedTests $module
    if (!$contracts) { throw 'No shared contract tests ran.' }
    if ($Delivery) {
        $classes = "$module/$output/classes/org/quietcampus/" + $module.Split('/')[-1]
        if (!$own -or !(Test-Path -LiteralPath $classes -PathType Container) -or
                !(Get-ChildItem -LiteralPath $classes -Filter '*.class' -File -Recurse)) {
            throw "Missing module implementation or module tests for $module. Contract tests alone do not count."
        }
    }
    git diff --check HEAD -- "$module/src"
    if ($LASTEXITCODE -ne 0) { throw 'Module diff check failed.' }
    Write-Host "LANE_BUILD_OK lane=$Lane module=$module ownTests=$own contractTests=$contracts deliveryChecks=$Delivery"
} finally {
    Pop-Location
}
