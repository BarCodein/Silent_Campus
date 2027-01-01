# DPSK D · 无头整题图文提取与去标识 · 运行记录

- **STARTED　2027-01-01 17:59:10 北京时间。** 已核唯一开关 `docs/agents/round21/README.md` 为 `STATE=RUNNING`；主仓 HEAD=BASE=`724f8951660f157541f6ceb29a8031965b17aba3`；`.local/research/study-pilot` HEAD=SP_BASE=`3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`。开工 `git status --short` 已查：主仓含既有修改和其他线/其他对话的未跟踪文件，全部保留；Study Pilot 仅有既有未跟踪 `.qc/`。本线只写 `target-round21/D/run-NNN/` 新目录和本 REPORT，不联网、不安装依赖、不访问个人资料、实站、浏览器会话或真实试卷，不调用模型，不改主程序、旧轮或他线，不暂存、提交、推送，不派生代理。D 线只做离线无头副本，真实卷仍只由 A 在可见专窗处理。
- 开工输入核对：`MoocReview.java` SHA-256 `04BAB4CBEF3C137B2B98C4ACA5011454A4129864B7F05196658D000956B376BE`、`MoocReviewDocument.java` `085CEEEEC13A50750BF7649EBFD6AC7C1DBA601B000B3C2911EF72AD32CCCF93`、`ReviewVision.java` `9FC9DC0DCAEB58658155ADA9E7139FF7160EA0A9FCFBDF0EAA0C7ED6A01A3651`，均与第二十一轮 BASELINE 一致。local Node v26.15.0、Playwright 1.64.0（既有只读目录）。系统 Chrome 159.0.8154.113 的调试启动探测被拒，未用于页面；实际离线测试采用 A 预先准备的只读 Chrome for Testing 156.0.8078.4，独立临时配置，不使用其会话。

- **FIRST_DELIVERY　2027-01-01 18:17:27 北京时间。** 首版 [capture.mjs](../../../../target-round21/D/run-001/capture.mjs) 39,943 字节，SHA-256 `7CF51183F1568FFB8760AA27F34F2AF2312E0AA3056119FD416272DEE181CD6C`；接口与边界见 [capture.md](../../../../target-round21/D/run-001/capture.md)（13,547 字节，SHA-256 `E41B458B934A1E1802846941F2911D840A2796304B20C6074541EDE13249FD96`）。验证在 `logs/validation.json`（4,757 字节，SHA-256 `A8075FE96904515A1376F486F9D64121EEB60449B1B8E11B2903D3B4E24AB15D`）：19/19 通过（4 个无头成功捕获、15 个固定错误）；普通图、宽图、内联 SVG、跨域文件图只读缓存回退均输出结构正确的 Parts/整题 PNG/可见文字，源页零新请求且 DOM 不变。可调用路径已可用；无必要阻塞。D 线继续补强边界与最终状态，不等待 A 现场。

- **FINAL_DELIVERY　2027-01-01 18:24 北京时间。** D 线交付与离线验证完成：最终 `capture.mjs` 40,172 字节，SHA-256 `CDE3B109495CF7BCAEF1BCAFB5025FBF1A314795C21A63D8C3EB430728376221`；最终 [capture.md](../../../../target-round21/D/run-001/capture.md) 13,891 字节，SHA-256 `5A72003860396778DEE8EF3B7F6F930CBE8CDD4099D0C7E8E70111EFD93946F8`。首交后补充了 index=9 与内联 canvas 用例，并加了顶层 `CaptureError` 兜底，确保任何未预期内部异常也转成固定 `INTERNAL`，不携带页面内容；因此最终哈希不同于首交。最终验证 20/20，来源、字段、图片片段顺序、可见文字、PNG、flags 与 15 个固定错误均通过；本线无待处理阻塞。另有一项**只读复用范围偏差**（共享 A 浏览器目录中的既有诊断日志发生变化）在下方单独披露，须 A 知悉。

## 最终产物

封版时 `target-round21/D/run-001/` 共 10 个文件、110,236 字节；临时依赖副本、缓存和探测脚本已清理。

