# 第十四轮同一输入

## MOOC

合成页沿用[上轮辅助对照](../round13/agent-b/REPORT.md)的匿名结构。自行用合成值覆盖不同周次的 6 测验、6 作业，12 个截止、个人状态均未知，只有 10 个标题含「单元」。再用增量稿修改一条截止，一条显式已交，一条只出现互评截止。使用稳定 ID，增加同名异期对照。12 是固定样例的验收值，实站按当天可见块和完整性证据判断，不能硬编码。不得复制真实页面、账号、任务数据或地址参数。

## 中文与数学

固定采用以下五行，修正上轮物理表述。保留逐行顺序和所有重复字。C、E 同版主样采用下列中文和[统一九式](../../../tools/p0/formula-r13/inputs/unified-formulas.json)中的 x-of-t、v-max、amplitude、acceleration、period。前三行后穿插前四式，第四行后放周期式，最后一行收尾。其余四式另做压力对照。禁止静默漏符号或将公式转为不等价输入。D 只计汉字，以下五行连写为一组，重复组用于热缓存。未获运行权限可只用[第十三轮原样张](../round13/agent-e/REPORT.md)做对照并标出文字差异。

~~~text
简谐运动
质点沿水平直线振动
经过平衡位置时速率最大
加速度方向与位移方向相反
周期由质量和劲度系数决定
~~~

基线使用上轮本机 PenGPT-Chinese 5.2M，CPU、seed 0、温度 0.7。写明每次是否冷启动、是否含排版和磁盘写入。既有 [PenGPT 脚本](../../../tools/p0/formula-r13/Render-PenGPT-Lines.py)、[公式脚本](../../../tools/p0/formula-r13/Render-Md2Handwriting.py)及[依赖路径](../../../tools/p0/formula-r13/README.md)只读参考，不可让脚本默认输出覆盖旧目录。

各线运行目录内部用相对路径引用。D 的 metrics.json 至少记录 mode、inputSha256、seed、threads、requestedChars、uniqueChars、renderedChars、failedChars、cacheHits、elapsedSeconds、peakRssMiB、outputBytes。额外单列模型加载、首次生成、命中查询、实际绘制与导出耗时，未测填 null。吞吐按完整可用字次除以对应墙钟。不得删掉失败字后声称全量成功。
