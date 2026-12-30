# 第四轮固定接口与权限

所有路径以项目根目录为准。Java 21，中文沟通，UTF-8，业务时钟显式注入。所有业务改动带离线测试。遵守根协作规范中的平台调研顺序。沿用[选型证据](../../development/references.md)和模块 HANDOFF，版本或权限变化时补齐官方资料、关键源码、许可证、依赖及验证证据。不能把第三方工具接到本人账号。

| 线 | 唯一可编辑源码根 | 构建 Lane | 必须保留的验收类 |
|---|---|---|---|
| B | `app/src`、`desktop/src`、`core/src`、`plugins/dingtalk/src` | main | DingTalkCenterTest |
| C | `plugins/yuketang/src` | yuketang | YuketangDirectoryTest |
| D | `plugins/mooc/src` | mooc | MoocDirectoryTest |

各线另可追加自己的 REPORT 和生成本线测试输出。冻结 domain、plugin-api、storage-sqlite、旧 teaching 模块、全部 POM、构建工具与既有跨模块公开签名。B 不修改教学插件或依赖 C、D 新代码。仓储格式、已有授权、旧进度保持兼容。需要改公共契约时在 REPORT 写出提议、迁移成本和替代路径，由 A 裁决。不同线不在同一个文件配合开发。

## 钉钉

复用 DwsEvents 和 DwsEventSlot 的按账号与类型互斥、范围校验、停订预演和归属复核。不得接管他人的订阅、扩大订阅后本地筛选或替用户暂停原会话。事件只唤醒已绑定会话，原文走受限只读历史。新增从确认时开始，离线回补最多 24 小时。私聊、白名单及时提醒，普通群进简报，黑名单只进收件箱。能确认本人发送时静默，未知时按已有策略，尊重停止、全局开关与隐私。诊断只报固定类别、次数、时长，无身份、原文和命令参数。

## 教学连接器

保持 [CourseConnector](../../../plugin-api/src/main/java/org/quietcampus/api/CourseConnector.java) 及 [第二轮契约](../../development/round2/README.md) 的语义。保留公开无参构造、原 ID、LIVE 只读和 DEMO 隔离。`match(Selection)` 只找候选。核对账号、部署、入口、课程、期次或班级，唯一且获确认后才能 `open(Context)`、`pull`。缺身份、重名、加载不完整或范围改变时返回可辨失败，保留上次成功记录和游标。只有明确空态才可返回空清单。禁止为通过验证放宽到泛域、任意 POST、任意重定向或读写不明的入口。

保留 `MoocConnector.withDiagnostics(BiConsumer<String,Integer>)`、`YuketangConnector.withDiagnostics(BiConsumer<String,Integer>)`。旧阶段和计数按[第三轮约定](../../development/round3/README.md)。两线统一允许以下附加非负计数，缺键表示未观察，不设为成功证据。

- 被拦资源按类型增加 BLOCK_SCRIPT、BLOCK_STYLE、BLOCK_DATA、BLOCK_OTHER，保留原 BLOCK_RESOURCE 等总计数，细分与总数不可相加。BLOCK_METHOD 只在确认方法后另计 BLOCK_POST。
- LOAD_FAILED 只计允许请求的加载失败，不能与政策拦截混记。LOGIN_VISIBLE、SHELL_VISIBLE、LIST_VISIBLE、EMPTY_VISIBLE 各次检查最多记录一次，按可见页面证据判断。
- 默认静默，未知键丢弃，回调异常不影响业务。B 只负责宿主测试入口的固定白名单，C、D 落实各自 DirectorySmoke 的同一白名单。旧宿主会忽略新键，C、D 不必等 B。严禁输出 URL、DOM、身份、标题、报文、异常原文及截图。

## 数据边界

B、C、D 只用合成样本、空白临时浏览器与离线回放，允许查看公开资料。DSH 不读取全库、其他线内容、个人笔记、真实日志、浏览器配置、密钥、会话文件或私有缓存。构建脚本按既有规则读取依赖。所有人不得对外发出真实消息、入课、签到、答题、提交、上传或产生新增费用。

A 在批准开工后仅按既有授权验收。钉钉限当前已确认绑定；教学限指定近代物理 MOOC 公开课、大学物理指定班雨课堂，用已授权专用会话。先审代码和离线证据，目录、清单、恢复分别记录；真实清单按工作区确认，未通过目录不点详情。不访问 SPOC，不取题、不下载附件，不外发给模型。失效登录、扩大范围或外部实际操作均需用户处理。对开发者只反馈去标识化现象与计数。
