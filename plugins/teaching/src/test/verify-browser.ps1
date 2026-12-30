[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$previousArgs = $env:MAVEN_ARGS
$moduleRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$suite = 'org.quietcampus.teaching.ChromeTeachingChecks'
try {
    $env:MAVEN_ARGS = "-Dtest=$suite -Dsurefire.failIfNoSpecifiedTests=false"
    & (Join-Path $moduleRoot '../../tools/dev.ps1') verify -Module plugins/teaching -Offline
    $report = Join-Path $moduleRoot "target-plugins-teaching/surefire-reports/TEST-$suite.xml"
    [xml]$result = Get-Content -LiteralPath $report -Raw -Encoding UTF8
    $run = $result.testsuite
    if ($run.name -ne $suite -or $run.tests -ne '8' -or $run.failures -ne '0' -or
            $run.errors -ne '0' -or $run.skipped -ne '0') {
        throw 'Teaching browser checks did not pass.'
    }
    Write-Output 'TEACHING_BROWSER_OK tests=8'
} finally {
    $env:MAVEN_ARGS = $previousArgs
}
