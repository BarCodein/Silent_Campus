# Windows PowerShell 5.1 only. Inspect WinRT metadata without acquiring a listener.
# Never evaluate Current or invoke any method on UserNotificationListener.
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSEdition -ne 'Desktop') {
    throw 'Use powershell.exe (Windows PowerShell 5.1) for the .NET Framework WinRT projection.'
}

$api = [Windows.Foundation.Metadata.ApiInformation,Windows.Foundation.FoundationContract,ContentType=WindowsRuntime]
$listenerType = 'Windows.UI.Notifications.Management.UserNotificationListener'
$checks = [ordered]@{
    ContractV3 = $api::IsApiContractPresent('Windows.Foundation.UniversalApiContract', 3)
    ListenerType = $api::IsTypePresent($listenerType)
    Current = $api::IsPropertyPresent($listenerType, 'Current')
    GetAccessStatus = $api::IsMethodPresent($listenerType, 'GetAccessStatus', 0)
    RequestAccessAsync = $api::IsMethodPresent($listenerType, 'RequestAccessAsync', 0)
    GetNotificationsAsync = $api::IsMethodPresent($listenerType, 'GetNotificationsAsync', 1)
    NotificationChanged = $api::IsEventPresent($listenerType, 'NotificationChanged')
}
$missing = @($checks.Keys | Where-Object { -not $checks[$_] })
[pscustomobject]@{
    windows = [Environment]::OSVersion.Version.ToString()
    powershell = $PSVersionTable.PSVersion.ToString()
    metadata = $checks
    allPresent = ($missing.Count -eq 0)
} | ConvertTo-Json -Depth 3
if ($missing.Count -ne 0) { exit 1 }
