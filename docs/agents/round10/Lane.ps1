#requires -Version 7.2
# Read-only preflight and delivery fingerprint. This script never starts a build or an agent.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateSet('A','B','C','D')][string]$Lane,
    [ValidateSet('Inspect','Begin','Resume','Seal','Verify')][string]$Mode = 'Inspect',
    [ValidatePattern('^[a-fA-F0-9]{64}$')][string]$Expected
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$Lane = $Lane.ToUpperInvariant()
$owned = @{
    A = @('tools/p0/im-host-r10','docs/research/im-host-r10.md')
    B = @('plugins/mooc/src')
    C = @('tools/p0/paper-r10','docs/research/paper-r10.md')
    D = @('tools/p0/notification-r10','docs/research/notification-r10.md')
}[$Lane]
Push-Location -LiteralPath (Join-Path $PSScriptRoot '../../..')
try {
    $control = Get-Content -LiteralPath "$PSScriptRoot/README.md" -Encoding utf8
    $states = @($control -cmatch '^STATE=')
    $bases = @($control -cmatch '^BASE=')
    if ($states.Count -ne 1 -or $bases.Count -ne 1 -or $bases[0] -cnotmatch '^BASE=[a-f0-9]{40}$') {
        throw 'Invalid round control'
    }
    $state = $states[0].Substring(6)
    $base = $bases[0].Substring(5)
    if ($state -cnotin 'PREPARED','RUNNING','PAUSED','CLOSED') { throw 'Invalid state' }
    if ($Mode -in 'Begin','Resume','Seal' -and $state -cne 'RUNNING') { throw "Round 10 is $state. Stop." }
    if ($Mode -eq 'Verify' -and (!$Expected -or $state -cnotin 'RUNNING','PAUSED')) { throw 'Need open review and final digest' }
    $head = git rev-parse --verify HEAD
    if ($LASTEXITCODE -or $head -cne $base) { throw 'Different HEAD, do not reset' }
    git --no-optional-locks diff --cached --quiet
    if ($LASTEXITCODE) { throw 'Shared index not clean. Do not reset.' }
    $shared = @('app/src','tools/p0/im-host-r9','tools/p0/im-r9','tools/p0/paper-r9','tools/p0/notification-r6',
        'docs/research/paper-r9.md','docs/research/im-r9.md','docs/research/im-host-r9.md','docs/agents/round9','pom.xml',':(glob)**/pom.xml','plugin-api','domain','storage-sqlite/src','plugins/dingtalk/src',
        'plugins/teaching/src','plugins/demo/src','plugins/yuketang/src','desktop/src','examples/campus-extension/src',
        'core/src','tools/p0/paper-r7','tools/p0/paper-r8','tools/p0/im-r8','tools/p0/im-host-r8',
        'docs/research/paper-r8.md','docs/research/im-r8.md','docs/research/im-host-r8.md','tools/p0/personal-im','tools/p0/notification-r6',
        'tools/Test-ImResearch.ps1','mvnw','mvnw.cmd','.mvn','tools/dev.ps1','tools/Test-DevelopmentLane.ps1')
    $changes = @(git --no-optional-locks status --porcelain --untracked-files=all -- @shared)
    if ($LASTEXITCODE -or $changes.Count) { throw 'Frozen inputs changed' }
    $changes = @(git --no-optional-locks status --porcelain --untracked-files=all -- @owned)
    if ($LASTEXITCODE) { throw 'Cannot check lane' }
    if ($Mode -eq 'Begin' -and $changes.Count) { throw 'Existing work in lane, inspect before resuming' }
    $files = [Collections.Generic.List[string]]::new()
    foreach ($path in $owned) {
        if (!(Test-Path -LiteralPath $path)) { continue }
        $entry = Get-Item -LiteralPath $path -Force
        if ($entry.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Linked output' }
        if ($entry.PSIsContainer) {
            $list = @(Get-ChildItem -LiteralPath $path -Recurse -Force)
        } else { $list = @($entry) }
        foreach ($item in $list) {
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Unexpected link' }
            if ($item.PSIsContainer) { continue }
            $file = [IO.Path]::GetRelativePath($PWD.Path,$item.FullName).Replace('\','/')
            if ($file -match '(^|/)target(-[^/]*)?/|(^|/)\.env|[.](class|jar|zip|dll|exe|db|key|log|png|pdf|pyc|ttf|otf|whl|jpg|jpeg|webp|pyd|msix)$') {
                throw 'Unexpected artifact in delivery tree'
            }
            $files.Add($file)
        }
    }
    $files.Sort([StringComparer]::Ordinal)
    $sha = [Security.Cryptography.IncrementalHash]::CreateHash([Security.Cryptography.HashAlgorithmName]::SHA256)
    try {
        foreach ($file in $files) {
            $sha.AppendData([Text.Encoding]::UTF8.GetBytes($file + [char]0))
            $sha.AppendData([Security.Cryptography.SHA256]::HashData([IO.File]::ReadAllBytes((Join-Path $PWD.Path $file))))
        }
        $digest = [Convert]::ToHexString($sha.GetHashAndReset())
    } finally { $sha.Dispose() }
    if ($Mode -eq 'Verify' -and $digest -ne $Expected) { throw 'Delivery changed' }
    if ($Mode -in 'Seal','Verify') {
        if (!$files.Count) { throw 'No files to seal' }
        git diff --check HEAD -- @owned
        if ($LASTEXITCODE) { throw 'Diff check failed' }
    }
    "R10 lane=$Lane mode=$Mode state=$state head=$head changes=$($changes.Count) files=$($files.Count) sha256=$digest"
} finally { Pop-Location }
