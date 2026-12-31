#requires -Version 7.2
[CmdletBinding()]
param()

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
Set-Location -LiteralPath $repo
$sourceDir = Join-Path $PSScriptRoot 'notification'
$outDir = Join-Path $repo 'target-round8/D/notification'
New-Item -ItemType Directory -Path $outDir -Force | Out-Null

$expected = @(Import-Csv -LiteralPath (Join-Path $sourceDir 'expected.tsv') -Delimiter "`t")
$manifests = @(Get-ChildItem -LiteralPath $sourceDir -File |
    Where-Object { $_.Extension -eq '.appxmanifest' -or $_.Extension -eq '.manifest' } |
    Sort-Object Name)
if ($manifests.Count -ne $expected.Count) {
    throw 'Static manifest count does not match expected.tsv'
}
$expectedNames = @($expected | ForEach-Object { $_.manifest } | Sort-Object)
$actualNames = @($manifests | ForEach-Object { $_.Name } | Sort-Object)
if (($expectedNames -join "`n") -cne ($actualNames -join "`n")) {
    throw 'Static manifest names do not match expected.tsv'
}

$nsUap3 = 'http://schemas.microsoft.com/appx/manifest/uap/windows10/3'
$rows = [System.Collections.Generic.List[string]]::new()
$rows.Add('manifest' + "`t" + 'wellFormed' + "`t" + 'identity' + "`t" +
    'listenerCapability' + "`t" + 'wrongNamespaceListener' + "`t" + 'runFullTrust' + "`t" +
    'targetDeviceFamily' + "`t" + 'application' + "`t" + 'allowExternalContent' + "`t" +
    'capable' + "`t" + 'reason' + "`t" + 'expectedCapable' + "`t" + 'expectedReason' + "`t" + 'match')

$matched = 0
$capableCount = 0
$singleNamespace = $nsUap3

foreach ($manifest in $manifests) {
    $expectedRow = $expected | Where-Object { $_.manifest -ceq $manifest.Name } | Select-Object -First 1
    $wellFormed = $true
    $identity = $false
    $listener = $false
    $wrongNamespace = $false
    $fullTrust = $false
    $target = $false
    $application = $false
    $external = $false
    $reason = 'MALFORMED_XML'
    try {
        $document = [System.Xml.XmlDocument]::new()
        $document.XmlResolver = $null
        $document.Load($manifest.FullName)
        $ns = [System.Xml.XmlNamespaceManager]::new($document.NameTable)
        $ns.AddNamespace('p', 'http://schemas.microsoft.com/appx/manifest/foundation/windows10')
        $ns.AddNamespace('uap', 'http://schemas.microsoft.com/appx/manifest/uap/windows10')
        $ns.AddNamespace('uap3', $nsUap3)
        $ns.AddNamespace('uap10', 'http://schemas.microsoft.com/appx/manifest/uap/windows10/10')
        $ns.AddNamespace('rescap', 'http://schemas.microsoft.com/appx/manifest/foundation/windows10/restrictedcapabilities')

        $identityNode = $document.SelectSingleNode('/p:Package/p:Identity', $ns)
        if ($null -ne $identityNode) {
            $name = [string]$identityNode.GetAttribute('Name')
            $publisher = [string]$identityNode.GetAttribute('Publisher')
            $version = [string]$identityNode.GetAttribute('Version')
            $identity = -not [string]::IsNullOrWhiteSpace($name) -and
                -not [string]::IsNullOrWhiteSpace($publisher) -and
                -not [string]::IsNullOrWhiteSpace($version)
        }
        $listenerNodes = @($document.SelectNodes('/p:Package/p:Capabilities/uap3:Capability', $ns) |
            Where-Object { [string]$_.GetAttribute('Name') -ceq 'userNotificationListener' })
        $listener = $listenerNodes.Count -gt 0
        $allListenerName = @($document.SelectNodes(
            '//*[local-name()="Capability" and @Name="userNotificationListener"]'))
        $wrongNamespace = @($allListenerName | Where-Object {
            $_.NamespaceURI -cne $singleNamespace
        }).Count -gt 0
        $fullTrust = @($document.SelectNodes('/p:Package/p:Capabilities/rescap:Capability', $ns) |
            Where-Object { [string]$_.GetAttribute('Name') -ceq 'runFullTrust' }).Count -gt 0
        $target = @($document.SelectNodes('/p:Package/p:Dependencies/p:TargetDeviceFamily', $ns)).Count -gt 0
        $application = @($document.SelectNodes('/p:Package/p:Applications/p:Application', $ns) |
            Where-Object { -not [string]::IsNullOrWhiteSpace([string]$_.GetAttribute('Executable')) }).Count -gt 0
        $externalNode = $document.SelectSingleNode('/p:Package/p:Properties/uap10:AllowExternalContent', $ns)
        if ($null -ne $externalNode) {
            $external = $externalNode.InnerText.Trim() -ieq 'true'
        }
        if (-not $identity) { $reason = 'NO_PACKAGE_IDENTITY' }
        elseif (-not $listener) {
            if ($wrongNamespace) { $reason = 'CAPABILITY_WRONG_NAMESPACE' }
            else { $reason = 'NO_LISTENER_CAPABILITY' }
        }
        elseif (-not $fullTrust) { $reason = 'NO_RUN_FULL_TRUST' }
        elseif (-not $target) { $reason = 'NO_TARGET_DEVICE_FAMILY' }
        elseif (-not $application) { $reason = 'NO_APPLICATION' }
        else { $reason = 'CAPABLE_STATIC_ONLY' }
    }
    catch {
        $wellFormed = $false
    }
    $capable = $reason -ceq 'CAPABLE_STATIC_ONLY'
    if ($capable) { $capableCount++ }
    $expectedCapable = $expectedRow.expectedCapable -ieq 'true'
    $match = ($capable -eq $expectedCapable) -and ($reason -ceq [string]$expectedRow.expectedReason)
    if ($match) { $matched++ }
    $rows.Add(($manifest.Name, $wellFormed, $identity, $listener, $wrongNamespace, $fullTrust,
        $target, $application, $external, $capable, $reason, $expectedRow.expectedCapable,
        $expectedRow.expectedReason, $match) -join "`t")
}

$resultsPath = Join-Path $outDir 'static-manifest-results.tsv'
[System.IO.File]::WriteAllLines($resultsPath, $rows, [System.Text.UTF8Encoding]::new($false))
if ($matched -ne $manifests.Count) {
    throw 'Static manifest result did not match expected.tsv'
}
Write-Output ("NOTIFICATION_STATIC_OK manifests={0} capable={1} denied={2} matched={3} notificationApiCalls=0 sign=false install=false register=false" -f
    $manifests.Count, $capableCount, ($manifests.Count - $capableCount), $matched)
