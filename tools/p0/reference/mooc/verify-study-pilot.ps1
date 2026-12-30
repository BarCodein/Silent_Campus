#requires -Version 7.3
[CmdletBinding()]
param([switch] $PrepareTests, [switch] $AuthorTests, [switch] $Offline)
$ErrorActionPreference = 'Stop'
$version = '3b1d08c8edf0e51658f45ec15ca0fe113db3c31d'
$repo = (Resolve-Path -LiteralPath "$PSScriptRoot/../../../../.local/research/study-pilot").Path
$run = Join-Path $repo '.qc'
$tools = Join-Path $run 'runner-0.3.16'
$node = (Get-Command node.exe -CommandType Application | Select-Object -First 1).Source
$nodeHome = Split-Path -Parent $node

# 不继承登录会话、环境中的模型配置、Node 启动参数、npm 用户配置或外部缓存。
function Invoke-StudyPilotNode([string]$Directory, [string[]]$Options) {
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $node
    $start.WorkingDirectory = $Directory
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.Environment.Clear()
    foreach ($key in 'SystemRoot','WINDIR','PATHEXT','SYSTEMDRIVE','ComSpec','PROCESSOR_ARCHITECTURE','NUMBER_OF_PROCESSORS') {
        $start.Environment[$key] = [Environment]::GetEnvironmentVariable($key)
    }
    $start.Environment['PATH'] = "$nodeHome;$env:SystemRoot\System32;$env:SystemRoot"
    foreach ($key in 'TEMP','TMP','HOME','USERPROFILE','APPDATA','LOCALAPPDATA') {
        $start.Environment[$key] = $run
    }
    $start.Environment['npm_config_userconfig'] = Join-Path $run 'unused.npmrc'
    $start.Environment['npm_config_globalconfig'] = Join-Path $run 'unused-global.npmrc'
    $start.Environment['npm_config_cache'] = Join-Path $run 'cache'
    foreach ($key in 'CI','DO_NOT_TRACK','PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD','NO_COLOR') {
        $start.Environment[$key] = '1'
    }
    foreach ($item in $Options) { $start.ArgumentList.Add($item) }
    $proc = [Diagnostics.Process]::Start($start)
    try {
        $proc.WaitForExit()
        if ($proc.ExitCode -ne 0) { throw "本地验证退出码 $($proc.ExitCode)" }
    } finally { $proc.Dispose() }
}

$gitOptions = @('-C', $repo, '-c', 'core.fsmonitor=false', '-c', 'core.hooksPath=NUL')
$actual = & git @gitOptions rev-parse HEAD
if ($LASTEXITCODE -ne 0 -or $actual -ne $version) { throw '只接受已审查的 Study Pilot 版本。' }
$dirty = & git @gitOptions status --porcelain --untracked-files=normal -- packages apps package.json pnpm-workspace.yaml pnpm-lock.yaml tsconfig.base.json
if ($LASTEXITCODE -ne 0 -or $dirty) { throw '研究副本有改动，需要重新核对源码。' }
[void](New-Item -ItemType Directory -Path $run -Force)
if ($PrepareTests) {
    # 仅显式准备测试时下载公共依赖。既有依赖不覆盖，不运行上游工作区安装脚本。
    if (Test-Path -LiteralPath $tools) { throw '测试依赖目录已存在，请直接离线复验。' }
    [void](New-Item -ItemType Directory -Path $tools)
    @'
{
  "private":true, "type":"module",
  "dependencies":{"vite":"6.4.3","vitest":"5.0.4"},
  "overrides":{
    "@jridgewell/resolve-uri":"3.1.2","@types/estree":"1.0.9","magic-string":"1.4.3",
    "nanoid":"3.3.19","postcss":"8.5.28","rollup":"4.63.4","source-map-js":"1.2.2",
    "tinybench":"6.2.2","tinyexec":"1.3.1"
  }
}
'@ | Set-Content -LiteralPath "$tools/package.json" -Encoding utf8
    $fetch = if ($Offline) { '--offline' } else { '--prefer-offline' }
    Invoke-StudyPilotNode $tools @("$nodeHome/node_modules/npm/bin/npm-cli.js", 'install', '--ignore-scripts',
        '--no-fund','--no-audit','--no-update-notifier',$fetch,'--registry=https://registry.npmjs.org/')
    return
}

# 合成回放本身只需要 Node 和源码，禁止网络、子进程与文件写入，限定可读源码范围。
$entry = Join-Path $run 'StudyPilotReplay.mjs'
Copy-Item -LiteralPath "$PSScriptRoot/StudyPilotReplay.mjs" -Destination $entry
Invoke-StudyPilotNode $repo @('--permission', "--allow-fs-read=$repo\packages", "--allow-fs-read=$repo\apps",
    "--allow-fs-read=$repo\pnpm-workspace.yaml", "--allow-fs-read=$repo\package.json", "--allow-fs-read=$entry", $entry)
if (-not $AuthorTests) { return }

# 只运行审查过的上游测试。按上游锁文件核对当前平台安装的测试包归档摘要。
$locked = Get-Content -Raw -LiteralPath "$repo/pnpm-lock.yaml" -Encoding utf8
$modules = (Get-Content -Raw -LiteralPath "$tools/package-lock.json" -Encoding utf8 | ConvertFrom-Json -AsHashtable).packages
$count = 0
foreach ($path in $modules.Keys) {
    if (-not $path -or -not (Test-Path -LiteralPath (Join-Path $tools $path))) { continue }
    $integrity = $modules[$path].integrity
    if (-not $integrity -or -not $locked.Contains($integrity)) { throw "依赖未与上游锁文件匹配 $path" }
    $count++
}
if ($count -lt 2) { throw '未找到已核对的本地测试依赖。' }
Write-Output "STUDY_PILOT_LOCK_MATCH installed=$count"
$testTree = Join-Path $tools ('replay-' + [guid]::NewGuid().ToString('N'))
[void](New-Item -ItemType Directory -Path "$testTree/packages")
Copy-Item -LiteralPath "$repo/tsconfig.base.json" -Destination $testTree
foreach ($name in 'platform-mooc','application','core','transport') {
    Copy-Item -LiteralPath "$repo/packages/$name" -Destination "$testTree/packages" -Recurse
}
@'
import { resolve } from "node:path";
export default {
  resolve: { alias: Object.fromEntries(["application","core","transport","platform-mooc"]
    .map(key => ["@study-pilot/"+key,resolve("packages/"+key+"/src/index.ts")])) },
  test: { pool:"threads", maxWorkers:1, setupFiles:["./offline.mjs"] }
};
'@ | Set-Content -Encoding utf8 -LiteralPath "$testTree/vitest.config.mjs"
'globalThis.fetch = async () => { throw Error("Offline fixture") };' |
    Set-Content -Encoding utf8 -LiteralPath "$testTree/offline.mjs"
$files = 'spoc-sync','inspect-auth','plan-smoke','task-plan','execute-work','mooc-tasks' |
    ForEach-Object { "packages/platform-mooc/test/$_.test.ts" }
Invoke-StudyPilotNode $testTree (@("$tools/node_modules/vitest/vitest.mjs",'run','--configLoader','runner') + $files)
