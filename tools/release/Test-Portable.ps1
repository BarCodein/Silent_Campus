#requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Image, [ValidateRange(15,180)][int]$TimeoutSeconds = 60)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../.local/release/04')).Path
$path = (Resolve-Path -LiteralPath $Image).Path
if (!$path.StartsWith($root + '\',[StringComparison]::OrdinalIgnoreCase)) { throw 'Only test release outputs in this lane.' }
$exe = Join-Path $path 'QuietCampus.exe'
foreach ($relative in 'QuietCampus.exe','app/QuietCampus.cfg','app/quietcampus.jar','runtime/bin/server/jvm.dll',
    'runtime/lib/modules','app/legal/THIRD-PARTY.txt','app/legal/Runtime-LICENSE.txt') {
    if (!(Test-Path -LiteralPath (Join-Path $path $relative) -PathType Leaf)) { throw "Missing $relative" }
}
$cfg = Get-Content -LiteralPath "$path/app/QuietCampus.cfg" -Raw -Encoding UTF8
if (!$cfg.Contains('app.mainclass=org.quietcampus.app.Main') -or !$cfg.Contains('javafx.controls') -or
        $cfg -match '(?im)^\s*(?:arguments=|java-options=-Duser.home=)' -or $cfg -match '(?i)[a-z]:[\\/]') {
    throw 'Unexpected main entry or absolute path in launcher.'
}
foreach ($lib in Get-ChildItem -LiteralPath "$path/app" -File -Filter '*.jar') {
    if (!$cfg.Contains($lib.Name)) { throw "Unreachable application dependency $($lib.Name)" }
}
if (@(Get-ChildItem -LiteralPath "$path/app/fx" -Filter 'javafx-*-win.jar').Count -ne 3) { throw 'Incomplete JavaFX runtime.' }
$work = Join-Path $root ('测试 空间-' + [guid]::NewGuid().ToString('N').Substring(0,12))
[void](New-Item -ItemType Directory -Path $work)

function Invoke-PortableCheck([string]$Mode,[string]$Expected) {
    $case = Join-Path $work $Mode
    [void](New-Item -ItemType Directory -Path $case)
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $exe
    $start.WorkingDirectory = $case
    $start.UseShellExecute = $false
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    $start.CreateNoWindow = $true
    $start.WindowStyle = [Diagnostics.ProcessWindowStyle]::Hidden
    if ($Mode -ne 'selector') { $start.ArgumentList.Add("--$Mode") }
    foreach ($key in @($start.Environment.Keys)) {
        if ($key -notin 'SystemRoot','WINDIR','COMSPEC','SystemDrive','NUMBER_OF_PROCESSORS','PROCESSOR_ARCHITECTURE','OS') {
            [void]$start.Environment.Remove($key)
        }
    }
    $start.Environment['PATH'] = "$env:WINDIR\System32;$env:WINDIR"
    foreach ($key in @('TEMP','TMP','USERPROFILE','LOCALAPPDATA','APPDATA','HOME')) { $start.Environment[$key] = $case }
    $start.Environment['JAVA_TOOL_OPTIONS'] = '-Duser.home="' + $case + '"'
    $p = [Diagnostics.Process]::Start($start)
    try {
        $stdout = $p.StandardOutput.ReadToEndAsync()
        $stderr = $p.StandardError.ReadToEndAsync()
        if ($Mode -eq 'selector') {
            $found = $false
            $timer = [Diagnostics.Stopwatch]::StartNew()
            while (!$p.HasExited -and $timer.Elapsed.TotalSeconds -lt $TimeoutSeconds) {
                # Windows jpackage can host the JVM in a second process with the same executable.
                $windows = @(Get-Process -Name 'QuietCampus' -ErrorAction SilentlyContinue | Where-Object {
                    $_.Path -eq $exe -and ($_.Id -eq $p.Id -or $_.Parent?.Id -eq $p.Id) -and
                        $_.MainWindowTitle -eq 'QuietCampus · 选择工作区'
                })
                if ($windows.Count -eq 1) {
                    $found = $windows[0].CloseMainWindow()
                    if ($found) { break }
                }
                Start-Sleep -Milliseconds 200
            }
            if (!$found) {
                throw 'Workspace selector not detected or could not close.'
            }
        }
        if (!$p.WaitForExit($TimeoutSeconds * 1000)) { throw "Timeout in $Mode" }
        $output = $stdout.GetAwaiter().GetResult()
        $errors = $stderr.GetAwaiter().GetResult()
        if ($p.ExitCode -ne 0 -or $errors -match '(Exception in thread|NoClassDefFoundError|UnsatisfiedLinkError|Error occurred)') {
            $type = [regex]::Match($errors,'[\w.]+(?:Exception|Error)').Value
            throw "Launcher failure in $Mode, exit=$($p.ExitCode) category=$type"
        }
        if ($Mode -eq 'selector') {
            if (Get-ChildItem -LiteralPath $case -Recurse -File -Include '*.db','*.qc') { throw 'Selector opened a workspace.' }
        } else {
            if (!$output.Contains($Expected)) { throw "Missing $Mode success marker." }
            $db = Join-Path $case ".local/$Mode/inbox.db"
            if (!(Test-Path -LiteralPath $db -PathType Leaf) -or (Get-Item -LiteralPath $db).Length -eq 0) {
                throw 'Missing isolated synthetic database.'
            }
        }
        Write-Host "PORTABLE_CHECK_OK mode=$Mode"
    } finally {
        if (!$p.HasExited) { $p.Kill($true); [void]$p.WaitForExit(5000) }
        $p.Dispose()
    }
}

Invoke-PortableCheck 'smoke' 'DEMO_OK items=3 tasks=2'
Invoke-PortableCheck 'ui-smoke' 'UI_SMOKE_OK items=3 filtered=2'
Invoke-PortableCheck 'selector' ''
Write-Host 'PORTABLE_TEST_OK checks=3'
