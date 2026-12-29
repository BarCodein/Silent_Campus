# PowerShell 7. Read only pinned public source text, never execute downloaded code.
$ErrorActionPreference = 'Stop'
$base = 'https://raw.githubusercontent.com/tencent-connect'
$go = "$base/botgo/fe31c0dfe469001e0f783d2f07e7de7bd08b403f"
$plugin = "$base/openclaw-qqbot/b80b65095fefc921b5630bd00781d5c6be5e01b0"
function Read-PublicContract([string]$Url) {
    (Invoke-WebRequest -Uri $Url -TimeoutSec 12 -MaximumRedirection 0).Content
}
$events = Read-PublicContract "$go/dto/websocket_event.go"
$messages = Read-PublicContract "$go/openapi/v1/message.go"
$types = Read-PublicContract "$plugin/src/types.ts"
$group = [regex]::Match($types, '(?ms)^export interface GroupMessageEvent {.*?^}').Value
$direct = [regex]::Match($types, '(?ms)^export interface C2CMessageEvent {.*?^}').Value
$checks = [ordered]@{
    GroupMention = $events -cmatch 'EventGroupAtMessageCreate\s+EventType\s*=\s*"GROUP_AT_MESSAGE_CREATE"'
    BotDirect = $events -cmatch 'EventC2CMessageCreate\s+EventType\s*=\s*"C2C_MESSAGE_CREATE"'
    BotIntent = $events -cmatch 'IntentGroupMessages:\s*\{EventGroupAtMessageCreate,\s*EventC2CMessageCreate'
    GroupIdentity = $group -cmatch 'group_openid: string;' -and $group -cmatch 'member_openid: string;'
    DirectIdentity = $direct -cmatch 'user_openid: string;'
    MessageFields = ($group,$direct | Where-Object {
        $_ -cmatch '(?m)^  id: string;' -and $_ -cmatch 'content: string;' -and $_ -cmatch 'timestamp: string;'
    } | Measure-Object).Count -eq 2
    HistoryMethodUsesChannel = $messages.Contains('Messages(ctx context.Context, channelID string, pager *dto.MessagesPager')
}
$checks | ConvertTo-Json
if ($checks.Values -contains $false) { exit 1 }
