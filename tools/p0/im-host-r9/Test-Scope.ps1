#requires -Version 7.2
[CmdletBinding()]
param([switch]$LaneD, [switch]$WindowCheck, [string]$Jdk = $env:JAVA_HOME)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
if (!$Jdk) { $Jdk = 'C:/Program Files/Java/jdk-25' }
Push-Location -LiteralPath (Join-Path $PSScriptRoot '../../..')
try {
    $root = $PWD.Path
    foreach ($dir in 'target-round9','target-round9/A','target-round9/D') {
        if ((Test-Path -LiteralPath $dir) -and ((Get-Item -Force -LiteralPath $dir).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw 'Unexpected link'
        }
    }
    $build = Join-Path $root ('target-round9/A/host-' + [guid]::NewGuid().ToString('N'))
    [void](New-Item -ItemType Directory -Path $build)
    $cache = Join-Path $root '.local/m2'
    $deps = @('com/google/code/gson/gson/2.12.1/gson-2.12.1.jar',
              'org/apiguardian/apiguardian-api/1.1.2/apiguardian-api-1.1.2.jar',
              'org/opentest4j/opentest4j/1.3.0/opentest4j-1.3.0.jar',
              'org/xerial/sqlite-jdbc/3.49.1.0/sqlite-jdbc-3.49.1.0.jar')
    foreach ($part in 'api','engine','params') {
        $deps += "org/junit/jupiter/junit-jupiter-$part/5.12.2/junit-jupiter-$part-5.12.2.jar"
    }
    foreach ($part in 'commons','engine','launcher') {
        $deps += "org/junit/platform/junit-platform-$part/1.12.2/junit-platform-$part-1.12.2.jar"
    }
    $cp = @($build) + @($deps | ForEach-Object { (Resolve-Path -LiteralPath "$cache/$_").Path })
    $fx = @('base','graphics','controls' | ForEach-Object {
        (Resolve-Path -LiteralPath "$cache/org/openjfx/javafx-$_/21.0.8/javafx-$_-21.0.8-win.jar").Path
    })
    $modules = @('--module-path', ($fx -join ';'), '--add-modules', 'javafx.controls')
    $path = @('domain','plugin-api','core','storage-sqlite','plugins/dingtalk','desktop','app' |
        ForEach-Object { "$root/$_/src/main/java" })
    $path += "$root/tools/p0/im-host-r8"
    $files = @(Get-ChildItem -LiteralPath "$root/tools/p0/im-host-r8" -Filter "*.java" -File | ForEach-Object FullName) + @(Get-ChildItem -LiteralPath $PSScriptRoot -Filter '*.java' -File | ForEach-Object FullName)
    & "$Jdk/bin/javac.exe" --release 21 -proc:none -encoding UTF-8 @modules -cp ($cp -join ';') -sourcepath ($path -join ';') -d $build @files
    if ($LASTEXITCODE) { throw 'Host fixture compilation failed' }
    $cp += "$root/desktop/src/main/resources"
    $java = @('-Xmx384m','--enable-native-access=ALL-UNNAMED,javafx.graphics',"-Djava.io.tmpdir=$build") + $modules + @('-cp', ($cp -join ';'))
    $params = @()
    if ($LaneD) { $params += 'lane-d' }
    if ($WindowCheck) {
        $probe = & (Join-Path $PSScriptRoot 'Build-Probe.ps1')
        $params += @('window', $probe)
    }
    foreach ($step in 'first','restart') {
        & "$Jdk/bin/java.exe" @java org.quietcampus.app.ScopeReplay $step @params
        if ($LASTEXITCODE) { throw "Observation check failed: $step" }
    }
} finally {
    Pop-Location
}
