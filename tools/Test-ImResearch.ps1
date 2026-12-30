#requires -Version 7.2
# D works outside the Maven reactor. Report inspection never executes probe code.
[CmdletBinding(DefaultParameterSetName='Preflight')]
param(
    [Parameter(ParameterSetName='Preflight')][switch]$Preflight,
    [Parameter(ParameterSetName='Run',Mandatory)][switch]$Delivery,
    [Parameter(ParameterSetName='Check',Mandatory)][switch]$CheckReport,
    [string]$Jdk = $env:JAVA_HOME
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$root = 'tools/p0/personal-im'
$report = "$root/target-lane-report/verification.json"

function Get-ProbeDigest {
    $sources = @(Get-ChildItem -LiteralPath $root -Filter '*.java' -File | Sort-Object Name)
    if (!$sources.Count -or !($sources.Name -ccontains 'PersonalImCheck.java')) { throw 'Missing PersonalImCheck.java' }
    $hash = [Security.Cryptography.IncrementalHash]::CreateHash([Security.Cryptography.HashAlgorithmName]::SHA256)
    try {
        foreach ($file in $sources) {
            $hash.AppendData([Text.Encoding]::UTF8.GetBytes($file.Name))
            $hash.AppendData([Security.Cryptography.SHA256]::HashData([IO.File]::ReadAllBytes($file.FullName)))
        }
        return [Convert]::ToHexString($hash.GetHashAndReset())
    } finally { $hash.Dispose() }
}

Push-Location (Join-Path $PSScriptRoot '..')
try {
    $head = git rev-parse --verify HEAD
    if ($LASTEXITCODE) { throw 'No baseline commit.' }
    if (!$Jdk) { $Jdk = 'C:\Program Files\Java\jdk-25' }
    if (!$CheckReport) {
        foreach ($exe in 'java','javac') {
            if (!(Test-Path -LiteralPath "$Jdk/bin/$exe.exe")) { throw 'Set JAVA_HOME to JDK 21 or 25.' }
        }
    }
    if (!$Delivery -and !$CheckReport) {
        Write-Host "IM_READY baseline=$head mode=synthetic"
        return
    }
    $digest = Get-ProbeDigest
    if ($CheckReport) {
        $r = Get-Content -LiteralPath $report -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($r.schema -ne 1 -or $r.baseline -cne $head -or $r.sha256 -cne $digest -or
            $r.status -cne 'PASSED' -or $r.lane -cne 'personal-im' -or $r.realAccess -cne 'NOT_TESTED' -or
            $r.qq -lt 1 -or $r.weixin -lt 1) { throw 'Missing, incomplete or stale IM evidence.' }
        Write-Host "IM_REPORT_OK qq=$($r.qq) weixin=$($r.weixin)"
        return
    }
    $record = [ordered]@{schema=1;lane='personal-im';baseline=$head;sha256=$digest;status='RUNNING'
        realAccess='NOT_TESTED';qq=0;weixin=0}
    [void][IO.Directory]::CreateDirectory((Split-Path (Join-Path $PWD $report)))
    $record | ConvertTo-Json | Set-Content -LiteralPath $report -Encoding utf8NoBOM
    $output = (New-Item -ItemType Directory -Path "$root/target-$([guid]::NewGuid().ToString('N'))").FullName
    $sources = @(Get-ChildItem -LiteralPath $root -Filter '*.java' -File | Select-Object -ExpandProperty FullName)
    & "$Jdk/bin/javac.exe" --release 21 -encoding UTF-8 -proc:none -classpath $output -d $output @sources
    if ($LASTEXITCODE) { throw 'IM probe compilation failed.' }
    $result = @(& "$Jdk/bin/java.exe" -ea -cp $output PersonalImCheck --synthetic)
    if ($LASTEXITCODE -or $result.Count -ne 1 -or
        $result[0] -cnotmatch '^IM_SYNTHETIC_OK qq=([1-9][0-9]{0,5}) weixin=([1-9][0-9]{0,5})$') {
        throw 'IM synthetic evidence missing or malformed.'
    }
    $record.qq = [int]$Matches[1]
    $record.weixin = [int]$Matches[2]
    if ((git rev-parse HEAD) -cne $head -or (Get-ProbeDigest) -cne $digest) { throw 'IM sources changed.' }
    $record.status = 'PASSED'
    $record | ConvertTo-Json | Set-Content -LiteralPath $report -Encoding utf8NoBOM
    Write-Host $result[0]
} catch {
    if ($Delivery -and (Get-Variable -Name record -Scope Local -ErrorAction SilentlyContinue)) {
        $record.status = 'FAILED'
        $record | ConvertTo-Json | Set-Content -LiteralPath $report -Encoding utf8NoBOM
    }
    throw
} finally { Pop-Location }
