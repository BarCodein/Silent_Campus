# DPSK D · Java 与 TypeScript 独立复用 · 运行记录

- STARTED　2027-01-01 17:24:38 北京时间。唯一开关 `docs/agents/round20/README.md` 为 `STATE=RUNNING`；主仓 HEAD=BASE=`724f8951660f157541f6ceb29a8031965b17aba3`，`.local/research/study-pilot` HEAD=SP_BASE=`3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`。开工前已查 `git status --short`（主仓含既有修改与未跟踪项，Study Pilot 唯一未跟踪项为既有 `.qc/`），保留全部原状。范围仅本 REPORT 与 `target-round20/D/run-NNN/` 新目录；原仓、旧缓存、主程序、索引、分支和 HEAD 均只读。只研究 Study Pilot 的只读函数独立复用，使用本地虚构来源/任务、标准输入输出及隔离运行；不联网、不安装系统依赖、不访问个人资料或实站、不导出会话、不外发、不写平台、不派生子任务。

- **FIRST_DELIVERY　2027-01-01 17:33:57 北京时间。** 已交首版 `target-round20/D/run-001/bridge.md`（13,039 字节，SHA-256 `D28560377D3E5FA60084137749D5E9007A1686FDBFDF61F547EFBB925D8ABA6B`）及资源记录 `target-round20/D/run-001/metrics/resources.json`（27,724 字节，SHA-256 `276655674D963DBD08986B41C574B0A6FC695F24888CF63BFA24E5E6ADB34E2D`）。首交包含上游 MIT/来源与依赖、Node bridge 与 Java 启动器、可重复启动命令、5 个虚构用例请求/响应、冷/热/空闲/峰值/关闭实测和三类复用边界的初版。原型实际读取并调用固定提交的公开导出 `resolveContentTermId`，无重写算法、无网络/安装/平台操作；Node 与 Java→Node 两条路径均通过 5/5 用例，成功值、错误、shell/source 差异与 client 调用计数一致。必要阻塞：无；C/E/A 可直接读取该 bridge，后续继续补全导出分类、方案对照和最终复跑证据。

- **FINAL_DELIVERY　2027-01-01 17:40 北京时间。PASS（仅 D 线离线研究队列完成）。** 最终 [bridge.md](../../../../target-round20/D/run-001/bridge.md) 为 25,672 字节，SHA-256 `27001F35C3F50084AB06B9E9A11E5A6D5F841EEBE6CECE55B94F8C4455EADF98`；在首交基础上补齐公开导出三类、MIT/传递依赖分发边界、扩展/独立 Node/保留 Java 的维护部署对照、真实 JDK 修正和最终复跑证据。最终原型仍调用固定提交的公开导出函数，未改写算法、未接真实传输、未联网、未安装依赖、未接触账号或平台、未修改主程序或原仓。

## 最终结果与证据

- **选定函数及来源**：`packages/platform-mooc/src/index.ts` 第 50 行公开导出 `resolveContentTermId`；实现 `src/spoc-sync.ts` 3,274 字节，SHA-256 `c85f9820bd537051f7501b2ea2cdf7cb23915eea4a87cfbd72871c6d4cb2974a`；公开入口 SHA-256 `121e35221d46fa72c52847dedd3930adf15b0032dfa5bc8b89c3c3a4eb379773`；根 `LICENSE` 为 MIT，`Copyright (c) 2026 Ryan Liu`，SHA-256 `5f033e823ac1136c96976db014d574fe4372f7f936660828eba1c9a3c6d99408`。
- **只读结论**：普通课 `mode=0` 直接返回自身 termId 且不调 client；`mode=10` 调注入 client 读 HTML 并解析 `window.moocTermDto`；骨架缺失或读取失败返回上游 `api/-1` 错误、`value=null`，不回退或伪造。Node 直连与 Java 21→Node 两条路径均 5/5；保留 shellTermId 与 resolvedTermId，`sourceKind` 是 bridge 的附加解释标签而非上游返回值。
- **导出分类**：已实测 `resolveContentTermId`；常量/类型和本地纯 helper 只作静态归类，未逐个调用；需要真实 fetch/令牌/CSRF/宿主配置的读取 API 归为“需适配”；保存草稿、提交、完成课件、执行计划、登录/令牌/会话续期以及扩展/CLI 完整宿主通道列为“不建议复用”。详见最终 bridge 第 7 节。
- **方案对照**：只有独立 Node 与 Java→Node 有本线实测数字（Node 直连冷启动 280.6246 ms、热调用中位 0.5860 ms、峰值工作集 85.11 MiB；Java→Node 冷启动 359.7365 ms、热调用中位 0.6465 ms；两进程空闲工作集合计约 126.37 MiB）。上游扩展 D 线未安装/未构建/未运行，其启动、热调用、内存和打包数据均标为未知；纯 Java 路线也未测，既有 `tools/p0/mooc/MoocSourceRelation.java`（P0 only、导入 Playwright）仅作静态对照，不当作等价实现。没有填写成本金额或节省比例。
- **边界**：全部为本地合成 id、合成页面骨架/错误与内存 fake client；没有真实 `MoocClient`、网络、Cookie、登录态、课程正文、移动端令牌、平台写入或截图。原版扩展/CLI 运行与 A 的构建/现场是另一条证据线，本报告不借用、不推断。
- **许可证与分发**：MIT 允许复用/修改/分发，须保留版权与许可文本；复制源图时本副本已带 LICENSE。四个被复制包未声明第三方运行依赖；Node/JDK 和未安装的 WXT/Playwright 等不在副本中，未分发、未审计外围应用依赖。

