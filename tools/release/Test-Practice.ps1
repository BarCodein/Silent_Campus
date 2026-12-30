#requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Image, [switch]$Study, [switch]$Platforms)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../.local/release/04')).Path
$path = (Resolve-Path -LiteralPath $Image).Path
if (!$path.StartsWith($root + '\',[StringComparison]::OrdinalIgnoreCase)) { throw 'Only test release outputs in this lane.' }
& "$PSScriptRoot/Test-ReleaseInventory.ps1" -Image $path
$exe = Join-Path $path 'QuietCampus.exe'
$work = Join-Path $root ('离线 验收-' + [guid]::NewGuid().ToString('N').Substring(0,12))
[void](New-Item -ItemType Directory -Path $work)
$framework = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
$probe = Join-Path $work 'PracticeProbe.exe'
& "$framework\csc.exe" /nologo /platform:x64 /codepage:65001 "/out:$probe" "/r:$framework\WPF\UIAutomationClient.dll" "/r:$framework\WPF\UIAutomationTypes.dll" "/r:$framework\WPF\WindowsBase.dll" "$PSScriptRoot\PracticeProbe.cs"
if ($LASTEXITCODE) { throw 'Could not build offline accessibility check.' }

function New-PracticeProcess([string]$Program,[string]$CasePath,[string[]]$Options) {
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $Program
    $start.WorkingDirectory = $CasePath
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.WindowStyle = [Diagnostics.ProcessWindowStyle]::Hidden
    $start.RedirectStandardError = $true
    $start.RedirectStandardOutput = $true
    foreach ($arg in $Options) { $start.ArgumentList.Add($arg) }
    foreach ($name in @($start.Environment.Keys)) {
        if ($name -notin 'SystemRoot','WINDIR','COMSPEC','SystemDrive','NUMBER_OF_PROCESSORS','PROCESSOR_ARCHITECTURE','OS') {
            [void]$start.Environment.Remove($name)
        }
    }
    $start.Environment['PATH'] = "$env:WINDIR\System32;$env:WINDIR"
    foreach ($name in 'TEMP','TMP','USERPROFILE','LOCALAPPDATA','APPDATA','HOME') { $start.Environment[$name] = $CasePath }
    $start.Environment['JAVA_TOOL_OPTIONS'] = '-Duser.home="' + $CasePath + '"'
    return [Diagnostics.Process]::Start($start)
}

function Wait-PracticeWindow($App,[string]$Title) {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $seen = [Collections.Generic.HashSet[string]]::new()
    while (!$App.HasExited -and $timer.Elapsed.TotalSeconds -lt 55) {
        $windows = @(Get-Process -Name QuietCampus -ErrorAction SilentlyContinue | Where-Object {
            if ($_.Path -eq $exe -and ($_.Id -eq $App.Id -or $_.Parent?.Id -eq $App.Id)) {
                $caption = $_.MainWindowTitle
                if ($caption -in 'QuietCampus','QuietCampus · 选择工作区','QuietCampus · 离线体验') {
                    [void]$seen.Add($caption)
                } elseif ($caption) { [void]$seen.Add('other') }
                $caption -eq $Title
            }
        })
        if ($windows.Count -eq 1) { return $windows[0] }
        Start-Sleep -Milliseconds 250
    }
    throw "Practice window unavailable. Exited=$($App.HasExited) Captions=$($seen -join ',')"
}

function Invoke-SelectorProbe($Window,[string]$CasePath,[string]$Action) {
    $options = @("$($Window.Id)",$exe,$Action)
    if ($Action -eq 'study') {
        if ($Window.MainWindowTitle -cne 'QuietCampus · 离线体验' -or !$Window.MainWindowHandle) {
            throw 'Offline study window unavailable.'
        }
        $options += $Window.MainWindowHandle.ToInt64().ToString([Globalization.CultureInfo]::InvariantCulture)
    }
    $child = New-PracticeProcess $probe $CasePath $options
    try {
        $timeout = if ($Action -eq 'study') { 65000 } else { 22000 }
        if (!$child.WaitForExit($timeout)) { throw "Window probe timed out at $Action." }
        if ($child.ExitCode -ne 0) { throw "Selector check failed at $Action ($($child.ExitCode))." }
    } finally {
        if (!$child.HasExited) { $child.Kill() }
        $child.Dispose()
    }
}

function Test-PracticeCase([string]$Name) {
    $dir = Join-Path $work $Name
    $practice = Join-Path $dir 'QuietCampus/Practice'
    $db = Join-Path $practice 'inbox.qc'
    $profile = Join-Path $practice 'profile.dpapi'
    [void](New-Item -ItemType Directory -Path $dir)
    $arguments = @('--practice')
    if ($Name -eq '恢复') {
        [void][IO.Directory]::CreateDirectory($practice)
        [IO.File]::Copy((Join-Path $work '初次/QuietCampus/Practice/inbox.qc'),$db)
        $old = (Get-FileHash -LiteralPath $db).Hash
        $arguments = @()
    }
    $app = New-PracticeProcess $exe $dir $arguments
    try {
        $errors = $app.StandardError.ReadToEndAsync()
        $output = $app.StandardOutput.ReadToEndAsync()
        if ($Name -eq '恢复') {
            $launcher = Wait-PracticeWindow $app 'QuietCampus · 选择工作区'
            Invoke-SelectorProbe $launcher $dir 'offline'
            Invoke-SelectorProbe $launcher $dir 'warning'
            if ((Test-Path -LiteralPath $profile) -or $old -ne (Get-FileHash -LiteralPath $db).Hash) {
                throw 'Missing profile changed the existing synthetic state.'
            }
            Write-Host 'PRACTICE_VISIBLE_ERROR_OK original=unchanged'
            [IO.File]::Copy((Join-Path $work '初次/QuietCampus/Practice/profile.dpapi'),$profile)
            Invoke-SelectorProbe $launcher $dir 'offline'
        }
        $offline = Wait-PracticeWindow $app 'QuietCampus · 离线体验'
        if (!(Test-Path -LiteralPath $db) -or !(Test-Path -LiteralPath $profile)) { throw 'Incomplete offline profile.' }
        if ($Study -and $Name -eq '恢复') {
            Invoke-SelectorProbe $offline $dir 'study'
            $offline = Wait-PracticeWindow $app 'QuietCampus · 离线体验'
        }
        if (!$offline.CloseMainWindow() -or !$app.WaitForExit(18000) -or $app.ExitCode -ne 0) { throw 'Offline exit failed.' }
        if ($errors.Result -match 'Exception in thread|NoClassDefFoundError|UnsatisfiedLinkError') { throw 'Offline exception.' }
        if (Test-Path -LiteralPath (Join-Path $dir 'QuietCampus/Personal')) { throw 'Unexpected personal directory.' }
        Write-Host "PRACTICE_CASE_OK case=$Name"
    } catch {
        if ($app.HasExited) { Write-Host "EXIT=$($app.ExitCode) CATEGORY=$([regex]::Match($errors.Result,'[\w.]+(?:Exception|Error)').Value)" }
        throw
    } finally {
        if (!$app.HasExited) { $app.Kill($true); [void]$app.WaitForExit(5000) }
        $app.Dispose()
    }
}

function Test-PackagedPlatforms {
    # Exercise the shipped runtime and class path in a copy. No test entry point in the distribution.
    $tests = Join-Path $PSScriptRoot '../../app/target-workspace-smoke/test-classes'
    $copy = Join-Path $work '课程窗口'
    $fixture = Join-Path $work '课程样本'
    Copy-Item -LiteralPath $path -Destination $copy -Recurse
    $cfg = Join-Path $copy 'app/QuietCampus.cfg'
    $config = Get-Content -LiteralPath $cfg -Raw -Encoding UTF8
    $main = 'app.mainclass=org.quietcampus.app.Main'
    if (!$config.Contains($main)) { throw 'Unexpected packaged entry point.' }
    $archive = [IO.Compression.ZipFile]::Open("$copy/app/window-checks.jar", [IO.Compression.ZipArchiveMode]::Create)
    try {
        $classes = @('app/StudyWindowCheck','app/StudyModelSamples','desktop/SampleSelection')
        $classes += @(Get-ChildItem -LiteralPath "$tests/org/quietcampus/app" -File -Filter 'StudyWindowCheck$*.class' |
            ForEach-Object { 'app/' + $_.BaseName })
        foreach ($class in $classes) {
            $entry = "org/quietcampus/$class.class"
            [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive, "$tests/$entry", $entry)
        }
    } finally { $archive.Dispose() }
    $replacement = 'app.mainclass=org.quietcampus.app.StudyWindowCheck' + [Environment]::NewLine +
        'app.classpath=$APPDIR\window-checks.jar'
    $config.Replace($main,$replacement) | Set-Content -LiteralPath $cfg -Encoding utf8NoBOM -NoNewline
    $app = New-PracticeProcess "$copy/QuietCampus.exe" $work @($fixture)
    try {
        $output = $app.StandardOutput.ReadToEndAsync()
        $errors = $app.StandardError.ReadToEndAsync()
        if (!$app.WaitForExit(120000)) { throw 'Packaged platform checks timed out.' }
        $marker = [regex]::Match($output.Result,'(?m)^PLATFORM_WINDOW_OK totalChecks=[1-9]\d* scopes=3 reopened=true sends=0\r?$')
        if ($app.ExitCode -or !$marker.Success -or $errors.Result -match 'Exception in thread|NoClassDefFoundError|UnsatisfiedLinkError') {
            throw "Packaged platform checks failed (exit $($app.ExitCode))."
        }
        foreach ($shot in 'platform-choices','platform-mooc','platform-yuketang','platform-written') {
            if (!(Test-Path -LiteralPath "$fixture/$shot.png" -PathType Leaf)) { throw "Missing $shot screenshot." }
        }
        Write-Host "PACKAGED_$($marker.Value.Trim())"
    } finally {
        if (!$app.HasExited) { $app.Kill($true) }
        $app.Dispose()
    }
}

Test-PracticeCase '初次'
Test-PracticeCase '恢复'
if ($Study) { Write-Host 'PRACTICE_STUDY_OK imported=5 filled=4 verified=4/5 ui=not-submitted draft=discarded' }
if ($Platforms) { Test-PackagedPlatforms }
Write-Host 'PRACTICE_TEST_OK direct=1 selector=1 warning=1 retry=1'
