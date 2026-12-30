#requires -Version 7.2
$ErrorActionPreference = 'Stop'
$framework = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
$build = Join-Path $env:TEMP ('QuietCampus-uia-lifecycle-' + [Guid]::NewGuid().ToString('N'))
$probe = Join-Path $build 'UiaLifecycleFixture.exe'
$source = Join-Path $PSScriptRoot 'UiaLifecycleFixture.cs'
$refs = @(
    '/r:System.Core.dll',
    '/r:System.Drawing.dll',
    '/r:System.Windows.Forms.dll',
    "/r:$framework\WPF\UIAutomationClient.dll",
    "/r:$framework\WPF\UIAutomationTypes.dll",
    "/r:$framework\WPF\WindowsBase.dll"
)
New-Item -ItemType Directory -Path $build | Out-Null
try {
    & "$framework\csc.exe" /nologo /platform:x64 /codepage:65001 /warnaserror "/out:$probe" @refs $source
    if ($LASTEXITCODE -ne 0) { throw 'UIA lifecycle fixture compile failed' }
    & $probe observe
    if ($LASTEXITCODE -ne 0) { throw "UIA lifecycle experiment failed: $LASTEXITCODE" }
}
finally {
    if (Test-Path -LiteralPath $probe) { Remove-Item -LiteralPath $probe }
    if (Test-Path -LiteralPath $build) { Remove-Item -LiteralPath $build -Recurse -Force }
}
