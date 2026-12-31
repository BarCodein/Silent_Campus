#requires -Version 7.2
[CmdletBinding()]
param(
    [string]$YozaiFont = '',
    [string]$FontDir = '',
    [string]$HanziDir = ''
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
Set-Location -LiteralPath $repo
$target = Join-Path $repo 'target-round9/C'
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
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9Sample.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9InkStyle.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9GlyphWarp.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9TextFonts.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9Paper.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9Images.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9Pdf.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9FontAudit.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9InkSheet.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9BankLab.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/R9StrokeLab.java',
    'tools/p0/paper-r9/src/org/quietcampus/desktop/PaperR9.java',
    'target-round8/A/pen-sample/R7Seed.java',
    'target-round8/A/pen-sample/R7Style.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7TextFonts.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7Paper.java',
    'tools/p0/paper-r7/src/org/quietcampus/desktop/R7Pdf.java',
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

$runtimeClasspath = $classes + [System.IO.Path]::PathSeparator + $gson

$yozaiHash = '0EFC843308810C04EC394D8AF27D0871ADA3A9CC4860A226ABDE88A1BC67B3BD'
$yozai = ''
if ($YozaiFont) {
    if (-not (Test-Path -LiteralPath $YozaiFont -PathType Leaf)) {
        throw "Provided Yozai Light file does not exist: $YozaiFont"
    }
    $resolvedYozai = (Resolve-Path -LiteralPath $YozaiFont).Path
    $actualHash = (Get-FileHash -LiteralPath $resolvedYozai -Algorithm SHA256).Hash
    if ($actualHash -ne $yozaiHash) { throw 'Provided Yozai Light file does not match the approved cache SHA-256.' }
    $yozai = $resolvedYozai
} else {
    foreach ($candidate in @(
            (Join-Path $env:LOCALAPPDATA 'Temp\qc-r9-c-342739e1\fonts\Yozai-Light.ttf'),
            (Join-Path $env:LOCALAPPDATA 'Temp\qc-r8-c-2c675b80\fonts\Yozai-Light.ttf'))) {
        if (Test-Path -LiteralPath $candidate -PathType Leaf) {
            $actualHash = (Get-FileHash -LiteralPath $candidate -Algorithm SHA256).Hash
            if ($actualHash -eq $yozaiHash) { $yozai = (Resolve-Path -LiteralPath $candidate).Path; break }
        }
    }
}

$fontMode = [bool]$FontDir
$hanziMode = [bool]$HanziDir
if ($hanziMode -and -not $fontMode) { throw 'The -HanziDir experiment also needs -FontDir for the phrase board.' }
$resolvedFonts = ''
$resolvedHanzi = ''
if ($fontMode) {
    if (-not (Test-Path -LiteralPath $FontDir -PathType Container)) { throw "Font directory does not exist: $FontDir" }
    $resolvedFonts = (Resolve-Path -LiteralPath $FontDir).Path
}
if ($hanziMode) {
    if (-not (Test-Path -LiteralPath $HanziDir -PathType Container)) { throw "Hanzi data directory does not exist: $HanziDir" }
    $resolvedHanzi = (Resolve-Path -LiteralPath $HanziDir).Path
}

$runs = Join-Path $target 'runs'
New-Item -ItemType Directory -Path $runs -Force | Out-Null
$number = 1
while (Test-Path -LiteralPath (Join-Path $runs ('run-{0:D3}' -f $number))) { $number++ }
$runName = 'run-{0:D3}' -f $number
$run = Join-Path $runs $runName
New-Item -ItemType Directory -Path $run | Out-Null

if ($yozai) {
    & $java '-Djava.awt.headless=true' '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
        'org.quietcampus.desktop.PaperR9' 'local' $run $yozai
} else {
    & $java '-Djava.awt.headless=true' '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
        'org.quietcampus.desktop.PaperR9' 'local' $run
    Write-Output 'SKIP C92 rendering: approved Yozai Light cache was not found; baseline image/PDF were still copied and verified.'
}
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if ($fontMode -and $yozai) {
    & $java '-Djava.awt.headless=true' '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
        'org.quietcampus.desktop.PaperR9' 'fonts' $run $yozai $resolvedFonts
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    & $java '-Djava.awt.headless=true' '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
        'org.quietcampus.desktop.PaperR9' 'bank' $run $yozai $resolvedFonts
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} elseif ($fontMode) {
    Write-Output 'SKIP C91/C93: no approved Yozai Light cache; frozen baseline layout is unavailable.'
} else {
    Write-Output 'SKIP C91/C93: -FontDir was not supplied.'
}

if ($hanziMode -and $yozai) {
    & $java '-Djava.awt.headless=true' '-Xms512m' '-Xmx1536m' '-cp' $runtimeClasspath `
        'org.quietcampus.desktop.PaperR9' 'strokes' $run $yozai $resolvedFonts $resolvedHanzi
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} elseif ($hanziMode) {
    Write-Output 'SKIP C94: no approved Yozai Light cache.'
} else {
    Write-Output 'SKIP C94: -HanziDir was not supplied.'
}

Write-Output ("PAPER_R9_OK run=target-round9/C/runs/{0} yozai={1} fonts={2} bank={3} strokes={4}" -f `
    $runName, [bool]$yozai, ($fontMode -and [bool]$yozai), ($fontMode -and [bool]$yozai), ($hanziMode -and [bool]$yozai))
exit 0
