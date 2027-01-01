# 第二十轮 · 准备基线

2027-01-01。QuietCampus 与 Study Pilot 的完整提交见[入口](README.md)。准备前 git status --short 为 44 行，已有 AGENTS.md、docs/tasks/README.md、主程序、桌面、插件、雨课堂、旧轮未跟踪文档与本地材料。保留全部原改动。准备仅在两个索引新增本轮说明并新增本目录。以下为关键输入原始字节 SHA-256，不包含私人资料。每线核自己的输入，若有变动先辨别来源，不能覆盖或重置。

本机固定副本 .local/research/study-pilot 的已跟踪代码在准备时无变更。原版 [Study Pilot 0.3.16](https://github.com/RyanRuiLiu/study-pilot/tree/3b1d08c8edf0e51658f45ec15ca0fe113db3c31d) 声明 MIT，分发复用须保留上游版权、许可并审依赖。根声明 pnpm 12.4.2，CLI 要求 Node ≥22.18.0。本机发现 Node 26.15.0、pnpm 入口、JDK 25 和旧 .qc/runner-0.3.16/node_modules/vitest/vitest.mjs。准备时未运行工具链，不承诺所有依赖齐全。

复用[旧研究](../../research/study-pilot-runtime.md)的 6 套 93 项上游测试和 5 组合成回放作为历史依据。旧 execute-work 使用了模拟答题函数。不得计为本轮新增结果或实站成功。专用浏览器、账号、模型旧许可均不复用。

```text
100163ccd86be2d8f2d2e1bf223cd82ed05eef86fac07d994f9947882357b296  docs/research/study-pilot-runtime.md
965c35d27401cf6183e30aec66f90aa42dc989b36c5c3738292dbfb1074da3dc  tools/p0/reference/mooc/StudyPilotReplay.mjs
5ad0115d14e07efef69a9240a0cd1637078cd9773b8f652748c19514b365ad81  tools/p0/reference/mooc/verify-study-pilot.ps1
352fa10dac5576fb97ba7e0c3a0b02eb0c638b8af57116ee99930ce7cc84978c  docs/agents/round19/agent-a/REPORT.md
9fc9dc0dcaeb58658155ada9e7139ff7160ea0a9fcfbdf0eaa0c7ed6a01a3651  app/src/main/java/org/quietcampus/app/ReviewVision.java
93f808dd0ba3aed806fb167afed4f2df5dabc11306ba7c1025df49c71af1b9cd  app/src/main/java/org/quietcampus/app/DeepSeekStudy.java
aaf9a78c64c94f0ac9ce9504ba50a490d43530ff5921e8a9990c1228069a8c82  app/src/main/java/org/quietcampus/app/LiveMoocExercise.java
e12f2e68be9f3167d9a0c85535b1cebf0efe850a7b4aa5bc9aaad65a537cb71b  plugins/mooc/src/main/java/org/quietcampus/mooc/MoocExercise.java
8df1e1ac2c32ebc91a7c27f2e84503e4417d77d0c09010a28dd8dc80c41af765  .local/research/study-pilot/package.json
f84f22254ac25ece5dd97f154accd6cb1809d4737f9a0365805239ee7f4c3593  .local/research/study-pilot/pnpm-lock.yaml
f258d806ed08e0d8784924f27919cd3466a39cca3c5260cdb4fd961a9b015b39  .local/research/study-pilot/apps/extension/wxt.config.ts
a28bab5f20700ac5c0f4010f6dc3bfb27d161fe16aae6b23cc4476866716c0de  .local/research/study-pilot/apps/cli/package.json
```
