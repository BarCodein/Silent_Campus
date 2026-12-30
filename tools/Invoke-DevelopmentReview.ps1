#requires -Version 7.0
# Intentionally no free-form prompt, input path, external URL or executable model responses.
[CmdletBinding()]
param([ValidateSet('Status','SelfTest','Rules','Recovery','Interface','Quiz','Paper','Teaching','Signals','FormReplay','FormDigest')][string] $Topic = 'Status')
$ErrorActionPreference = 'Stop'
$VerbosePreference = 'SilentlyContinue'
$DebugPreference = 'SilentlyContinue'
$root = Join-Path $env:LOCALAPPDATA 'QuietCampus\Development'
$file = Join-Path $root 'deepseek.dpapi'
# Integer micro-yuan. Peak uncached input 2 / million, output 8 / million.
$limit = 10000000L
$maxOutput = 1024
$reserve = 8192L*2 + $maxOutput*8
function Get-ReviewCost([long] $PromptTokens, [long] $CompletionTokens) {
    if ($PromptTokens -le 0 -or $CompletionTokens -lt 0) { throw 'Invalid usage.' }
    return 2L*$PromptTokens + 8L*$CompletionTokens
}
function Test-ReviewCapacity([long] $Spent) {
    return $Spent -ge 0 -and $Spent -le ($limit - $reserve)
}
if ($Topic -eq 'SelfTest') {
    if ((Get-ReviewCost 8192 1024) -ne $reserve -or (Get-ReviewCost 125 450) -ne 3850) { throw 'Pricing failed.' }
    if (!(Test-ReviewCapacity ($limit - $reserve)) -or (Test-ReviewCapacity ($limit - $reserve + 1)) -or
        (Test-ReviewCapacity -5)) { throw 'Budget check failed.' }
    'BUDGET_SELF_TEST_OK'
    return
}
# Fixed anonymous test paper. No browser or model-generated text can become a prompt.
$sampleSheet = @'
requestId: 7e51226b-1134-435b-ab27-7f66b42b813d

# 小测

## [Q1] 单选

    哪个图形有四条边？

    A. 圆
    B. 方

## [Q2] 多选

    哪些是偶数？

    A. 4
    B. 7
    C. 8

## [Q3] 判断

    圆有四条边。

    A. 正确
    B. 错误

## [Q4] 填空

    2 + 3 = ____

## [Q5] 简答

    解释你的思路。
