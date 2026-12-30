[CmdletBinding(DefaultParameterSetName='Session')]
param(
    [Parameter(ParameterSetName='Session')][switch] $Session,
    [Parameter(Mandatory,ParameterSetName='List')][ValidateNotNullOrEmpty()][string] $Course,
    [Parameter(Mandatory,ParameterSetName='List')][ValidateNotNullOrEmpty()][string] $Group,
    [Parameter(ParameterSetName='List')][switch] $HistoryOnly
)

$ErrorActionPreference = 'Stop'
if ($PSCmdlet.ParameterSetName -eq 'Session' -and !$Session) { throw 'Explicit session check required.' }
$profileRoot = Join-Path $env:LOCALAPPDATA 'QuietCampus/Yuketang-P0/Chrome'
if (!(Test-Path -LiteralPath $profileRoot -PathType Container)) { throw 'Dedicated session unavailable.' }
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$lib = Join-Path $PSScriptRoot '../../../.local/mooc-p0/lib'
$sources = 'YuketangRead','YuketangWatch','YuketangCourseCheck','YuketangCategories','YuketangQuizList' |
    ForEach-Object { Join-Path $PSScriptRoot "$_.java" }
$work = Join-Path $PSScriptRoot ('target-quiz-list-' + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
$old = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    & "$jdk/javac.exe" --release 21 -proc:none -encoding UTF-8 -cp "$lib/*" -d $out @sources
    if ($LASTEXITCODE) { throw 'List check compile failed.' }
    $inUse = Get-CimInstance -ClassName Win32_Process -Filter "Name='chrome.exe' AND CommandLine LIKE '%Yuketang-P0%'" -Property ProcessId
    if ($inUse) { throw 'Dedicated browser already in use.' }
    if ($PSCmdlet.ParameterSetName -eq 'Session') {
        & "$jdk/java.exe" -cp "$out;$lib/*" YuketangQuizList --session 2>$null
    } elseif ($HistoryOnly) {
        & "$jdk/java.exe" -cp "$out;$lib/*" YuketangQuizList $Course $Group --history 2>$null
    } else {
        & "$jdk/java.exe" -cp "$out;$lib/*" YuketangQuizList $Course $Group 2>$null
    }
    if ($LASTEXITCODE) { throw 'List check stopped.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $old
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
