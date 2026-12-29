# Windows PowerShell 5.1. Only check the calling process's access state.
# No permission requests, subscriptions or queries of actual notifications.
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSEdition -ne 'Desktop') {
    throw 'Run with Windows PowerShell 5.1 (powershell.exe).'
}

try {
    $listener = [Windows.UI.Notifications.Management.UserNotificationListener,Windows.UI.Notifications,ContentType=WindowsRuntime]::Current
    if ($null -eq $listener) { throw 'No listener instance.' }
    $status = $listener.GetAccessStatus()
    [pscustomobject]@{
        windows = [Environment]::OSVersion.Version.ToString()
        powershell = $PSVersionTable.PSVersion.ToString()
        accessStatus = $status.ToString()
        allowed = ($status.ToString() -eq 'Allowed')
    } | ConvertTo-Json
} catch {
    $cause = $_.Exception.GetBaseException()
    [pscustomobject]@{
        accessStatus = 'Unknown'
        exception = $cause.GetType().Name
        hresult = $cause.HResult.ToString('X8')
    } | ConvertTo-Json
    exit 1
}