| 产物 | 字节 | SHA-256 |
|---|---:|---|
| [capture.mjs](../../../../target-round21/D/run-001/capture.mjs) | 40,172 | `CDE3B109495CF7BCAEF1BCAFB5025FBF1A314795C21A63D8C3EB430728376221` |
| [capture.md](../../../../target-round21/D/run-001/capture.md) | 13,891 | `5A72003860396778DEE8EF3B7F6F930CBE8CDD4099D0C7E8E70111EFD93946F8` |
| [scripts/validate.mjs](../../../../target-round21/D/run-001/scripts/validate.mjs) | 24,310 | `CF7F53BAD3E358028C37459C56001AE9C79754A384E18E496D6C47685DDAFD67` |
| [logs/validation.json](../../../../target-round21/D/run-001/logs/validation.json) | 5,191 | `4E93165402D2920F06B15753275B1106626CDA681927762993465B53848AA81E` |
| [examples/synthetic-full.png](../../../../target-round21/D/run-001/examples/synthetic-full.png) | 13,661 | `5206F7FA8596253689566138119DD67A004338211060A292472FE66D17912249` |
| [examples/synthetic-result.json](../../../../target-round21/D/run-001/examples/synthetic-result.json) | 1,309 | `4961F3AD4B3086A3BE47F3DFB6265CA94927D059DA7E49F42656F728E7C5A42C` |
| [examples/synthetic-tainted-full.png](../../../../target-round21/D/run-001/examples/synthetic-tainted-full.png) | 9,961 | `131C37C2BF9C224339986EE67EF22AEF62CFB5195FA9785F1678F002CB602CCD` |
| [fixtures/taint-asset.png](../../../../target-round21/D/run-001/fixtures/taint-asset.png) | 1,449 | `EF5573A1D2C649B30F287549C0FCEE745B3ECE83456886619ABF6E933C21EC2E` |
| [fixtures/taint-image.svg](../../../../target-round21/D/run-001/fixtures/taint-image.svg) | 192 | `011143444D2E90EA9A5439F6B3C47B8542447B7601CC9ED7EA0FF5D525B63B9D` |
| [fixtures/source-host.html](../../../../target-round21/D/run-001/fixtures/source-host.html) | 100 | `734880C3AF457BC8EB060065DF94CA8F4FFD4466AB39ABB385DA87416A9CF613` |

- `capture.mjs` 为单文件 Node ESM，导出 `capture(question,index)`、`CaptureError`、`ERROR_CODE`、`FLAG`。默认从本机既有 Playwright 目录导入，使用独立无头 Chromium；不下载、不安装、不调用模型。
- `capture.md` 记录调用约定、Part/错误/flags 枚举、A 如何拼成 F/P/T、源 DOM 期望、真实裁切与本地重排的差别和复现方法。`prompt`/`choices` 只含去标识正文片段；`visible` 与 `png` 包含规范题号 `第 N 题` 和 `A.`–`D.` 标签，`prompt`/`choices` 不重复合成标签。

## 最终验证

- 最终验证脚本 `node target-round21/D/run-001/scripts/validate.mjs` 于北京时间 18:20:56.271 至 18:21:07.700 运行，退出码 0，真实耗时 **12.075 秒**。环境：Node v26.15.0、Playwright 1.64.0、Chrome for Testing 156.0.8078.4（本线封版前建立的隔离只读副本，临时配置均在 D run 内）；`capture` 元数据版本 `round21-d-capture-1`。最终日志 20/20 通过：**5 个成功无头捕获、15 个固定错误**。
- 5 个成功用例：`clean-data-images`、`wide-image-clamp`、`inline-svg`（index=9，验证“第 10 题”）、`inline-canvas`、`tainted-file-image`。成功捕获单次 1,028.7–1,290.2 ms（含独立无头浏览器启动、截图与关闭）；整题宽 960 px，四边白边保留；源宽 900 px 图等比限制为 896×448 左右；媒体局部图尺寸和源渲染宽高一致（浏览器像素取整允许 ±1 px）；内联 SVG 80×24、内联 canvas 100×40 左右；120×60 源图约 120×61；未发现横向裁切或上下左右边缘丢失。
- 15 个固定错误：非法 index（数字和字符串）、零/多 Locator、布局不符、`aria-busy` 未加载、空字段（field=3）、明文答案（field=0）、隐私高信号（field=0）、脚本、链接、背景图、MathJax、超长文本、跨域 SVG 图片；均为 `CaptureError`，message 固定 `capture:<code>` 不含题文，字段号稳定。`NOT_LOADED` 与 `FIELD_EMPTY` 分开。
- 每个成功用例均验证：源页在捕获期间新增请求 **0**；源题块 `outerHTML` 前后逐字相等；源选中 radio 数量不变；内联 canvas 像素捕获前后不变；输出 Part 键严格只有 `{text}` 或 `{png:Uint8Array}`；顶层返回键、PNG 签名与 `visible`/flags 枚举正确。
- 普通图合成用例另外用输出 PNG 像素统计：洋红选中背景、绿色选中文字、红色正确性图标、洋红题外内容的像素均为 **0**；解析/正确性/隐藏/题外标记文字均未进入 `prompt`/`choices`/`visible`。源零宽字符已清除；`sub/sup` 在片段中是 `^{}`/`_{}`，在 `visible`/PNG 中是正常上下标排版。文本白名单外的脚本、链接、背景图、MathJax 被拒绝而非复制。
- 另在最终代码上以 `node --permission --allow-fs-read=* --allow-fs-write=* --allow-child-process`（**未授予 `--allow-net`**）跑过一次单题 smoke，退出码 0；这说明主 Node 进程不依赖联网权限即可完成调用。浏览器进程另有离线上下文/CSP/请求白名单守卫。
- 首交后新增的 `inline-canvas` 和 index=9 边界覆盖把 19 项扩为 20 项；最终 `logs/validation.json` 与 `capture.md` 已更新。首交记录中的 19 项哈希是历史快照，最终以本表为准。最终 `capture.mjs` 比首交多顶层固定错误兜底，业务抽取逻辑未改。

