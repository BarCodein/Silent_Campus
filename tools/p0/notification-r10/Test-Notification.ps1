#requires -Version 7.2
param()

if ($args -and $args.Count -ne 0) {
    [Console]::Error.WriteLine('NOTIFY_R10_REFUSED reason=NO_ARGUMENTS_ACCEPTED')
    exit 2
}

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Offline only: this entry point reads local synthetic inputs and writes a new
# run directory. It does not call WinRT, package APIs, the registry, the
# network, notification history, a client, or any external program.

$scriptRoot = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$repo = (Resolve-Path -LiteralPath (Join-Path $scriptRoot '../../..')).Path
$target = Join-Path $repo 'target-round10/D'
$runsRoot = Join-Path $target 'runs'
$runDir = $null
$utf8 = [Text.UTF8Encoding]::new($false)
$strictUtf8 = [Text.UTF8Encoding]::new($false, $true)

function Assert-NotReparsePoint {
    param([string]$Path)
    $item = Get-Item -LiteralPath $Path -Force
    if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw 'LINKED_INPUT_OR_OUTPUT_REFUSED'
    }
}

function Read-Tsv {
    param(
        [string]$Path,
        [string[]]$Columns
    )
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "MISSING_TSV $([IO.Path]::GetFileName($Path))"
    }
    Assert-NotReparsePoint $Path
    $lines = [IO.File]::ReadAllLines($Path, $strictUtf8)
    if ($lines.Count -lt 2) { throw "EMPTY_TSV $([IO.Path]::GetFileName($Path))" }
    $header = $lines[0].Split([char]9)
    if ($header.Count -ne $Columns.Count) {
        throw "TSV_HEADER_COLUMN_COUNT $([IO.Path]::GetFileName($Path))"
    }
    for ($i = 0; $i -lt $Columns.Count; $i++) {
        if ($header[$i] -cne $Columns[$i]) {
            throw "TSV_HEADER_NAME $([IO.Path]::GetFileName($Path))"
        }
    }
    $rows = [Collections.Generic.List[object]]::new()
    for ($lineNumber = 1; $lineNumber -lt $lines.Count; $lineNumber++) {
        $line = $lines[$lineNumber]
        if ([string]::IsNullOrWhiteSpace($line)) {
            throw "TSV_BLANK_ROW $([IO.Path]::GetFileName($Path))"
        }
        $cells = $line.Split([char]9)
        if ($cells.Count -ne $Columns.Count) {
            throw "TSV_ROW_COLUMN_COUNT $([IO.Path]::GetFileName($Path))"
        }
        $values = [ordered]@{}
        for ($i = 0; $i -lt $Columns.Count; $i++) {
            $values[$Columns[$i]] = $cells[$i]
        }
        $rows.Add([pscustomobject]$values)
    }
    return $rows.ToArray()
}

function Format-Bool {
    param([bool]$Value)
    if ($Value) { return 'true' }
    return 'false'
}

