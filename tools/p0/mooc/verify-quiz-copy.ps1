[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$repo = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
$lib = Join-Path $repo '.local/mooc-p0/lib'
if (!(Test-Path -LiteralPath "$lib/playwright-1.55.0.jar" -PathType Leaf) -or
        !(Test-Path -LiteralPath "$lib/gson-2.12.1.jar" -PathType Leaf)) {
    throw 'Dependencies unavailable.'
}
$roots = "$repo/domain/src/main/java", "$repo/plugin-api/src/main/java", "$repo/core/src/main/java"
$sources = (Get-ChildItem -LiteralPath $roots -Filter '*.java' -File -Recurse).FullName
$out = Join-Path $PSScriptRoot ('target-mooc-copy-' + [guid]::NewGuid().ToString('N'))
$dir = (New-Item -ItemType Directory -Path $out).FullName
$before = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    $checks = "$PSScriptRoot/../taskflow/ReviewRound.java", "$PSScriptRoot/MoocReviewCopy.java",
        "$PSScriptRoot/MoocQuizMetadata.java", "$PSScriptRoot/MoocSession.java", "$PSScriptRoot/MoocRead.java",
        "$PSScriptRoot/MoocListChecks.java", "$PSScriptRoot/MoocFirstWeek.java",
        "$PSScriptRoot/MoocReceiptWatch.java", "$PSScriptRoot/MoocReceiptWatchChecks.java"
    & "$jdk/javac.exe" --release 21 -encoding UTF-8 -proc:none -cp "$lib/*" -d $dir @sources @checks
    if ($LASTEXITCODE) { throw 'Local copy compilation failed.' }
    & "$jdk/java.exe" -cp "$dir;$lib/*" MoocReviewCopy
    if ($LASTEXITCODE) { throw 'Local copy checks failed.' }
    & "$jdk/java.exe" -cp "$dir;$lib/*" MoocListChecks
    if ($LASTEXITCODE) { throw 'Synthetic list checks failed.' }
    & "$jdk/java.exe" -cp "$dir;$lib/*" MoocReceiptWatchChecks
    if ($LASTEXITCODE) { throw 'Transient notification checks failed.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $before
    if ((Resolve-Path -LiteralPath $dir).Path -eq $out -and (Split-Path -Parent $dir) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $dir -Recurse -Force
    }
}
