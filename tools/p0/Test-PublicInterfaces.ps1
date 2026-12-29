# PowerShell 7. Public read-only checks. No login, cookies, redirects or response logging.
$ErrorActionPreference = 'Stop'
$checks = @(
    @('MOOC course','https://www.icourse163.org/course/ZJU-93001','数据结构','浙江大学'),
    @('MOOC counts','https://www.icourse163.org/open/term/test/statistical','JSON'),
    @('MOOC progress','https://www.icourse163.org/open/account/learned','JSON'),
    @('Yuketang','https://www.yuketang.cn/web','雨课堂网页版','登录'),
    @('QQ SDK','https://raw.githubusercontent.com/tencent-connect/botpy/master/botpy/flags.py','on_group_at_message_create','c2c_message_create'),
    @('Weixin SDK','https://raw.githubusercontent.com/Tencent/openclaw-weixin/main/src/api/api.ts','ilink/bot/getupdates','get_updates_buf')
)
$handler = [System.Net.Http.HttpClientHandler]::new()
$handler.UseCookies = $false
$handler.AllowAutoRedirect = $false
$client = [System.Net.Http.HttpClient]::new($handler)
$client.Timeout = [TimeSpan]::FromSeconds(12)
$client.MaxResponseContentBufferSize = 2097152
$failed = 0
try {
    foreach ($check in $checks) {
        $response = $null
        try {
            $response = $client.GetAsync($check[1]).GetAwaiter().GetResult()
            $status = [int]$response.StatusCode
            $body = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
            if ($check[2] -eq 'JSON') {
                $obj = $body | ConvertFrom-Json -ErrorAction Stop
                $missing = $obj.code -eq 1000 -and $body -match '缺少' -and $body -match '参数'
                $ok = $status -eq 200 -and $missing
                "$($check[0]) http=$status expectedMissingParameters=$ok"
            } else {
                $ok = $status -eq 200 -and $body.Contains($check[2]) -and $body.Contains($check[3])
                "$($check[0]) http=$status expectedMarkers=$ok"
            }
            if (!$ok) { $failed++ }
        } catch {
            $failed++
            "$($check[0]) error=$($_.Exception.GetBaseException().GetType().Name)"
        } finally {
            if ($null -ne $response) { $response.Dispose() }
        }
    }
} finally { $client.Dispose() }
if ($failed) { throw "$failed public checks differed from the baseline" }
