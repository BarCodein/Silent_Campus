# C、D、A 共同离线样例 v1

这是合成契约，不声称还原站点 DOM。覆盖顺序、身份和读回。C 的基础测试直接用下列 HTML，D 的基础测试按同一数据构造 Sheet，A 用 C 的真实输出交 D。各线从仓库根读取此文档，隔离构建时复制这一份或内联相同常量。额外负例只改各自的副本。

- SourceKey("mooc","demo","sample13")，ItemKey(source,"quiz-13")，QuizInput.Target(item,3,"copy-13")。作业另用 localId="work-13" 和 attemptId="text-13"，revision 同为 3。根节点依次核对来源三字段、条目、修订和批次。页面默认空白未答，无网络。
- 标准样例中题干与选项分别取 data-prompt 和 data-choice 的内部 HTML，纯文本保持原样。标识、控件和隐藏元素不进题面。不可用排序来代替稳定 ID。

~~~html
<main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="quiz-13" data-revision="3" data-attempt="copy-13">
  <section data-q="q7" data-kind="SINGLE"><p data-prompt>二加三等于多少？</p><span data-choice="v8">四</span><span data-choice="v1">五</span></section>
  <section data-q="q2" data-kind="MULTIPLE"><p data-prompt>选出偶数。</p><span data-choice="c6">二</span><span data-choice="c4">三</span><span data-choice="c1">四</span></section>
  <section data-q="q9" data-kind="FILL"><p data-prompt>一分钟有多少秒？</p></section>
  <section data-q="q1" data-kind="OPEN"><p data-prompt>写出路程关系。</p></section>
</main>
~~~

合成答案按原题序为 q7 选 v1，q2 选 c6、c1，q9 写 60，q1 写“路程等于速度乘时间。”。JSON 格式以已有 QuizExchange.instruction() 为准。题序和选项映射只在本机持有，严禁用选项序号充当 ID。测试用 operation 与 requestId 取不同 UUID。必须从控件独立读回 3 个选项、2 个文本值。合格结果由模拟平台记录一次，重复提交不新增记录。

~~~html
<main data-plugin="mooc" data-account="demo" data-scope="sample13" data-item="work-13" data-revision="3" data-attempt="text-13">
  <div data-requirements>用一句话写出匀速直线运动的路程关系。</div>
</main>
~~~

作业取要求的内部 HTML。文本结果固定为“路程等于速度乘时间。”。另测 1 个带公式、图片说明的题干和 1 个缺图题，内容由 C 自选，缺图时不生成可自动执行的全卷。不得把真实页面、题面或凭据粘到样例。
