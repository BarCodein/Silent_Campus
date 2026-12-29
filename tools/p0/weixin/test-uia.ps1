$ErrorActionPreference = 'Stop'
$framework = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319'
$build = Join-Path $PSScriptRoot ('build-' + [Guid]::NewGuid().ToString('N'))
$probe = Join-Path $build 'uia-fixture.exe'
$source = Join-Path $PSScriptRoot 'uia-fixture.cs'
$refs = @('/r:System.Drawing.dll', '/r:System.Windows.Forms.dll',
    "/r:$framework\WPF\UIAutomationClient.dll", "/r:$framework\WPF\UIAutomationTypes.dll",
    "/r:$framework\WPF\WindowsBase.dll")
New-Item -ItemType Directory -Path $build | Out-Null
try {
    & "$framework\csc.exe" /nologo /platform:x64 /codepage:65001 /warnaserror "/out:$probe" @refs $source
    if ($LASTEXITCODE -ne 0) { throw 'UIA fixture compile failed' }
    & $probe
    if ($LASTEXITCODE -ne 0) { throw "UIA fixture test failed: $LASTEXITCODE" }
}
finally {
    if (Test-Path -LiteralPath $probe) { Remove-Item -LiteralPath $probe }
    Remove-Item -LiteralPath $build
}
