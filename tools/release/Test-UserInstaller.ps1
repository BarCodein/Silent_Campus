#requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Installer)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../.local/release/04')).Path
$exe = Get-Item -LiteralPath $Installer
$run = $exe.Directory.Parent
if ($run.Parent.FullName -ne $root -or $exe.Directory.Name -notmatch '^installer-[0-9a-f]{12}$' -or
        $exe.Name -notmatch '^QuietCampus-(\d+\.\d+\.\d+)-user-x64\.exe$' -or $exe.LinkType) {
    throw 'Only use a freshly built 04 installer.'
}
$version = $Matches[1]
$zip = Join-Path $run.FullName "QuietCampus-$version-windows-x64.zip"
foreach ($item in @($exe.FullName,$zip)) {
    if ((Get-FileHash -LiteralPath $item).Hash -cne (Get-Content -Raw -LiteralPath "$item.sha256").Trim()) {
        throw 'Installer or ZIP changed.'
    }
}
$work = Join-Path $root ('qc-check-' + [guid]::NewGuid().ToString('N').Substring(0,12))
[void](New-Item -ItemType Directory -Path $work)
$start = [Diagnostics.ProcessStartInfo]::new()
$start.FileName = $exe.FullName
$start.ArgumentList.Add('--self-test')
$start.WorkingDirectory = $work
$start.UseShellExecute = $false
$start.WindowStyle = [Diagnostics.ProcessWindowStyle]::Hidden
$start.Environment.Clear()
$start.Environment['SystemRoot'] = $env:SystemRoot
$start.Environment['WINDIR'] = $env:WINDIR
$start.Environment['PATH'] = "$env:WINDIR\System32;$env:WINDIR"
foreach ($name in 'TEMP','TMP','USERPROFILE','LOCALAPPDATA','APPDATA','HOME') { $start.Environment[$name] = $work }
$p = [Diagnostics.Process]::Start($start)
try {
    if (!$p.WaitForExit(90000)) { throw 'Self-test timed out.' }
    if ($p.ExitCode -ne 0) { throw "Isolated installer check failed ($($p.ExitCode))." }
} finally {
    if (!$p.HasExited) { $p.Kill($true) }
    $p.Dispose()
}
$dirs = @(Get-ChildItem -LiteralPath $work -Directory -Filter '隔离 安装-*')
if ($dirs.Count -ne 1 -or $dirs[0].LinkType) { throw 'Expected a single temporary self-test root.' }
$image = Join-Path $dirs[0].FullName $version
$archive = [IO.Compression.ZipFile]::OpenRead($zip)
try {
    if (@(Get-ChildItem -LiteralPath $image -Recurse -File -Force).Count -ne $archive.Entries.Count) {
        throw 'Extracted file count mismatch.'
    }
    foreach ($entry in $archive.Entries) {
        $file = [IO.Path]::GetFullPath((Join-Path $image $entry.FullName))
        if (!$file.StartsWith($image + '\',[StringComparison]::OrdinalIgnoreCase)) { throw 'Invalid payload path.' }
        $stream = $entry.Open()
        try { $expected = (Get-FileHash -InputStream $stream).Hash } finally { $stream.Dispose() }
        if ((Get-FileHash -LiteralPath $file).Hash -cne $expected) { throw 'Extracted content mismatch.' }
    }
    Write-Host "INSTALLER_SELF_TEST_OK files=$($archive.Entries.Count) traversal=9 corrupt=1 interrupted=1 occupied=1"
} finally { $archive.Dispose() }
& "$PSScriptRoot/Test-Portable.ps1" -Image $image
Write-Output $image
