#requires -Version 7.2
# Compile all trial adapters. Run synthetic guards only, never any browser or model entry point.
param()
$ErrorActionPreference = 'Stop'
if ($args.Count -or $MyInvocation.ExpectingInput) { throw 'Synthetic test only.' }
$root = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$app = "$root/app/target-app"
if (!(Test-Path "$app/classes/org/quietcampus/app/DeepSeekStudy.class") -or
        !(Test-Path "$app/dependency/gson-2.12.1.jar")) { throw 'Build app with verify -Module app first.' }
$cp = "$app/classes;$app/dependency/*;$root/.local/mooc-p0/lib/*"
$work = Join-Path $PSScriptRoot ('target-mooc-guard-' + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
try {
    $names = 'MoocSession','MoocRead','MoocQuizMetadata','MoocWorkSurvey','MoocStudyTrial',
        'MoocStudyTrialChecks','MoocTrialGate','MoocFirstTrial','MoocFirstCheck','MoocQuizForm',
        'MoocTrialGateChecks','MoocFirstWeek','MoocReviewCopy','MoocWorkProof','MoocWorkEditor',
        'MoocWorkEditorChecks','LocalExerciseOcr','MoocImageSurvey','MoocReceiptRead','MoocReceiptWatch'
    $files = @($names | ForEach-Object { "$PSScriptRoot/$_.java" })
    & "$jdk/javac.exe" --release 21 -proc:none -encoding UTF-8 -cp $cp -d $out @files "$PSScriptRoot/../taskflow/ReviewRound.java"
    if ($LASTEXITCODE) { throw 'Guard check compilation failed.' }
    & "$jdk/java.exe" -cp "$out;$cp" ReviewRound
    if ($LASTEXITCODE) { throw 'Review guard failed.' }
    & "$jdk/java.exe" -cp "$out;$cp" org.quietcampus.app.MoocStudyTrialChecks
    if ($LASTEXITCODE) { throw 'Trial guard failed.' }
    & "$jdk/java.exe" '-Djava.awt.headless=true' -cp "$out;$cp" MoocTrialGateChecks
    if ($LASTEXITCODE) { throw 'Attempt guard failed.' }
} finally {
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
