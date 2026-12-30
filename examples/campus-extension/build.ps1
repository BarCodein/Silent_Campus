[CmdletBinding()]
param(
    [switch]$Verify,
    [string]$Jdk = $env:JAVA_HOME,
    [string]$DomainJar,
    [string]$ApiJar,
    [string]$CoreJar
)
$ErrorActionPreference = 'Stop'
if (!$Jdk) { $Jdk = 'C:\Program Files\Java\jdk-25' }
$root = Join-Path $PSScriptRoot '../..'
function Resolve-ExampleDependency([string]$Provided, [string]$ModuleName) {
    if ($Provided) { return (Resolve-Path -LiteralPath $Provided).Path }
    $folder = Join-Path $root "$ModuleName/target-core"
    $jars = @(Get-ChildItem -LiteralPath $folder -File -Filter "$ModuleName-*.jar" -ErrorAction SilentlyContinue)
    if ($jars.Count -ne 1) { throw "Supply exactly one $ModuleName JAR or run the offline core verification first." }
    return $jars[0].FullName
}
function Invoke-ExampleJavaTool([string]$ToolName, [string[]]$ToolArguments) {
    $executable = Join-Path $Jdk "bin/$ToolName.exe"
    if (!(Test-Path -LiteralPath $executable -PathType Leaf)) { throw "Missing JDK tool $ToolName." }
    & $executable @ToolArguments
    if ($LASTEXITCODE -ne 0) { throw "$ToolName failed ($LASTEXITCODE)." }
}

$api = Resolve-ExampleDependency $ApiJar 'plugin-api'
$domain = Resolve-ExampleDependency $DomainJar 'domain'
$compilePath = $api + [IO.Path]::PathSeparator + $domain
$build = Join-Path $PSScriptRoot ('target-extension/' + [guid]::NewGuid().ToString('N'))
$classes = [IO.Directory]::CreateDirectory((Join-Path $build 'classes')).FullName
$resources = Join-Path $PSScriptRoot 'src/main/resources'
$bundle = Join-Path $build 'campus-extension.jar'
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src/main/java') -Recurse -File -Filter '*.java')
$compiler = @('--release', '21', '-encoding', 'UTF-8', '-proc:none')
Invoke-ExampleJavaTool 'javac' ($compiler + @('-cp', $compilePath, '-d', $classes) + $sources.FullName)
# Rebuilding the same classes should preserve the digest reviewed by the offline host.
Invoke-ExampleJavaTool 'jar' @('--create', '--date=2000-01-01T00:00:00Z', '--file', $bundle, '-C', $classes, '.', '-C', $resources, '.')
if ($Verify) {
    $core = Resolve-ExampleDependency $CoreJar 'core'
    $checkClasses = [IO.Directory]::CreateDirectory((Join-Path $build 'check-classes')).FullName
    $checks = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src/check/java') -Recurse -File -Filter '*.java')
    $hostPath = $compilePath + [IO.Path]::PathSeparator + $core
    Invoke-ExampleJavaTool 'javac' ($compiler + @('-cp', $hostPath, '-d', $checkClasses) + $checks.FullName)
    # The example plugin is deliberately absent from the host class path.
    Invoke-ExampleJavaTool 'java' @('-cp', ($hostPath + [IO.Path]::PathSeparator + $checkClasses),
        'org.quietcampus.check.ExtensionCheck', $bundle)
}
Write-Output $bundle
