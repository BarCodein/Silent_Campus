[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
if ($args.Count -or $MyInvocation.ExpectingInput) { throw 'Offline fixtures only.' }
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$lib = Join-Path $PSScriptRoot '../../../.local/mooc-p0/lib'
$work = Join-Path $PSScriptRoot ('target-source-relation-' + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
$old = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    $files = 'MoocSession', 'MoocRead', 'MoocDualRead', 'MoocSourceRelation', 'MoocSourceRelationChecks' |
        ForEach-Object { Join-Path $PSScriptRoot "$_.java" }
    & "$jdk/javac.exe" --release 21 -encoding UTF-8 -proc:none -cp "$lib/*" -d $out @files
    if ($LASTEXITCODE) { throw 'Source relation compilation failed.' }
    & "$jdk/java.exe" -cp "$out;$lib/*" MoocSourceRelationChecks
    if ($LASTEXITCODE) { throw 'Source relation checks failed.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $old
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
