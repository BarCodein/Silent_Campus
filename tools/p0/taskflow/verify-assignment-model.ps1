#requires -Version 7.2
# No model calls, free-form questions, endpoints or filenames. A pipeline carries one Base64 response.
param([switch] $Stdin)

$ErrorActionPreference = 'Stop'
$pipeline = $MyInvocation.ExpectingInput
# pwsh -File also presents redirected standard input through $input.
if ($args.Count -or ($Stdin -and !$pipeline)) { throw 'Expected one piped reply for the built-in sample.' }
if ($pipeline) {
    if (!$input.MoveNext()) { throw 'One synthetic replay line is required.' }
    $line = $input.Current
    if ($line -isnot [string] -or $line.Length -gt 400052 -or $line -notmatch '\A[A-Za-z0-9+/]+={0,2}\z' -or
            $input.MoveNext()) {
        throw 'Expected a single Base64 line.'
    }
}

$jdk = 'C:\Program Files\Java\jdk-25\bin'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
$lib = Join-Path $root '.local/mooc-p0/lib'
$jars = foreach ($name in 'playwright-1.55.0.jar','driver-1.55.0.jar','driver-bundle-1.55.0.jar','gson-2.12.1.jar') {
    $path = Join-Path $lib $name
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw 'Local Playwright Java or Gson dependency unavailable.' }
    $path
}
$classpath = $jars -join [IO.Path]::PathSeparator
$sources = "$root/core/src/main/java/org/quietcampus/core/AssignmentExchange.java",
           "$PSScriptRoot/AssignmentPageChecks.java", "$PSScriptRoot/AssignmentModelChecks.java"
$work = Join-Path $PSScriptRoot ("target-assignment-model-" + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
$skip = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
Push-Location -LiteralPath $out
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    & "$jdk/javac.exe" --release 21 -encoding UTF-8 -proc:none -cp $classpath -d $out @sources
    if ($LASTEXITCODE) { throw 'Assignment replay compilation failed.' }
    $javaArgs = '-Djava.awt.headless=true','-cp',"$out;$classpath"
    if ($pipeline) {
        $OutputEncoding = [Text.UTF8Encoding]::new($false)
        $line | & "$jdk/java.exe" @javaArgs 'AssignmentModelChecks$Replay'
    } else {
        & "$jdk/java.exe" @javaArgs AssignmentModelChecks
    }
    if ($LASTEXITCODE) { throw 'Assignment replay failed.' }
} finally {
    Pop-Location
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $skip
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
