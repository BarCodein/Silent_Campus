param()

$ErrorActionPreference = 'Stop'
if ($args.Count) { throw 'This fixture takes no arguments.' }
$pipeline = $MyInvocation.ExpectingInput
if ($pipeline) {
    if (!$input.MoveNext()) { throw 'One synthetic reply is required.' }
    $reply = $input.Current
    if ($reply -isnot [string] -or $reply.Length -gt 100000 -or $reply -match '[\r\n]' -or $input.MoveNext()) {
        throw 'Expected one JSON line for the fixed synthetic quiz.'
    }
}
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
$lib = Join-Path $root '.local/mooc-p0/lib'
if (!(Test-Path -LiteralPath "$lib/playwright-1.55.0.jar" -PathType Leaf) -or
        !(Test-Path -LiteralPath "$lib/gson-2.12.1.jar" -PathType Leaf)) {
    throw 'Local Playwright Java or Gson dependency unavailable.'
}

# Use a private output directory so concurrent Maven lanes never supply stale classes.
$roots = "$root/domain/src/main/java", "$root/plugin-api/src/main/java", "$root/core/src/main/java"
$sources = (Get-ChildItem -LiteralPath $roots -Filter '*.java' -File -Recurse).FullName
$probes = "$PSScriptRoot/TaskFlowStructuredChecks.java", "$PSScriptRoot/TaskFlowFillChecks.java"
$work = Join-Path $PSScriptRoot ("target-fill-" + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
$skip = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    & "$jdk/javac.exe" --release 21 -proc:none -encoding UTF-8 -cp "$lib/*" -d $out @sources @probes
    if ($LASTEXITCODE) { throw 'Offline quiz fill check compilation failed.' }
    if ($pipeline) {
        $OutputEncoding = [Text.UTF8Encoding]::new($false)
        $reply | & "$jdk/java.exe" -cp "$out;$lib/*" 'TaskFlowFillChecks$Replay'
    } else {
        & "$jdk/java.exe" -cp "$out;$lib/*" TaskFlowFillChecks
    }
    if ($LASTEXITCODE) { throw 'Offline quiz fill checks failed.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $skip
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
