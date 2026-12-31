#requires -Version 7.2
param()

if ($args -and $args.Count -ne 0) {
    [Console]::Error.WriteLine('IM_R9_REFUSED reason=NO_ARGUMENTS_ACCEPTED')
    exit 2
}

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
Set-Location -LiteralPath $repo
$target = Join-Path $repo 'target-round9/D'
$runs = Join-Path $target 'runs'
$samples = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'samples')).Path
$negativeDir = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'negative')).Path
$plan = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'plans/passive-plan.tsv')).Path

try {
    if ($env:OS -ne 'Windows_NT') { throw 'Windows is required for the synthetic window experiment.' }
    $resolvedTarget = [IO.Path]::GetFullPath($target)
    if (-not (Test-Path -LiteralPath $resolvedTarget -PathType Container)) {
        New-Item -ItemType Directory -Path $resolvedTarget -Force | Out-Null
    }
    New-Item -ItemType Directory -Path $runs -Force | Out-Null
    $runDir = $null
    for ($runIndex = 1; $runIndex -le 999; $runIndex++) {
        $candidate = Join-Path $runs ("run-{0:D3}" -f $runIndex)
        if (-not (Test-Path -LiteralPath $candidate)) {
            New-Item -ItemType Directory -Path $candidate -ErrorAction Stop | Out-Null
            $runDir = $candidate
            break
        }
    }
    if (-not $runDir) { throw 'No free target-round9/D/runs/run-NNN directory.' }
    $runName = Split-Path -Leaf $runDir
    $classes = Join-Path $runDir 'classes'
    $native = Join-Path $runDir 'native'
    $passive = Join-Path $runDir 'passive'
    $eventsPath = Join-Path $runDir 'events.jsonl'
    $expectedPath = Join-Path $runDir 'expected.tsv'
    $negativeOutDir = Join-Path $runDir 'negative'
    New-Item -ItemType Directory -Path $classes, $native, $passive, $negativeOutDir -Force | Out-Null

    $homes = [System.Collections.Generic.List[string]]::new()
    if ($env:JAVA_HOME) { $homes.Add($env:JAVA_HOME) }
    $javacCommand = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javacCommand) { $homes.Add((Split-Path -Parent (Split-Path -Parent $javacCommand.Source))) }
    $javaDirectory = 'C:\Program Files\Java'
    if (Test-Path -LiteralPath $javaDirectory -PathType Container) {
        Get-ChildItem -LiteralPath $javaDirectory -Directory | Sort-Object Name -Descending |
            ForEach-Object { $homes.Add($_.FullName) }
    }
    $jdk = $null
    foreach ($homePath in $homes) {
        if ((Test-Path -LiteralPath (Join-Path $homePath 'bin/javac.exe') -PathType Leaf) -and
            (Test-Path -LiteralPath (Join-Path $homePath 'bin/java.exe') -PathType Leaf)) {
            $jdk = $homePath; break
        }
    }
    if (-not $jdk) { throw 'JDK 21 or JDK 25 with javac and java is required; nothing was installed.' }
    $javac = Join-Path $jdk 'bin/javac.exe'
    $java = Join-Path $jdk 'bin/java.exe'

    $framework = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
    $csc = Join-Path $framework 'csc.exe'
    $uiaClient = Join-Path $framework 'WPF/UIAutomationClient.dll'
    $uiaTypes = Join-Path $framework 'WPF/UIAutomationTypes.dll'
    $windowsBase = Join-Path $framework 'WPF/WindowsBase.dll'
    foreach ($required in @($csc, $uiaClient, $uiaTypes, $windowsBase)) {
        if (-not (Test-Path -LiteralPath $required -PathType Leaf)) {
            throw 'Windows .NET Framework compiler or WPF UI Automation assemblies were not found.'
        }
    }
    $refs = @(
        '/r:System.Core.dll', '/r:System.Drawing.dll', '/r:System.Windows.Forms.dll',
        "/r:$uiaClient", "/r:$uiaTypes", "/r:$windowsBase"
    )

    $javaSources = @((Join-Path $PSScriptRoot 'ImR9.java'), (Join-Path $PSScriptRoot 'ImStats.java'))
    $javaCompile = @(& $javac -encoding UTF-8 --release 21 -proc:none -d $classes @javaSources 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) {
        throw ('Java compilation failed: ' + (($javaCompile -join ' ') -replace '\s+', ' '))
    }

    $generate = @(& $java -ea -cp $classes ImR9 generate $samples $eventsPath $expectedPath 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) { throw ('Event generation failed: ' + (($generate -join ' ') -replace '\s+', ' ')) }
    $generateLine = @($generate | Where-Object { $_ -match '^R9_EVENTS_OK ' }) | Select-Object -Last 1
    if (-not $generateLine -or $generateLine -notmatch '^R9_EVENTS_OK files=(\d+) rows=(\d+) alerts=(\d+)$') {
        throw 'Event generation did not print expected counts.'
    }
    $files = [int]$Matches[1]; $rows = [int]$Matches[2]; $alerts = [int]$Matches[3]
    if ($files -ne 6 -or $rows -ne 54 -or $alerts -ne 18) {
        throw 'Synthetic event counts differ from the reviewed manifest.'
    }

    $verify = @(& $java -ea -cp $classes ImR9 verify $eventsPath $expectedPath 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) { throw ('Event verification failed: ' + (($verify -join ' ') -replace '\s+', ' ')) }
    if (-not @($verify | Where-Object { $_ -match '^R9_VERIFY_OK rows=54 alerts=18$' })) {
        throw 'Independent event verification failed.'
    }

    $negativeResults = Join-Path $negativeOutDir 'negative-results.tsv'
    $negative = @(& $java -ea -cp $classes ImR9 negative $negativeDir $negativeResults 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) { throw ('Negative validation failed: ' + (($negative -join ' ') -replace '\s+', ' ')) }
    $negativeLine = @($negative | Where-Object { $_ -match '^R9_NEGATIVE_OK ' }) | Select-Object -Last 1
    if (-not $negativeLine -or $negativeLine -notmatch '^R9_NEGATIVE_OK files=(\d+) rejected=(\d+) matched=(\d+)$') {
        throw 'Negative validation did not print expected counts.'
    }
    $negativeFiles = [int]$Matches[1]; $negativeRejected = [int]$Matches[2]; $negativeMatched = [int]$Matches[3]
    if ($negativeFiles -ne 43 -or $negativeRejected -ne 43 -or $negativeMatched -ne 43) {
        throw 'Negative counts differ from the reviewed manifest.'
    }
    Copy-Item -Path (Join-Path $negativeDir '*.jsonl') -Destination $negativeOutDir
    Copy-Item -LiteralPath (Join-Path $negativeDir 'expected.tsv') -Destination $negativeOutDir

    $eventBytes = [IO.File]::ReadAllBytes($eventsPath)
    if ($eventBytes.Length -gt 2 -and $eventBytes[0] -eq 0xEF -and $eventBytes[1] -eq 0xBB -and $eventBytes[2] -eq 0xBF) {
        throw 'events.jsonl must be UTF-8 without a BOM.'
    }
    if (@([IO.File]::ReadAllLines($eventsPath, [Text.Encoding]::UTF8)).Count -ne 54) {
        throw 'events.jsonl line count differs from the reviewed manifest.'
    }
    $expectedRows = @(Import-Csv -LiteralPath $expectedPath -Delimiter "`t")
    if ($expectedRows.Count -ne 54 -or (($expectedRows | ForEach-Object { [int]$_.alert } | Measure-Object -Sum).Sum -ne 18)) {
        throw 'expected.tsv row or alert total differs from the reviewed manifest.'
    }

    foreach ($name in 'ImPassiveTarget', 'ImPassiveObserver') {
        $source = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot "$name.cs")).Path
        $exe = Join-Path $native "$name.exe"
        $compile = @(& $csc /nologo /platform:x64 /codepage:65001 /warnaserror "/out:$exe" @refs $source 2>&1 |
            ForEach-Object { [string]$_ })
        if ($LASTEXITCODE -ne 0) {
            throw ("$name compile failed: " + (($compile -join ' ') -replace '\s+', ' '))
        }
    }
    $targetExe = Join-Path $native 'ImPassiveTarget.exe'
    $observerExe = Join-Path $native 'ImPassiveObserver.exe'

    $observerRuns = @(
        @{ Mode = 'callbacks'; Platform = 'QQ'; Prefix = 'callbacks-qq'; Truth = 'truth-callbacks-qq.tsv' },
        @{ Mode = 'snapshots'; Platform = 'QQ'; Prefix = 'snapshots-qq'; Truth = 'truth-snapshots-qq.tsv' },
        @{ Mode = 'snapshots'; Platform = 'WEIXIN'; Prefix = 'snapshots-weixin'; Truth = 'truth-snapshots-weixin.tsv' },
        @{ Mode = 'callbacks-close'; Platform = 'QQ'; Prefix = 'callbacks-close-qq'; Truth = 'truth-callbacks-close-qq.tsv' }
    )
    foreach ($run in $observerRuns) {
        $truthPath = Join-Path $passive $run.Truth
        $prefixPath = Join-Path $passive $run.Prefix
        $out = @(& $observerExe $run.Mode $targetExe $plan $truthPath $run.Platform $prefixPath 2>&1 |
            ForEach-Object { [string]$_ })
        if ($LASTEXITCODE -ne 0) {
            throw ("Observer $($run.Mode) failed: " + (($out -join ' ') -replace '\s+', ' '))
        }
        if (-not @($out | Where-Object { $_ -match '^OBSERVER_OK ' })) {
            throw ("Observer $($run.Mode) did not print success.")
        }
    }

    $guardOutFile = Join-Path $passive 'guard-results.tsv'
    $guardOut = @(& $observerExe guard-check $targetExe $plan (Join-Path $passive 'truth-guard.tsv') $guardOutFile 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0 -or -not @($guardOut | Where-Object { $_ -match '^GUARD_OK checks=3 accepted=1 rejected=2$' })) {
        throw ('Guard check failed: ' + (($guardOut -join ' ') -replace '\s+', ' '))
    }

    $statsOut = @(& $java -ea -cp $classes ImStats compare $plan $passive 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) { throw ('Statistics comparison failed: ' + (($statsOut -join ' ') -replace '\s+', ' ')) }
    $statsLine = @($statsOut | Where-Object { $_ -match '^R9_STATS_OK ' }) | Select-Object -Last 1
    if (-not $statsLine -or $statsLine -notmatch
        '^R9_STATS_OK callbackHits=(\d+) callbackMisses=(\d+) callbackFpWindows=(\d+) callbackFpSignals=(\d+) callbackDuplicates=(\d+) snapshotHits=(\d+) snapshotMisses=(\d+) snapshotFpSignals=(\d+) snapshotDuplicates=(\d+) snapshotWxHits=(\d+) snapshotWxMisses=(\d+) crossPlatformSharedIds=(\d+) closeAfterExit=(\d+) closeAfterUnsubscribe=(\d+) childForeground=(\d+)$') {
        throw 'Statistics comparison did not print expected counters.'
    }
    $v = @(1..15 | ForEach-Object { [int]$Matches[$_] })
    if ($v[0] -ne 4 -or $v[1] -ne 0 -or $v[2] -ne 4 -or $v[3] -ne 7 -or $v[4] -ne 7 -or
        $v[5] -ne 4 -or $v[6] -ne 1 -or $v[7] -ne 0 -or $v[8] -ne 0 -or
        $v[9] -ne 4 -or $v[10] -ne 1 -or $v[11] -ne 4 -or
        $v[12] -ne 0 -or $v[13] -ne 0 -or $v[14] -ne 0) {
        throw 'Measured observation counters differ from reviewed expectations.'
    }

    $checkSummary = {
        param([string]$file, [hashtable]$expectedValues)
        $rows = @(Import-Csv -LiteralPath $file -Delimiter "`t")
        $map = @{}
        foreach ($row in $rows) { $map[$row.metric] = $row.value }
        foreach ($key in $expectedValues.Keys) {
            if (-not $map.ContainsKey($key) -or [string]$map[$key] -ne [string]$expectedValues[$key]) {
                throw "Summary $([IO.Path]::GetFileName($file)) expected $key=$($expectedValues[$key]), got $($map[$key])"
            }
        }
    }
    & $checkSummary (Join-Path $passive 'callbacks-qq-summary.tsv') @{
        halted = 'false'; childForeground = 'false'; childForegroundCount = '0';
        lateCallbacksAfterRevoke = '0'; callbacksAfterExit = '0';
        unsubscribedAtRevoke = 'true'; rebuildObserved = 'true'; rebuildVerified = 'true';
        oldHandleUnavailable = 'true'; windowGenerations = '2'
    }
    & $checkSummary (Join-Path $passive 'callbacks-close-qq-summary.tsv') @{
        halted = 'false'; childForeground = 'false'; childForegroundCount = '0';
        callbacksAfterExit = '0'; callbacksAfterUnsubscribe = '0';
        unsubscribedAtExit = 'true'; rebuildVerified = 'true'; oldHandleUnavailable = 'true'; windowGenerations = '2'
    }
    foreach ($prefix in 'snapshots-qq', 'snapshots-weixin') {
        & $checkSummary (Join-Path $passive "$prefix-summary.tsv") @{
            halted = 'false'; childForeground = 'false'; childForegroundCount = '0';
            rebuildObserved = 'true'; rebuildVerified = 'true'; oldHandleUnavailable = 'true';
            windowGenerations = '2'; alerts = '4'; budgetExceededCount = '0'; snapshotErrors = '0';
            suppressedReuse = '1'; revoked = 'true'
        }
    }
    $guardRows = @(Import-Csv -LiteralPath $guardOutFile -Delimiter "`t")
    if ($guardRows.Count -ne 3 -or
        ($guardRows | Where-Object { $_.case -eq 'valid_handle' }).result -ne 'true' -or
        ($guardRows | Where-Object { $_.case -eq 'wrong_expected_pid' }).result -ne 'false' -or
        ($guardRows | Where-Object { $_.case -eq 'wrong_expected_pid' }).reason -ne 'PID_MISMATCH' -or
        ($guardRows | Where-Object { $_.case -eq 'zero_handle' }).result -ne 'false' -or
        ($guardRows | Where-Object { $_.case -eq 'zero_handle' }).reason -ne 'WINDOW_INVALID') {
        throw 'Guard result file is not as expected.'
    }
    if (-not (Test-Path -LiteralPath (Join-Path $passive 'observed-statistics.tsv')) -or
        -not (Test-Path -LiteralPath (Join-Path $passive 'cross-platform.tsv')) -or
        -not (Test-Path -LiteralPath (Join-Path $passive 'close-cleanup.tsv'))) {
        throw 'Statistics detail files are missing.'
    }

    $fixedEvents = Join-Path $target 'events.jsonl'
    $fixedExpected = Join-Path $target 'expected.tsv'
    $fixedNegative = Join-Path $target 'negative'
    $fixedState = 'preserved'
    if (Test-Path -LiteralPath $fixedEvents) {
        if ((Get-FileHash -LiteralPath $fixedEvents -Algorithm SHA256).Hash -ne
            (Get-FileHash -LiteralPath $eventsPath -Algorithm SHA256).Hash) {
            throw 'Existing fixed events.jsonl differs from this run; refusing to overwrite it.'
        }
    } else {
        Copy-Item -LiteralPath $eventsPath -Destination $fixedEvents
        $fixedState = 'initialized'
    }
    if (Test-Path -LiteralPath $fixedExpected) {
        if ((Get-FileHash -LiteralPath $fixedExpected -Algorithm SHA256).Hash -ne
            (Get-FileHash -LiteralPath $expectedPath -Algorithm SHA256).Hash) {
            throw 'Existing fixed expected.tsv differs from this run; refusing to overwrite it.'
        }
    } else {
        Copy-Item -LiteralPath $expectedPath -Destination $fixedExpected
        $fixedState = 'initialized'
    }
    if (Test-Path -LiteralPath $fixedNegative) {
        $fixedManifest = Join-Path $fixedNegative 'expected.tsv'
        if (-not (Test-Path -LiteralPath $fixedManifest -PathType Leaf) -or
            (Get-FileHash -LiteralPath $fixedManifest -Algorithm SHA256).Hash -ne
            (Get-FileHash -LiteralPath (Join-Path $negativeOutDir 'expected.tsv') -Algorithm SHA256).Hash) {
            throw 'Existing fixed negative manifest differs from this run; refusing to overwrite it.'
        }
        $fixedJsonl = @(Get-ChildItem -LiteralPath $fixedNegative -Filter '*.jsonl' -File |
            Sort-Object Name)
        $runJsonl = @(Get-ChildItem -LiteralPath $negativeOutDir -Filter '*.jsonl' -File |
            Sort-Object Name)
        if ($fixedJsonl.Count -ne $runJsonl.Count) {
            throw 'Existing fixed negative file count differs from this run; refusing to overwrite it.'
        }
        for ($index = 0; $index -lt $runJsonl.Count; $index++) {
            if ($fixedJsonl[$index].Name -ne $runJsonl[$index].Name -or
                (Get-FileHash -LiteralPath $fixedJsonl[$index].FullName -Algorithm SHA256).Hash -ne
                (Get-FileHash -LiteralPath $runJsonl[$index].FullName -Algorithm SHA256).Hash) {
                throw 'Existing fixed negative file differs from this run; refusing to overwrite it.'
            }
        }
    } else {
        New-Item -ItemType Directory -Path $fixedNegative | Out-Null
        Copy-Item -Path (Join-Path $negativeOutDir '*.jsonl') -Destination $fixedNegative
        Copy-Item -LiteralPath (Join-Path $negativeOutDir 'expected.tsv') -Destination $fixedNegative
        Copy-Item -LiteralPath (Join-Path $negativeOutDir 'negative-results.tsv') -Destination $fixedNegative
        $fixedState = 'initialized'
    }

    $summary = "IM_R9_OK events=$rows expectedRows=54 expectedAlerts=$alerts sampleFiles=$files " +
        "negatives=$negativeFiles negativesRejected=$negativeRejected " +
        "callbackHitUnit=arrivalStep " +
        "callbackHits=$($v[0]) callbackMisses=$($v[1]) callbackFpWindows=$($v[2]) callbackFpSignals=$($v[3]) callbackDuplicates=$($v[4]) " +
        "snapshotHitUnit=arrivalId " +
        "snapshotHits=$($v[5]) snapshotMisses=$($v[6]) snapshotFpSignals=$($v[7]) snapshotDuplicates=$($v[8]) " +
        "snapshotWxHits=$($v[9]) snapshotWxMisses=$($v[10]) crossPlatformSharedIds=$($v[11]) " +
        "closeAfterExit=$($v[12]) closeAfterUnsubscribe=$($v[13]) childForeground=$($v[14]) " +
        "guardRejected=2 realAccess=NOT_TESTED run=runs/$runName fixedContract=$fixedState"
    [IO.File]::WriteAllText((Join-Path $runDir 'summary.txt'), $summary + "`n", [Text.UTF8Encoding]::new($false))
    Write-Output $summary
    exit 0
}
catch {
    $message = $_.Exception.Message -replace '\s+', ' '
    [Console]::Error.WriteLine("IM_R9_FAILED reason=$message")
    exit 1
}
