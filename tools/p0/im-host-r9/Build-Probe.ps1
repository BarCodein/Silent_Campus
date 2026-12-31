#requires -Version 7.2
[CmdletBinding()]
param()
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
foreach ($part in 'target-round9','target-round9/A') {
    $p = Join-Path $root $part
    if ((Test-Path -LiteralPath $p) -and ((Get-Item -Force -LiteralPath $p).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw 'Unexpected output link'
    }
}
$out = Join-Path $root ('target-round9/A/probe-' + [guid]::NewGuid().ToString('N'))
[void](New-Item -ItemType Directory -Path $out)
$framework = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
$file = Join-Path $out 'WindowProbe.exe'
$refs = @('UIAutomationClient','UIAutomationTypes','WindowsBase' | ForEach-Object { "/r:$framework/WPF/$_.dll" })
& "$framework/csc.exe" /nologo /platform:x64 /codepage:65001 /warnaserror /debug:pdbonly /r:System.Windows.Forms.dll /r:System.Drawing.dll @refs "/out:$file" (Join-Path $PSScriptRoot WindowProbe.cs) (Join-Path $PSScriptRoot OwnWindow.cs) | Out-Host
if ($LASTEXITCODE) { throw 'Probe compilation failed' }
$file
