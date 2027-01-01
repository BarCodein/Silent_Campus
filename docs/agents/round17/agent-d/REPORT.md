# 第十七轮 D · 交接

STATUS=PARTIAL

- STARTED　2027-01-01 01:09:55 北京时间；`docs/agents/round17/README.md` 唯一开关为 `STATE=RUNNING`，HEAD 与 BASE 均为 `724f8951660f157541f6ceb29a8031965b17aba3`；开工前已查 `git status --short`，保留其他线既有修改。范围仅 `tools/handwriting/cache/`、本 REPORT，以及 `target-round17/D/` 下全新运行号内的缓存、构建、日志和合成产物。上轮原则复用：通用字节缓存、规范化键、独立命名空间、损坏按未命中、原子发布、不隐去预热成本；本轮实现与字体无关的 `Cache(root)`，缓存字形、公式或行块字节，不调用旧实验脚本、不修改旧环境。只读复用本轮许可内的本机资料与依赖，只用合成输入；不下载、安装、上传、训练、打包、外发、操作实站或外部模型、读取私人材料、派生任务、修改共享索引、分支或 HEAD、覆盖他线。

- **READY_API　2027-01-01 01:12:17 北京时间。** C/E/A 可按以下固定版本接入；核心 `store.py` 此后冻结，若必须修订将更新摘要并在本 REPORT 明示差异。
  - 入口：`tools/handwriting/cache/store.py`（12,105 字节，SHA-256 `980F495AAA3E91280CEB35C6A91E2B0D78B07A6810AD9E506040C1925A0D5D94`）及 `tools/handwriting/cache/__init__.py`（356 字节，SHA-256 `5F4B91A107FF53BE18C99BDB39E4D38E1EB654BE5BB030778B77477C91BD76F2`）。接口版本常量 `CACHE_FORMAT=quietcampus-cache/1`、`ENTRY_FORMAT=quietcampus-cache-entry/1`。仅标准库，不依赖字体/模型/布局/旧 P0。
  - 导入（按本轮 DELIVERY 将 `tools/handwriting` 根加入调用方导入路径，不修改全局搜索路径）：

    ```python
    import sys
    from pathlib import Path
    sys.path.insert(0, str(Path("tools/handwriting").resolve()))
    from cache.store import Cache

    cache = Cache("target-round17/C/run-001/cache")
    blob = cache.get(key)
    if blob is None:
        blob = b"...bytes returned by your glyph/formula/line-block renderer..."
        cache.put(key, blob)
    ```

  - 签名：`Cache(root)`；`get(key) -> bytes | None`；`put(key, data) -> None`。`put` 接受 `bytes`/`bytearray`/`memoryview` 并快照为不可变 bytes；其他类型抛 `TypeError`。`root` 为调用方显式路径，可不存在；不创建字体或模型，不读旧轮缓存。
  - 键：必须是 JSON 可表示的 dict，所有对象键为字符串，只允许 None/bool/int/有限 float/str/list/dict；tuple、set、bytes、NaN/Inf、循环引用、非字符串键都抛 `CacheKeyError`。插入顺序、空白不影响规范化；数组顺序有意义。规范化结果是按对象键排序、紧凑、UTF-8 的 JSON 字节，键文件名为其 SHA-256 小写十六进制；调用方原字符串不会成为路径名。`cache.key_digest(key)` 可预览文件名；`cache.entry_path(key)` 只用于诊断/自测，不应传给 C 作为输入契约。
  - **稳定键示例（C 应使用自己的真实值）**：

    ```python
    key = {
        "schema": 1,
        "engine": "pengpt-chinese-5.2m",
        "engineVersion": "3301a43bbdb733d6afcf4a3d29294de259289cb7",
        "style": "C",
        "assetDigest": {
            "checkpoint": "EC54AE49450AC64FDB26D6B39E26C7BF2D615B7D06113D7BBA86F9E3C23BEC80",
            "glyphs": "9E5E131810DE9DCFE86A7C127BF3D031BDF0807C9C71DB93D7E694F3D30241A2",
        },
        "seed": 0,
        "variant": 0,
        "kind": "glyph",             # glyph / formula / line-block 或调用方稳定类别
        "stablePosition": {"page": 1, "line": 1, "index": 0},
        "contentDigest": "<规范化内容或素材的 SHA-256>",
        "size": 12345,               # 输出字节长度
        "params": {"width": 128, "height": 128, "format": "rgba-png"},
    }
    ```

    参数、资产版本、engineVersion、style、seed、variant、内容摘要、尺寸、稳定位置或相关参数任一变化都会生成不同键。不要把时间、PID、临时目录、绝对输出路径或缓存命中状态写进键；行块内容摘要应按块计算，稳定位置用规范化文档位置。这样同稿末段变化只使末段相关键失效，不重算未变行块；若用整篇文档摘要作为每个块的共同键会错误地全量失效。
  - 文件与一致性：条目在 `root/entries/<前2位>/<64位摘要>.bin`；单个信封含魔数、头格式、keyHash、payload 长度、payload SHA-256 与原始字节。`put` 在目标同目录写唯一临时文件，`flush`/`fsync` 后用 `os.replace` 原子发布，再清理临时文件；不覆盖其他键。实例内 I/O 用可重入锁串行化；Windows 上短暂 `PermissionError` 有界重试 40 次，失败则抛错，不谎报写入成功。
  - 损坏：缺文件、截断、坏魔数、坏 JSON/头格式、keyHash 不符、长度不符、payload SHA-256 不符或读取 I/O 错误，`get` 返回 None 并计为未命中；损坏文件不在 `get` 中删除或改写，其他条目不动。后续对同一损坏键 `put` 才会原子替换该条目。
  - 计数：`cache.hits`、`cache.misses`、`cache.corrupt`、`cache.writes`；`cache.stats()` 返回 `hits/misses/corrupt/writes/bytesRead/bytesWritten` 快照。计数按本 `Cache` 实例生命周期累计；`corrupt` 是 `misses` 的子集。C 的 manifest 应映射 `cacheHits=stats()["hits"]`、`cacheMisses=stats()["misses"]`；`put` 不自动补记 miss，C 按“先 get、None 再生成并 put”的顺序调用即可。运行结束的输出统计由调用方持有，不写共享统计文件。
  - **验证：** 独立 `selftest.py` 的 6 项检查在 `target-round17/D/run-001/selftest-002` 全部通过（0.6182 秒）：glyph/formula/line-block 往返、键顺序/UTF-8/非法类型、安全摘要文件名与字段失效、6 类损坏恢复、发布失败保留旧条目并清理临时文件、8 线程×20 键并发。首次 `selftest-001` 在并发发布时暴露 Windows `os.replace` 被读取方占用而抛 WinError 5；加入实例 I/O 锁和有界重试后修复，未删除旧条目，首轮保留。