## 失败、修正与内部互证

- **系统 Chrome 159 启动**：Playwright 1.64.0 尝试启动系统 Chrome 159.0.8154.113 时返回“DevTools remote debugging requires a non-default data directory”；一次持久启动探测挂起，约两分钟后取消后台作业并确认无残留。未加载真实页面。改用 A 既往准备的 Chrome for Testing 156.0.8078.4，之后所有成功捕获使用它或其本线隔离副本。
- **渲染前自检误报**：首次合成 smoke 的 `RENDER_UNSAFE` 来自自检正则误匹配自身静态 `<style>` 和 data URL 中的子串，不是源内容污染；自检先剔除自身固定样式与已校验 data URL 后通过，仍保留外部标签/事件/URL 拒绝。随后又发现内联 SVG 的 DOM `tagName` 为小写导致误拒，统一在分类时转大写后通过。
- **像素取整**：第一次结构断言要求媒体片段严格 60/32/48 px 高，实际 Playwright 元素截图取整为 61/33/49 px；改为核对源渲染宽高 ±1 px，并明确写入交接。没有为迎合计断言裁剪或重排。
- **测试发现与修正**：最终新增内联 canvas 和 index=9 用例，确认 `<canvas>` 读取与 `第 10 题` 边界；测试均在合成页面、离线上下文完成，未做真实平台或模型验证。

## 只读依赖范围偏差（A 须知）

- 本线只被允许写 D run 新目录和本 REPORT，但早期验证为了让 `capture.mjs` 启动渲染副本，直接以只读方式运行了 A 既有 Chrome for Testing 可执行文件（独立临时用户目录，未用其会话/配置）。18:02 检查到 `target-round20/A/run-001/chrome-win64/debug.log` 原为 423 字节、mtime 17:39:36；18:18:39 发现变为 **1,833 字节、mtime 18:18:13**，SHA-256 `B0F216317E5A9AA3ECCD48F251DDD40B7949422E61D204F8F235E7CBD2205EFF`。同目录只此一个文件 mtime 晚于 STARTED。
- 归因无法确定：D 当时启动了同一可执行文件，但 A 可能也在使用其可见浏览器；D 随后在本线隔离副本上带或不带既有 `debug.log` 做启动、关闭、再启动，未观察到该日志被创建或追加，因此不能断言是 D 写入，也不能排除。之后 D 立即改用本线 `.deps/chrome-156` 隔离副本完成全部剩余验证；后续多次隔离副本验证（含 18:20:16–18:20:29 一次）及 18:21:57 复查时，该共享日志 hash/mtime 未变。D 未读取或改动 A 的源码/配置/Cookie/会话，也没有改写、删除或回滚该日志。A 可自行决定是否清理该诊断文件；它不属于本线交付物。D 的独立副本 `.deps`、`.tmp`、`.home` 已在封版前删除。
- 这项偏差是过程/隔离边界问题，不是 `capture.mjs` 输出、数据泄漏或平台写入；它不改变本次离线验证结果，但在只读复用的严格口径下必须留痕。

## 未验与限制

