# PowerShell 7, Windows. Keep all build state in the workspace.
[CmdletBinding()]
param(
    [ValidateSet('verify', 'test', 'demo', 'smoke', 'ui-smoke')][string]$Task = 'verify',
    [ValidateSet('domain','plugin-api','core','storage-sqlite','desktop','plugins/demo','app')][string]$Module,
    [switch]$Offline,
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
$oldJava = $env:JAVA_HOME
$oldMaven = $env:MAVEN_USER_HOME
Push-Location (Join-Path $PSScriptRoot '..')
try {
    if (!$Jdk) { $Jdk = 'C:\Program Files\Java\jdk-25' }
    if (!(Test-Path "$Jdk/bin/javac.exe")) { throw 'Set JAVA_HOME or use -Jdk with JDK 21 or 25.' }
    $env:JAVA_HOME = $Jdk
    $env:MAVEN_USER_HOME = Join-Path $PWD '.local/m2'
    $goals = @('-B', '-ntp', "-Dmaven.repo.local=$env:MAVEN_USER_HOME")
    if ($Offline) {
        if (!(Test-Path "$env:MAVEN_USER_HOME/wrapper/dists/apache-maven-3.9.11/*/bin/mvn.cmd")) {
            throw 'Maven not cached. Run verify once online.'
        }
        $goals += '-o'
    }
    if ($Module) {
        if ($Task -notin 'test','verify') { throw 'Module selection only applies to test or verify.' }
        # Separate upstream compilation and test outputs for parallel module owners.
        $lane = $Module.Replace('/', '-')
        $goals += @('-pl', $Module, '-am', "-Dqc.buildDir=target-$lane")
    }
    if ($Task -eq 'test') { $goals += 'test' }
    elseif ($Task -eq 'verify') { $goals += @('clean','verify') }
    else { $goals += @("-Dqc.buildDir=target-$Task", 'clean', 'package') }
    & .\mvnw.cmd @goals
    if ($LASTEXITCODE) { throw "Build failed ($LASTEXITCODE)." }

    if ($Task -in 'demo','smoke','ui-smoke') {
        $libs = Get-ChildItem "app/target-$Task/dependency" -Filter '*.jar'
        $fx = ($libs | Where-Object Name -Like 'javafx-*-win.jar').FullName -join ';'
        $cp = "app/target-$Task/classes;" + (($libs | Where-Object Name -NotLike 'javafx-*').FullName -join ';')
        & "$Jdk/bin/java.exe" '--enable-native-access=ALL-UNNAMED,javafx.graphics' --module-path $fx --add-modules javafx.controls -cp $cp org.quietcampus.app.Main "--$Task"
        if ($LASTEXITCODE) { throw "Demo failed ($LASTEXITCODE)." }
    }
} finally {
    $env:JAVA_HOME = $oldJava
    $env:MAVEN_USER_HOME = $oldMaven
    Pop-Location
}
