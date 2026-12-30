# PowerShell 7, Windows. Keep all build state in the workspace.
[CmdletBinding()]
param(
    [ValidateSet('verify', 'test', 'demo', 'smoke', 'ui-smoke', 'task-smoke', 'start', 'practice', 'personal', 'workspace-smoke')][string]$Task = 'verify',
    [ValidateSet('domain','plugin-api','core','storage-sqlite','desktop','plugins/demo','plugins/dingtalk','plugins/teaching','plugins/mooc','plugins/yuketang','app')][string]$Module,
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
        if ($Module -in 'plugins/teaching','plugins/mooc','plugins/yuketang') {
            $goals += '-P' + $Module.Split('/')[-1]
        }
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

    if ($Task -in 'demo','smoke','ui-smoke','task-smoke','start','practice','personal','workspace-smoke') {
        $libs = Get-ChildItem "app/target-$Task/dependency" -Filter '*.jar'
        $fx = ($libs | Where-Object Name -Like 'javafx-*-win.jar').FullName -join ';'
        $cp = (Resolve-Path "app/target-$Task/classes").Path + ';' + (($libs | Where-Object Name -NotLike 'javafx-*').FullName -join ';')
        if ($Task -eq 'workspace-smoke') {
            $cp += ';' + (Resolve-Path 'app/target-workspace-smoke/test-classes').Path
            $sample = & ./examples/campus-extension/build.ps1 -Jdk $Jdk `
                -DomainJar (Get-ChildItem 'domain/target-workspace-smoke' -Filter 'domain-*.jar').FullName `
                -ApiJar (Get-ChildItem 'plugin-api/target-workspace-smoke' -Filter 'plugin-api-*.jar').FullName
            & "$Jdk/bin/java.exe" '--enable-native-access=ALL-UNNAMED,javafx.graphics' --module-path $fx --add-modules javafx.controls -cp $cp org.quietcampus.app.WorkspaceWorkflowCheck $sample
            if ($LASTEXITCODE) { throw "Workspace workflow failed ($LASTEXITCODE)." }
            $fixture = Join-Path $PWD ("app/target-workspace-smoke/study-" + [guid]::NewGuid().ToString('N'))
            & "$Jdk/bin/java.exe" '--enable-native-access=ALL-UNNAMED,javafx.graphics' --module-path $fx --add-modules javafx.controls -cp $cp org.quietcampus.app.StudyWindowCheck $fixture
            if ($LASTEXITCODE) { throw "Study workflow failed ($LASTEXITCODE)." }
            return
        }
        if ($Task -eq 'task-smoke') {
            $cp += ';' + (Resolve-Path 'app/target-task-smoke/test-classes').Path
            $work = [IO.Directory]::CreateDirectory((Join-Path $PWD 'app/target-task-smoke/work'))
            Push-Location $work.FullName
            try {
                foreach ($step in 'complete','reopen') {
                    & "$Jdk/bin/java.exe" '--enable-native-access=ALL-UNNAMED,javafx.graphics' --module-path $fx --add-modules javafx.controls -cp $cp org.quietcampus.app.DemoWorkflowCheck $step
                    if ($LASTEXITCODE) { throw "Task workflow failed at $step ($LASTEXITCODE)." }
                }
            } finally {
                Pop-Location
            }
            return
        }
        & "$Jdk/bin/java.exe" '--enable-native-access=ALL-UNNAMED,javafx.graphics' --module-path $fx --add-modules javafx.controls -cp $cp org.quietcampus.app.Main "--$Task"
        if ($LASTEXITCODE) { throw "QuietCampus failed ($LASTEXITCODE)." }
    }
} finally {
    $env:JAVA_HOME = $oldJava
    $env:MAVEN_USER_HOME = $oldMaven
    Pop-Location
}