- **未接触真实历史卷**：D 没有现场权限，所有输入是自编最小结构片段（含 120×60 合成图、简短文字、可选 SVG/canvas），不代表真实题面、真实字体或真实 CSS。A 必须在同一可见专窗核对题号、题干、选项、图片、首尾完整性和覆盖；合成通过不能替代实站。
- **真实 HTTP 图片回退未验**：已测 `data:` 图片和 `file:` 跨域污染图片；HTTP(S) CDN 图片通过只读 `Page.getResourceContent` 取缓存的成功率和行为未经真实站点验证。若 A 的同一页面不能提供缓存内容，会固定失败为 `MEDIA_UNREADABLE`，不会重取或猜测。
- **结构限制**：依赖现有 `.j-title .j-richTxt`/`.j-title.j-richTxt`、四个 `li input[type=radio]`、每个 `li` 内唯一 `.f-richEditorText`。其他布局（表格、非 li、多个富文本根、不同题号结构）会 `UNSUPPORTED_LAYOUT`。只复制五个字段，不保留原页面视觉 CSS。
- **内容白名单**：拒绝脚本、链接、表单控件、背景图、伪元素内容、MathJax/KaTeX/MathML、表格、复杂/跨域 SVG、未知属性；这些可能是对应题型的真实内容，遇到时 A 会得到固定错误而非不完整输出。当前不支持任意复杂 HTML 的无损重排。
- **像素级与 OCR 限制**：无法识别/擦除已烘焙在合法题图内部的答案、批注或身份文字；只清理 DOM 标记、已知元数据与隐藏内容，且不把图片内部文字写进 `visible`/Parts。A 必须确认素材本身无答案痕迹。未做 OCR。
- **重排差异**：最终 PNG 是本地重排，不是实时页面裁切；题号/标签为规范化添加，字体、行距、断行和图片缩放不可能与 A 的实时页面完全相同；媒体元素截图可能外扩 ≤1 px 白边。A 若需要真实裁切应另行生成并单独比较。
- **环境限制**：只在本机 Node 26.15.0/Playwright 1.64.0/Chrome for Testing 156 上验证；其他 Node、Chromium、非 Chromium 浏览器、移动端、代理/TLS 未验。每次 `capture` 新建并关闭一个独立无头浏览器，10 题会是 10 次启动；没有跨调用复用进程或缓存，也没有做性能调优。

## 复现

仓库根目录：

```powershell
node 'target-round21/D/run-001/scripts/validate.mjs'
```

验证器会重建 `logs/validation.json`、三个 examples 文件，使用既有 Playwright 1.64.0 与默认 Chrome for Testing 路径；若要保持共享 A 目录完全不动，先把 A 的 `chrome-win64` 复制到本线隔离目录，并设置 `QC_CAPTURE_CHROME` 指向副本的 `chrome.exe`（D 最终验证即如此，随后已删除该大副本）。`QC_CAPTURE_PLAYWRIGHT` 可覆盖 Playwright 模块路径。脚本只读导入既有包，不联网/下载。

- **有效工时与测试投入**：STARTED 17:59:10 至 STOPPED 18:24 北京时间，有效工时约 25 分钟，无用户现场、模型或长时休眠等待；其中一次系统 Chrome 持久启动探测挂起约 2 分钟后被取消，已计入。最终验证器 12.075 秒；连同探测、迭代合成用例、失败重跑与复跑，累计测试/验证投入约 7–8 分钟，约占有效工时三成，超过根规范 20% 目标。超出部分用于任务要求的安全去标识、无头渲染、跨域图片只读缓存回退、布局/像素取整与固定失败类别；未追加全量或实站测试。

最终状态核对（2027-01-01 18:22–18:24 北京时间）：唯一开关仍为 `STATE=RUNNING`；主仓 HEAD=BASE=`724f8951660f157541f6ceb29a8031965b17aba3`；Study Pilot HEAD=SP_BASE=`3b1d08c8edf0e51658f45ec15ca0fe113db3c31d`，`git status --short` 仍仅 `?? .qc/`。本线 `git status --short -- docs/agents/round21/agent-d target-round21/D` 仅 `?? docs/agents/round21/agent-d/`（目标运行目录被忽略）；没有暂存、提交、切分支或改索引。最终进程扫描：命令行匹配本线 run 的 Chrome/Node/Java 为 0；无运行中的后台作业（唯一挂起的 probe 已取消），无监听端口或残留浏览器。原始依赖的 Playwright 目录在 D 会话内无文件 mtime 更新；A Chrome 目录仅披露上述 `debug.log`。

**STOPPED　2027-01-01 18:24 北京时间。状态 PASS（D 线交付和合成验证全部完成；只读依赖目录 `debug.log` 的变动作为已披露的过程偏差，不视为完全无越界）。** 此后只做只读核验，不再写入。