- **STOPPED　2027-01-01 01:16:00 北京时间；STATUS=PARTIAL。** 从 STARTED 起 6 分 05 秒，等待用户 0，无阻塞轮询。写本记录前复核：`STATE=RUNNING`，HEAD 与 BASE 均为 `724f8951660f157541f6ceb29a8031965b17aba3`；本线只新增 `tools/handwriting/cache/` 与本 REPORT（证据产物在 `target-round17/D/run-001/`）。接口与缓存自测、通用键、损坏恢复和三个新进程合成计时均完成；**缺口是尚无 C 冻结 `render.py`，没有真实引擎同稿冷/暖/编辑测速与未变页像素对照，按 DELIVERY 交计时入口给 A 补联测。** 这不是 READY；`READY_API` 仅针对已冻结的缓存接口。

### 验收结果

- **接口与键：** `Cache(root)/get/put`、标准库依赖、canonical JSON 键、摘要文件名、原子发布、损坏按未命中、实例计数均已实现；文件与签名见上方 READY_API。`store.py` 自 01:12:17 冻结后未改。
- **合成块自测：** 最终 `selftest.py` 在 `target-round17/D/run-001/selftest-005` 通过 **6/6**，0.3049 秒；载荷是仅用标准库生成的 3 张不同尺寸合法合成 PNG（按 glyph/formula/line-block 键存取），并含 bytearray、memoryview、空字节。覆盖键顺序/UTF-8/非法类型、engine/engineVersion/style/assetDigest/seed/variant/kind/stablePosition/contentDigest/size/params 失效、危险字符串不成为路径、六类损坏（全部 miss 且不删损坏项/其他条目）、发布失败保留旧条目并清理临时文件、8 线程×20 键并发。`selftest-005/summary.json` 保存 PASS 结果；`selftest-002/003/004` 为逐次扩展后通过的记录。
- **首个失败及修复：** `selftest-001` 前 5 项通过，但 8 线程并发发布同键时 Windows `os.replace` 因目标被读取方占用抛 WinError 5；原目录保留。修复为 `Cache` 实例内可重入 I/O 锁加 `PermissionError` 有界重试（40 次、5 ms），未删除目标或其他条目；`selftest-002` 通过后继续扩充顶层 `variant` 与合法 PNG 覆盖，最终 `selftest-005` 通过，核心摘要已反映在 READY_API。
- **独立计时（合成缓存块，非引擎渲染）：** `target-round17/D/run-001/timing-001` 通过语义校验。父进程分别启动 3 个新的 Python 子进程，共享 `timing-001/cache`，81 个合成块由 60 glyph、9 formula、12 line-block 组成，末 3 个 line-block 在编辑阶段变化。

