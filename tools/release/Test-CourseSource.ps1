#requires -Version 7.2
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-fA-F]{7,40}$')][string]$Commit,
    [Parameter(Mandatory)][string]$Archive,
    [switch]$Teaching,
    [switch]$CheckOnly,
    [string]$Jdk = $env:JAVA_HOME
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/CourseSources.ps1"
$expected = Get-CourseSnapshot $Commit
$file = Get-Item -LiteralPath $Archive
if ($file.LinkType -or $file.Length -gt 40MB -or $file.Extension -ne '.zip') { throw 'Invalid source ZIP.' }
$archiveFile = [IO.Compression.ZipFile]::OpenRead($file.FullName)
try {
    if ($archiveFile.Entries.Count -ne $expected.Entries.Count) { throw 'Source entry count differs from Git.' }
    $names = @($expected.Entries.Keys)
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($entry in $archiveFile.Entries) {
        $name = $entry.FullName
        if ($name -cne $names[$seen.Count] -or !$seen.Add($name) -or !(Test-CoursePath $name) -or !$expected.Entries.Contains($name)) {
            throw 'Unexpected, duplicate or unsafe archive entry.'
        }
        $ref = $expected.Entries[$name]
        if ($entry.Length -ne $ref.Size -or $entry.ExternalAttributes -ne ([Convert]::ToInt32($ref.Mode,8) -shl 16)) {
            throw 'Unexpected Git mode or size.'
        }
        $inputStream = $entry.Open()
        try {
            $bytes = Read-CourseBytes $inputStream $ref.Size
            if ($inputStream.ReadByte() -ne -1 -or [Convert]::ToBase64String($ref.Bytes) -cne [Convert]::ToBase64String($bytes)) {
                throw 'ZIP payload differs from the requested Git commit.'
            }
        } finally { $inputStream.Dispose() }
    }
    if ((Get-FileHash -LiteralPath $file.FullName).Hash -cne (Get-Content -Raw -LiteralPath "$($file.FullName).sha256").Trim()) {
        throw 'Unexpected source ZIP digest.'
    }
    Write-Host "SOURCE_CHECK_OK commit=$($expected.Commit) files=$($seen.Count)"
    if ($CheckOnly) { return }
    $run = New-CourseDirectory 'source-verify'
    $unpack = Join-Path $run 'QuietCampus'
    [void](New-Item -ItemType Directory -Path $unpack)
    [IO.Compression.ZipFileExtensions]::ExtractToDirectory($archiveFile,$unpack)
} finally { $archiveFile.Dispose() }

# Use the cached Maven executable and repository, never the live root's pom, wrapper script or classes.
$cache = Join-Path $CourseRoot '.local/m2'
$maven = @(Get-ChildItem "$cache/wrapper/dists/apache-maven-3.9.11/*/bin/mvn.cmd" -File)
if ($maven.Count -ne 1) { throw 'Expected one locally cached Maven 3.9.11 distribution.' }
if (!$Jdk) { $Jdk = 'C:\Program Files\Java\jdk-25' }
if (!(Test-Path -LiteralPath "$Jdk/bin/javac.exe")) { throw 'JDK missing.' }
$settings = Join-Path $run 'settings.xml'
'<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0"/>' | Set-Content -LiteralPath $settings -Encoding utf8NoBOM
$vars = @('JAVA_HOME','MAVEN_USER_HOME','MAVEN_PROJECTBASEDIR','MAVEN_BASEDIR','MAVEN_ARGS','MAVEN_OPTS',
    'JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','CLASSPATH','MAVEN_SKIP_RC','M2_HOME','MAVEN_HOME',
    'APPDATA','LOCALAPPDATA','USERPROFILE','HOME','TEMP','TMP','QUIETCAMPUS_DWS')
