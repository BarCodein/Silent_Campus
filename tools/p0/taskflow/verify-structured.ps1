[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
$lib = Join-Path $root '.local/mooc-p0/lib'
if (!(Test-Path -LiteralPath "$lib/playwright-1.55.0.jar" -PathType Leaf)) {
    throw 'Local Playwright Java dependencies unavailable.'
}

# Compile the public contract from source without using a Maven build directory.
$roots = "$root/domain/src/main/java", "$root/plugin-api/src/main/java"
$sources = (Get-ChildItem -LiteralPath $roots -Filter '*.java' -File -Recurse).FullName
$probe = Join-Path $PSScriptRoot 'TaskFlowStructuredChecks.java'
$work = Join-Path $PSScriptRoot ("target-structured-" + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
$skip = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    & "$jdk/javac.exe" --release 21 -proc:none -encoding UTF-8 -cp "$lib/*" -d $out @sources $probe
    if ($LASTEXITCODE) { throw 'Structured quiz check compilation failed.' }
    & "$jdk/java.exe" -cp "$out;$lib/*" TaskFlowStructuredChecks
    if ($LASTEXITCODE) { throw 'Structured quiz checks failed.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $skip
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
