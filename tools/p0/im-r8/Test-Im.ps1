#requires -Version 7.2
param()

if ($args -and $args.Count -ne 0) {
    [Console]::Error.WriteLine('IM_R8_REFUSED reason=NO_ARGUMENTS_ACCEPTED')
    exit 2
}

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
Set-Location -LiteralPath $repo
$target = Join-Path $repo 'target-round8/D'
$classes = Join-Path $target 'classes'
$eventsPath = Join-Path $target 'events.jsonl'
$expectedPath = Join-Path $target 'expected-reminders.tsv'
$negativeOut = Join-Path $target 'negative/negative-results.tsv'
$uiaDir = Join-Path $target 'uia'
$nativeDir = Join-Path $target 'native'
$summaryPath = Join-Path $target 'summary.txt'

try {
    if ($env:OS -ne 'Windows_NT') { throw 'Windows is required for the synthetic UIA window experiment.' }

    $homes = [System.Collections.Generic.List[string]]::new()
    if ($env:JAVA_HOME) { $homes.Add($env:JAVA_HOME) }
    $javacCommand = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javacCommand) {
        $homes.Add((Split-Path -Parent (Split-Path -Parent $javacCommand.Source)))
    }
    $javaDirectory = 'C:\Program Files\Java'
    if (Test-Path -LiteralPath $javaDirectory -PathType Container) {
        Get-ChildItem -LiteralPath $javaDirectory -Directory |
            Sort-Object Name -Descending |
            ForEach-Object { $homes.Add($_.FullName) }
    }
    $jdk = $null
    foreach ($homePath in $homes) {
        if ((Test-Path -LiteralPath (Join-Path $homePath 'bin/javac.exe') -PathType Leaf) -and
            (Test-Path -LiteralPath (Join-Path $homePath 'bin/java.exe') -PathType Leaf)) {
            $jdk = $homePath
            break
        }
    }
    if (-not $jdk) { throw 'JDK 21 or JDK 25 with javac and java is required; nothing was installed.' }
    $javac = Join-Path $jdk 'bin/javac.exe'
    $java = Join-Path $jdk 'bin/java.exe'

    $framework = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
    $csc = Join-Path $framework 'csc.exe'
    if (-not (Test-Path -LiteralPath $csc -PathType Leaf)) { throw 'Windows .NET Framework C# compiler was not found.' }
    $uiaClient = Join-Path $framework 'WPF/UIAutomationClient.dll'
    $uiaTypes = Join-Path $framework 'WPF/UIAutomationTypes.dll'
    $windowsBase = Join-Path $framework 'WPF/WindowsBase.dll'
    if (-not (Test-Path -LiteralPath $uiaClient -PathType Leaf) -or
        -not (Test-Path -LiteralPath $uiaTypes -PathType Leaf) -or
        -not (Test-Path -LiteralPath $windowsBase -PathType Leaf)) {
        throw 'WPF UI Automation client assemblies were not found.'
    }

    New-Item -ItemType Directory -Path $classes, $uiaDir, $nativeDir -Force | Out-Null
    if (Test-Path -LiteralPath (Join-Path $target 'negative')) {
        Remove-Item -LiteralPath (Join-Path $target 'negative') -Recurse -Force
    }
    New-Item -ItemType Directory -Path (Split-Path -Parent $negativeOut) -Force | Out-Null

    $javaSource = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'ImReplay.java')).Path
    $javaCompile = @(& $javac -encoding UTF-8 --release 21 -proc:none -d $classes $javaSource 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) {
        throw ('Java replay compile failed: ' + (($javaCompile -join ' ') -replace '\s+', ' '))
    }
    $samples = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'samples')).Path
    $negativeDir = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'negative')).Path

    $generate = @(& $java -ea -cp $classes ImReplay generate $samples $eventsPath $expectedPath 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) {
        throw ('Event generation failed: ' + (($generate -join ' ') -replace '\s+', ' '))
    }
    $generateLine = @($generate | Where-Object { $_ -match '^REPLAY_GENERATE_OK ' }) | Select-Object -Last 1
    if (-not $generateLine -or
        $generateLine -notmatch '^REPLAY_GENERATE_OK sequences=(\d+) events=(\d+) reminders=(\d+) gaps=(\d+)$') {
        throw 'Event generation did not print the expected counts.'
    }
    $sequences = [int]$Matches[1]
    $eventCount = [int]$Matches[2]
    $reminderCount = [int]$Matches[3]
    $gapCount = [int]$Matches[4]
    if ($sequences -ne 10 -or $eventCount -ne 41 -or $reminderCount -ne 13 -or $gapCount -ne 1) {
        throw 'Generated synthetic sequence counts differ from the reviewed manifest.'
    }

    $verify = @(& $java -ea -cp $classes ImReplay verify $eventsPath $expectedPath 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) {
        throw ('Separate replay verification failed: ' + (($verify -join ' ') -replace '\s+', ' '))
    }
    if (-not @($verify | Where-Object { $_ -match
            '^REPLAY_VERIFY_OK sequences=10 events=41 reminders=13$' })) {
        throw 'Separate replay verification did not confirm the expected counts.'
    }

    $negative = @(& $java -ea -cp $classes ImReplay negative $negativeDir $negativeOut 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) {
        throw ('Negative replay failed: ' + (($negative -join ' ') -replace '\s+', ' '))
    }
    $negativeLine = @($negative | Where-Object { $_ -match '^REPLAY_NEGATIVE_OK ' }) | Select-Object -Last 1
    if (-not $negativeLine -or
        $negativeLine -notmatch '^REPLAY_NEGATIVE_OK files=(\d+) rejected=(\d+) matched=(\d+)$') {
        throw 'Negative replay did not print the expected counts.'
    }
    $negativeFiles = [int]$Matches[1]
    $negativeRejected = [int]$Matches[2]
    $negativeMatched = [int]$Matches[3]
    if ($negativeFiles -ne 45 -or $negativeRejected -ne 45 -or $negativeMatched -ne 45) {
        throw 'Negative case counts differ from the reviewed manifest.'
    }

    $eventBytes = [System.IO.File]::ReadAllBytes($eventsPath)
    if ($eventBytes.Length -gt 2 -and $eventBytes[0] -eq 0xEF -and $eventBytes[1] -eq 0xBB -and $eventBytes[2] -eq 0xBF) {
        throw 'events.jsonl must be UTF-8 without a BOM.'
    }
    $eventLines = [System.IO.File]::ReadAllLines($eventsPath, [System.Text.Encoding]::UTF8)
    if ($eventLines.Count -ne 41) { throw 'events.jsonl line count differs from the reviewed manifest.' }
    $expectedRows = @(Import-Csv -LiteralPath $expectedPath -Delimiter "`t")
    if ($expectedRows.Count -ne 10) { throw 'Expected reminder table does not contain ten sequences.' }
    $expectedSum = ($expectedRows | ForEach-Object { [long]$_.reminders } | Measure-Object -Sum).Sum
    if ($expectedSum -ne 13) { throw 'Expected reminder table total differs from the reviewed manifest.' }

    $uiaSource = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'ImUiaFixture.cs')).Path
    $uiaExe = Join-Path $nativeDir 'ImUiaFixture.exe'
    $uiaRefs = @(
        '/r:System.Core.dll',
        '/r:System.Drawing.dll',
        '/r:System.Windows.Forms.dll',
        "/r:$uiaClient",
        "/r:$uiaTypes",
        "/r:$windowsBase"
    )
    $uiaCompile = @(& $csc /nologo /platform:x64 /codepage:65001 /warnaserror "/out:$uiaExe" @uiaRefs $uiaSource 2>&1 |
        ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) {
        throw ('UIA fixture compile failed: ' + (($uiaCompile -join ' ') -replace '\s+', ' '))
    }
    $uiaOut = @(& $uiaExe observe $uiaDir 2>&1 | ForEach-Object { [string]$_ })
    if ($LASTEXITCODE -ne 0) {
        throw ('UIA fixture failed: ' + (($uiaOut -join ' ') -replace '\s+', ' '))
    }
    $uiaLine = @($uiaOut | Where-Object { $_ -match '^UIA_OK ' }) | Select-Object -Last 1
    if (-not $uiaLine -or $uiaLine -notmatch
        '^UIA_OK kinds=(\d+) checks=(\d+) focusChecks=(\d+) structureCallbacks=(\d+) propertyCallbacks=(\d+) arrivalCallbacks=(\d+) updateCallbacks=(\d+) removeCallbacks=(\d+) reopenCallbacks=(\d+)$') {
        throw 'UIA fixture did not print the expected statistics.'
    }
    $uiaKinds = [int]$Matches[1]
    $uiaChecks = [int]$Matches[2]
    $uiaFocus = [int]$Matches[3]
    $uiaStructure = [int]$Matches[4]
    $uiaProperty = [int]$Matches[5]
    $uiaArrival = [int]$Matches[6]
    $uiaUpdate = [int]$Matches[7]
    $uiaRemove = [int]$Matches[8]
    $uiaReopen = [int]$Matches[9]
    if ($uiaKinds -ne 2 -or $uiaChecks -ne 102 -or $uiaFocus -ne 18 -or
        $uiaStructure -le 0 -or $uiaProperty -le 0 -or $uiaArrival -le 0 -or
        $uiaUpdate -le 0 -or $uiaRemove -le 0 -or $uiaReopen -le 0) {
        throw 'UIA fixture statistics did not satisfy the reviewed minimum.'
    }
    $observationsPath = Join-Path $uiaDir 'uia-observations.tsv'
    $observations = Get-Content -LiteralPath $observationsPath -Raw -Encoding utf8
    $summaryFile = (Get-Content -LiteralPath (Join-Path $uiaDir 'uia-summary.txt') -Raw -Encoding utf8).Trim()
    if ($summaryFile -cne $uiaLine) { throw 'UIA summary file differs from the observed stdout summary.' }
    if ($observations -match '合成|初始快照|隐藏后最终版|合成发送者') {
        throw 'UIA observations unexpectedly contain synthetic message content.'
    }
    $requiredObservations = @(
        "FIXTURE`tprovider`taccessibilityEvents`texplicit-synthetic-raise",
        "DIRECT`tsubscribe`tchannelReady`ttrue",
        "GROUP`tsubscribe`tchannelReady`ttrue",
        "DIRECT`treopen-subscribe`tchannelReady`ttrue",
        "GROUP`treopen-subscribe`tchannelReady`ttrue",
        "DIRECT`tfocus`tchildNeverForeground`ttrue",
        "GROUP`tfocus`tchildNeverForeground`ttrue",
        "DIRECT`tarrive`tcallbackObserved`ttrue",
        "GROUP`tarrive`tcallbackObserved`ttrue",
        "DIRECT`tupdate`truntimeIdStable`ttrue",
        "GROUP`tupdate`truntimeIdStable`ttrue",
        "DIRECT`treuse`truntimeIdStable`ttrue",
        "GROUP`treuse`truntimeIdStable`ttrue",
        "DIRECT`tremove`tcallbackObserved`ttrue",
        "GROUP`tremove`tcallbackObserved`ttrue",
        "DIRECT`thide`tpreviewVisible`tfalse",
        "GROUP`thide`tpreviewVisible`tfalse",
        "DIRECT`tshow`tlatestText`ttrue",
        "GROUP`tshow`tlatestText`ttrue",
        "DIRECT`treopen`truntimeIdChanged`ttrue",
        "GROUP`treopen`truntimeIdChanged`ttrue"
    )
    foreach ($required in $requiredObservations) {
        if (-not $observations.Contains($required)) {
            throw ('UIA observation evidence is missing: ' + $required)
        }
    }

    $staticScript = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot 'Test-NotificationStatic.ps1')).Path
    $staticOut = @(& $staticScript 2>&1 | ForEach-Object { [string]$_ })
    $staticLine = @($staticOut | Where-Object { $_ -match '^NOTIFICATION_STATIC_OK ' }) | Select-Object -Last 1
    if (-not $staticLine -or $staticLine -notmatch
        '^NOTIFICATION_STATIC_OK manifests=(\d+) capable=(\d+) denied=(\d+) matched=(\d+) notificationApiCalls=0 sign=false install=false register=false$') {
        throw 'Static notification manifest check did not print the expected statistics.'
    }
    $manifestCount = [int]$Matches[1]
    $manifestCapable = [int]$Matches[2]
    $manifestDenied = [int]$Matches[3]
    $manifestMatched = [int]$Matches[4]
    if ($manifestCount -ne 8 -or $manifestCapable -ne 1 -or $manifestDenied -ne 7 -or
        $manifestMatched -ne 8) {
        throw 'Static notification manifest counts differ from the reviewed set.'
    }
    $staticResults = @(Import-Csv -LiteralPath (Join-Path $target 'notification/static-manifest-results.tsv') -Delimiter "`t")
    if ($staticResults.Count -ne 8) { throw 'Static manifest results table is incomplete.' }

    $summary = "IM_R8_OK sequences=$sequences events=$eventCount expectedReminders=$reminderCount " +
        "negativeCases=$negativeFiles negativeRejected=$negativeRejected " +
        "uiaKinds=$uiaKinds uiaChecks=$uiaChecks uiaFocusChecks=$uiaFocus " +
        "uiaStructureCallbacks=$uiaStructure uiaPropertyCallbacks=$uiaProperty " +
        "uiaArrivalCallbacks=$uiaArrival uiaUpdateCallbacks=$uiaUpdate " +
        "uiaRemoveCallbacks=$uiaRemove uiaReopenCallbacks=$uiaReopen " +
        "manifests=$manifestCount manifestCapable=$manifestCapable manifestDenied=$manifestDenied " +
        "realAccess=NOT_TESTED"
    [System.IO.File]::WriteAllText($summaryPath, $summary + "`n", [System.Text.UTF8Encoding]::new($false))
    Write-Output $summary
    exit 0
}
catch {
    $message = $_.Exception.Message -replace '\s+', ' '
    [Console]::Error.WriteLine("IM_R8_FAILED reason=$message")
    exit 1
}
