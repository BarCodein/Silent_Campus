# 第十七轮 · 写入边界与接口

先读[本轮状态和许可](README.md)。每线只写 agent-本线/REPORT.md、以下目录中的必要文件及 target-round17/大写线名/全新运行号/ 内的构建、缓存、日志与合成产物。独立设置临时目录及 HOME、TeX、Python 缓存，禁止写旧目录、他线工作树和全局环境。跨线联测取已宣布版本复制到自己运行目录。禁止改 POM、公共契约、数据库结构、旧 P0 及旧轮样稿。源码 UTF-8，路径相对仓库。

| 线 | 源码职责 |
|---|---|
| A | app/src 中模型适配、单次调试宿主、手写进程调用和相关测试，本轮文档与集成记录 |
| B | plugins/mooc/src 的历史卷图文提取及定向测试 |
| C | tools/handwriting/engine/ 下的渲染与命令入口 |
| D | tools/handwriting/cache/ 下的缓存和性能复测 |
| E | tools/handwriting/layout/ 下的文档解析及分页 |

## MOOC

保留所有既有签名和只读、观察、执行隔离。B 提供 org.quietcampus.mooc.MoocReview，静态 read(CourseConnector.Context, RawItem, BiConsumer<String,Integer>) 返回嵌套类型 Batch，沿用 InputFailure 与 InterruptedException。只复用一次历史「查看」会话，不能先跑旧入口再开第二窗。Batch 只提供 questions() 和本地 compare(Map<Integer,String> predictions)，另实现 AutoCloseable 释放内存。

- questions() 返回 List<Question>，嵌套 record Question(int index, List<Part> prompt, List<List<Part>> choices)。index 为原卷 0–9，每题四项保持网页次序。Part(String text, byte[] png) 二选一，另一项为空字符串或空数组，按原位置交错。文字公式优先保真，图片为重新编码的去标识 PNG。列表和字节防御性复制，所有敏感对象打印时隐藏内容。
- compare 只接收按原题号给出的 A–D，返回 Score(int comparable, int correct)。只比较官方明确标示且能唯一对应选项的标准答案，缺失、不可辨和冲突排除。标准答案仅由 B 的本地比较器持有。不通过题目、日志、异常、模型请求或返回对象泄露答案表。
- A 只使用 questions() 建模。针对同题不同位置的图片，给出相对题号、题干或选项的对应关系。使用现有 deepseek-flash 的 text 与 image_url 内容块，图像仅用内联 data URL。一次返回完整题号映射。适配图文请求大小，保留纯文字入口，禁止将 Base64 长度当图片 token 数。仅接受十题完整且题号不重不漏、选项合法的结果。下游在无网本地重建空白试卷核对图文与原序。
- A、B 先按以上签名并行，B 首个可编译版本记录 READY_API 和文件摘要。A 用合成数据验证接口，实站只用复核后的版本。作答页另走既有 observeThirdWeekEntry，不经过模型或自动委托。

## 手写

A 调用 C 的 render.py，参数为 `--input 稿件.md --out 新目录 --seed 0 --style C --cache 可写目录`，Python 解释器和依赖由本机配置提供。默认 C，允许 A/C/E。成功退出 0，输出 page-1.png 起连续编号、document.pdf 和 manifest.json。清单含 engine、style、seed、inputSha256、pages（有序文件名）、hanCount、formulaCount、imageCount、fallbacks（行号与原因）、cacheHits、cacheMisses、wallSeconds。失败非零，报告阶段和行号，禁止覆盖旧结果或冒用成功。宿主只接受本次目录下的常规文件。

- E 提供 layout/document.py 的 parse(text) 和 paginate(rows, width=1536, height=2048)。parse 返回有序 dict 列表，字段 id、line（从 1 起）、kind（h1/h2/text/math/image）、value（文字、公式源码或相对图路径）。C 渲染后给每行唯一 id，传 rows 列表，字段 id、kind、width、height，尺寸均为实际像素。E 返回按页分组的列表，每页为有序 dict 列表，各含 id、x、y、width、height，坐标为左上角。左右边距 120，上下 112，正文可用宽 1296，C 负责按实测宽度断行，E 保持公式与图片比例。
- D 提供 cache/store.py 的 Cache(root)，get(key) 返回 bytes 或 None，put(key, data) 写入 bytes。key 为 JSON 可表示的 dict，含版本、引擎、样式、素材摘要、种子、稳定位置、内容摘要、尺寸与相关参数。C 传入透明 PNG 字节及完整键，D 规范化、隔离、校验和原子落盘。随结果保存命中计数。D 只用自己创建的缓存，不能把上轮预热算作冷启动。
- 依赖从 tools/handwriting 根按 layout.document 与 cache.store 导入，不改全局搜索路径。D/E 报 READY_API 后冻结该版。C 暂缺接口可用自己的临时样例验证，最终由 C 或 A 联测真实三件套。不允许正式组件导入 tools/p0 或调用旧实验脚本，不复制第三方代码或模型入仓。
