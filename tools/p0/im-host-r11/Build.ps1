[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
if ((Get-Content -LiteralPath "$root/docs/agents/round11/README.md" -Encoding UTF8) -notcontains 'STATE=RUNNING') {
    throw 'Round is not running.'
}
foreach ($part in 'target-round11','target-round11/A') {
    $dir = Join-Path $root $part
    if ((Test-Path -LiteralPath $dir) -and ((Get-Item -LiteralPath $dir -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Unexpected link' }
}
$out = Join-Path $root ('target-round11/A/probe-' + [guid]::NewGuid().ToString('N'))
[void](New-Item -ItemType Directory -Path $out)
$fx = Join-Path $env:WINDIR 'Microsoft.NET/Framework64/v4.0.30319'
$file = Join-Path $out 'BackgroundCheck.exe'
$refs = @('UIAutomationClient','UIAutomationTypes','WindowsBase' | ForEach-Object { "/r:$fx\WPF\$_.dll" })
$sources = @('Run.cs','Measure.cs','Fixture.cs' | ForEach-Object { Join-Path $PSScriptRoot $_ })
& "$fx/csc.exe" /nologo /platform:x64 /codepage:65001 /warnaserror /r:System.Windows.Forms.dll /r:System.Drawing.dll @refs "/out:$file" @sources | Out-Host
if ($LASTEXITCODE) { throw 'Build failed.' }
$file
