#requires -Version 7.2
# Freeze only tested source files. This command does not build or run the application.
[CmdletBinding(DefaultParameterSetName='Check')]
param(
    [Parameter(Mandatory)][ValidatePattern('^[BCD][0-9]{2}-r[1-9][0-9]*$')][string]$Batch,
    [Parameter(Mandatory,ParameterSetName='Publish')][switch]$Publish,
    [Parameter(Mandatory,ParameterSetName='Record')][switch]$Record,
    [Parameter(Mandatory,ParameterSetName='Verify')][ValidatePattern('^[a-fA-F0-9]{64}$')][string]$Verify,
    [Parameter(Mandatory,ParameterSetName='Check')][switch]$Preflight
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if ($Batch -cnotmatch '^[BCD][0-9]{2}-r[1-9][0-9]*\z') { throw 'Invalid batch ID.' }
$who = $Batch.Substring(0,1)
$round5 = $Batch -cmatch '^[CD]5[1-9]-r'
if ($Record -and !$round5) { throw 'Record is only for round 5.' }
if ($Batch -cmatch '^[BCD]5' -and !$round5) { throw 'Round 5 accepts only C51-C59 or D51-D59.' }
$lane = @{B='main'; C='yuketang'; D='mooc'}[$who]
$module = if ($who -eq 'B') { 'app' } else { "plugins/$lane" }
$roots = if ($who -eq 'B') { 'app/src','core/src','desktop/src','plugins/dingtalk/src' } else { "$module/src" }
$report = "$module/target-lane-report/verification.json"
$tree = [Collections.Generic.SortedDictionary[string,byte[]]]::new([StringComparer]::Ordinal)

function Add-BatchFile([string]$Name, [byte[]]$Bytes) {
    if ($Name -cne $report) {
        $valid = $false
        foreach ($prefix in $roots) {
            if ($Name.StartsWith("$prefix/",[StringComparison]::Ordinal)) { $valid = $true }
        }
        if (!$valid -or $Name -cnotmatch '^([A-Za-z0-9_-]+/)+[A-Za-z0-9_.-]+\.(java|css)\z') {
            throw 'Unexpected source path. Review the file before delivery.'
        }
    }
    if ($tree.ContainsKey($Name)) { throw 'Duplicate path.' }
    $tree.Add($Name,$Bytes)
}

function Get-BatchDigest {
    $hash = [Security.Cryptography.IncrementalHash]::CreateHash([Security.Cryptography.HashAlgorithmName]::SHA256)
    try {
        foreach ($file in $tree.Keys) {
            if ($file -ceq $report) { continue }
            $hash.AppendData([Text.Encoding]::UTF8.GetBytes($file + [char]0))
            $hash.AppendData([Security.Cryptography.SHA256]::HashData($tree[$file]))
        }
        [Convert]::ToHexString($hash.GetHashAndReset())
    } finally { $hash.Dispose() }
}

Push-Location (Join-Path $PSScriptRoot '../../..')
try {
    $base = git rev-parse --verify HEAD
    if ($LASTEXITCODE) { throw 'No Git baseline.' }
    $round = if ($round5) { 5 } else { 4 }
    $out = Join-Path $PWD "target-round$round/$Batch.zip"
    if ($round5 -and ($Publish -or $Record)) {
        $controlFile = 'docs/agents/round5/README.md'
        $control = Get-Content -LiteralPath $controlFile -Encoding UTF8
        if ($control -cnotcontains 'STATE=RUNNING' -or $control -cnotcontains "BASE=$base") { throw 'Paused or wrong baseline.' }
        $journal = "docs/agents/round5/agent-$($who.ToLowerInvariant())/REPORT.md"
        $entries = Get-Content -LiteralPath $journal -Encoding UTF8
        if (!($entries -cmatch "^[0-9].*\| $Batch \| EVIDENCE \| .+")) { throw 'Write EVIDENCE first.' }
        if ($entries -cmatch "^[0-9].*\| $Batch \| READY \|") { throw 'Batch already reported.' }
    }
    if ($Verify -or $Record) {
        $bytes = [IO.File]::ReadAllBytes($out)
        if ($Verify -and [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)) -ne $Verify) { throw 'Archive changed.' }
    } else {
        if ($Publish) {
            if (!$round5) {
                $control = Get-Content -LiteralPath docs/agents/README.md -Encoding UTF8
                if ($control -cnotcontains 'STATE=RUNNING' -or $control -cnotcontains "BASE=$base") { throw 'Paused or wrong baseline.' }
            }
            if (Test-Path -LiteralPath $out) { throw 'Batch already published.' }
            & ./tools/Test-DevelopmentLane.ps1 -Lane $lane -CheckReport -Delivery
        } elseif ($Preflight) {
            & ./tools/Test-DevelopmentLane.ps1 -Lane $lane -Preflight
        } else { throw 'Choose an action.' }
        foreach ($prefix in $roots) {
            foreach ($entry in Get-ChildItem -LiteralPath $prefix -Recurse -Force) {
                if ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Link in source tree.' }
                if ($entry.PSIsContainer) { continue }
                $name = [IO.Path]::GetRelativePath($PWD.Path,$entry.FullName).Replace('\','/')
                Add-BatchFile $name ([IO.File]::ReadAllBytes($entry.FullName))
            }
        }
        if ($Publish) { Add-BatchFile $report ([IO.File]::ReadAllBytes((Join-Path $PWD $report))) }
        $sourceDigest = Get-BatchDigest
        $buffer = [IO.MemoryStream]::new()
        $zip = [IO.Compression.ZipArchive]::new($buffer,'Create',$true)
        try {
            foreach ($name in $tree.Keys) {
                $stream = $zip.CreateEntry($name).Open()
                try { $stream.Write($tree[$name],0,$tree[$name].Length) } finally { $stream.Dispose() }
            }
        } finally { $zip.Dispose() }
        $bytes = $buffer.ToArray()
        $buffer.Dispose()
        $tree.Clear()
    }
    $zip = [IO.Compression.ZipArchive]::new([IO.MemoryStream]::new($bytes,$false),'Read')
    try {
        foreach ($entry in $zip.Entries) {
            $stream = $entry.Open()
            $data = [IO.MemoryStream]::new()
            try { $stream.CopyTo($data); Add-BatchFile $entry.FullName $data.ToArray() }
            finally { $stream.Dispose(); $data.Dispose() }
        }
    } finally { $zip.Dispose() }
    $digest = Get-BatchDigest
    if ($Preflight) {
        if ($sourceDigest -cne $digest -or !$tree.Count) { throw 'In-memory round trip failed.' }
        Write-Host "BATCH_PREFLIGHT_OK lane=$lane files=$($tree.Count) published=false"
        return
    }
    $r = [Text.Encoding]::UTF8.GetString($tree[$report]) | ConvertFrom-Json
    $expected = @{B='DingTalkCenterTest'; C='YuketangDirectoryTest'; D='MoocDirectoryTest'}[$who]
    if ($r.schema -ne 2 -or $r.baseline -cne $base -or $r.lane -cne $lane -or $r.status -cne 'PASSED' -or
        $r.realAccess -cne 'NOT_TESTED' -or $r.sha256 -cne $digest -or $r.deliveryChecks -isnot [bool] -or
        !$r.deliveryChecks -or $r.suite -cne $expected -or $r.requiredSuite -lt 1 -or $r.ownTests -lt 1 -or
        $r.contractTests -lt 1 -or ($who -eq 'B' -and $r.dingtalkTests -lt 1)) { throw 'Invalid evidence for snapshot.' }
    if ($Publish) {
        $dir = [IO.Directory]::CreateDirectory((Split-Path $out))
        if ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected output link.' }
        $tmp = Join-Path $dir.FullName ([guid]::NewGuid().ToString('N') + '.part')
        try {
            [IO.File]::WriteAllBytes($tmp,$bytes)
            [IO.File]::Move($tmp,$out,$false)
        } finally { [IO.File]::Delete($tmp) }
    }
    $fingerprint = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes))
    if ($round5 -and ($Publish -or $Record)) {
        $control = Get-Content -LiteralPath $controlFile -Encoding UTF8
        if ($control -cnotcontains 'STATE=RUNNING' -or $control -cnotcontains "BASE=$base" -or
            (git rev-parse --verify HEAD) -cne $base) { throw 'Baseline or run state changed.' }
        if ((Get-FileHash -LiteralPath $out -Algorithm SHA256).Hash -cne $fingerprint) { throw 'Archive changed.' }
        $time = Get-Date -Format 'yyyy-MM-dd HH:mm:ss'
        Add-Content -LiteralPath $journal -Encoding utf8NoBOM -Value "`n$time | $Batch | READY | zipSHA256=$fingerprint | target-round5/$Batch.zip"
    }
    Write-Host "BATCH_OK batch=$Batch lane=$lane base=$base own=$($r.ownTests) contracts=$($r.contractTests) zipSHA256=$fingerprint"
} finally { Pop-Location }
