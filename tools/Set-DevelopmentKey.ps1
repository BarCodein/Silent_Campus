#requires -Version 7.0
# Local dialog only. No HTTP, shell input, clipboard access or plaintext key file.
[CmdletBinding()]
param([switch]$Status, [switch]$SelfTest)
$ErrorActionPreference = 'Stop'
if (!$IsWindows) { throw 'Windows current-user encryption is required.' }
$directory = Join-Path $env:LOCALAPPDATA 'QuietCampus\Development'
$file = Join-Path $directory 'deepseek.dpapi'
if ($Status) {
    [pscustomobject]@{Configured = [IO.File]::Exists($file)}
    return
}
Add-Type -AssemblyName System.Security.Cryptography.ProtectedData
function Protect-DevelopmentKey([Security.SecureString] $Value) {
    if ($Value.Length -lt 16 -or $Value.Length -gt 512) { throw 'Invalid key length.' }
    $plain = [byte[]]::new($Value.Length)
    $address = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Value)
    try {
        for ($i = 0; $i -lt $plain.Length; $i++) {
            $ch = [Runtime.InteropServices.Marshal]::ReadInt16($address, 2*$i)
            if ($ch -lt 33 -or $ch -gt 126) { throw 'Invalid character.' }
            $plain[$i] = $ch
        }
        $sealed = [Security.Cryptography.ProtectedData]::Protect($plain, $null, 'CurrentUser')
        $check = [Security.Cryptography.ProtectedData]::Unprotect($sealed, $null, 'CurrentUser')
        try {
            if (![Linq.Enumerable]::SequenceEqual[byte]($plain,$check)) { throw 'Verification failed.' }
        } finally { [Array]::Clear($check) }
        return ,$sealed
    } finally {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($address)
        [Array]::Clear($plain)
    }
}
Add-Type -AssemblyName PresentationFramework
if ($SelfTest) {
    $sample = ConvertTo-SecureString -String 'synthetic-sample-data-only' -AsPlainText -Force
    if ((Protect-DevelopmentKey $sample).Length -lt 32) { throw 'DPAPI failed.' }
    $invalid = ConvertTo-SecureString -String 'synthetic bad example' -AsPlainText -Force
    $rejected = $false
    try { $null = Protect-DevelopmentKey $invalid } catch { $rejected = $true }
    if (!$rejected) { throw 'Invalid input accepted.' }
    'DPAPI_SELF_TEST_OK'
    return
}
$window = [Windows.Window]::new()
$window.Title = 'QuietCampus · DeepSeek 配置'
$window.Width = 470
$window.SizeToContent = 'Height'
$window.ResizeMode = 'NoResize'
$window.WindowStartupLocation = 'CenterScreen'
$panel = [Windows.Controls.StackPanel]::new()
$panel.Margin = 24
$window.Content = $panel
$label = [Windows.Controls.TextBlock]::new()
$label.Text = '保存 DeepSeek API Key'
$label.FontSize = 21
$label.FontWeight = 'SemiBold'
[void]$panel.Children.Add($label)
$info = [Windows.Controls.TextBlock]::new()
$info.Margin = '0,12,0,14'
$info.TextWrapping = 'Wrap'
$info.Text = '密钥由 Windows 当前用户加密保存。开发辅助和作业、小测助手共用本机 10 元预算。此窗口不会联网。工作台须逐次确认，个人工作区不使用模型。'
[void]$panel.Children.Add($info)
$box = [Windows.Controls.PasswordBox]::new()
$box.Padding = 8
$box.MaxLength = 513
$box.ToolTip = '请在此输入 API Key'
[void]$panel.Children.Add($box)
$statusLine = [Windows.Controls.TextBlock]::new()
$statusLine.Margin = '0,8,0,14'
$statusLine.Text = if (Test-Path -LiteralPath $file) { '已有配置。保存将替换密钥，累计用量保留。' } else { '请仅在上方输入密钥，按 Esc 可取消。' }
[void]$panel.Children.Add($statusLine)
$row = [Windows.Controls.StackPanel]::new()
$row.Orientation = 'Horizontal'
$row.HorizontalAlignment = 'Right'
[void]$panel.Children.Add($row)
$cancel = [Windows.Controls.Button]::new()
$cancel.Content = '取消'
$cancel.IsCancel = $true
$save = [Windows.Controls.Button]::new()
$save.Content = '加密保存'
$save.IsDefault = $true
foreach ($button in $cancel,$save) {
    $button.Padding = '16,6'
    $button.Margin = '6,0,0,0'
    [void]$row.Children.Add($button)
}
$save.Add_Click({
    $secret = $box.SecurePassword
    try {
        $data = Protect-DevelopmentKey $secret
        [void][IO.Directory]::CreateDirectory($directory)
        $guard = [IO.File]::Open((Join-Path $directory 'reviews.lock'),'OpenOrCreate','ReadWrite','None')
        try {
            $ledger = Join-Path $directory 'reviews-v1.json'
            if (![IO.File]::Exists($ledger)) {
                if ([IO.File]::Exists($file)) { throw 'Existing budget unavailable.' }
                $initial = Join-Path $directory ([Guid]::NewGuid().ToString('N') + '.pending')
                [IO.File]::WriteAllText($initial,'{"version":1,"count":0,"microYuan":0,"uncertain":0}')
                [IO.File]::Move($initial,$ledger,$false)
            }
            $tmp = Join-Path $directory ([Guid]::NewGuid().ToString('N') + '.pending')
            [IO.File]::WriteAllBytes($tmp,$data)
            [IO.File]::Move($tmp,$file,$true)
        } finally { $guard.Dispose() }
        $box.Clear()
        $window.DialogResult = $true
    } catch {
        $statusLine.Text = '未保存。请检查密钥格式、账本或是否有其他请求正在使用。'
    } finally { $secret.Dispose() }
})
$window.Add_ContentRendered({ $window.Activate() | Out-Null; $box.Focus() | Out-Null })
if ($window.ShowDialog()) { 'DEVELOPMENT_KEY_SAVED' } else { 'CANCELLED' }
$box.Clear()
