#requires -Version 7.2
[CmdletBinding()]
param(
    [string]$BuildDir = 'app/target-workspace-smoke',
    [string]$Jdk = $env:JAVA_HOME,
    [ValidatePattern('^\d{1,3}\.\d{1,3}\.\d{1,4}$')][string]$Version = '0.1.0'
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$IsWindows -or ![Environment]::Is64BitProcess) { throw 'Requires Windows x64 PowerShell.' }
if (!$Jdk) { $Jdk = 'C:\Program Files\Java\jdk-25' }
$jdkRoot = (Resolve-Path -LiteralPath $Jdk).Path
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
$source = (Resolve-Path -LiteralPath $BuildDir).Path
$classes = Join-Path $source 'classes'
$lib = Join-Path $source 'dependency'
$main = 'org.quietcampus.app.Main'
$mainRelative = 'org/quietcampus/app/Main.class'
foreach ($file in @('bin/jpackage.exe','bin/jar.exe','bin/javap.exe','jmods/java.base.jmod','LICENSE','release')) {
    if (!(Test-Path -LiteralPath (Join-Path $jdkRoot $file) -PathType Leaf)) { throw "Missing JDK file $file" }
}
if (!(Select-String -LiteralPath "$jdkRoot/release" -Pattern '^OS_ARCH="(x86_64|amd64)"' -Quiet)) { throw 'Unsupported JDK architecture.' }
if (!(Test-Path -LiteralPath (Join-Path $classes $mainRelative) -PathType Leaf)) { throw 'Missing compiled Main.' }

function Assert-ReleaseJar([string]$Path, [bool]$Internal) {
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        foreach ($entry in $zip.Entries) {
            $name = $entry.FullName
            if ($name -ceq 'javafx-swt.jar' -and [IO.Path]::GetFileName($Path) -ceq 'javafx-graphics-21.0.8-win.jar') { continue }
            if ($name -match '(^/|\\|(^|/)\.\.(/|$)|(^|/)(p0|test-classes|\.local|\.git)/|\.(java|log|db|sqlite|key|pem|pfx|qc|ps1|cmd|bat|env|jar|zip)$)') {
                throw 'Disallowed payload in dependency.'
            }
            if ($Internal -and !$name.EndsWith('/') -and $name -cnotmatch '^(org/quietcampus/[A-Za-z0-9_$/]+\.class|org/quietcampus/desktop/inbox\.css|META-INF/(MANIFEST\.MF|services/org\.quietcampus\.api\.CampusPlugin|maven/org\.quietcampus/[\w-]+/pom\.(xml|properties)))$') {
                throw 'Unexpected resource in project JAR.'
            }
        }
    } finally { $zip.Dispose() }
}

$files = @(Get-ChildItem -LiteralPath $lib -File -Filter '*.jar' -Force)
$internal = @('domain','plugin-api','core','storage-sqlite','desktop','demo','dingtalk','mooc','yuketang')
$external = @{
    'json-simple' = 'com/github/cliftonlabs/json-simple/3.0.2/json-simple-3.0.2.jar'
    'sqlite-jdbc' = 'org/xerial/sqlite-jdbc/3.49.1.0/sqlite-jdbc-3.49.1.0.jar'
    'gson' = 'com/google/code/gson/gson/2.12.1/gson-2.12.1.jar'
    'error_prone_annotations' = 'com/google/errorprone/error_prone_annotations/2.36.0/error_prone_annotations-2.36.0.jar'
}
foreach ($name in 'javafx-base','javafx-graphics','javafx-controls') {
    $external[$name] = "org/openjfx/$name/21.0.8/$name-21.0.8-win.jar"
}
$selected = [ordered]@{}
foreach ($file in $files) {
    if ($file.Name -cmatch '^javafx-(base|graphics|controls)-21\.0\.8\.jar$') { continue }
    if ($file.Name -cnotmatch '^(?<id>[a-z_-]+)-\d+\.\d+\.\d+(?:\.\d+)?(?:-SNAPSHOT|-win)?\.jar$') {
        throw 'Unexpected dependency. Review the allowlist before packaging.'
    }
    $id = $Matches['id']
    if ($selected.Contains($id) -or $file.LinkType) { throw 'Repeated or linked dependency.' }
    if ($id -cin $internal) {
        if ($file.Name -cnotmatch '-\d+\.\d+\.\d+(?:-SNAPSHOT)?\.jar$') { throw 'Unexpected project JAR version.' }
    } else {
        if (!$external.ContainsKey($id) -or $file.Name -cne [IO.Path]::GetFileName($external[$id])) {
            throw 'Unexpected dependency. Review the allowlist before packaging.'
        }
        $cached = Get-Item -LiteralPath (Join-Path $root ".local/m2/$($external[$id])") -Force
        if ($cached.LinkType -or $cached.PSIsContainer -or
            (Get-FileHash -LiteralPath $cached.FullName).Hash -ne (Get-FileHash -LiteralPath $file.FullName).Hash) {
            throw 'Third party JAR differs from the local Maven cache.'
        }
    }
    Assert-ReleaseJar $file.FullName ($id -cin $internal)
    $selected[$id] = $file
}
foreach ($id in ($internal + @($external.Keys))) { if (!$selected.Contains($id)) { throw "Missing dependency $id" } }
$bytecode = & "$jdkRoot/bin/javap.exe" -c -classpath $classes $main
if ($LASTEXITCODE -or !(($bytecode -join ' ') -match 'WorkspaceLauncher\.open:')) { throw 'Expected workspace selector in main entry point.' }

