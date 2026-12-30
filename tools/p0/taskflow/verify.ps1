[CmdletBinding()]
param([switch]$Quiz)

$ErrorActionPreference = 'Stop'
$skip = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
Push-Location -LiteralPath $PSScriptRoot
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    $lib = '../../../.local/mooc-p0/lib'
    if (!(Test-Path -LiteralPath "$lib/playwright-1.55.0.jar")) {
        throw 'Local Playwright Java dependencies unavailable.'
    }
    $cp = "$lib/*"
    $source = 'TaskFlowChecks.java'
    if ($Quiz) {
        $core = '../../../core/target-core/classes'
        if (!(Test-Path -LiteralPath "$core/org/quietcampus/core/StudyQuiz.class")) {
            throw 'Run tools/dev.ps1 verify -Module core -Offline before this optional check.'
        }
        $cp += ";$core"
        $source = 'TaskFlowQuizChecks.java'
    }
    & 'C:\Program Files\Java\jdk-25\bin\java.exe' --source 21 -cp $cp $source
    if ($LASTEXITCODE) { throw 'Offline task flow checks failed.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $skip
    Pop-Location
}
