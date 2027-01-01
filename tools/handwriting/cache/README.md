# QuietCampus 手写组件通用缓存（第十七轮 D）

状态：**READY_API 已冻结**（2027-01-01 01:12:17 北京时间）。本目录只提供与字体、模型和排版无关的字节缓存；字形、公式、行块等都由调用方生成后以不透明字节写入。

## 固定入口

| 文件 | 用途 |
|---|---|
| `store.py` | 唯一核心接口：`Cache(root)`、`get(key)`、`put(key, data)`；只用标准库。 |
| `__init__.py` | 导出 `Cache`、`CacheKeyError`、`canonical_key_bytes`、`key_digest`。 |
| `timing.py` | D 线独立新进程计时入口（合成块，不是 C 引擎渲染色测速）。 |
| `selftest.py` | 定向自测，可用 `--base target-round17/D/<全新目录>` 复跑。 |

核心 `store.py`：12,105 字节，SHA-256 `980F495AAA3E91280CEB35C6A91E2B0D78B07A6810AD9E506040C1925A0D5D94`。接口版本：`CACHE_FORMAT=quietcampus-cache/1`、`ENTRY_FORMAT=quietcampus-cache-entry/1`。冻结后的任何核心修改都必须更新摘要并在 D 线 REPORT 说明。

## 调用

按本轮 DELIVERY，调用方把仓库内 `tools/handwriting` 根加入自己的导入路径，以 `cache.store` 导入（不要改全局安装）：

```python
import sys
from pathlib import Path

sys.path.insert(0, str(Path("tools/handwriting").resolve()))
from cache.store import Cache

cache = Cache("target-round17/C/run-001/cache")
blob = cache.get(key)
if blob is None:
    blob = b"...bytes produced by the caller's renderer..."
    cache.put(key, blob)

print(cache.hits, cache.misses, cache.corrupt, cache.writes)
print(cache.stats())
```

- `Cache(root)` 接受文本路径；`root` 可不存在，`put` 会创建 `root/entries/`。不要传空路径；已有文件不是目录时构造会报 `NotADirectoryError`。
- `get(key)` 命中返回不可变 `bytes`；缺失、损坏或读取异常返回 `None`。无效键抛 `CacheKeyError`（`ValueError` 子类），不会伪装成缓存未命中。
- `put(key, data)` 接受 `bytes`、`bytearray` 或 `memoryview`，先复制为 bytes 快照；其他类型抛 `TypeError`。成功返回 `None`。写入失败会抛异常，不报告成功。
- `cache.key_digest(key)` 返回安全文件摘要；`cache.entry_path(key)` 是诊断/故障注入用路径，不是 C 的输入格式。
- `cache.stats()` 返回本实例的 `hits`、`misses`、`corrupt`、`writes`、`bytesRead`、`bytesWritten` 快照。它们是进程内累计，不写共享统计文件；`corrupt` 是 `misses` 的子集。C 清单中的 `cacheHits=stats()["hits"]`、`cacheMisses=stats()["misses"]`，每个渲染进程创建一个实例即可。`put` 不补记 miss，调用顺序应为先 `get`，返回 `None` 时才生成并 `put`。

## 键

键必须是 JSON 可表示的 dict：对象键只能是字符串；值只允许 `None`、布尔、整数、有限浮点数、字符串、列表和 dict。tuple、set、bytes、NaN/Inf、循环引用会抛 `CacheKeyError`。数组顺序有意义；对象键插入顺序和空白不影响规范化。

规范化是按键排序、紧凑、UTF-8 的 JSON 字节；文件名只取其 SHA-256，不把调用方的字、样式或路径片段用作文件名。任何调用方字符串都不会成为路径组件。

键应包含以下维度（字段名可按调用方统一约定，但同一调用方必须固定而不混用）：

1. 版本/格式：如 `schema` 与 `engineVersion`；
2. 引擎及版本 `engine`、`engineVersion`；
3. 样式 `style`、种子 `seed`、变体 `variant`；
4. 素材版本/摘要 `assetDigest`（字体、模型、权重、解采样/渲染依赖等）；
5. 稳定位置 `stablePosition`；
6. 内容摘要 `contentDigest`、输出尺寸 `size`；
7. 会影响结果的相关参数 `params`（宽高、颜色/透明、布局约束等）。

### 键示例