'@
$sampleSheet = ($sampleSheet -replace '\r\n',"`n") + "`n"
if ($Topic -eq 'FormDigest') {
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData([Text.Encoding]::UTF8.GetBytes($sampleSheet))).ToLowerInvariant()
    return
}
if (![IO.File]::Exists($file)) {
    if ($Topic -eq 'Status') { 'NOT_CONFIGURED'; return }
    throw 'Developer key missing.'
}
$ledger = Join-Path $root 'reviews-v1.json'
function Save-ReviewLedger($Record) {
    $tmp = Join-Path $root ([Guid]::NewGuid().ToString('N') + '.pending')
    [IO.File]::WriteAllText($tmp, ($Record | ConvertTo-Json -Compress))
    [IO.File]::Move($tmp,$ledger,$true)
}
$guard = [IO.File]::Open((Join-Path $root 'reviews.lock'),'OpenOrCreate','ReadWrite','None')
try {
    if (![IO.File]::Exists($ledger)) { throw 'Missing existing budget. Restore the ledger before use.' }
    $state = [IO.File]::ReadAllText($ledger) | ConvertFrom-Json -AsHashtable
    if ($state.Keys.Count -ne 4 -or $state.version -ne 1 -or $state.microYuan -isnot [long] -or
        $state['count'] -isnot [long] -or $state.uncertain -isnot [long] -or
        $state.microYuan -lt 0 -or $state.microYuan -gt $limit -or $state['count'] -lt $state.uncertain -or
        $state.uncertain -lt 0) { throw 'Invalid local budget data.' }
    if ($Topic -eq 'Status') {
        [pscustomobject]@{Requests=$state.count; UpperBoundCNY=$state.microYuan/1e6;
            LimitCNY=$limit/1e6; Unconfirmed=$state.uncertain; Available=(Test-ReviewCapacity $state.microYuan)}
        return
    }
    if (!(Test-ReviewCapacity $state.microYuan)) { throw 'Approval required before next budget block.' }
    $problem = switch ($Topic) {
        'FormReplay' { $sampleSheet }
        'Rules' { '虚构高校消息按本地规则分类，紧急弹窗或普通简报。给出6个最容易误判的简短中文例句和预期行为，覆盖否定、转述、截止更正、私聊、签到回执。' }
        'Recovery' { '一个离线校园收件箱按页入库，然后提取多来源任务，再做提醒和稍后处理。给5个有实际价值的断电或重放测试和应验证的不变量。' }
        'Interface' { '设计大学课程任务采集插件的验收。只有只读权限，身份、课程和页面结构均可能变化。写5个离线可复现的反例及期望处理。' }
        'Quiz' { '给本地小测解析器设计六道有歧义的虚构题，涉及中文全角符号、四则、负号乘幂、选项重排、多选或手工简答。列出应给出的精确值或应拒绝猜测的理由。无真实题目。' }
        'Paper' { '设计中文课程练习导出 PNG 的离线验收。正文中有行内美元符号限定的 LaTeX 子集，支持分式、根式、希腊字母和上下标。给六个能发现语义错排、字符缺失、分页裁切的简短虚构例子及检查方法。' }
        'Teaching' { '虚构学校的教学网站仅能读取已授权课程的任务列表。页面有多个学期、动态滚动、登录遮罩、相同标题、作业和课堂提示。给五个最可能漏任务或错判完成状态的合成场景和期望结果。不要建议点击。' }
        'Signals' { '虚构的本地消息助手用短期只读订阅唤醒单会话的分页同步。到达单次样本上限会停止，关闭时只清理自己创建的订阅。给五个合成的竞态、分页和状态误报反例及可测试的不变量。' }
    }
    $instruction = '你是软件测试顾问。只使用虚构例子。仅输出纯文本测试建议，总计不超过450字，不写指令或代码。'
    if ($Topic -eq 'FormReplay') {
        $instruction = '这是虚构网页表单的离线开发测试。只返回一行紧凑 JSON，不要代码块。只含 version 数字1、requestId 原样字符串、answers 数组。每题恰好一次，question 为 Q1 至 Q5。每项仅两个字段，question 和以下之一。选择和判断用 choices 数组，元素为大写选项字母，单选和判断恰好一个，多选按原顺序。填空和简答用 text 字符串，填空只给数字，简答给一句中文总结。无法确定用 review 布尔值 true。禁止返回页面操作。'
    }
    $request = @{ model='deepseek-flash'; max_tokens=$maxOutput; stream=$false
        thinking=@{type='disabled'}; messages=@(
            @{role='system';content=$instruction}
            @{role='user';content=$problem}
        )
    }
    if ($Topic -eq 'FormReplay') { $request.response_format = @{type='json_object'} }
    $payload = $request | ConvertTo-Json -Depth 6 -Compress
    $bytes = [Text.Encoding]::UTF8.GetBytes($payload)
    if ($bytes.Length -gt 4096) { throw 'Prompt too long.' }
    Add-Type -AssemblyName System.Security.Cryptography.ProtectedData
    $key = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($file),$null,'CurrentUser')
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect = $false
    $handler.UseCookies = $false
    $http = [Net.Http.HttpClient]::new($handler)
    $http.Timeout = [TimeSpan]::FromSeconds(45)
    $http.MaxResponseContentBufferSize = 65536
    $body = [Net.Http.ByteArrayContent]::new($bytes)
    $body.Headers.ContentType = [Net.Http.Headers.MediaTypeHeaderValue]::new('application/json')
    try {
        $http.DefaultRequestHeaders.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new(
            'Bearer',[Text.Encoding]::ASCII.GetString($key))
        $state.count++
        $state.uncertain++
        $state.microYuan += $reserve
        Save-ReviewLedger $state
        $response = $http.PostAsync('https://api.deepseek.com/chat/completions',$body).GetAwaiter().GetResult()
        if (!$response.IsSuccessStatusCode) { throw 'Rejected.' }
        $result = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
        if ($null -eq $result.usage.completion_tokens -or $result.usage.total_tokens -ne
            ($result.usage.prompt_tokens + $result.usage.completion_tokens)) { throw 'Missing usage.' }
        $cost = Get-ReviewCost $result.usage.prompt_tokens $result.usage.completion_tokens
        $state.microYuan += $cost - $reserve
        $state.uncertain--
        Save-ReviewLedger $state
        [pscustomobject]@{Topic=$Topic; Input=$result.usage.prompt_tokens; Output=$result.usage.completion_tokens;
            UpperMicroYuan=$state.microYuan; LimitMicroYuan=$limit}
        $note = [string]$result.choices[0].message.content
        if ($Topic -eq 'FormReplay') {
            # No parsing, execution, repair or field rewriting here. The Java decoder validates the original object.
            if ($note.Length -gt 8192 -or $note -match '[\p{Cf}\x00-\x1f\x7f-\x9f]') {
                throw 'Single-line response required.'
            }
            $note
        } else {
            ($note -replace '[\p{Cf}\x00-\x09\x0b-\x1f\x7f-\x9f]', '').Trim()
        }
    } catch {
        $status = if ($null -ne $response) { [int]$response.StatusCode } else { 0 }
        throw "Review not confirmed (HTTP $status). Check budget status before retry."
    } finally {
        [Array]::Clear($key)
        if ($null -ne $response) { $response.Dispose() }
        $body.Dispose()
        $http.Dispose()
    }
} finally { $guard.Dispose() }
