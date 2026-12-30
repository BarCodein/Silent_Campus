#requires -Version 5.1
# Build or packaging validation only. This script never launches the probe,
# constructs a listener, requests access, signs a package or registers a package.
[CmdletBinding()]
param(
    [ValidateSet('CompileOnly','ValidatePackage')][string]$Mode,
    [string]$OutputDirectory
)
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($Mode)) {
    Write-Output 'REGISTRATION_PROBE_REFUSED reason=EXPLICIT_MODE_REQUIRED'
    exit 2
}
if ([string]::IsNullOrWhiteSpace($OutputDirectory)) {
    Write-Output 'REGISTRATION_PROBE_REFUSED reason=OUTPUT_DIRECTORY_REQUIRED'
    exit 2
}

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..\..'))
$allowedRoot = [IO.Path]::GetFullPath((Join-Path $repo 'target-round6\E'))
$outFull = [IO.Path]::GetFullPath($OutputDirectory)
$separator = [IO.Path]::DirectorySeparatorChar
if ($outFull -eq $allowedRoot -or
    !$outFull.StartsWith($allowedRoot + $separator, [StringComparison]::OrdinalIgnoreCase)) {
    throw 'OutputDirectory must be a child of target-round6/E.'
}

$source = Join-Path $PSScriptRoot 'NotificationRegistrationProbe.cs'
$sxsManifest = Join-Path $PSScriptRoot 'NotificationRegistrationProbe.exe.manifest'
$packageManifest = Join-Path $PSScriptRoot 'Package.appxmanifest'
foreach ($required in $source,$sxsManifest,$packageManifest) {
    if (!(Test-Path -LiteralPath $required -PathType Leaf)) {
        throw "Missing build input: $([IO.Path]::GetFileName($required))"
    }
}

$framework = Join-Path $env:windir 'Microsoft.NET\Framework64\v4.0.30319'
$csc = Join-Path $framework 'csc.exe'
if (!(Test-Path -LiteralPath $csc -PathType Leaf)) {
    throw 'The .NET Framework C# compiler was not found.'
}
$references = @(
    (Join-Path $framework 'System.dll')
    (Join-Path $framework 'System.Runtime.dll')
    (Join-Path $framework 'System.Runtime.InteropServices.WindowsRuntime.dll')
    (Join-Path $framework 'System.Runtime.WindowsRuntime.dll')
    (Join-Path $env:windir 'System32\WinMetadata\Windows.Foundation.winmd')
    (Join-Path $env:windir 'System32\WinMetadata\Windows.UI.winmd')
)
foreach ($reference in $references) {
    if (!(Test-Path -LiteralPath $reference -PathType Leaf)) {
        throw "Missing compiler reference: $([IO.Path]::GetFileName($reference))"
    }
}

[void][IO.Directory]::CreateDirectory($outFull)
$exe = Join-Path $outFull 'NotificationRegistrationProbe.exe'
$compilerArgs = @(
    '/nologo'
    '/target:exe'
    '/platform:anycpu'
    '/optimize-'
    '/debug-'
    "/out:$exe"
    "/win32manifest:$sxsManifest"
)
foreach ($reference in $references) {
    $compilerArgs += "/r:$reference"
}
$compilerArgs += $source

$compileOutput = & $csc @compilerArgs 2>&1
if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $exe -PathType Leaf)) {
    $detail = (($compileOutput | Out-String).Trim() -replace '\s+', ' ')
    throw "Probe compile failed: $detail"
}

if ($Mode -eq 'CompileOnly') {
    Write-Output 'REGISTRATION_PROBE_COMPILED listenerCalls=NONE'
    return
}

[xml]$packageXml = Get-Content -LiteralPath $packageManifest -Raw -Encoding UTF8
[xml]$sxsXml = Get-Content -LiteralPath $sxsManifest -Raw -Encoding UTF8
$identity = $packageXml.Package.Identity
$application = @($packageXml.Package.Applications.Application)[0]
$msixIdentity = $sxsXml.assembly.msix
if ($identity.Name -cne $msixIdentity.packageName -or
    $identity.Publisher -cne $msixIdentity.publisher -or
    $application.Id -cne $msixIdentity.applicationId -or
    $application.Executable -cne 'NotificationRegistrationProbe.exe') {
    throw 'SxS identity does not match the package manifest.'
}
$allowExternal = @($packageXml.Package.Properties.ChildNodes |
    Where-Object { $_.LocalName -eq 'AllowExternalContent' })
if ($allowExternal.Count -ne 1 -or $allowExternal[0].InnerText -cne 'true') {
    throw 'Sparse-package AllowExternalContent=true is required.'
}
$listenerCapability = @($packageXml.SelectNodes(
    "//*[local-name()='Capability' and @Name='userNotificationListener']"))
if ($listenerCapability.Count -ne 1 -or
    $listenerCapability[0].NamespaceURI -cne
    'http://schemas.microsoft.com/appx/manifest/uap/windows10/3') {
    throw 'Exactly one uap3:userNotificationListener capability is required.'
}
$requiredCapabilities = @('runFullTrust','unvirtualizedResources')
foreach ($requiredCapability in $requiredCapabilities) {
    if (@($packageXml.SelectNodes(
        "//*[local-name()='Capability' and @Name='$requiredCapability']")).Count -ne 1) {
        throw "Missing package capability: $requiredCapability"
    }
}

$sdkRoot = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
$makeAppx = $null
$sdkVersion = $null
if (Test-Path -LiteralPath $sdkRoot -PathType Container) {
    $sdkDirs = @(Get-ChildItem -LiteralPath $sdkRoot -Directory -Filter '10.*' |
        Sort-Object Name -Descending)
    foreach ($sdkDir in $sdkDirs) {
        $candidate = Join-Path $sdkDir.FullName 'x64\makeappx.exe'
        if (Test-Path -LiteralPath $candidate -PathType Leaf) {
            $makeAppx = $candidate
            $sdkVersion = $sdkDir.Name
            break
        }
    }
}
if ($null -eq $makeAppx) {
    throw 'Windows SDK MakeAppx.exe was not found; manifest packaging was not validated.'
}

$staging = Join-Path $outFull 'package-staging'
[void][IO.Directory]::CreateDirectory($staging)
Copy-Item -LiteralPath $packageManifest -Destination (Join-Path $staging 'AppxManifest.xml') -Force
Copy-Item -LiteralPath $exe -Destination (Join-Path $staging 'NotificationRegistrationProbe.exe') -Force
$preview = Join-Path $outFull 'NotificationProbe-preview.msix'
$packOutput = & $makeAppx pack /o /nv /d $staging /p $preview 2>&1
if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath $preview -PathType Leaf)) {
    $detail = (($packOutput | Out-String).Trim() -replace '\s+', ' ')
    throw "Manifest validation failed: $detail"
}

Write-Output "REGISTRATION_PACKAGE_VALIDATED sdk=$sdkVersion install=false sign=false"
