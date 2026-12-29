# Read only the change kind of new WinRT events. No history or notification object lookup.
[CmdletBinding(DefaultParameterSetName='Check')]
param(
    [Parameter(ParameterSetName='Check')][switch]$CheckOnly,
    [Parameter(ParameterSetName='Listen')][ValidateRange(1,30)][int]$Seconds
)
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSEdition -ne 'Desktop') {
    throw 'Run with Windows PowerShell 5.1 (powershell.exe).'
}
$listen = $PSCmdlet.ParameterSetName -eq 'Listen' -and $PSBoundParameters.ContainsKey('Seconds')
if ($listen -and [Threading.Thread]::CurrentThread.GetApartmentState() -ne 'MTA') {
    throw 'The timed check requires powershell.exe -MTA.'
}
$runtime = [Runtime.InteropServices.RuntimeEnvironment]::GetRuntimeDirectory()
$references = @(
    (Join-Path $runtime 'System.Runtime.dll')
    (Join-Path $runtime 'System.Runtime.InteropServices.WindowsRuntime.dll')
    (Join-Path $runtime 'System.Runtime.WindowsRuntime.dll')
    (Join-Path $env:windir 'System32\WinMetadata\Windows.Foundation.winmd')
    (Join-Path $env:windir 'System32\WinMetadata\Windows.UI.winmd')
)
$source = @'
using System;
using System.Diagnostics;
using System.Threading;
using Windows.UI.Notifications;
using Windows.UI.Notifications.Management;

public static class QuietCampusEventCount {
    public static string Stage = "init";
    public static int CountAdded(int seconds) {
        if (seconds < 1 || seconds > 30) throw new ArgumentOutOfRangeException("seconds");
        Stage = "current";
        var listener = UserNotificationListener.Current;
        Stage = "checkAccess";
        if (listener.GetAccessStatus() != UserNotificationListenerAccessStatus.Allowed)
            throw new UnauthorizedAccessException("Listener is not authorized.");

        int count = 0;
        var limit = TimeSpan.FromSeconds(seconds);
        var timer = Stopwatch.StartNew();
        Windows.Foundation.TypedEventHandler<UserNotificationListener, UserNotificationChangedEventArgs>
            handler = (sender, change) => {
                if (timer.Elapsed < limit && change.ChangeKind == UserNotificationChangedKind.Added)
                    Interlocked.Increment(ref count);
            };
        Stage = "register";
        listener.NotificationChanged += handler;
        try {
            Stage = "listening";
            var remaining = limit - timer.Elapsed;
            if (remaining > TimeSpan.Zero) Thread.Sleep(remaining);
        } finally {
            Stage = "unregister";
            listener.NotificationChanged -= handler;
        }
        Stage = "recheckAccess";
        if (listener.GetAccessStatus() != UserNotificationListenerAccessStatus.Allowed)
            throw new UnauthorizedAccessException("Listener lost access.");
        return Interlocked.CompareExchange(ref count, 0, 0);
    }
}
'@
$compiler = New-Object Microsoft.CSharp.CSharpCodeProvider
$options = New-Object System.CodeDom.Compiler.CompilerParameters
$options.GenerateInMemory = $true
$options.ReferencedAssemblies.AddRange([string[]]($references + 'System.dll'))
try {
    $result = $compiler.CompileAssemblyFromSource($options, $source)
    if ($result.Errors.HasErrors) {
        throw (($result.Errors | ForEach-Object { $_.ToString() }) -join [Environment]::NewLine)
    }
} finally {
    $compiler.Dispose()
}
if (-not $listen) {
    Write-Output 'Compile check passed. No listener started.'
    return
}
$probe = $result.CompiledAssembly.GetType('QuietCampusEventCount', $true)
try {
    $added = $probe::CountAdded($Seconds)
} catch {
    $cause = $_.Exception.GetBaseException()
    [pscustomobject]@{
        stage = $probe::Stage
        hresult = $cause.HResult.ToString('X8')
        exception = $cause.GetType().Name
    } | ConvertTo-Json -Compress
    exit 1
}
[pscustomobject]@{ added = $added; seconds = $Seconds } | ConvertTo-Json -Compress
