# 第二十一轮 · 准备基线

2027-01-01。两仓 HEAD 见[入口](README.md)。准备前主仓 git status --short 为 45 行，包括规范、任务索引、app、desktop、MOOC 插件、雨课堂与未跟踪旧轮资料。保留原状，不清理、不暂存、不提交、不推送。Study Pilot 原仓已跟踪文件无改动。准备仅变更 AGENTS.md 当前阶段、docs/tasks/README.md 及本轮文档。交付前只读复核相关输入，发现变化先说明，不重置。

固定版 [Study Pilot 0.3.16](https://github.com/RyanRuiLiu/study-pilot/tree/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d)，TypeScript，MIT。沿用[上轮依赖、归属与风险结论](../round20/agent-a/REPORT.md)及现有本机依赖，不在原副本运行写缓存任务。旧实验有单次现场脚本和模型入口，不执行、不解除防重。第十七轮曾读取第三周历史卷 10 题 40 项，可比答案 0。第十九轮第四周存在提交记录但逐次核对缺口仍在。第二十轮详情内各字段匹配、表格行定位 0，不能推断实际记录为空。

下列为准备时相关输入文件的 SHA-256 原始字节摘要。每线核本线输入，A 开工和收尾核全表。未执行开发、测试或账户操作。

```text
8294A230C8274B5B41710603BD2DE88B208777E97CB487E7D0988438E29E40A5  docs/agents/round17/agent-a/REPORT.md
352FA10DAC5576FB97BA7E0C3A0B02EB0C638B8AF57116EE99930CE7CC84978C  docs/agents/round19/agent-a/REPORT.md
D549942F3F90B5471B490446029303B72BCED6170F8EF482B0F0374C5F164880  docs/agents/round20/agent-a/REPORT.md
58C4DE7FA59EF693FFE160542F4577300D6C7F13C394E90E0F92460724AA444E  docs/agents/round20/agent-b/REPORT.md
FEA94078EF52970AF8D6C2841A6CD59A59E072D12E959BF4336FF26358B15EA2  docs/agents/round20/agent-c/REPORT.md
B8FF33F2008986EEB7BC4F2E2AA7F15961E19A3F093836DC2856020371686CF6  docs/agents/round20/agent-d/REPORT.md
98073B8EB6C9D737B93CE091D2EFF70C83E1C68A9D5E076CFB8EB69ADA64242A  docs/agents/round20/agent-e/REPORT.md
04BAB4CBEF3C137B2B98C4ACA5011454A4129864B7F05196658D000956B376BE  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocReview.java
085CEEEEC13A50750BF7649EBFD6AC7C1DBA601B000B3C2911EF72AD32CCCF93  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocReviewDocument.java
E12F2E68BE9F3167D9A0C85535B1CEBF0EFE850A7B4AA5BC9AAAD65A537CB71B  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocExercise.java
9FC9DC0DCAEB58658155ADA9E7139FF7160EA0A9FCFBDF0EAA0C7ED6A01A3651  app/src/main/java/org/quietcampus/app/ReviewVision.java
93F808DD0BA3AED806FB167AFED4F2DF5DABC11306BA7C1025DF49C71AF1B9CD  app/src/main/java/org/quietcampus/app/DeepSeekStudy.java
80BF5A59481A79821501E61BAB82DDDFC284C075C13125EB3F0A2EAD91113AF8  .local/research/study-pilot/packages/platform-mooc/src/review.ts
25D76C0536CDFC3AFAAF640F35B027F1A1F34E5B75F2C3D211A0AC318F19B8C3  .local/research/study-pilot/packages/platform-mooc/src/quiz.ts
BA2C8CD24302877E433535D7D8B7A3098A3958810A09165C85C4FF545662DC88  .local/research/study-pilot/packages/platform-mooc/src/homework-read.ts
C85F9820BD537051F7501B2EA2CDF7CB23915EEA4A87CFBD72871C6D4CB2974A  .local/research/study-pilot/packages/platform-mooc/src/spoc-sync.ts
72640476B088A981488A6FB2B9AB7086A47A72C58FDC421FCD1020FC17052ED7  .local/research/study-pilot/packages/platform-mooc/src/policy/read/inspect.ts
```
