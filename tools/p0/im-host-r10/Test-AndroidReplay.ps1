#requires -Version 7.2
param(
    [Parameter(Mandatory)][string]$Source,
    [Parameter(Mandatory)][string]$KotlinHome,
    [string]$JavaHome = $env:JAVA_HOME
)
$ErrorActionPreference='Stop'
$sha = @{
    'InboxNotificationListenerService.kt' = '88A29104B71A22763BAC191CF3374E1BC6E2C7A7217197050EACC895C9672534'
    'BootReceiver.kt' = 'C15471B3C2AA4ABA03E38046CDC7D8BDE0A90BDBCF67DDAB2AA647EF93C3427E'
    'MessageKeys.kt' = '53DAA3BA01F1AA99A05DB5605B9E5A94D8DB50C7423CDD8D4672FB41E1A20824'
    'MessageKeysTest.kt' = 'C98E5E9E953223D45CB10E049948F1EB2248DFB06C695E022D0B93C00E43917F'
    'Messages.kt' = '67A925227D070FB40821A1FC64B2598503BDEEE891CFC0BFD3817534F8799996'
    'NotificationParser.kt' = '75F411B585FBCEAD8FD62EA15844388F2066558AC86C263638CA98808E42B7D2'
    'Rule.kt' = 'DCAA6D02E6F0C3F1789790DFA71DA7F9395A604BAA84B60CDF0ACEDCC677F64F'
    'RuleEngine.kt' = 'C97260BDA1F99536274975E90FAFEFB4C67DE44AC2D4211F0006D764A459DBFC'
    'RuleEngineTest.kt' = '9934F5F403C97AAB1217D1863BB3D88337DDE5419E1B62EEA79E5BA4B133321D'
}
$java = Join-Path $JavaHome 'bin/java.exe'
$compiler = Join-Path $KotlinHome 'lib/kotlin-compiler.jar'
$stdlib = Join-Path $KotlinHome 'lib/kotlin-stdlib.jar'
foreach ($file in $java,$compiler,$stdlib) {
    if (!(Test-Path -LiteralPath $file -PathType Leaf)) {throw 'Missing local JDK or Kotlin compiler'}
}
$root = Join-Path $PSScriptRoot '../../../target-round10/A'
$out = Join-Path $root ('kotlin-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $out | Out-Null
$files = foreach ($name in $sha.Keys) {
    $target = Join-Path $out $name
    $plain = [IO.File]::ReadAllText((Resolve-Path -LiteralPath (Join-Path $Source $name)).Path)
    [IO.File]::WriteAllText($target, $plain.Replace([Environment]::NewLine, [string][char]10))
    if ((Get-FileHash -LiteralPath $target).Hash -cne $sha[$name]) {throw "Source mismatch $name"}
    $target
}
$files += @('FakeApp.kt','FakeOs.kt','Replay.kt','TestShim.kt',
    'FakeContext.kt','FakeListener.kt','FakeCoroutine.kt','FakeQueue.kt','FakeStorage.kt','Lifecycle.kt') | ForEach-Object {Join-Path $PSScriptRoot "android-replay/$_"}
$classes = Join-Path $out 'classes'
& $java '-Dfile.encoding=UTF-8' -cp $compiler org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -kotlin-home $KotlinHome -jvm-target 21 -d $classes @files
if ($LASTEXITCODE) {throw 'Kotlin compilation failed'}
& $java '-Dfile.encoding=UTF-8' -cp "$classes;$stdlib" ReplayKt
if ($LASTEXITCODE) {throw 'Synthetic comparison failed'}
