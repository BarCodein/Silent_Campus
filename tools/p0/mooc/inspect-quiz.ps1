[CmdletBinding()]
param(
    [Parameter(Mandatory, ParameterSetName = 'Session')][switch]$Session,
    [Parameter(Mandatory, ParameterSetName = 'List')][switch]$List,
    [Parameter(Mandatory, ParameterSetName = 'Work')][switch]$Work,
    [Parameter(Mandatory, ParameterSetName = 'Review')][switch]$Review,
    [Parameter(Mandatory, ParameterSetName = 'Copy')][switch]$Copy
)
$ErrorActionPreference = 'Stop'
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$lib = Join-Path $PSScriptRoot '../../../.local/mooc-p0/lib'
if (!(Test-Path -LiteralPath (Join-Path $env:LOCALAPPDATA 'QuietCampus/MOOC-P0/Chrome') -PathType Container)) {
    throw 'Dedicated profile unavailable.'
}
if (!(Test-Path -LiteralPath "$lib/playwright-1.55.0.jar" -PathType Leaf)) { throw 'Dependencies unavailable.' }
$out = Join-Path $PSScriptRoot ('target-quiz-status-' + [guid]::NewGuid().ToString('N'))
$dir = (New-Item -ItemType Directory -Path $out).FullName
$before = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    $sources = "$PSScriptRoot/MoocSession.java", "$PSScriptRoot/MoocRead.java", "$PSScriptRoot/MoocQuizMetadata.java"
    if ($Copy) {
        $repo = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
        $roots = "$repo/domain/src/main/java", "$repo/plugin-api/src/main/java", "$repo/core/src/main/java"
        $sources += (Get-ChildItem -LiteralPath $roots -Filter '*.java' -File -Recurse).FullName
        $sources += "$PSScriptRoot/../taskflow/ReviewRound.java", "$PSScriptRoot/MoocFirstWeek.java", "$PSScriptRoot/MoocReviewCopy.java"
    }
    & "$jdk/javac.exe" --release 21 -encoding UTF-8 -proc:none -cp "$lib/*" -d $dir @sources
    if ($LASTEXITCODE) { throw 'Metadata probe compilation failed.' }
    if ($Copy) {
        & "$jdk/java.exe" -cp "$dir;$lib/*" MoocFirstWeek
    } else {
        & "$jdk/java.exe" -cp "$dir;$lib/*" MoocQuizMetadata $PSCmdlet.ParameterSetName
    }
    if ($LASTEXITCODE) { throw 'Metadata probe stopped.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $before
    if ((Resolve-Path -LiteralPath $dir).Path -eq $out -and (Split-Path -Parent $dir) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $dir -Recurse -Force
    }
}