## 产物、验证与摘要

最终产物位于 `target-round20/D/run-001/`；本线未新建其他 run 目录。首交摘要保持在上文，最终文件如下：

| 产物 | 字节 | SHA-256 |
|---|---:|---|
| `bridge.md` | 25,672 | `27001F35C3F50084AB06B9E9A11E5A6D5F841EEBE6CECE55B94F8C4455EADF98` |
| `metrics/runtime-sizes.json` | 3,837 | `51B5AA392E756E85805AB3DBBCDB1B9E19177FF2E8B6A1273EEC4A3372122B9B` |
| `metrics/resources.json`（首交实测，未改写） | 27,724 | `276655674D963DBD08986B41C574B0A6FC695F24888CF63BFA24E5E6ADB34E2D` |
| `logs/final-import-probe.log` | 167 | `26920F2553B7AD8C3BE1673E93C28D0AC86FC12D8777962D2A126A442BB07FB9` |
| `logs/final-javap-major.txt` | 117 | `2A62C601B44A04F858467B06E8FE6AE90B3FEA4478817DC46DCD6BB8F49EC2EC` |
| `logs/final-input-validation.jsonl` | 1,144 | `88CA78043F86AE428D8F5A63CD61136BF865B844C84E17C1EA52C3DEF8290DDE` |

- **Node/Java 原型**：`prototype/node/node-bridge.mjs` 7,309 字节，SHA-256 `95EF6E120BCCD5E1793B086E2793852E06686C3AA1A2F312FFDD04A99B779967`；`prototype/java/UpstreamBridge.java` 4,140 字节，SHA-256 `9FF22825F13C6F54BA6F6E27F3F7CB896E11EDC9CA32E883E3EB1BE7DA42ACB5`；class 4,704 字节、SHA-256 `3C8911968CB9973E0F8E6E69CDC83041E17DA517825169BEA60BA761E1952AFD`；`javac --release 21` 编译，javap 为 major version 65。输入 `prototype/cases/cases.jsonl` 897 字节、SHA-256 `CC4BCFA5E3292AE2CBB27FDC6BD55A4FF6C9353E1B5348B4A1563A6D9F331ACF`；量测脚本 18,132 字节、SHA-256 `4DAAC84086D2133FE2E446BE5396C752231C4839F2A8C5C32BA78B1D179C8AF2`。
- **最终复跑**：按最终 bridge 第 4 节写法，以实际 `C:\Program Files\Java\jdk-25\bin\java.exe` 重编并运行。Node 与 Java 各输出 ready 加 5 条响应、退出码 0，5 条响应与量测时的正确性记录逐字一致；Node 输出 SHA-256 `ECB52669361A6BA6DB903BF48F9C58A09DA8BD54BCD66B25D1CF0882B473CD16`，Java 输出 SHA-256 `574330584CC099869A938199CBA1E12B5452E2B5A1E52B779EC1259F06C8C1BF`，均在 `logs/bridge-doc-*.stdout.jsonl`。公开入口与直接模块探针均返回 function，退出码 0；另两条坏输入返回 `bridge-input` 且未调用上游，退出码 0。它们不计入 5 个有效业务用例。
- **资源实测口径**：`resources.json` 为 2027-01-01 17:32:30 单次真实进程观测，环境 Windows/Windows PowerShell 5.1、Node v26.15.0、实际 JDK 25.0.1；30 次热调用在 5 个用例后同进程执行，空闲值在 warm 后等 2 秒读取，关闭后验证退出与 PID 消失。Node 直连关闭 18.4208 ms；Java→Node 关闭 26.0319 ms，Java 与 Node 子进程均退出，`parentMatchesJava=true`。量测脚本总耗时 5.787 秒。运行时磁盘另存 `metrics/runtime-sizes.json`，未做打包/压缩估算。

