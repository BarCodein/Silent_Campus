[CmdletBinding()]
param([switch]$Daily)

$ErrorActionPreference = 'Stop'
$previousArgs = $env:MAVEN_ARGS
$moduleRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$suite = 'org.quietcampus.teaching.ChromeTeachingChecks'
$dailyChecks = @(
    'twelveTasksWaitForTheCompleteListWithoutOpeningAnAnswerOrStartingAnAttempt'
    'thirtyClassroomLogsAcrossTwoScreensProduceOneCurrentHintWithoutEntering'
    'selectedVisibleTableProducesRainAssignmentsAndQuizzesWithoutVisitingAnyActivity'
)
$expected = if ($Daily) { $dailyChecks.Count } else { 19 }
$selection = if ($Daily) { "$suite#" + ($dailyChecks -join '+') } else { $suite }
try {
    $env:MAVEN_ARGS = "-Dtest=$selection -Dsurefire.failIfNoSpecifiedTests=false"
    & (Join-Path $moduleRoot '../../tools/dev.ps1') verify -Module plugins/teaching -Offline
    $report = Join-Path $moduleRoot "target-plugins-teaching/surefire-reports/TEST-$suite.xml"
    [xml]$result = Get-Content -LiteralPath $report -Raw -Encoding UTF8
    $run = $result.testsuite
    if ($run.name -ne $suite -or [int]$run.tests -ne $expected -or $run.failures -ne '0' -or
            $run.errors -ne '0' -or $run.skipped -ne '0') {
        throw 'Teaching browser checks did not pass.'
    }
    $names = $run.SelectNodes('testcase') | ForEach-Object { $_.GetAttribute('name') }
    foreach ($check in $dailyChecks) {
        if ($names -notcontains $check) {
            throw 'A teaching acceptance case did not run.'
        }
    }
    if ($Daily) {
        Write-Output "TEACHING_DAILY_OK tests=$($run.tests)"
    } else {
        Write-Output "TEACHING_BROWSER_OK tests=$($run.tests)"
    }
} finally {
    $env:MAVEN_ARGS = $previousArgs
}
