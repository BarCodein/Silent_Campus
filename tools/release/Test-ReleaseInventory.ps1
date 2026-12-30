#requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Image)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../.local/release/04')).Path
$path = (Resolve-Path -LiteralPath $Image).Path
if (!$path.StartsWith($root + '\',[StringComparison]::OrdinalIgnoreCase)) { throw 'Unexpected image location.' }

function Confirm-ReleaseFile([string]$Relative) {
    $file = Get-Item -LiteralPath (Join-Path $path $Relative) -Force
    if ($file.PSIsContainer -or $file.LinkType -or $file.Length -lt 1) { throw "Invalid release file $Relative" }
}

$all = @(Get-ChildItem -LiteralPath $path -Recurse -Force)
foreach ($item in $all) {
    if ($item.LinkType -or $item.Name -match '^(\.local|p0|dws-p0|test-classes)$|\.(db|sqlite|qc|dpapi|pem|pfx|key|log|ps1|cmd|bat|java|cs)$' -or
            ($item.Extension -eq '.exe' -and $item.FullName -ne (Join-Path $path 'QuietCampus.exe'))) {
        throw 'Unexpected link, user data or external executable.'
    }
}
foreach ($file in 'QuietCampus.exe','runtime/bin/server/jvm.dll','runtime/lib/modules','runtime/release',
    'app/quietcampus.jar','app/QuietCampus.cfg','app/legal/Runtime-LICENSE.txt','app/legal/THIRD-PARTY.txt',
    'app/legal/SQLite-LICENSE.txt','app/legal/SQLite-LICENSE.zentus.txt') { Confirm-ReleaseFile $file }

$release = Get-Content -LiteralPath "$path/runtime/release" -Raw
if ($release -notmatch '(?m)^MODULES="([^"]+)"') { throw 'No runtime module list.' }
$modules = $Matches[1].Split(' ')
foreach ($module in $modules) {
    if ($module -notmatch '^(java|jdk)\.[a-z.]+$' -or $module -in 'jdk.compiler','jdk.jpackage','jdk.jlink') {
        throw 'Unexpected runtime module.'
    }
    Confirm-ReleaseFile "runtime/legal/$module/LICENSE"
}
foreach ($module in 'java.base','java.desktop','java.sql','jdk.crypto.ec','jdk.unsupported') {
    if ($module -notin $modules) { throw "Missing required runtime module $module" }
}
$notice = Get-Content -LiteralPath "$path/app/legal/THIRD-PARTY.txt" -Raw -Encoding UTF8
foreach ($term in 'OpenJFX 21.0.8','Classpath Exception','SQLite JDBC 3.49.1.0','JSON.simple 3.0.2','Apache License 2.0') {
    if (!$notice.Contains($term)) { throw "Missing third-party notice $term" }
}
if (!(Select-String -LiteralPath "$path/app/legal/SQLite-LICENSE.txt" -Pattern 'Apache License' -Quiet)) {
    throw 'Expected Apache license text.'
}
$libs = @(Get-ChildItem -LiteralPath "$path/app" -Filter '*.jar' -Recurse -File)
foreach ($id in 'core','demo','desktop','dingtalk','domain','plugin-api','storage-sqlite') {
    if (@($libs | Where-Object Name -Match ('^' + $id + '-\d+\.\d+\.\d+(-SNAPSHOT)?\.jar$')).Count -ne 1) {
        throw "Missing or duplicate application module $id"
    }
}
foreach ($lib in 'fx/javafx-base-21.0.8-win.jar','fx/javafx-graphics-21.0.8-win.jar',
    'fx/javafx-controls-21.0.8-win.jar','sqlite-jdbc-3.49.1.0.jar','json-simple-3.0.2.jar') {
    Confirm-ReleaseFile "app/$lib"
}
if ($libs.Count -ne 13) { throw 'Unexpected class path.' }
foreach ($lib in $libs) {
    $archive = [IO.Compression.ZipFile]::OpenRead($lib.FullName)
    try {
        if ($archive.Entries.FullName -match '(^|/)(dws\.exe|profile\.dpapi|\.local/|p0/)|\.(qc|db|pem|pfx|log|key)$') {
            throw 'Unexpected bundled data in JAR.'
        }
        if ($lib.Name -eq 'quietcampus.jar') {
            $location = $archive.GetEntry('org/quietcampus/app/DwsLocation.class')
            if (!$location) { $location = $archive.GetEntry('org/quietcampus/app/PersonalCheck.class') }
            $reader = [IO.StreamReader]::new($location.Open(),[Text.Encoding]::ASCII)
            try {
                if (!$reader.ReadToEnd().Contains('QUIETCAMPUS_DWS')) { throw 'Review changed DWS lookup policy.' }
            } finally { $reader.Dispose() }
        }
        if ($lib.Name -eq 'sqlite-jdbc-3.49.1.0.jar') {
            foreach ($license in 'LICENSE','LICENSE.zentus') {
                $stream = $archive.GetEntry("META-INF/maven/org.xerial/sqlite-jdbc/$license").Open()
                try { $original = (Get-FileHash -InputStream $stream).Hash } finally { $stream.Dispose() }
                if ($original -ne (Get-FileHash -LiteralPath "$path/app/legal/SQLite-$license.txt").Hash) {
                    throw 'SQLite license mismatch.'
                }
            }
        }
    } finally { $archive.Dispose() }
}
$powerShell = Test-Path -LiteralPath "$env:SystemRoot/System32/WindowsPowerShell/v1.0/powershell.exe" -PathType Leaf
if (!$powerShell) { throw 'Windows PowerShell required for encrypted offline practice.' }
Write-Host "RELEASE_INVENTORY_OK runtimeLicenses=$($modules.Count) jars=$($libs.Count) dws=bundled-no powershell=present"
