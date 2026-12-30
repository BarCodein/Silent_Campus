# 显式运行加密工作区容量和恢复检查。计时只作观察，不设依赖机器性能的阈值。
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$previousArgs = $env:MAVEN_ARGS
$moduleRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$suite = 'org.quietcampus.storage.WorkspaceLoadChecks'
try {
    $env:MAVEN_ARGS = "-Dtest=$suite -Dsurefire.failIfNoSpecifiedTests=false"
    & (Join-Path $moduleRoot '../tools/dev.ps1') verify -Module storage-sqlite -Offline
    $report = Join-Path $moduleRoot "target-storage-sqlite/surefire-reports/TEST-$suite.xml"
    [xml]$result = Get-Content -LiteralPath $report -Raw -Encoding UTF8
    $run = $result.testsuite
    if ($run.name -ne $suite -or $run.tests -ne '1' -or $run.failures -ne '0' -or
            $run.errors -ne '0' -or $run.skipped -ne '0') {
        throw 'Workspace load check did not pass.'
    }
    Write-Output 'STORAGE_LOAD_OK tests=1'
} finally {
    $env:MAVEN_ARGS = $previousArgs
}
