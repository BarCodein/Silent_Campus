#requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][string]$Image)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../.local/release/04')).Path
$path = (Resolve-Path -LiteralPath $Image).Path
$run = [IO.Path]::GetDirectoryName([IO.Path]::GetDirectoryName($path))
if ([IO.Path]::GetDirectoryName($run) -ne $root -or [IO.Path]::GetFileName($path) -cne 'QuietCampus') {
    throw 'Expected an original image created in the 04 release directory.'
}
$framework = Join-Path $env:WINDIR 'Microsoft.NET/Framework64/v4.0.30319'
$csc = Join-Path $framework 'csc.exe'
if (!(Test-Path -LiteralPath $csc -PathType Leaf)) { throw 'Requires the Windows .NET Framework compiler.' }
$cfg = Get-Content -LiteralPath "$path/app/QuietCampus.cfg" -Raw -Encoding UTF8
if ($cfg -notmatch '(?m)^java-options=-Djpackage\.app-version=(\d{1,3}\.\d{1,3}\.\d{1,4})\s*$') { throw 'Missing app version.' }
$version = $Matches[1]
$zip = Join-Path $run "QuietCampus-$version-windows-x64.zip"
$hash = (Get-FileHash -LiteralPath $zip).Hash
if ($hash -cne (Get-Content -LiteralPath "$zip.sha256" -Raw).Trim()) { throw 'Portable payload changed.' }

# Verify all ZIP entries against the tested image. Never collect new files from a used installation.
$archive = [IO.Compression.ZipFile]::OpenRead($zip)
try {
    $seen = [Collections.Generic.HashSet[string]]::new([StringComparer]::OrdinalIgnoreCase)
    foreach ($entry in $archive.Entries) {
        $name = $entry.FullName.Replace('\','/')
        if (!$seen.Add($name) -or $name -match '(^/|:|(^|/)\.\.(/|$)|\.(log|db|java|ps1|qc|pfx|pem|key)$)' -or
                $name -notmatch '^(QuietCampus\.exe$|app/|runtime/)') { throw 'Unexpected ZIP entry.' }
        $file = Join-Path $path $name
        $stream = $entry.Open()
        try { $digest = (Get-FileHash -InputStream $stream).Hash } finally { $stream.Dispose() }
        if ((Get-FileHash -LiteralPath $file).Hash -cne $digest) { throw 'Image mismatch.' }
    }
    if (!$seen.Contains('QuietCampus.exe') -or !$seen.Contains('runtime/bin/server/jvm.dll') -or
            !$seen.Contains('app/quietcampus.jar') -or !$seen.Contains('app/legal/THIRD-PARTY.txt') -or
            $seen.Count -ne @(Get-ChildItem -LiteralPath $path -File -Force -Recurse).Count) {
        throw 'Missing or extra application files.'
    }
} finally { $archive.Dispose() }

$work = Join-Path $run ('installer-' + [guid]::NewGuid().ToString('N').Substring(0,12))
[void](New-Item -ItemType Directory -Path $work)
$exe = Join-Path $work "QuietCampus-$version-user-x64.exe"
$source = Join-Path $work 'Package.cs'
('internal static class Package { public const string Version = "' + $version +
    '"; public const string Hash = "' + $hash + '"; }') | Set-Content -LiteralPath $source -Encoding ascii
$options = @('/nologo','/target:winexe','/platform:x64','/codepage:65001','/optimize+','/debug-',
    "/win32manifest:$PSScriptRoot\AsInvoker.manifest",'/reference:System.IO.Compression.dll',
    '/reference:System.Windows.Forms.dll','/reference:Microsoft.CSharp.dll',
    "/resource:$zip,portable.zip","/out:$exe",$source,"$PSScriptRoot\UserInstaller.cs")
& $csc @options | Out-Host
if ($LASTEXITCODE -or !(Test-Path -LiteralPath $exe)) { throw 'Installer compilation failed.' }

# Read the compiled resource without running the installer.
$peStream = [IO.File]::OpenRead($exe)
try {
    $pe = [System.Reflection.PortableExecutable.PEReader]::new($peStream)
    try {
        $resource = $pe.PEHeaders.CorHeader.ResourcesDirectory
        $offset = 0
        if (!$pe.PEHeaders.TryGetDirectoryOffset($resource,[ref]$offset)) { throw 'Missing embedded ZIP.' }
        $peStream.Position = $offset
        $reader = [IO.BinaryReader]::new($peStream,[Text.Encoding]::UTF8,$true)
        try {
            $size = $reader.ReadInt32()
            if ($size -ne (Get-Item -LiteralPath $zip).Length) { throw 'Unexpected ZIP size.' }
            $embedded = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($reader.ReadBytes($size)))
            if ($embedded -cne $hash) { throw 'Embedded ZIP mismatch.' }
        } finally { $reader.Dispose() }
    } finally { $pe.Dispose() }
} finally { $peStream.Dispose() }
(Get-FileHash -LiteralPath $exe).Hash | Set-Content -LiteralPath "$exe.sha256" -Encoding ascii
Write-Host "USER_INSTALLER_OK files=$($seen.Count) payload=verified installed=false"
Write-Output $exe