function Write-TsvFile {
    param(
        [string]$Path,
        [string]$OutputRoot,
        [string[]]$Columns,
        [object[]]$Rows
    )
    $full = [IO.Path]::GetFullPath($Path)
    $rootFull = [IO.Path]::GetFullPath($OutputRoot)
    if (!$full.StartsWith($rootFull + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'OUTPUT_PATH_ESCAPES_RUN'
    }
    if (Test-Path -LiteralPath $full) { throw 'REFUSING_TO_OVERWRITE_OUTPUT' }
    $lines = [Collections.Generic.List[string]]::new()
    $lines.Add(($Columns -join "`t"))
    foreach ($row in $Rows) {
        $cells = [Collections.Generic.List[string]]::new()
        foreach ($column in $Columns) {
            $value = $row.$column
            if ($null -eq $value) { $value = '' }
            $text = [string]$value
            if ($text -match "[`t`r`n]") { throw 'OUTPUT_CELL_CONTAINS_CONTROL' }
            $cells.Add($text)
        }
        $lines.Add(($cells -join "`t"))
    }
    $text = (($lines.ToArray()) -join "`n") + "`n"
    $bytes = $utf8.GetBytes($text)
    $stream = [IO.File]::Open($full, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try {
        $stream.Write($bytes, 0, $bytes.Length)
    } finally {
        $stream.Dispose()
    }
}

function Write-TextFileNew {
    param(
        [string]$Path,
        [string]$OutputRoot,
        [string]$Text
    )
    $full = [IO.Path]::GetFullPath($Path)
    $rootFull = [IO.Path]::GetFullPath($OutputRoot)
    if (!$full.StartsWith($rootFull + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'OUTPUT_PATH_ESCAPES_RUN'
    }
    if (Test-Path -LiteralPath $full) { throw 'REFUSING_TO_OVERWRITE_OUTPUT' }
    $bytes = $utf8.GetBytes($Text)
    $stream = [IO.File]::Open($full, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try {
        $stream.Write($bytes, 0, $bytes.Length)
    } finally {
        $stream.Dispose()
    }
}

function Get-DirectChildren {
    param(
        [System.Xml.XmlNode]$Node,
        [string]$LocalName
    )
    if ($null -eq $Node) { return }
    foreach ($child in $Node.ChildNodes) {
        if ($child.NodeType -eq [System.Xml.XmlNodeType]::Element -and $child.LocalName -eq $LocalName) {
            $child
        }
    }
}

function Measure-SyntheticManifest {
    param([string]$Path)
    $wellFormed = $true
    $doc = $null
    try {
        $settings = [System.Xml.XmlReaderSettings]::new()
        $settings.DtdProcessing = [System.Xml.DtdProcessing]::Prohibit
        $settings.XmlResolver = $null
        $reader = [System.Xml.XmlReader]::Create($Path, $settings)
        try {
            $doc = [System.Xml.XmlDocument]::new()
            $doc.XmlResolver = $null
            $doc.Load($reader)
        } finally {
            if ($null -ne $reader) { $reader.Dispose() }
        }
    } catch {
        $wellFormed = $false
        $doc = $null
    }

    $pkgNs = 'http://schemas.microsoft.com/appx/manifest/foundation/windows10'
    $uap3Ns = 'http://schemas.microsoft.com/appx/manifest/uap/windows10/3'
    $uap10Ns = 'http://schemas.microsoft.com/appx/manifest/uap/windows10/10'
    $rescapNs = 'http://schemas.microsoft.com/appx/manifest/foundation/windows10/restrictedcapabilities'

    $identityOk = $false
    $listenerCapability = $false
    $wrongNamespaceListener = $false
    $runFullTrust = $false
    $targetFamily = $false
    $application = $false
    $allowExternalContent = $false

    $package = $null
    if ($wellFormed -and $null -ne $doc -and $null -ne $doc.DocumentElement) {
        if ($doc.DocumentElement.LocalName -eq 'Package' -and $doc.DocumentElement.NamespaceURI -eq $pkgNs) {
            $package = $doc.DocumentElement
        }
    }

    if ($null -ne $package) {
        $identities = @(Get-DirectChildren $package 'Identity')
        if ($identities.Count -eq 1) {
            $identity = $identities[0]
            if ($identity.NamespaceURI -eq $pkgNs) {
                $name = $identity.GetAttribute('Name')
                $publisher = $identity.GetAttribute('Publisher')
                $version = $identity.GetAttribute('Version')
                $identityOk = !([string]::IsNullOrWhiteSpace($name) -or
                    [string]::IsNullOrWhiteSpace($publisher) -or
                    [string]::IsNullOrWhiteSpace($version))
            }
        }

        foreach ($capabilities in @(Get-DirectChildren $package 'Capabilities')) {
            foreach ($capability in $capabilities.ChildNodes) {
                if ($capability.NodeType -ne [System.Xml.XmlNodeType]::Element -or
                    $capability.LocalName -ne 'Capability') { continue }
                $capabilityName = $capability.GetAttribute('Name')
                if ($capabilityName -ceq 'userNotificationListener') {
                    if ($capability.NamespaceURI -eq $uap3Ns) {
                        $listenerCapability = $true
                    } else {
                        $wrongNamespaceListener = $true
                    }
                }
                if ($capabilityName -ceq 'runFullTrust' -and $capability.NamespaceURI -eq $rescapNs) {
                    $runFullTrust = $true
                }
            }
        }

        foreach ($dependencies in @(Get-DirectChildren $package 'Dependencies')) {
            foreach ($deviceFamily in @(Get-DirectChildren $dependencies 'TargetDeviceFamily')) {
                if (![string]::IsNullOrWhiteSpace($deviceFamily.GetAttribute('Name'))) {
                    $targetFamily = $true
                }
            }
        }

        foreach ($applications in @(Get-DirectChildren $package 'Applications')) {
            foreach ($app in @(Get-DirectChildren $applications 'Application')) {
                if (![string]::IsNullOrWhiteSpace($app.GetAttribute('Executable'))) {
                    $application = $true
                }
            }
        }

        foreach ($properties in @(Get-DirectChildren $package 'Properties')) {
            foreach ($property in $properties.ChildNodes) {
                if ($property.NodeType -eq [System.Xml.XmlNodeType]::Element -and
                    $property.LocalName -eq 'AllowExternalContent' -and
                    $property.NamespaceURI -eq $uap10Ns -and
                    $property.InnerText.Trim() -ieq 'true') {
                    $allowExternalContent = $true
                }
            }
        }
    }

    if (!$wellFormed) {
        $reason = 'MALFORMED_MANIFEST'
    } elseif ($null -eq $package -or !$identityOk) {
        $reason = 'NO_PACKAGE_IDENTITY'
    } elseif (!$listenerCapability) {
        if ($wrongNamespaceListener) {
            $reason = 'CAPABILITY_WRONG_NAMESPACE'
        } else {
            $reason = 'NO_LISTENER_CAPABILITY'
        }
    } elseif (!$runFullTrust) {
        $reason = 'NO_RUN_FULL_TRUST'
    } elseif (!$targetFamily) {
        $reason = 'NO_TARGET_DEVICE_FAMILY'
    } elseif (!$application) {
        $reason = 'NO_APPLICATION'
    } elseif (!$allowExternalContent) {
        $reason = 'NO_EXTERNAL_LOCATION_CONTENT'
    } else {
        $reason = 'CAPABLE_SPARSE_STATIC_ONLY'
    }

    return [pscustomobject]@{
        wellFormed = $wellFormed
        identity = $identityOk
        listenerCapability = $listenerCapability
        wrongNamespaceListener = $wrongNamespaceListener
        runFullTrust = $runFullTrust
        targetFamily = $targetFamily
        application = $application
        allowExternalContent = $allowExternalContent
        capable = ($reason -ceq 'CAPABLE_SPARSE_STATIC_ONLY')
        reason = $reason
    }
}

function Invoke-SyntheticCase {
    param(
        [object]$State,
        [object]$Manifest
    )
    $stage = ''
    $outcome = ''
    $canContinue = $false
    $stopReason = '-'
    $itemReason = '-'
    $delivered = 0
    $accepted = 0
    $late = 0
    $content = 0
    $visible = 0
    $newMessages = 0
    $gaps = 0

    if ($State.callbackDelivered -ceq 'true') { $delivered = 1 }

    if ($Manifest.capable -cne 'true') {
        $stage = 'MANIFEST'
        $outcome = 'STATIC_REJECT'
        $stopReason = $Manifest.reason
        $delivered = 0
    } elseif ($State.accessInitial -ceq 'Denied') {
        $stage = 'ACCESS'
        $outcome = 'ACCESS_DENIED'
        $stopReason = 'USER_DENIED'
        $delivered = 0
    } elseif ($State.accessInitial -ceq 'Unspecified') {
        $stage = 'ACCESS'
        $outcome = 'ACCESS_UNSPECIFIED'
        $stopReason = 'USER_GRANT_REQUIRED'
        $delivered = 0
    } elseif ($State.accessInitial -ceq 'Revoked') {
        $stage = 'ACCESS'
        $outcome = 'ACCESS_REVOKED'
        $stopReason = 'ACCESS_REVOKED_OR_SILENT_FAILURE'
        $delivered = 0
        $gaps = 1
    } elseif ($State.registration -ceq 'FAIL_0x80070490') {
        $stage = 'REGISTRATION'
        $outcome = 'REGISTRATION_FAILED'
        $stopReason = 'REGISTRATION_FAILED_0x80070490'
        $delivered = 0
    } elseif ($State.registration -cne 'SUCCESS') {
        $stage = 'REGISTRATION'
        $outcome = 'REGISTRATION_NOT_ATTEMPTED'
        $stopReason = 'REGISTRATION_NOT_ATTEMPTED'
        $delivered = 0
    } elseif ($State.accessAfter -cne 'Allowed') {
        $stage = 'STOP'
        $outcome = 'ACCESS_REVOKED'
        $stopReason = 'ACCESS_REVOKED_OR_SILENT_FAILURE'
        if ($delivered -eq 1) {
            $late = 1
        }
        $accepted = 0
        $gaps = 1
    } elseif ($State.stopBeforeCallback -ceq 'true') {
        $stage = 'STOP'
        $outcome = 'LISTENER_STOPPED'
        $stopReason = 'LISTENER_STOPPED'
        if ($delivered -eq 1) {
            $late = 1
            $gaps = 1
        }
        $accepted = 0
    } elseif ($delivered -eq 0) {
        $stage = 'LISTENER'
        $outcome = 'NO_CALLBACK_OBSERVED'
        $itemReason = 'NO_CALLBACK'
        $canContinue = $true
    } elseif ($State.source -ceq 'OTHER') {
        $stage = 'SOURCE'
        $outcome = 'OTHER_APP_IGNORED'
        $itemReason = 'SOURCE_OTHER'
        $canContinue = $true
        $accepted = 1
    } elseif ($State.source -ceq 'UNKNOWN') {
        $stage = 'SOURCE'
        $outcome = 'SOURCE_IGNORED'
        $itemReason = 'SOURCE_UNKNOWN'
        $canContinue = $true
        $accepted = 1
        $gaps = 1
    } elseif ($State.source -ceq 'QQ' -or $State.source -ceq 'WEIXIN') {
        $stage = 'VISIBILITY'
        $canContinue = $true
        $accepted = 1
        if ($State.visibility -ceq 'HIDDEN') {
            $outcome = 'HIDDEN_GAP'
            $itemReason = 'HIDDEN_NOTIFICATION'
            $gaps = 1
        } elseif ($State.visibility -ceq 'FOLDED') {
            $outcome = 'FOLDED_GAP'
            $itemReason = 'FOLDED_SUMMARY'
            $gaps = 1
        } elseif ($State.visibility -ceq 'VISIBLE') {
            $outcome = 'VISIBLE_METADATA_ONLY'
            $itemReason = 'NO_CONVERSATION_OR_MESSAGE_ID'
            $content = 1
            $visible = 1
        } else {
            throw "INVALID_VISIBILITY $($State.case)"
        }
    } else {
        throw "INVALID_SOURCE $($State.case)"
    }

    return [pscustomobject]@{
        stage = $stage
        outcome = $outcome
        canContinue = (Format-Bool $canContinue)
        stopReason = $stopReason
        itemReason = $itemReason
        callbacksDelivered = $delivered
        callbacksAccepted = $accepted
        lateCallbacksIgnored = $late
        contentAccesses = $content
        visibleNotifications = $visible
        newMessages = $newMessages
        gaps = $gaps
    }
}

function Get-ColumnSum {
    param(
        [object[]]$Rows,
        [string]$Column
    )
    $sum = 0
    foreach ($row in $Rows) { $sum += [int]$row.$Column }
    return $sum
}

try {
    $manifestDir = Join-Path $scriptRoot 'manifests'
    $stateDir = Join-Path $scriptRoot 'states'

    $manifestColumns = @('manifest', 'expectedCapable', 'expectedReason')
    $stateColumns = @('case', 'manifest', 'accessInitial', 'accessAfter', 'registration',
        'stopBeforeCallback', 'callbackDelivered', 'source', 'visibility')
    $expectedColumns = @('case', 'stage', 'outcome', 'canContinue', 'stopReason', 'itemReason',
        'callbacksDelivered', 'callbacksAccepted', 'lateCallbacksIgnored', 'contentAccesses',
        'visibleNotifications', 'newMessages', 'gaps')
    $platformColumns = @('platform', 'source', 'preconditions', 'permissionScope',
        'hostRegistrationHistory', 'platformRegistration', 'platformCallback',
        'backgroundReceive', 'visibilityCoverage', 'realAccess', 'unconfirmable', 'missingEvidence')
    $evidenceColumns = @('claim', 'stage', 'status', 'evidence', 'offline_action', 'isolated_test_needed')

    $expectedManifestRows = @(Read-Tsv (Join-Path $manifestDir 'expected.tsv') $manifestColumns)
    $stateRows = @(Read-Tsv (Join-Path $stateDir 'synthetic-states.tsv') $stateColumns)
    $expectedStateRows = @(Read-Tsv (Join-Path $stateDir 'expected.tsv') $expectedColumns)
    $platformRows = @(Read-Tsv (Join-Path $scriptRoot 'platforms.tsv') $platformColumns)
    $evidenceRows = @(Read-Tsv (Join-Path $scriptRoot 'evidence-boundaries.tsv') $evidenceColumns)

    if ($expectedManifestRows.Count -ne 9) { throw 'EXPECTED_MANIFEST_COUNT' }
    if ($stateRows.Count -ne 20 -or $expectedStateRows.Count -ne 20) { throw 'EXPECTED_CASE_COUNT' }
    if ($platformRows.Count -ne 2) { throw 'EXPECTED_PLATFORM_COUNT' }

    $actualManifestNames = @(Get-ChildItem -LiteralPath $manifestDir -File -Force |
        Where-Object { $_.Extension -in '.appxmanifest', '.manifest' } |
        ForEach-Object Name | Sort-Object)
    $expectedManifestNames = @($expectedManifestRows | ForEach-Object manifest | Sort-Object)
    if ($actualManifestNames.Count -ne $expectedManifestNames.Count) {
        throw 'MANIFEST_SET_MISMATCH'
    }
    for ($i = 0; $i -lt $actualManifestNames.Count; $i++) {
        if ($actualManifestNames[$i] -cne $expectedManifestNames[$i]) {
            throw 'MANIFEST_SET_MISMATCH'
        }
    }

    $manifestRows = [Collections.Generic.List[object]]::new()
    foreach ($expected in $expectedManifestRows) {
        if ($expected.manifest -cnotmatch '^[A-Za-z0-9][A-Za-z0-9.-]{0,80}\.(appxmanifest|manifest)$') {
            throw 'INVALID_MANIFEST_NAME'
        }
        if ($expected.expectedCapable -cnotin @('true', 'false')) {
            throw 'INVALID_EXPECTED_CAPABLE'
        }
        $manifestPath = Join-Path $manifestDir $expected.manifest
        if (!(Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
            throw "MISSING_MANIFEST $($expected.manifest)"
        }
        Assert-NotReparsePoint $manifestPath
        $measured = Measure-SyntheticManifest $manifestPath
        $capableText = Format-Bool $measured.capable
        $match = ($capableText -ceq $expected.expectedCapable -and
            $measured.reason -ceq $expected.expectedReason)
        $manifestRows.Add([pscustomobject][ordered]@{
            manifest = $expected.manifest
            wellFormed = (Format-Bool $measured.wellFormed)
            identity = (Format-Bool $measured.identity)
            listenerCapability = (Format-Bool $measured.listenerCapability)
            wrongNamespaceListener = (Format-Bool $measured.wrongNamespaceListener)
            runFullTrust = (Format-Bool $measured.runFullTrust)
            targetFamily = (Format-Bool $measured.targetFamily)
            application = (Format-Bool $measured.application)
            allowExternalContent = (Format-Bool $measured.allowExternalContent)
            capable = $capableText
            reason = $measured.reason
            expectedCapable = $expected.expectedCapable
            expectedReason = $expected.expectedReason
            match = (Format-Bool $match)
        })
    }
    $manifestByName = @{}
    foreach ($row in $manifestRows) { $manifestByName[$row.manifest] = $row }

    $stateNames = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($state in $stateRows) {
        if ($state.case -cnotmatch '^[a-z0-9][a-z0-9-]{0,80}$') { throw 'INVALID_CASE_NAME' }
        if (!$stateNames.Add($state.case)) { throw 'DUPLICATE_CASE' }
        if ($state.accessInitial -cnotin @('Allowed', 'Denied', 'Unspecified', 'Revoked')) {
            throw "INVALID_ACCESS_INITIAL $($state.case)"
        }
        if ($state.accessAfter -cnotin @('Allowed', 'Denied', 'Unspecified', 'Revoked')) {
            throw "INVALID_ACCESS_AFTER $($state.case)"
        }
        if ($state.registration -cnotin @('NOT_ATTEMPTED', 'SUCCESS', 'FAIL_0x80070490')) {
            throw "INVALID_REGISTRATION $($state.case)"
        }
        if ($state.stopBeforeCallback -cnotin @('true', 'false') -or
            $state.callbackDelivered -cnotin @('true', 'false')) {
            throw "INVALID_BOOLEAN $($state.case)"
        }
        if ($state.source -cnotin @('QQ', 'WEIXIN', 'OTHER', 'UNKNOWN', 'NONE')) {
            throw "INVALID_SOURCE_STATE $($state.case)"
        }
        if ($state.visibility -cnotin @('VISIBLE', 'HIDDEN', 'FOLDED', 'NONE')) {
            throw "INVALID_VISIBILITY_STATE $($state.case)"
        }
        if (!$manifestByName.ContainsKey($state.manifest)) {
            throw "UNKNOWN_MANIFEST $($state.case)"
        }
        if ($state.callbackDelivered -ceq 'true') {
            if ($manifestByName[$state.manifest].capable -cne 'true' -or
                $state.accessInitial -cne 'Allowed' -or
                $state.registration -cne 'SUCCESS' -or
                $state.source -ceq 'NONE' -or $state.visibility -ceq 'NONE') {
                throw "INCONSISTENT_CALLBACK_STATE $($state.case)"
            }
        }
        if ($state.registration -ceq 'SUCCESS' -or $state.registration -ceq 'FAIL_0x80070490') {
            if ($manifestByName[$state.manifest].capable -cne 'true' -or
                $state.accessInitial -cne 'Allowed') {
                throw "INCONSISTENT_REGISTRATION_STATE $($state.case)"
            }
        }
    }

    $expectedStateNames = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $expectedByName = @{}
    foreach ($expected in $expectedStateRows) {
        if (!$expectedStateNames.Add($expected.case)) { throw 'DUPLICATE_EXPECTED_CASE' }
        $expectedByName[$expected.case] = $expected
    }
    if ($expectedStateNames.Count -ne $stateNames.Count) { throw 'CASE_SET_MISMATCH' }
    foreach ($name in $stateNames) {
        if (!$expectedStateNames.Contains($name)) { throw 'CASE_SET_MISMATCH' }
    }

    $platformNames = @($platformRows | ForEach-Object platform)
    if (($platformNames -join ',') -cne 'QQ,WEIXIN') { throw 'PLATFORM_ORDER_OR_SET' }
    foreach ($platform in $platformRows) {
        if ($platform.permissionScope -cne 'ALL_APPLICATIONS_SYSTEM_WIDE') {
            throw "PLATFORM_SCOPE $($platform.platform)"
        }
        if ($platform.hostRegistrationHistory -cne 'UNPACKAGED_HOST_FAILED_0x80070490') {
            throw "PLATFORM_HISTORY $($platform.platform)"
        }
        foreach ($field in 'platformRegistration', 'platformCallback', 'visibilityCoverage', 'realAccess') {
            if ($platform.$field -cne 'NOT_TESTED') { throw "PLATFORM_OVERCLAIM $($platform.platform)" }
        }
        if ($platform.backgroundReceive -cne 'UNKNOWN_NOT_TESTED') {
            throw "PLATFORM_BACKGROUND_OVERCLAIM $($platform.platform)"
        }
        foreach ($field in 'source', 'preconditions', 'unconfirmable', 'missingEvidence') {
            if ([string]::IsNullOrWhiteSpace($platform.$field)) {
                throw "PLATFORM_MISSING_FIELD $($platform.platform)"
            }
        }
    }

    $allowedEvidenceStatuses = @('PROVEN_LOCAL_HISTORY', 'EXISTING_DOCUMENTED',
        'HIGH_CONFIDENCE_HYPOTHESIS', 'OFFLINE_STATIC_RULE', 'SYNTHETIC_FAIL_CLOSED',
        'NEEDS_ISOLATED_TEST', 'NOT_TESTED')
    $evidenceByName = @{}
    foreach ($evidence in $evidenceRows) {
        if ([string]::IsNullOrWhiteSpace($evidence.claim) -or $evidenceByName.ContainsKey($evidence.claim)) {
            throw 'EVIDENCE_CLAIM_INVALID'
        }
        if ($evidence.status -cnotin $allowedEvidenceStatuses) { throw 'EVIDENCE_STATUS_INVALID' }
        if ($evidence.isolated_test_needed -cnotin @('true', 'false')) {
            throw 'EVIDENCE_ISOLATED_FLAG_INVALID'
        }
        if ([string]::IsNullOrWhiteSpace($evidence.stage) -or
            [string]::IsNullOrWhiteSpace($evidence.evidence) -or
            [string]::IsNullOrWhiteSpace($evidence.offline_action)) {
            throw 'EVIDENCE_FIELD_MISSING'
        }
        $evidenceByName[$evidence.claim] = $evidence
    }
    if ($evidenceByName['history.registration_throw_0x80070490'].status -cne 'PROVEN_LOCAL_HISTORY' -or
        $evidenceByName['hypothesis.missing_identity_or_capability_cause'].status -cne 'HIGH_CONFIDENCE_HYPOTHESIS' -or
        $evidenceByName['real.registration_success'].status -cne 'NEEDS_ISOLATED_TEST' -or
        $evidenceByName['real.qq_delivery'].status -cne 'NOT_TESTED' -or
        $evidenceByName['real.weixin_delivery'].status -cne 'NOT_TESTED') {
        throw 'EVIDENCE_BOUNDARY_MISMATCH'
    }

    if (Test-Path -LiteralPath $target) {
        $targetItem = Get-Item -LiteralPath $target -Force
        if (!$targetItem.PSIsContainer) { throw 'OUTPUT_TARGET_NOT_DIRECTORY' }
        if ($targetItem.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'LINKED_OUTPUT_REFUSED'
        }
    } else {
        [void](New-Item -ItemType Directory -Path $target -ErrorAction Stop)
    }
    if (Test-Path -LiteralPath $runsRoot) {
        $runsItem = Get-Item -LiteralPath $runsRoot -Force
        if (!$runsItem.PSIsContainer) { throw 'RUNS_ROOT_NOT_DIRECTORY' }
        if ($runsItem.Attributes -band [IO.FileAttributes]::ReparsePoint) {
            throw 'LINKED_OUTPUT_REFUSED'
        }
    } else {
        [void](New-Item -ItemType Directory -Path $runsRoot -ErrorAction Stop)
    }

    $maxRun = 0
    foreach ($existing in @(Get-ChildItem -LiteralPath $runsRoot -Directory -Force)) {
        if ($existing.Name -match '^run-([0-9]{3})$') {
            $number = [int]$Matches[1]
            if ($number -gt $maxRun) { $maxRun = $number }
        }
    }
    $runIndex = $maxRun + 1
    $attempts = 0
    while ($attempts -lt 1000) {
        $candidate = Join-Path $runsRoot ('run-{0:D3}' -f $runIndex)
        if (Test-Path -LiteralPath $candidate) {
            $runIndex++
            $attempts++
            continue
        }
        try {
            [void](New-Item -ItemType Directory -Path $candidate -ErrorAction Stop)
            $runDir = $candidate
            break
        } catch {
            if (Test-Path -LiteralPath $candidate) {
                $runIndex++
                $attempts++
                continue
            }
            throw
        }
    }
    if ($null -eq $runDir) { throw 'NO_FREE_RUN_DIRECTORY' }
    $runName = [IO.Path]::GetFileName($runDir)

    $offlineRows = [Collections.Generic.List[object]]::new()
    foreach ($state in $stateRows) {
        $computed = Invoke-SyntheticCase -State $state -Manifest $manifestByName[$state.manifest]
        $expected = $expectedByName[$state.case]
        $match = $true
        foreach ($column in $expectedColumns) {
            if ($column -ceq 'case') { continue }
            if (([string]$computed.$column) -cne ([string]$expected.$column)) { $match = $false }
        }
        $output = [ordered]@{ case = $state.case }
        foreach ($column in $expectedColumns) {
            if ($column -ceq 'case') { continue }
            $output[$column] = $computed.$column
        }
        $output['match'] = (Format-Bool $match)
        $offlineRows.Add([pscustomobject]$output)
    }

    $manifestOutputColumns = @('manifest', 'wellFormed', 'identity', 'listenerCapability',
        'wrongNamespaceListener', 'runFullTrust', 'targetFamily', 'application',
        'allowExternalContent', 'capable', 'reason', 'expectedCapable', 'expectedReason', 'match')
    $offlineOutputColumns = @($expectedColumns) + @('match')

    Write-TsvFile -Path (Join-Path $runDir 'manifest-results.tsv') -OutputRoot $runDir `
        -Columns $manifestOutputColumns -Rows $manifestRows.ToArray()
    Write-TsvFile -Path (Join-Path $runDir 'offline-results.tsv') -OutputRoot $runDir `
        -Columns $offlineOutputColumns -Rows $offlineRows.ToArray()
    Write-TsvFile -Path (Join-Path $runDir 'capability-gaps.tsv') -OutputRoot $runDir `
        -Columns $platformColumns -Rows $platformRows
    Write-TsvFile -Path (Join-Path $runDir 'evidence-boundaries.tsv') -OutputRoot $runDir `
        -Columns $evidenceColumns -Rows $evidenceRows

    $manifestFailures = @($manifestRows | Where-Object { $_.match -cne 'true' }).Count
    $caseFailures = @($offlineRows | Where-Object { $_.match -cne 'true' }).Count
    if ($manifestFailures -ne 0) { throw "MANIFEST_EXPECTATION_MISMATCH count=$manifestFailures" }
    if ($caseFailures -ne 0) { throw "SYNTHETIC_CASE_EXPECTATION_MISMATCH count=$caseFailures" }

    $manifests = $manifestRows.Count
    $capableManifests = @($manifestRows | Where-Object { $_.capable -ceq 'true' }).Count
    $cases = $stateRows.Count
    $casesPassed = @($offlineRows | Where-Object { $_.match -ceq 'true' }).Count
    $continueCases = @($offlineRows | Where-Object { $_.canContinue -ceq 'true' }).Count
    $stopCases = @($offlineRows | Where-Object { $_.canContinue -ceq 'false' }).Count
    $contentAccesses = Get-ColumnSum $offlineRows.ToArray() 'contentAccesses'
    $visibleNotifications = Get-ColumnSum $offlineRows.ToArray() 'visibleNotifications'
    $callbacksDelivered = Get-ColumnSum $offlineRows.ToArray() 'callbacksDelivered'
    $callbacksAccepted = Get-ColumnSum $offlineRows.ToArray() 'callbacksAccepted'
    $lateCallbacksIgnored = Get-ColumnSum $offlineRows.ToArray() 'lateCallbacksIgnored'
    $newMessages = Get-ColumnSum $offlineRows.ToArray() 'newMessages'
    $gaps = Get-ColumnSum $offlineRows.ToArray() 'gaps'

    if ($capableManifests -ne 1 -or $cases -ne 20 -or $casesPassed -ne 20 -or
        $continueCases -ne 6 -or $stopCases -ne 14 -or $contentAccesses -ne 2 -or
        $visibleNotifications -ne 2 -or $callbacksDelivered -ne 8 -or $callbacksAccepted -ne 6 -or
        $lateCallbacksIgnored -ne 2 -or $newMessages -ne 0 -or $gaps -ne 6) {
        throw 'DERIVED_TOTAL_MISMATCH'
    }

    $summary = "NOTIFY_R10_OK manifests=$manifests capableManifests=$capableManifests cases=$cases " +
        "casesPassed=$casesPassed continueCases=$continueCases stopCases=$stopCases " +
        "contentAccesses=$contentAccesses visibleNotifications=$visibleNotifications " +
        "callbacksDelivered=$callbacksDelivered callbacksAccepted=$callbacksAccepted " +
        "lateCallbacksIgnored=$lateCallbacksIgnored newMessages=$newMessages gaps=$gaps " +
        "platforms=$($platformRows.Count) evidenceClaims=$($evidenceRows.Count) " +
        "realNotificationApiCalled=false realAccess=NOT_TESTED run=runs/$runName"
    $summaryPath = Join-Path $runDir 'summary.txt'
    Write-TextFileNew -Path $summaryPath -OutputRoot $runDir -Text ($summary + "`n")

    Write-Output $summary
    exit 0
} catch {
    $message = $_.Exception.Message -replace '\s+', ' '
    [Console]::Error.WriteLine("NOTIFY_R10_FAILED reason=$message")
    exit 1
}
