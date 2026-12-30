[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
if ($args.Count -or $MyInvocation.ExpectingInput) { throw 'Built-in assignment fixtures only.' }
$java = 'C:\Program Files\Java\jdk-25\bin\java.exe'
$lib = Join-Path $PSScriptRoot '../../../.local/mooc-p0/lib'
if (!(Test-Path -LiteralPath "$lib/playwright-1.55.0.jar" -PathType Leaf) -or
    !(Test-Path -LiteralPath "$lib/gson-2.12.1.jar" -PathType Leaf)) {
    throw 'Local Playwright Java dependencies unavailable.'
}

$previous = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
Push-Location -LiteralPath $PSScriptRoot
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    & $java '-Djava.awt.headless=true' --source 21 -cp "$lib/*" AssignmentPageChecks.java
    if ($LASTEXITCODE) { throw 'Assignment page replay failed.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $previous
    Pop-Location
}