# 仅复制正式 app 包中的编译类。临时树、输出文件和已存在的构建互不复用。
$run = Join-Path $root ('.local/release/04/' + [guid]::NewGuid().ToString('N').Substring(0,12))
$inputDir = Join-Path $run 'stage'
$outputDir = Join-Path $run '便携 应用'
$compiled = Join-Path $run 'compiled'
foreach ($dir in @($run,$inputDir,$outputDir,$compiled)) { [void](New-Item -ItemType Directory -Path $dir) }
$package = Join-Path $classes 'org/quietcampus/app'
foreach ($class in Get-ChildItem -LiteralPath $package -Recurse -File -Filter '*.class') {
    $relative = [IO.Path]::GetRelativePath($classes,$class.FullName).Replace('\','/')
    if ($relative -cnotmatch '^org/quietcampus/app/[A-Za-z0-9_$/]+\.class$' -or $class.LinkType) { throw 'Unexpected class path.' }
    $target = Join-Path $compiled $relative
    [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($target))
    [IO.File]::Copy($class.FullName,$target)
}
& "$jdkRoot/bin/jar.exe" --create --file "$inputDir/quietcampus.jar" --main-class $main -C $compiled .
if ($LASTEXITCODE) { throw 'Cannot assemble the application JAR.' }
foreach ($name in $selected.Keys) {
    if (!$name.StartsWith('javafx-')) { [IO.File]::Copy($selected[$name].FullName,(Join-Path $inputDir $selected[$name].Name)) }
}
# error_prone_annotations uses javax.lang.model.element.Modifier. The API module does not include javac.
$modules = 'java.compiler,java.desktop,java.sql,java.logging,java.management,java.naming,java.net.http,java.scripting,java.xml,jdk.charsets,jdk.crypto.ec,jdk.crypto.mscapi,jdk.localedata,jdk.unsupported,jdk.zipfs'
$options = @('--type','app-image','--name','QuietCampus','--input',$inputDir,'--dest',$outputDir,
    '--main-jar','quietcampus.jar','--main-class',$main,'--app-version',$Version,'--vendor','QuietCampus',
    '--add-modules',$modules,'--java-options','--module-path=$APPDIR/fx',
    '--java-options','--add-modules=javafx.controls','--java-options','--enable-native-access=ALL-UNNAMED,javafx.graphics')
& "$jdkRoot/bin/jpackage.exe" @options
if ($LASTEXITCODE) { throw 'jpackage app-image failed.' }
$image = Join-Path $outputDir 'QuietCampus'
$fx = Join-Path $image 'app/fx'
[void](New-Item -ItemType Directory -Path $fx)
foreach ($name in $selected.Keys) {
    if ($name.StartsWith('javafx-')) { [IO.File]::Copy($selected[$name].FullName,(Join-Path $fx $selected[$name].Name)) }
}
$legal = Join-Path $image 'app/legal'
[void](New-Item -ItemType Directory -Path $legal)
[IO.File]::Copy("$jdkRoot/LICENSE","$legal/Runtime-LICENSE.txt")
[IO.File]::Copy("$PSScriptRoot/THIRD-PARTY.txt","$legal/THIRD-PARTY.txt")
$archive = [IO.Compression.ZipFile]::OpenRead($selected['sqlite-jdbc'].FullName)
try {
    foreach ($name in 'LICENSE','LICENSE.zentus') {
        $entry = $archive.GetEntry("META-INF/maven/org.xerial/sqlite-jdbc/$name")
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,"$legal/SQLite-$name.txt")
    }
} finally { $archive.Dispose() }
if (Get-ChildItem -LiteralPath $image -File -Recurse | Where-Object Name -Match '^(javac|jpackage|jdeps|jlink|jdb|jar|java|javaw)\.exe$|\.(java|ps1|log|db|pfx|qc|pem|key)$') {
    throw 'Unexpected payload in the application image.'
}
& "$PSScriptRoot/Test-ReleaseInventory.ps1" -Image $image -RequireModelDependencies -RequireTeachingPlugins
# Freeze exactly this clean tree before any launch. Installers never re-collect a used image.
$zipPath = Join-Path $run "QuietCampus-$Version-windows-x64.zip"
[IO.Compression.ZipFile]::CreateFromDirectory($image, $zipPath, [IO.Compression.CompressionLevel]::Optimal, $false)
(Get-FileHash -LiteralPath $zipPath).Hash | Set-Content -LiteralPath "$zipPath.sha256" -Encoding ascii
Write-Host "PORTABLE_OK dependencies=$($selected.Count) ZIP=$zipPath"
Write-Output $image
