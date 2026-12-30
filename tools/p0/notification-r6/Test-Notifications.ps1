$ErrorActionPreference = 'Stop'

if ($args -and $args.Count -ne 0) {
    [Console]::Error.WriteLine('NOTIFY_REFUSED reason=NO_ARGUMENTS_ACCEPTED')
    exit 2
}
if ($env:OS -ne 'Windows_NT') {
    [Console]::Error.WriteLine('NOTIFY_TEST_FAILED reason=WINDOWS_REQUIRED')
    exit 1
}

$repo = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..\..'))
$work = Join-Path $repo ('target-round6\E\notifications-' + [Guid]::NewGuid().ToString('N'))
$exitCode = 0
$syntheticLine = $null
$environmentLine = $null

try {
    $javac = @(Get-Command javac -CommandType Application -ErrorAction SilentlyContinue) |
        Select-Object -First 1
    $java = @(Get-Command java -CommandType Application -ErrorAction SilentlyContinue) |
        Select-Object -First 1
    if ($null -eq $javac -or $null -eq $java) {
        throw 'JDK java and javac must be available on PATH.'
    }
    $powershell51 = Join-Path $env:windir 'System32\WindowsPowerShell\v1.0\powershell.exe'
    if (!(Test-Path -LiteralPath $powershell51 -PathType Leaf)) {
        throw 'Windows PowerShell 5.1 was not found.'
    }

    [void][IO.Directory]::CreateDirectory($work)
    $javaOut = Join-Path $work 'java'
    [void][IO.Directory]::CreateDirectory($javaOut)
    $javaSource = Join-Path $PSScriptRoot 'SyntheticNotificationLab.java'
    & $javac.Source --release 21 -encoding UTF-8 -proc:none -d $javaOut $javaSource
    if ($LASTEXITCODE -ne 0) {
        throw 'Synthetic lab compilation failed.'
    }

    # The negative CLI guards must not print a success-like line.
    $guardOutput = @(& $java.Source -ea -cp $javaOut SyntheticNotificationLab 2>$null)
    if ($LASTEXITCODE -ne 2 -or $guardOutput.Count -ne 0) {
        throw 'Synthetic lab accepted a no-argument invocation.'
    }
    $guardOutput = @(& $java.Source -ea -cp $javaOut SyntheticNotificationLab --other 2>$null)
    if ($LASTEXITCODE -ne 2 -or $guardOutput.Count -ne 0) {
        throw 'Synthetic lab accepted an unsupported argument.'
    }

    $labOutput = @(& $java.Source -ea -cp $javaOut SyntheticNotificationLab --synthetic 2>&1)
    if ($LASTEXITCODE -ne 0) {
        $detail = (($labOutput | Out-String).Trim() -replace '\s+', ' ')
        throw "Synthetic lab failed: $detail"
    }
    $labLines = @(($labOutput | Out-String).Trim() -split '\r?\n' |
        Where-Object { $_.Length -ne 0 })
    $successPattern = '^NOTIFY_SYNTHETIC_OK checks=[1-9][0-9]* qq=[1-9][0-9]* ' +
        'weixin=[1-9][0-9]* callbacks=[1-9][0-9]* bodyAccesses=[1-9][0-9]* ' +
        'duplicates=[1-9][0-9]* outOfOrder=[1-9][0-9]* removals=[1-9][0-9]* ' +
        'gaps=[1-9][0-9]* registrationFailures=[1-9][0-9]* ' +
        'contentFailures=[1-9][0-9]* postExitCallbacks=0$'
    if ($labLines.Count -ne 1 -or $labLines[0] -notmatch $successPattern) {
        throw 'Synthetic lab output was missing, duplicated or malformed.'
    }
    $syntheticLine = $labLines[0]

    # Public metadata only. The helper never evaluates Current or calls a listener method.
    $metadataRaw = @(& $powershell51 -NoLogo -NoProfile -NonInteractive -File `
        (Join-Path $PSScriptRoot 'Get-NotificationMetadata.ps1') 2>&1)
    if ($LASTEXITCODE -ne 0) {
        $detail = (($metadataRaw | Out-String).Trim() -replace '\s+', ' ')
        throw "Notification metadata check failed: $detail"
    }
    $metadataText = ($metadataRaw | Out-String).Trim()
    $metadata = $metadataText | ConvertFrom-Json
    $propertyCount = @($metadata.metadata.PSObject.Properties).Count
    if (!$metadata.allPresent -or $propertyCount -ne 7 -or
        @($metadata.metadata.PSObject.Properties | Where-Object { -not $_.Value }).Count -ne 0) {
        throw 'Required notification listener metadata is incomplete.'
    }

    $identitySource = @'
using System;
using System.Runtime.InteropServices;
using System.Text;
namespace QuietCampus.NotificationProbe {
    public static class PackageIdentityState {
        [DllImport("kernel32.dll", CharSet=CharSet.Unicode, SetLastError=false)]
        private static extern int GetCurrentPackageFullName(
            ref int packageFullNameLength, StringBuilder packageFullName);
        public static string GetState() {
            int length = 0;
            int result = GetCurrentPackageFullName(ref length, null);
            if (result == 15700) return "NONE";
            if (result == 122 && length > 0) {
                StringBuilder buffer = new StringBuilder(length);
                int second = GetCurrentPackageFullName(ref length, buffer);
                return second == 0 ? "PRESENT" : "ERROR_0x" + second.ToString("X8");
            }
            if (result == 0) return "PRESENT";
            return "ERROR_0x" + result.ToString("X8");
        }
    }
}
'@
    if (-not ('QuietCampus.NotificationProbe.PackageIdentityState' -as [type])) {
        Add-Type -TypeDefinition $identitySource
    }
    $identity = [QuietCampus.NotificationProbe.PackageIdentityState]::GetState()
    if ($identity -cne 'NONE' -and $identity -cne 'PRESENT') {
        throw 'Package identity query failed.'
    }

    $registrationScript = Join-Path $PSScriptRoot 'Test-NotificationRegistration.ps1'
    $compileRaw = @(& $registrationScript -Mode CompileOnly `
        -OutputDirectory (Join-Path $work 'compile') 2>&1)
    if ($LASTEXITCODE -or ($compileRaw | Out-String) -notmatch
        'REGISTRATION_PROBE_COMPILED listenerCalls=NONE') {
        $detail = (($compileRaw | Out-String).Trim() -replace '\s+', ' ')
        throw "Registration probe compile check failed: $detail"
    }

    $sdkRoot = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
    $sdkVersion = 'NONE'
    if (Test-Path -LiteralPath $sdkRoot -PathType Container) {
        foreach ($sdkDir in @(Get-ChildItem -LiteralPath $sdkRoot -Directory -Filter '10.*' |
            Sort-Object Name -Descending)) {
            if (Test-Path -LiteralPath (Join-Path $sdkDir.FullName 'x64\makeappx.exe') -PathType Leaf) {
                $sdkVersion = $sdkDir.Name
                break
            }
        }
    }

    $manifestState = 'SKIPPED_NO_SDK'
    if ($sdkVersion -ne 'NONE') {
        $packageRaw = @(& $registrationScript -Mode ValidatePackage `
            -OutputDirectory (Join-Path $work 'package') 2>&1)
        $packageLine = ($packageRaw | Out-String).Trim()
        if ($LASTEXITCODE -or $packageLine -notmatch
            '^REGISTRATION_PACKAGE_VALIDATED sdk=10\.[^ ]+ install=false sign=false$') {
            $detail = ($packageLine -replace '\s+', ' ')
            throw "Manifest validation failed: $detail"
        }
        $manifestState = 'VALIDATED_UNSIGNED'
    }

    $environmentLine = "NOTIFY_ENV windows=$($metadata.windows) winps=$($metadata.powershell) " +
        "metadata=PRESENT packageIdentity=$identity sdk=$sdkVersion " +
        "registrationProbe=COMPILED manifest=$manifestState realNotificationApiCalled=false"
}
catch {
    $message = $_.Exception.Message -replace '\s+', ' '
    [Console]::Error.WriteLine("NOTIFY_TEST_FAILED reason=$message")
    $exitCode = 1
}
finally {
    if (Test-Path -LiteralPath $work) {
        $resolvedWork = [IO.Path]::GetFullPath($work)
        $resolvedRoot = [IO.Path]::GetFullPath((Join-Path $repo 'target-round6\E'))
        if ($resolvedWork.StartsWith($resolvedRoot + [IO.Path]::DirectorySeparatorChar,
            [StringComparison]::OrdinalIgnoreCase)) {
            try {
                Remove-Item -LiteralPath $resolvedWork -Recurse -Force -ErrorAction Stop
            } catch {
                [Console]::Error.WriteLine(
                    'NOTIFY_TEST_FAILED reason=TEMP_CLEANUP_FAILED')
                $exitCode = 1
            }
        } else {
            [Console]::Error.WriteLine('NOTIFY_TEST_FAILED reason=UNSAFE_TEMP_PATH')
            $exitCode = 1
        }
    }
}

if ($exitCode -ne 0) {
    exit $exitCode
}
Write-Output $environmentLine
Write-Output $syntheticLine