| 阶段 | 命中 | 未命中 | 新写 | 整进程墙钟 | worker 脚本秒 | 循环秒 | 峰值 RSS | 缓存条数/字节 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| cold 新进程 | 0 | 81 | 81 | 0.3141 s | 0.1872 s | 0.1338 s | 26.72 MiB | 81 / 258,567 |
| warm 新进程 | 81 | 0 | 0 | 0.8209 s | 0.6835 s | 0.6309 s | 26.52 MiB | 81 / 258,567 |
| edit 新进程（改末 3 块） | 78 | 3 | 3 | 0.1776 s | 0.0662 s | 0.0222 s | 26.34 MiB | 84 / 286,860 |

  - 父进程整进程墙钟与 worker 脚本时间之差约 0.127/0.137/0.111 秒（含解释器启动/收尾及结果写入）；完整 `timing-001/timing.json` 记录字段定义。`processOverheadSeconds` 是差值，不宣称等于纯 import 时间。三次均未加载模型。
  - 本次观测 warm 比 cold 慢（读取 81 个新落盘文件的开销大于合成写入），因此不能从该合成计时声称缓存加速；它验证的是新进程读/写语义、增量仅 3 块和缓存代价。实际模型渲染成本未计入；合成暖跑 <1 秒仅作缓存层结果，不是 C 的引擎目标已完成。
  - 编辑只改末 3 个 line-block 的 `contentDigest`，稳定位置及其余 78 块键不变；命中 78、未命中/新写 3，缓存从 81 条增到 84 条。说明未变块不重算、末段变化只失效相关键的可验证增量契约。
- **样式/参数隔离：** 自测对 style、seed、variant、assetDigest、engine、engineVersion、params、size、contentDigest、stablePosition、kind 的单独变更均验证为不同键/未命中；`Cache` 不解释具体字体或样式，字节、键由调用方定义。
- **命中计数：** `stats()` 的结果由上述自测与计时验证；`corrupt` 计入 `misses`，`put` 不计 miss，C 应在每个渲染进程创建实例并以 `stats()["hits"]`/`stats()["misses"]` 填入清单。未实现跨进程持久命中累计。

### 文件、指纹与复现

