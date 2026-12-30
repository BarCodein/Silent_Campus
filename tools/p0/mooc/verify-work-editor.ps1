[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
if ($args.Count -or $MyInvocation.ExpectingInput) { throw 'Synthetic fixtures only.' }
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$lib = Join-Path $PSScriptRoot '../../../.local/mooc-p0/lib'
$work = Join-Path $PSScriptRoot ('target-work-editor-' + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
$old = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    $files = "$PSScriptRoot/MoocWorkEditor.java", "$PSScriptRoot/MoocWorkEditorChecks.java"
    & "$jdk/javac.exe" --release 21 -proc:none -encoding UTF-8 -cp "$lib/*" -d $out @files
    if ($LASTEXITCODE) { throw 'Editor check compilation failed.' }
    & "$jdk/java.exe" -cp "$out;$lib/*" MoocWorkEditorChecks
    if ($LASTEXITCODE) { throw 'Editor checks failed.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $old
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
