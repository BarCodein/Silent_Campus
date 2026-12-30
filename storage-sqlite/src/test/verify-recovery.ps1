# PowerShell 7. 独立运行跨 JVM 恢复检查，复用 storage-sqlite 的构建目录。
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$previousArgs = $env:MAVEN_ARGS
$moduleRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$dev = Join-Path $moduleRoot '../tools/dev.ps1'
$suite = 'org.quietcampus.storage.ProcessRecoveryChecks'
try {
    # 上游没有该测试，用 clean verify 清除旧报告，避免测试未发现时误报成功。
    $env:MAVEN_ARGS = "-Dtest=$suite -Dsurefire.failIfNoSpecifiedTests=false"
    & $dev verify -Module storage-sqlite -Offline
    $report = Join-Path $moduleRoot "target-storage-sqlite/surefire-reports/TEST-$suite.xml"
    [xml]$result = Get-Content -LiteralPath $report -Raw -Encoding UTF8
    $run = $result.testsuite
    if ($run.name -ne $suite -or $run.tests -ne '4' -or $run.failures -ne '0' -or
            $run.errors -ne '0' -or $run.skipped -ne '0') {
        throw 'Expected all four process recovery checks to pass.'
    }
    Write-Output 'STORAGE_RECOVERY_OK tests=4'
} finally {
    $env:MAVEN_ARGS = $previousArgs
}