- **新增文件（全部在本线允许范围）：**
  - `tools/handwriting/cache/store.py` — 12,105 字节，SHA-256 `980F495AAA3E91280CEB35C6A91E2B0D78B07A6810AD9E506040C1925A0D5D94`；
  - `tools/handwriting/cache/__init__.py` — 356 字节，`5F4B91A107FF53BE18C99BDB39E4D38E1EB654BE5BB030778B77477C91BD76F2`；
  - `tools/handwriting/cache/selftest.py` — 18,120 字节，`2AFE4C1CA10F4495D50687D12A1A9FE7D6CFE7C3BCBEF3CF2D7311B901B530B5`；
  - `tools/handwriting/cache/timing.py` — 14,816 字节，`5A2660514E7DB486F92D26821E3D36DE327D126B9D571173D9028AB36D848EC0`；
  - `tools/handwriting/cache/README.md` — 10,211 字节，`931E3B502E14143015C412D3DD16314A1A747DBEA9BA570B37BF45D248BA8D24`；
  - 本 REPORT（含 READY_API、键示例、失败记录及 STOPPED）。
- **复现（均要求新目录，只写 `target-round17/D/` 下）：**

  ```powershell
  $py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
  $env:PYTHONDONTWRITEBYTECODE = '1'; $env:PYTHONUTF8 = '1'; $env:PYTHONNOUSERSITE = '1'
  & $py tools/handwriting/cache/selftest.py --base target-round17/D/run-001/selftest-006
  & $py tools/handwriting/cache/timing.py --work target-round17/D/run-001/timing-002 --seed 0 --style C
  ```

  最终已测证据为 `target-round17/D/run-001/selftest-005/summary.json`、`selftest-005/` 下的 6 个测试目录，以及 `timing-001/timing.json` 与三阶段 `*-worker.json`/日志；首次失败保留在 `selftest-001/`。所有输入都是内存中标准库生成的合成数据，没有外部素材或在库资产变更。
- **引用与边界：** 通用键示例、导入方式、C manifest 映射、损坏/原子语义和计时限制已写入 [cache README](../../../../tools/handwriting/cache/README.md)；可直接查看 [store.py](../../../../tools/handwriting/cache/store.py)。本轮没有写 docs/research 文件，因为本线可写范围只授权 cache 目录与本 REPORT。

### 未验项与资源释放

- **实际引擎联测未做（PARTIAL 原因）：** 01:13 与 01:15:34 只读核对 C 线 REPORT 仍为 STARTED，`tools/handwriting/engine/` 仅 `styles.json`，无冻结 `render.py` / READY_API。因此没有执行整稿真实冷跑、跨进程暖跑、末词编辑后的页像素一致性和真实模型渲染耗时；合成计时不能替代它。按本次任务书已交独立计时入口给 A，实际引擎冻结后用独立副本与 `Cache` 联测补齐。若只就缓存接口接入，READY_API 已可供调用。
- 未做跨进程同时写同一键的竞争压力测试；同实例 8 线程已测，当前实现用实例锁和 Windows 发布重试处理瞬时占用。未做全 6,864 字库、图片/字体资产、OCR、渲染质量、模型调用、实站、平台数据或私人材料。
- 无淘汰/GC/压缩/加密、无跨进程累计 stats、无跨机一致性保证；缓存键语义由调用方完整提供，Cache 不推断引擎/style 字段是否齐全。未修改旧环境、P0、旧缓存、其他线、共享索引、分支或 HEAD。
- 资源：本线启动的命令均正常结束，最终相关 Python 进程 0；无后台服务、监听端口、锁或定时任务；工具目录无 `.pyc`/`__pycache__`，运行目录无 `.tmp` 文件；原始自测失败目录与所有成功证据保留在 `target-round17/D/run-001/`。权限消耗限于本机允许的写入路径和只读依赖。
- **停写与工时：** 本记录写于 `2027-01-01 01:16:00` 北京时间；有效工时 6 分 05 秒，等待用户 0。定向自测、故障注入与计时实跑合计约 4 秒；未做全量或轮询。写本记录后不再改文件，只做只读复核（开关、HEAD、Git 范围、UTF-8、哈希和残留）。