## 复现

在仓库根读取最终 `target-round20/D/run-001/bridge.md` 第 4、9 节即可复现编译、Node 直连、Java→Node、资源量测和导入/类版本探针。核心命令：

```powershell
$run = 'target-round20/D/run-001'
$node = (Get-Command node).Source
$javaHome = 'C:\Program Files\Java\jdk-25'

& "$javaHome\bin\javac.exe" --release 21 -encoding UTF-8 `
  -d "$run/prototype/java/classes" "$run/prototype/java/UpstreamBridge.java"

Get-Content -LiteralPath "$run/prototype/cases/cases.jsonl" -Encoding utf8 |
  & $node --experimental-strip-types --no-warnings "$run/prototype/node/node-bridge.mjs"

Get-Content -LiteralPath "$run/prototype/cases/cases.jsonl" -Encoding utf8 |
  & "$javaHome\bin\java.exe" -XX:-UsePerfData `
    -cp "$run/prototype/java/classes" UpstreamBridge $node "$run/prototype/node/node-bridge.mjs"

& "$run/harness/measure_resources.ps1" `
  -RepoRoot (Get-Location).Path -RunRoot (Resolve-Path $run).Path -WarmCalls 30
```

最终环境核验：开关仍为 `STATE=RUNNING`；主仓 HEAD=BASE=`724f8951660f157541f6ceb29a8031965b17aba3`；Study Pilot HEAD=SP_BASE=`3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`。Study Pilot `git status --short` 仍只有既有未跟踪的 `?? .qc/`；本线未写该仓、旧缓存或索引。

## 耗时、失败修正与未验项

- **有效工时与验证投入**：STARTED 17:24:38 至本次封版约 17:40，有效工时约 15 分钟，无用户现场等待、模型调用或长时休眠。桥接编写、5 用例双路径验证、资源采样、最终复跑与检查合计约 6 分钟；若按任务规定的测试预算计，约占有效工时四成，超出部分主要是任务书要求的“真实跨语言调用 + 资源实测”交付本体，未追加全量或重复测试。
- **测试级别**：QuietCampus 应用内改动为零，不适用正式应用 L0-L4 验收；独立原型只做定向离线 L0/L1（单函数、5 个合成用例、30 次热调用、一次资源采样和最终探针）。平台接入 L1-L5 未执行；未接真实平台、模型、浏览器扩展或 QuietCampus 运行入口。
- **失败与修正**：① PowerShell 5.1/.NET Framework 没有 `StandardInputEncoding` 和 `ArgumentList`，两次资源采样在启动待测进程前失败，保留 `logs/measure-error-001.txt`、`logs/measure-error-002.txt`，改用兼容参数和 `Kill()` 清理。② 用 PATH 中 Oracle `javapath` shim 的完整采样虽通过，但把 Node 父 PID 校验为 false，保留为 `metrics/resources-shim-java.json`、`metrics/java-bridge-shim-java.json`；改用真实 JDK `bin\java.exe` 后父子关系为 true。③ 改用真实 JDK 后首次在读取 `java -XshowSettings` 的 stderr 时被 PowerShell 当作终止错误，未进入测量，临时调整该处错误处理后重跑成功。④ `logs/measure-error.txt` 是更早尝试的遗留文本，不代表最终状态；成功证据为 `metrics/resources.json` 和上述 final 日志。探针曾修正 Java 命令中的 PowerShell 变量写法后再登记首交，首交摘要仍有据可查。
- **未验**：真实 client/网络/TLS/代理/签名/CSRF/登录/Cookie/移动端令牌、真实课程和任何写入；Node 22/24 或其他系统；长期运行、并发、异常启动/崩溃/超时后的回收；上游扩展、CLI 与既有 Java P0 的构建/启动/内存/磁盘；生产安装包、预编译 JS、宿主权限隔离与凭据接线。上述均不填估计数，也不以本机合成结果替代原版或实站验收。
- **资源释放**：正常关闭后 Node 与 Java 均退出（记录见 `resources.json`）；最终按命令行匹配 `target-round20/D/run-001` 检查 Node/Java/JavaW 进程为 0，无监听端口残留，无后台任务或桥接服务。运行环境把 HOME/TEMP/XDG 指向本 run 的隔离目录，禁用 Node 编译缓存并使用 `-XX:-UsePerfData`。未清理或覆盖其他线的进程、缓存、文件或仓库状态。

- **STOPPED　2027-01-01 17:40 北京时间。状态 PASS（D 线全部队列完成；扩展与纯 Java 路线数据仍按未验保留）。** 封版后仅做只读核验，不再写入；A 可直接读取最终 bridge 与资源 JSON 进行汇总。
