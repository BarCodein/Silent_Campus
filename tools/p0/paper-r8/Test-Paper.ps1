#requires -Version 7.2
[CmdletBinding()]
param(
    [string]$FontDir = '',
    [string]$SelfFont = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
Set-Location -LiteralPath $repo
$target = Join-Path $repo 'target-round8/C'
$classes = Join-Path $target 'classes'

$homes = [System.Collections.Generic.List[string]]::new()
if ($env:JAVA_HOME) { $homes.Add($env:JAVA_HOME) }
$command = Get-Command javac.exe -ErrorAction SilentlyContinue
if ($command) {
    $bin = Split-Path -Parent $command.Source
    $homes.Add((Split-Path -Parent $bin))
}
$javaDirectory = 'C:\Program Files\Java'
if (Test-Path -LiteralPath $javaDirectory) {
    Get-ChildItem -LiteralPath $javaDirectory -Directory |
        Sort-Object Name -Descending |
        ForEach-Object { $homes.Add($_.FullName) }
}
$jdk = $null
foreach ($javaHome in $homes) {
    $candidate = Join-Path $javaHome 'bin/javac.exe'
    $runtime = Join-Path $javaHome 'bin/java.exe'
    if ((Test-Path -LiteralPath $candidate) -and (Test-Path -LiteralPath $runtime)) {
        $jdk = $javaHome
        break
    }
}
if (-not $jdk) { throw 'JDK 21 or JDK 25 with javac and java is required; nothing was installed.' }
$javac = Join-Path $jdk 'bin/javac.exe'
$java = Join-Path $jdk 'bin/java.exe'

New-Item -ItemType Directory -Path $target -Force | Out-Null
if (Test-Path -LiteralPath $classes) {
    $resolved = (Resolve-Path -LiteralPath $classes).Path
    $expected = [System.IO.Path]::GetFullPath($classes)
    if ($resolved -ne $expected) { throw 'Unexpected class output path.' }
    Remove-Item -LiteralPath $classes -Recurse -Force
}
New-Item -ItemType Directory -Path $classes -Force | Out-Null

$sources = @(
    'tools/p0/paper-r8/src/org/quietcampus/desktop/R8Images.java',
    'tools/p0/paper-r8/src/org/quietcampus/desktop/R8Sample.java',
    'tools/p0/paper-r8/src/org/quietcampus/desktop/R8GlyphBank.java',
    'tools/p0/paper-r8/src/org/quietcampus/desktop/R8FallbackLab.java',
    'tools/p0/paper-r8/src/org/quietcampus/desktop/R8FontAudit.java',
    'tools/p0/paper-r8/src/org/quietcampus/desktop/R8Pdf.java',
    'tools/p0/paper-r8/src/org/quietcampus/desktop/PaperR8.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7Seed.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7Style.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7TextFonts.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7Paper.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7Pdf.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7Export.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7Sample.java',
    'tools/p0/paper-r6/src/org/quietcampus/desktop/PaperPdfReadback.java',
    'desktop/src/main/java/org/quietcampus/desktop/StudyPaper.java',
    'desktop/src/main/java/org/quietcampus/desktop/PaperFormula.java',
    'desktop/src/main/java/org/quietcampus/desktop/StudyPdf.java',
    'desktop/src/main/java/org/quietcampus/desktop/StudyExport.java',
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
) | ForEach-Object { Join-Path $repo $_ }

$gson = Join-Path $repo '.local/m2/com/google/code/gson/gson/2.12.1/gson-2.12.1.jar'
if (-not (Test-Path -LiteralPath $gson)) {
    throw 'The already cached Gson 2.12.1 jar is required for the existing StudyAssistant type; no download was attempted.'
}
$compileOutput = & $javac -encoding UTF-8 --release 21 -cp $gson -d $classes @sources 2>&1
$compileExit = $LASTEXITCODE
if ($compileExit -ne 0) {
    $compileOutput | ForEach-Object { Write-Output $_ }
    exit $compileExit
}

$runs = Join-Path $target 'runs'
New-Item -ItemType Directory -Path $runs -Force | Out-Null
$number = 1
while (Test-Path -LiteralPath (Join-Path $runs ('run-{0:D3}' -f $number))) { $number++ }
$runName = 'run-{0:D3}' -f $number
$run = Join-Path $runs $runName
New-Item -ItemType Directory -Path $run | Out-Null

$runtimeClasspath = $classes + [System.IO.Path]::PathSeparator + $gson
$fontMode = $false
$selfMode = $false
if ($FontDir) {
    if (-not (Test-Path -LiteralPath $FontDir -PathType Container)) {
        throw "Approved font directory does not exist: $FontDir"
    }
    $fontMode = $true
}
if ($SelfFont) {
    if (-not (Test-Path -LiteralPath $SelfFont -PathType Leaf)) {
        throw "Approved self-reproduction font does not exist: $SelfFont"
    }
    $selfMode = $true
}

& $java '-Djava.awt.headless=true' '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
    'org.quietcampus.desktop.PaperR8' 'local' $run
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if ($fontMode) {
    $resolvedFonts = (Resolve-Path -LiteralPath $FontDir).Path
    & $java '-Djava.awt.headless=true' '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
        'org.quietcampus.desktop.PaperR8' 'fonts' $run $resolvedFonts
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
if ($selfMode) {
    $resolvedSelf = (Resolve-Path -LiteralPath $SelfFont).Path
    & $java '-Djava.awt.headless=true' '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
        'org.quietcampus.desktop.PaperR8' 'self' $run $resolvedSelf
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

Write-Output ("PAPER_R8_OK run=target-round8/C/runs/{0} fonts={1} self={2}" -f $runName, $fontMode, $selfMode)
exit 0