下面是 C 可采用的键形状；占位内容需由 C 用真实摘要替换。`kind` 字符串用于区分对象类型，D 不限制其取值。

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
    "kind": "glyph",
    "stablePosition": {"page": 1, "line": 1, "index": 0},
    "contentDigest": "<sha256 of normalized glyph source/material>",
    "size": 12345,
    "params": {"width": 128, "height": 128, "format": "rgba-png"},
}
```

三类对象的差别示例：

| `kind` | `stablePosition` 示例 | `contentDigest` 的主体 | `params` 示例 |
|---|---|---|---|
| `glyph` | 规范化字形或布局位置的稳定标识，如 `{"page":1,"line":1,"index":0,"variant":0}` | 规范化 Unicode 字/字形的摘要 | 宽、高、变体、颜色、透明 PNG 格式 |
| `formula` | 规范化公式块位置，如 `{"page":1,"line":6,"index":0}` | 公式源码（规范化后）及必要渲染素材的摘要 | 宽、高、字号、颜色、PNG 格式 |
| `line-block` | 规范化文档块位置，如 `{"page":2,"line":1,"index":0}` | 按原序拼接的行块文本/公式结果摘要 | 宽、高、边距、公式/图片参数 |

- `stablePosition` 必须是可重跑的稳定逻辑位置或稳定对象标识，不要用 Python `id()`、时间、递增临时序号。若同一字在不同位置可以共享同一张图，应使用字形自身稳定标识而非页坐标；若渲染受具体位置影响，才把位置放进键。
- 改变 `engineVersion`、`assetDigest`、`style`、`seed`、`variant`、`contentDigest`、`size` 或 `params` 会使键改变并自然未命中；不要依赖调用方手动清缓存。
- 不要把时间、进程号、临时目录、绝对输出路径、命中状态或完整日志写进键。
- 末段编辑应只改变受影响块的内容摘要或稳定位置。若所有块都复用整篇文档的摘要，末行修改会让所有块一起失效；应使用按块内容摘要+稳定位置的方式，未变块仍命中。D 的 `timing.py` 以 81 个块、仅改末 3 块验证这一性质。

## 文件格式与一致性

条目位于 `root/entries/<摘要前2位>/<完整64位SHA-256>.bin`。每个文件是一个自校验信封：格式魔数、头部长度、canonical JSON 头（含 `format`、`keyHash`、`size`、`sha256`）和原始字节。

- `put` 在目标同目录写唯一临时文件，写入后 `flush`、`fsync`，再用 `os.replace` 原子发布；临时文件在 `finally` 中清理。发布失败会抛异常，旧目标不会被当作新结果。
- 同一 `Cache` 实例内 `get`/`put` 由可重入锁串行化；Windows 上发布时若遇到读取方占用造成的短暂 `PermissionError`，有界重试 40 次（间隔 5 ms）。仍失败则抛错。
- 读入后校验魔数、头长度/格式、keyHash、payload 长度与 SHA-256。缺失、截断、坏头、错误 keyHash、长度或哈希不符、读取 I/O 错误都按未命中处理；损坏文件在 `get` 中不删除也不改写，其他条目不动。之后对同一损坏键的 `put` 才会原子替换它。
- 无自动删除、淘汰、迁移、加密或压缩。缓存目录由调用方拥有，清理与保留策略由调用方决定。

## 独立计时入口

```powershell
$py = (Resolve-Path 'target-round12/E/venv/Scripts/python.exe').Path
& $py tools/handwriting/cache/timing.py `
  --work target-round17/D/run-001/timing-002 `
  --seed 0 --style C
```

- `--work` 必须是全新目录；工具会创建 `cache/`、每阶段日志及 `timing.json`。只写该目录，不写旧缓存、模型或全局环境。
- 父进程依次启动三个独立的 Python 子进程：`cold`、`warm`、`edit`。合成负载含 60 个 glyph 块、9 个 formula 块和 12 个 line-block 块，共 81 个字节键；`edit` 只改末 3 个 line-block 的内容，稳定位置与其余 78 块不变。
- 每阶段在 `timing.json` 记录整进程墙钟、worker 内部循环秒、启动/收尾近似差、命中/未命中/写入、缓存条数和字节；`psutil` 可用时记录进程树峰值 RSS。`cold` 应 0 命中、81 未命中/写入；`warm` 应 81 命中、0 写入；`edit` 应 78 命中、3 未命中/写入。`semanticsOk=false` 时父进程返回非零并保留现场。
- 读取 `loopSeconds`/`writes`/`hits` 可观察缓存本身；读取 `processWallSeconds` 才包含进程启动。**这是合成缓存块的展示，不是 C 的 Markdown→PNG/PDF 真实端到端测速，也不是字形质量测试。**
- 等 C 冻结 `render.py` 后，A/C 应按本轮 DELIVERY 用独立副本和本 Cache 的 `--cache` 参数跑整稿冷/暖/编辑，逐页解码像素核对，并把整进程时间和 `cacheHits/cacheMisses` 写入清单。D 本轮在接口冻结后检查到 C 尚无冻结引擎，因此没有把合成计时冒充真实联测；整稿实测由 A 补。

## 自测

```powershell
& $py tools/handwriting/cache/selftest.py --base target-round17/D/run-001/selftest-005
```

`--base` 必须不存在；所有测试文件只写其下。测试载荷是三张仅用标准库生成的不同尺寸合法合成 PNG（分别按 glyph/formula/line-block 键存取），另测 bytearray/memoryview/空字节；覆盖 canonical JSON/UTF-8/非法键、摘要文件名与各维度失效、六类损坏（全部按未命中且保留文件/其他条目）、发布失败时保留旧条目与临时文件清理、8 线程并发。运行环境建议设置 `PYTHONDONTWRITEBYTECODE=1`、`PYTHONUTF8=1`、`PYTHONNOUSERSITE=1`。

## 边界

- D 只做缓存，不生成字形、公式或行块，不读取字体/模型，不渲染 PNG/PDF；字节内容由调用方负责，Cache 不验证 PNG 合法性或敏感数据分类。
- 计数是本 `Cache` 实例生命周期内的调用统计；不提供跨进程全局累计或按条目命中排行。
- 没有淘汰/容量压缩、锁文件、GC、加密、跨机同步或迁移工具。进程启动、取消、样式实现和真实引擎耗时归 C/A；D 不实现常驻服务、不轮询。
- 本轮实测只使用合成字节与 D 自有缓存目录；没有读取真实作业、平台资料或私人材料。
