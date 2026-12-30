#requires -Version 7.2
# No model access unless explicitly enabled. This checks one fixed fictional kinematics question.
[CmdletBinding()]
param([switch] $UseDevelopmentBudget)
$ErrorActionPreference = 'Stop'
if ($args.Count -or $MyInvocation.ExpectingInput) { throw 'No external input permitted.' }
$jdk = 'C:\Program Files\Java\jdk-25\bin'
$root = (Resolve-Path -LiteralPath "$PSScriptRoot/../../..").Path
$app = Join-Path $root 'app/target-app'
if (!(Test-Path "$app/classes/org/quietcampus/app/DeepSeekStudy.class") -or
        !(Test-Path "$app/dependency/gson-2.12.1.jar")) { throw 'Build the app module first.' }
$cp = "$app/classes;$root/desktop/target-app/classes;$root/core/target-app/classes;$app/dependency/*;$root/.local/mooc-p0/lib/*"
$work = Join-Path $PSScriptRoot ('target-assignment-trial-' + [guid]::NewGuid().ToString('N'))
$out = (New-Item -ItemType Directory -Path $work).FullName
$skip = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
Push-Location -LiteralPath $out
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    & "$jdk/javac.exe" --release 21 -encoding UTF-8 -proc:none -cp $cp -d $out @(
        "$PSScriptRoot/AssignmentPageChecks.java", "$PSScriptRoot/AssignmentModelChecks.java",
        "$PSScriptRoot/FixedAssignmentTrial.java", "$PSScriptRoot/AssignmentRoundtrip.java")
    if ($LASTEXITCODE) { throw 'Assignment trial unavailable.' }
    & "$jdk/java.exe" '-Djava.awt.headless=true' -cp "$out;$cp" AssignmentModelChecks
    if ($LASTEXITCODE) { throw 'Browser check failed. No model request made.' }
    if (!$UseDevelopmentBudget) { 'ASSIGNMENT_TRIAL_SKIPPED'; return }
    & "$jdk/java.exe" '-Djava.awt.headless=true' -cp "$out;$cp" AssignmentRoundtrip --fixed-car-trial
    if ($LASTEXITCODE) { throw 'Assignment trial stopped. Check the ledger before any further test.' }
} finally {
    Pop-Location
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $skip
    if ((Resolve-Path -LiteralPath $out).Path -eq $work -and (Split-Path -Parent $out) -eq $PSScriptRoot) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
}