$original = @{}
foreach ($name in $vars) { $original[$name] = [Environment]::GetEnvironmentVariable($name) }
Push-Location -LiteralPath $unpack
try {
    foreach ($name in $vars) { [Environment]::SetEnvironmentVariable($name,[NullString]::Value) }
    # Chrome resolves the Windows profile's Local AppData directory before checking
    # Playwright's disposable profile. A flat directory for all six paths breaks launch.
    $env:USERPROFILE = $env:HOME = $run
    $env:LOCALAPPDATA = [IO.Directory]::CreateDirectory("$run/AppData/Local").FullName
    $env:APPDATA = [IO.Directory]::CreateDirectory("$run/AppData/Roaming").FullName
    $env:TEMP = $env:TMP = [IO.Directory]::CreateDirectory("$run/AppData/Local/Temp").FullName
    $env:JAVA_HOME = $Jdk
    $env:MAVEN_SKIP_RC = '1'
    $env:MAVEN_USER_HOME = $cache
    $env:MAVEN_BASEDIR = $unpack
    $env:MAVEN_PROJECTBASEDIR = $unpack
    $env:MAVEN_OPTS = '-Duser.home="' + $run + '"'
    $argsList = @('-B','-ntp','-o','-s',$settings,'-gs',$settings,"-Dmaven.repo.local=$cache",
        '-Dqc.buildDir=target-course','-f',"$unpack/pom.xml")
    $project = ([xml](Get-Content -Raw -LiteralPath "$unpack/pom.xml" -Encoding UTF8)).project
    $modules = @('app','core','domain','desktop','storage-sqlite','plugin-api','plugins/demo','plugins/dingtalk')
    $modules += @('plugins/mooc','plugins/yuketang' | Where-Object { $_ -in $project.modules.module })
    if ($Teaching) {
        # Old archives used optional platform profiles. New hosts depend on both plugins directly.
        $platforms = @('teaching','mooc','yuketang' | Where-Object {
            "plugins/$_" -notin $modules -and $expected.Entries.Contains("plugins/$_/pom.xml")
        })
        if ($platforms.Count) { $argsList += '-P' + ($platforms -join ',') }
    }
    $argsList += 'verify'
    & $maven[0].FullName @argsList | ForEach-Object {
        if ($_ -match 'BUILD (SUCCESS|FAILURE)|^\[ERROR\]|Tests run: \d+, Failures: \d+, Errors: \d+, Skipped: \d+\s*$') {
            Write-Host $_
        }
    }
    if ($LASTEXITCODE) { throw 'Independent offline build failed.' }
    if ($Teaching) { $modules += @($platforms | ForEach-Object { "plugins/$_" }) }
    $tests = 0
    $skipped = 0
    $jars = @{}
    foreach ($module in $modules) {
        $out = Join-Path $unpack "$module/target-course"
        $built = @(Get-ChildItem -LiteralPath $out -File -Filter '*.jar')
        if ($built.Count -ne 1) { throw "Missing isolated output for $module" }
        $jars[$module] = $built[0].FullName
        $reports = Join-Path $out 'surefire-reports'
        if (Test-Path -LiteralPath $reports) {
            foreach ($report in Get-ChildItem -LiteralPath $reports -File -Filter 'TEST-*.xml') {
                [xml]$result = Get-Content -LiteralPath $report.FullName -Raw -Encoding UTF8
                $tests += [int]$result.testsuite.tests
                $skipped += [int]$result.testsuite.skipped
                $cp = ($result.testsuite.properties.property | Where-Object name -eq 'java.class.path').value
                foreach ($component in $cp.Split(';')) {
                    if ($component.StartsWith($cache + '\org\quietcampus\',[StringComparison]::OrdinalIgnoreCase)) {
                        throw 'Unexpected precompiled application dependency.'
                    }
                    if ($component -and !$component.StartsWith($unpack + '\',[StringComparison]::OrdinalIgnoreCase) -and
                            !$component.StartsWith($cache + '\',[StringComparison]::OrdinalIgnoreCase)) {
                        throw 'Unexpected non-isolated test classpath.'
                    }
                }
            }
        }
    }
    if ($tests -eq 0) { throw 'No test reports found.' }
    & "$unpack/examples/campus-extension/build.ps1" -Verify -Jdk $Jdk -DomainJar $jars['domain'] -ApiJar $jars['plugin-api'] -CoreJar $jars['core'] | Out-Host
    Write-Host "SOURCE_BUILD_OK modules=$($modules.Count) tests=$tests skipped=$skipped teaching=$Teaching"
} finally {
    Pop-Location
    foreach ($name in $vars) {
        if ($null -eq $original[$name]) { [Environment]::SetEnvironmentVariable($name,[NullString]::Value) }
        else { [Environment]::SetEnvironmentVariable($name,$original[$name]) }
    }
}
Write-Output $unpack
