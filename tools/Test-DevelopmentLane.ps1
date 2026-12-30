#requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('main','mooc','yuketang')][string]$Lane,
    [switch]$Delivery,
    [switch]$CheckReport,
    [switch]$Preflight
)
# This is a working-tree check, not a sandbox or acceptance of a real account.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$Lane = $Lane.ToLowerInvariant()
$module = if ($Lane -eq 'main') { 'app' } else { "plugins/$Lane" }
$output = 'target-' + $module.Replace('/', '-')
[string[]]$owned = if ($Lane -eq 'main') { @('app/src','desktop/src','core/src','plugins/dingtalk/src') } else { @("$module/src") }
$suite = @{ main = 'DingTalkCenterTest'; mooc = 'MoocDirectoryTest'; yuketang = 'YuketangDirectoryTest' }[$Lane]
$package = $module.Split('/')[-1]
$report = "$module/target-lane-report/verification.json"
$shared = @('pom.xml','domain','plugin-api','plugins/teaching','plugins/demo',
    'storage-sqlite/src','examples/campus-extension/src',
    ':(glob)**/pom.xml', 'tools/dev.ps1','tools/Test-DevelopmentLane.ps1','tools/Test-ImResearch.ps1','.mvn','mvnw.cmd','mvnw')

function Assert-FrozenInputs {
    $changes = @(git --no-optional-locks status --porcelain=v1 --untracked-files=all -- $shared)
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect frozen inputs.' }
    if ($changes.Count) { throw 'Frozen inputs differ from HEAD. Inspect the shared changes without resetting them.' }
}

function Get-LaneDigest {
    # Include unstaged and untracked sources in the digest. Do not put paths or contents in the report.
    $digest = [Security.Cryptography.IncrementalHash]::CreateHash([Security.Cryptography.HashAlgorithmName]::SHA256)
    try {
        $names = [string[]]@(Get-ChildItem -LiteralPath $owned -Recurse -File -Force |
            ForEach-Object { [IO.Path]::GetRelativePath($PWD.Path,$_.FullName).Replace('\','/') })
        [Array]::Sort($names,[StringComparer]::Ordinal)
        foreach ($name in $names) {
            $digest.AppendData([Text.Encoding]::UTF8.GetBytes($name + "`0"))
            $digest.AppendData([Security.Cryptography.SHA256]::HashData([IO.File]::ReadAllBytes((Join-Path $PWD $name))))
        }
        return [Convert]::ToHexString($digest.GetHashAndReset())
    } finally { $digest.Dispose() }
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
    $commit = git rev-parse --verify HEAD
    if ($LASTEXITCODE) { throw 'No baseline commit.' }
    $digest = Get-LaneDigest
    if ($Preflight) {
        if ($CheckReport -or $Delivery) { throw 'Preflight must run alone.' }
        foreach ($path in $owned) {
            if (!(Test-Path -LiteralPath $path -PathType Container)) { throw "Missing source root $path" }
        }
        Write-Host "LANE_READY lane=$Lane baseline=$commit roots=$($owned.Count) suite=$suite"
        return
    }
    if ($CheckReport) {
        $result = Get-Content -LiteralPath $report -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($result.schema -ne 2 -or $result.lane -cne $Lane -or $result.baseline -cne $commit -or
            $result.sha256 -cne $digest -or $result.status -cne 'PASSED' -or
            $result.ownTests -lt 1 -or $result.contractTests -lt 1 -or
            ($Lane -eq 'main' -and $result.dingtalkTests -lt 1) -or
            ($Delivery -and ($result.deliveryChecks -isnot [bool] -or !$result.deliveryChecks -or
                $result.suite -cne $suite -or $result.requiredSuite -lt 1))) {
            throw 'Missing, incomplete or stale evidence for this lane.'
        }
        Write-Host "LANE_REPORT_OK lane=$Lane ownTests=$($result.ownTests) deliveryChecks=$($result.deliveryChecks)"
        return
    }
    $started = [DateTimeOffset]::UtcNow
    $record = [ordered]@{schema=2; lane=$Lane; baseline=$commit; sha256=$digest; status='RUNNING'; suite=$suite
        started=$started.ToString('o'); deliveryChecks=[bool]$Delivery; realAccess='NOT_TESTED'
        ownTests=0; contractTests=0; requiredSuite=0; elapsedSeconds=0}
    [void][IO.Directory]::CreateDirectory((Split-Path (Join-Path $PWD $report)))
    $record | ConvertTo-Json | Set-Content -LiteralPath $report -Encoding utf8NoBOM
    $project = $PWD.Path
    if ($Lane -eq 'main') {
        & ./tools/dev.ps1 verify -Module app -Offline -IsolatedMain -SnapshotDirectory ([ref]$project)
    } else {
        & ./tools/dev.ps1 verify -Module $module -Offline
    }
    Assert-FrozenInputs
    if ((git rev-parse HEAD) -cne $commit -or (Get-LaneDigest) -cne $digest) {
        throw 'The baseline or owned sources changed during the build.'
    }
    $contracts = Get-VerifiedTests "$project/plugin-api"
    $own = Get-VerifiedTests "$project/$module"
    if ($Lane -eq 'main') {
        $record['dingtalkTests'] = Get-VerifiedTests "$project/plugins/dingtalk"
        if (!$record.dingtalkTests) { throw 'The host did not exercise DingTalk.' }
    }
    if (!$contracts) { throw 'No shared contract tests ran.' }
    if ($Delivery) {
        $xml = "$project/$module/$output/surefire-reports/TEST-org.quietcampus.$package.$suite.xml"
        if (!$own -or !(Test-Path -LiteralPath $xml -PathType Leaf)) {
            throw "Missing round 3 suite $suite for $module."
        }
        $record.requiredSuite = [int]([xml](Get-Content -LiteralPath $xml -Raw -Encoding UTF8)).testsuite.tests
        if (!$record.requiredSuite) { throw 'No round 3 acceptance tests ran.' }
    }
    git diff --check HEAD -- $owned
    if ($LASTEXITCODE -ne 0) { throw 'Module diff check failed.' }
    $record.ownTests = $own
    $record.contractTests = $contracts
    $record.status = 'PASSED'
    $record.elapsedSeconds = [int]([DateTimeOffset]::UtcNow - $started).TotalSeconds
    $record | ConvertTo-Json | Set-Content -LiteralPath $report -Encoding utf8NoBOM
    Write-Host "LANE_BUILD_OK lane=$Lane module=$module ownTests=$own contractTests=$contracts deliveryChecks=$Delivery"
} catch {
    if (!$CheckReport -and (Get-Variable -Name record -Scope Local -ErrorAction SilentlyContinue)) {
        $record.status = 'FAILED'
        $record | ConvertTo-Json | Set-Content -LiteralPath $report -Encoding utf8NoBOM
    }
    throw
} finally {
    Pop-Location
}
