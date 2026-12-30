[CmdletBinding()]
param()

# All page and control calls are supplied by in-memory Java test doubles.
$ErrorActionPreference = 'Stop'
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$repo = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
$lib = Join-Path $repo '.local/mooc-p0/lib'
if (!(Test-Path -LiteralPath "$lib/playwright-1.55.0.jar" -PathType Leaf) -or
        !(Test-Path -LiteralPath "$lib/gson-2.12.1.jar" -PathType Leaf)) {
    throw 'Local dependencies unavailable.'
}
$roots = "$repo/domain/src/main/java", "$repo/plugin-api/src/main/java", "$repo/core/src/main/java"
$sources = (Get-ChildItem -LiteralPath $roots -Filter '*.java' -File -Recurse).FullName
$checks = "$PSScriptRoot/../taskflow/ReviewRound.java", "$PSScriptRoot/MoocReviewCopy.java",
    "$PSScriptRoot/MoocQuizMetadata.java", "$PSScriptRoot/MoocSession.java", "$PSScriptRoot/MoocRead.java",
    "$PSScriptRoot/MoocFirstWeek.java", "$PSScriptRoot/MoocQuizForm.java", "$PSScriptRoot/MoocQuizFormChecks.java"
$out = Join-Path $PSScriptRoot ('target-mooc-form-' + [guid]::NewGuid().ToString('N'))
$dir = (New-Item -ItemType Directory -Path $out).FullName
try {
    & "$jdk/javac.exe" --release 21 -encoding UTF-8 -proc:none -cp "$lib/*" -d $dir @sources @checks
    if ($LASTEXITCODE) { throw 'Local mapping compilation failed.' }
    $result = & "$jdk/java.exe" -cp "$dir;$lib/*" MoocQuizFormChecks
    if ($LASTEXITCODE -or $result[-1] -notmatch '^MOOC_FORM_MEMORY_OK checks=\d+ controls=40$') {
        throw 'Local mapping check failed.'
    }
    Write-Output $result[-1]
} finally {
    if ((Resolve-Path -LiteralPath $dir).Path -eq $out -and (Split-Path -Parent $dir) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $dir -Recurse -Force
    }
}
