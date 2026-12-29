param([switch]$CheckSource)
$ErrorActionPreference = 'Stop'
$commit = '2560efe620427de3c3ceb4a6a4487fe0bab58ea0'
if ($CheckSource) {
    $base = "https://raw.githubusercontent.com/Tencent/openclaw-weixin/$commit"
    function Read-SourceText([string]$path) {
        $data = (Invoke-WebRequest -Uri "$base/$path" -TimeoutSec 15).Content
        if ($data -is [byte[]]) { return [Text.Encoding]::UTF8.GetString($data) }
        return $data
    }
    $channel = Read-SourceText 'src/channel.ts'
    $api = Read-SourceText 'src/api/api.ts'
    $types = Read-SourceText 'src/api/types.ts'
    if ($channel -notmatch 'chatTypes:\s*\[\s*"direct"\s*\]') { throw 'Review chat types' }
    if ($api -notmatch 'endpoint:\s*"ilink/bot/getupdates"' -or
        $api -notmatch 'get_updates_buf:\s*params.get_updates_buf') { throw 'Review polling' }
    if ($types -notmatch 'group_id\?:\s*string' -or
        $types -notmatch 'msgs\?:\s*WeixinMessage\[\]' -or
        $types -notmatch '(?s)interface GetUpdatesReq\s*\{([^}]+)\}') { throw 'Review schema' }
    $fields = [regex]::Matches($Matches[1], '(?m)^\s*(\w+)\??:') | ForEach-Object { $_.Groups[1].Value }
    if (($fields -join ',') -ne 'sync_buf,get_updates_buf') { throw 'Review request fields' }
    Write-Output "upstream-contract=PASS commit=$commit"
}

# Synthetic fixtures only. Never load a real account or connect to iLink.
function Test-Envelope([string]$json) {
    $payload = ConvertFrom-Json -InputObject $json
    if ($payload.ret -ne 0 -or $payload.errcode) { return 'ERROR' }
    if (!$payload.msgs) { return 'EMPTY' }
    if ($payload.msgs.group_id) { return 'GROUP_UNVERIFIED' }
    return 'BOT_DIRECT_CANDIDATE'
}
$cases = @{
    '{"ret":0,"msgs":[{"message_id":"101","from_user_id":"example"}]}' = 'BOT_DIRECT_CANDIDATE'
    '{"ret":0,"msgs":[{"message_id":"102","group_id":"fake"}]}' = 'GROUP_UNVERIFIED'
    '{"ret":0,"msgs":[],"get_updates_buf":"example"}' = 'EMPTY'
    '{"ret":-14,"msgs":[]}' = 'ERROR'
}
foreach ($entry in $cases.GetEnumerator()) {
    if ((Test-Envelope $entry.Key) -ne $entry.Value) { throw 'Envelope check failed' }
}
Write-Output 'synthetic-contract=PASS cases=4'
