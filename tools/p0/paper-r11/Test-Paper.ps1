#requires -Version 7.2
[CmdletBinding()]
param(
    [string]$FontDir = '',
    [switch]$Sweep
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
Set-Location -LiteralPath $repo

# The round-eleven gate is singular and must still match the repository HEAD.
$control = Get-Content -LiteralPath (Join-Path $repo 'docs/agents/round11/README.md') -Encoding utf8
$states = @($control -cmatch '^STATE=')
$bases = @($control -cmatch '^BASE=')
if ($states.Count -ne 1 -or $bases.Count -ne 1 -or $states[0] -cne 'STATE=RUNNING') {
    throw 'Round eleven is not a single STATE=RUNNING control. Stop.'
}
$head = (git rev-parse --verify HEAD).Trim()
if ($head -cne $bases[0].Substring(5)) {
    throw 'HEAD changed relative to round-eleven BASE. Stop.'
}
git --no-optional-locks diff --cached --quiet
if ($LASTEXITCODE -ne 0) { throw 'Shared index is not clean.' }

if ([string]::IsNullOrWhiteSpace($FontDir)) {
    Write-Output 'SKIP: -FontDir is required. Supply the existing approved external cache containing Yozai-Light.ttf, LongCang-Regular.ttf and ZhiMangXing-Regular.ttf. Nothing was downloaded or modified.'
    exit 2
}
if (-not (Test-Path -LiteralPath $FontDir -PathType Container)) {
    Write-Output "SKIP: -FontDir does not exist: $FontDir. No download or substitution is attempted."
    exit 2
}
$fonts = (Resolve-Path -LiteralPath $FontDir).Path
$repoPrefix = $repo.TrimEnd([IO.Path]::DirectorySeparatorChar) + [IO.Path]::DirectorySeparatorChar
if ($fonts.StartsWith($repoPrefix, [StringComparison]::OrdinalIgnoreCase) -or
    $fonts.Equals($repo, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Approved external fonts must stay outside the repository.'
}
$requirements = @(
    @{ Name = 'Yozai-Light.ttf'; Sha = '0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD' },
    @{ Name = 'LongCang-Regular.ttf'; Sha = 'E5BF2C3F24EF2327C6F136D8F73E2F9DFDF44896FDBEB35A9515F44777BB91BC' },
    @{ Name = 'ZhiMangXing-Regular.ttf'; Sha = '644E0CAE9B40F0B10AB729A01BD32032E3973BAC22BE3DCCAE01BF6AE7FDE969' }
)
foreach ($item in $requirements) {
    $path = Join-Path $fonts $item.Name
    if (-not (Test-Path -LiteralPath $path -PathType Leaf)) {
        Write-Output "SKIP: approved font file is missing: $($item.Name). No download or substitution is attempted."
        exit 2
    }
    if ((Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ne $item.Sha) {
        Write-Output "SKIP: $($item.Name) SHA-256 does not match the approved cache. No substitution is attempted."
        exit 2
    }
}

$homes = [System.Collections.Generic.List[string]]::new()
if ($env:JAVA_HOME) { $homes.Add($env:JAVA_HOME) }
$command = Get-Command javac.exe -ErrorAction SilentlyContinue
if ($command) { $homes.Add((Split-Path -Parent (Split-Path -Parent $command.Source))) }
$javaDirectory = 'C:\Program Files\Java'
if (Test-Path -LiteralPath $javaDirectory) {
    Get-ChildItem -LiteralPath $javaDirectory -Directory | Sort-Object Name -Descending |
        ForEach-Object { $homes.Add($_.FullName) }
}
$jdk = $null
foreach ($candidateHome in $homes) {
    if ((Test-Path -LiteralPath (Join-Path $candidateHome 'bin/javac.exe')) -and
        (Test-Path -LiteralPath (Join-Path $candidateHome 'bin/java.exe'))) {
        $jdk = $candidateHome
        break
    }
}
if (-not $jdk) { throw 'JDK 21 or JDK 25 with javac and java is required; nothing was installed.' }
$javac = Join-Path $jdk 'bin/javac.exe'
$java = Join-Path $jdk 'bin/java.exe'

$target = Join-Path $repo 'target-round11/C'
$runs = Join-Path $target 'runs'
New-Item -ItemType Directory -Path $runs -Force | Out-Null
$number = 1
while (Test-Path -LiteralPath (Join-Path $runs ('run-{0:D3}' -f $number))) { $number++ }
$runName = 'run-{0:D3}' -f $number
$run = Join-Path $runs $runName
New-Item -ItemType Directory -Path $run | Out-Null
$classes = Join-Path $run 'classes'
New-Item -ItemType Directory -Path $classes | Out-Null

$sources = @(
    'tools/p0/paper-r11/src/org/quietcampus/desktop/PaperR11.java',
    'tools/p0/paper-r10/src/org/quietcampus/desktop/R10GlyphStyle.java',
    'tools/p0/paper-r10/src/org/quietcampus/desktop/R10GlyphFilter.java',
    'tools/p0/paper-r10/src/org/quietcampus/desktop/R10StrokeMetrics.java',
    'tools/p0/paper-r10/src/org/quietcampus/desktop/R10TextFonts.java',
    'tools/p0/paper-r10/src/org/quietcampus/desktop/R10Paper.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9Sample.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9InkStyle.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9GlyphWarp.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9TextFonts.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9Paper.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9Images.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9Pdf.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9FontAudit.java',
    'target-round8/A/pen-sample/R7Seed.java',
    'target-round8/A/pen-sample/R7Style.java',
    'tools/p0/paper-r6/src/org/quietcampus/desktop/PaperPdfReadback.java',
    'desktop/src/main/java/org/quietcampus/desktop/StudyPaper.java',
    'desktop/src/main/java/org/quietcampus/desktop/PaperFormula.java',
    'desktop/src/main/java/org/quietcampus/desktop/WorkspaceStudy.java',
    'desktop/src/main/java/org/quietcampus/desktop/StudyAssistant.java',
    'core/src/main/java/org/quietcampus/core/AssignmentExchange.java',
    'core/src/main/java/org/quietcampus/core/QuizReview.java',
    'core/src/main/java/org/quietcampus/core/StudyQuiz.java',
    'core/src/main/java/org/quietcampus/core/StudyQuizText.java',
    'core/src/main/java/org/quietcampus/core/StudyQuizMath.java',
    'domain/src/main/java/org/quietcampus/domain/ItemKey.java',
    'domain/src/main/java/org/quietcampus/domain/SourceKey.java',
    'domain/src/main/java/org/quietcampus/domain/RawItem.java',
    'domain/src/main/java/org/quietcampus/domain/Task.java',
    'plugin-api/src/main/java/org/quietcampus/api/CampusPlugin.java',
    'plugin-api/src/main/java/org/quietcampus/api/InputFailure.java',
    'plugin-api/src/main/java/org/quietcampus/api/QuizInput.java'
)
$absoluteSources = [System.Collections.Generic.List[string]]::new()
foreach ($source in $sources) {
    $resolvedSource = Join-Path $repo $source
    if (-not (Test-Path -LiteralPath $resolvedSource -PathType Leaf)) {
        throw "Required source is missing: $source"
    }
    $absoluteSources.Add($resolvedSource)
}
$gson = Join-Path $repo '.local/m2/com/google/code/gson/gson/2.12.1/gson-2.12.1.jar'
if (-not (Test-Path -LiteralPath $gson)) {
    throw 'The already cached Gson 2.12.1 jar is required; no download was attempted.'
}
$sw = [Diagnostics.Stopwatch]::StartNew()
$compileOutput = & $javac -encoding UTF8 --release 21 -cp $gson -d $classes @absoluteSources 2>&1
$compileExit = $LASTEXITCODE
if ($compileExit -ne 0) {
    $compileOutput | ForEach-Object { Write-Output $_ }
    exit $compileExit
}
$runtimeClasspath = $classes + [System.IO.Path]::PathSeparator + $gson
$mode = if ($Sweep) { 'sweep' } else { 'render' }
$javaOutput = & $java '-Djava.awt.headless=true' '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' `
    '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
    'org.quietcampus.desktop.PaperR11' $mode $run $fonts 2>&1
$javaExit = $LASTEXITCODE
$javaOutput | ForEach-Object { Write-Output $_ }
if ($javaExit -ne 0) { exit $javaExit }
$sw.Stop()

$audit = Join-Path $run 'audit'
New-Item -ItemType Directory -Path $audit -Force | Out-Null
$environment = @(
    'Round-eleven lane C execution environment',
    "recorded_at: $(Get-Date -Format 'yyyy-MM-ddTHH:mm:ssK')",
    "repository_head: $head",
    "power_shell: $($PSVersionTable.PSVersion.ToString())",
    "java_home: $jdk",
    "java_version: $((& $java -version 2>&1 | Out-String).Trim())",
    "mode: $mode",
    "elapsed_ms: $($sw.Elapsed.TotalMilliseconds.ToString('0.0', [Globalization.CultureInfo]::InvariantCulture))",
    'font_input: supplied explicitly via -FontDir outside the repository; SHA-256 checked before compile',
    'dependency: current corrected round-ten R10GlyphFilter/R10StrokeMetrics/R10TextFonts/R10Paper/R10GlyphStyle compiled read-only',
    'run_policy: each invocation creates a new run-NNN; no existing run is overwritten or cleared',
    'no_python_required: true'
)
[IO.File]::WriteAllText((Join-Path $audit 'environment.txt'),
    (($environment -join "`n") + "`n"), [Text.UTF8Encoding]::new($false))
$hashLines = [System.Collections.Generic.List[string]]::new()
$hashLines.Add('SHA-256 of source files compiled or read for this run')
foreach ($source in $sources) {
    $path = Join-Path $repo $source
    $hash = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
    $hashLines.Add("$hash`t$source")
}
[IO.File]::WriteAllLines((Join-Path $audit 'sources-sha256.txt'),
    [string[]]$hashLines, [Text.UTF8Encoding]::new($false))
if ($Sweep) {
    Write-Output ("PAPER_R11_SWEEP_OK run=target-round11/C/runs/{0}" -f $runName)
} else {
    Write-Output ("PAPER_R11_OK run=target-round11/C/runs/{0}" -f $runName)
}
exit 0
