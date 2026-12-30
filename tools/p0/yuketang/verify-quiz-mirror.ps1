[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
if ($args.Count -or $MyInvocation.ExpectingInput) { throw 'Synthetic fixture only.' }
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
$lib = Join-Path $root '.local/mooc-p0/lib'
$modules = "$root/domain/src/main/java", "$root/plugin-api/src/main/java", "$root/core/src/main/java"
$sources = (Get-ChildItem -LiteralPath $modules -Filter '*.java' -File -Recurse).FullName
$probe = "$PSScriptRoot/../taskflow/ReviewRound.java", "$PSScriptRoot/YuketangQuizMirror.java"
$work = Join-Path $PSScriptRoot ('target-quiz-mirror-' + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
$old = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    & "$jdk/javac.exe" --release 21 -proc:none -encoding UTF-8 -cp "$lib/*" -d $out @sources @probe
    if ($LASTEXITCODE) { throw 'Mirror compile failed.' }
    & "$jdk/java.exe" -cp "$out;$lib/*" YuketangQuizMirror
    if ($LASTEXITCODE) { throw 'Mirror replay failed.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $old
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
