package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

import java.util.List;

/** Fully synthetic material for the round-seven rendering comparison. */
final class R7Sample {
    private R7Sample() {}

    static Draft note() {
        return new Draft("合成排版实验   ·   手写风格对照", """
                ## 一   位移与相位
                一质点沿水平直线做简谐振动。
                为了对照段落重排，这里把同一段中文
                在较短的源码列宽处预先换行。
                基线会保留每一次源码换行，
                候选会先合并连续普通行，
                再按纸张宽度重新排版。
                位移随时间的变化规律为
                $$x(t)=A\\cos(\\omega t+\\varphi), \\quad A=0.08\\,\\mathrm{m}$$
                已知角频率为 $\\omega=4\\pi\\,\\mathrm{rad/s}$，
                初相位为 $\\varphi=0$。
                一次完整振动对应的相位变化是 $2\\pi$，
                所以周期为
                $$T=\\frac{2\\pi}{\\omega}=\\frac{2\\pi}{4\\pi}=0.5\\,\\mathrm{s}$$

                ## 二   Velocity and energy
                The synthetic particle reaches maximum speed
                at the equilibrium position. 速度大小为
                $$v(t)=-A\\omega\\sin(\\omega t), \\quad v_{\\max}=A\\omega=0.32\\pi\\,\\mathrm{m/s}$$
                若质点质量为 $m$，则总能量为
                $$E=\\frac{1}{2}mv_{\\max}^{2}=\\frac{1}{2}m\\omega^{2}A^{2}$$
                This English paragraph is deliberately
                hard wrapped at several ordinary source lines.
                The baseline shows each fragment separately.
                The candidate joins those lines and lets
                the page width decide where to wrap.

                ## 三   根式与弹簧振子
                对弹簧振子，周期可以写成
                $$T=2\\pi\\sqrt{\\frac{m}{k}}$$
                在劲度系数保持不变时，
                若质量变为原来的四倍，
                周期变为原来的两倍。
                这段说明在两种样张中都保留，
                只改变普通段落的软换行处理。

                ## 四   上下标与导数
                位移对时间的导数为速度，
                速度对时间的导数为加速度：
                $$v=\\frac{\\mathrm{d}x}{\\mathrm{d}t}, \\quad a=\\frac{\\mathrm{d}v}{\\mathrm{d}t}=-\\omega^{2}x$$
                其中 $x_{\\max}=A$，$v_{\\max}=\\omega A$，
                且 $a_{\\max}=\\omega^{2}A$。
                这些上下标都是合成材料，
                不来自任何真实作业或真实账号。

                ## 五   相位与初值
                当 $t=0$ 时，由 $x_0=A\\cos\\varphi$
                和 $v_0=-A\\omega\\sin\\varphi$ 可确定振幅
                与初相位。以下两式只用于检查
                分式、根式和上下标是否仍然完整：
                $$A=\\sqrt{x_0^{2}+\\frac{v_0^{2}}{\\omega^{2}}}$$
                $$\\tan\\varphi=-\\frac{v_0}{\\omega x_0}$$

                ## 六   版面观察
                第一页应包含标题和第一部分，
                后续小节跨越页边界继续输出。
                如果候选合并有效，同样内容所需的
                普通文本行应当更少，阅读更连贯。
                本段英文用于观察词间空格：
                A soft line break in Markdown is not
                a paragraph boundary; it is a source
                formatting convenience. The next line
                continues the same paragraph.
                这一段没有新增 Markdown 语法，
                只是把普通行连接起来再由现有
                排版器按纸宽换行。

                ## 七   保留与限制
                候选不解析加粗、表格或 HTML，
                这些语法仍按既有实现原样处理。
                公式行、列表和标题不会被合并，
                空白检查与严格公式错误保持不变。
                这份材料只用于离线比较，
                不包含真实姓名、题号或答案。

                ## 八   高频重复字与混合字符
                高频重复字对照：振振振振，平平平平，
                量量量量，声声声声；再写振动、振动、
                振动，平衡、平衡、平衡，重复、重复、
                重复。中文标点：，。；：！？（）【】《》“”‘’——……
                The quick brown fox jumps over the lazy dog.
                0123456789 m/s、Hz、kg、Ω。
                Amplitude 振幅 A=0.08 m；frequency 频率 f=2.00 Hz；
                phase 相位差 Δφ=π/3，角频率 ω=4π rad/s。
                希腊字母：α β γ δ θ λ μ π ρ σ φ ω Γ Δ Θ Λ Ξ Π Σ Φ Ψ Ω。
                括号对照：(圆括号) [方括号] {花括号} （全角括号）【方头括号】。
                上标与下标：$x_1^2+y_1^2=r^2$，$v_{\\max}=A\\omega$，
                $a_{\\max}=\\omega^2 A$，$-\\omega^2 x$ 的负号保持可辨识。

                ## 九   嵌套公式与积分
                先看嵌套分式与根式：
                $$G(s)=\\frac{\\frac{a_0}{b_0}}{\\sqrt{\\frac{c_0}{d_0}}}=\\frac{a_0d_0}{b_0\\sqrt{c_0d_0}}$$
                再看求和、积分与括号：
                $$\\sum_{i=1}^{n}i=\\frac{n(n+1)}{2}, \\quad \\int_0^T F(t)\\,\\mathrm{d}t=[p(T)-p(0)]$$
                $$T=2\\pi\\sqrt{\\frac{m}{k}},\\quad v_{\\max}=A\\omega=0.32\\pi\\,\\mathrm{m/s}$$
                以下文字只用于把合成材料延长到更多页：
                每一段都只含合成词句，不来自任何真实作业。
                长段落在两版中承担相同的分页角色，
                公式、行距、纸张和字体均保持固定。
                这一段结束以后，下一个标题仍在同一份合成稿中。

                ## 十   结语
                这份材料用于比较正文风格、公式风格与字体。
                所有句子和公式都由本地编写，不含真实题目。
                任何候选都可以关闭，关闭后应回到无扰动原版。
                页面、公式与结果均留在本机离线目录。
                """.strip(), Paper.RULED, true, "", List.of());
    }

    static Draft fontSpecimen() {
        return new Draft("字体对照   ·   合成样张", """
                ## 中文、英文与标点
                振振振振，平平平平，量量量量，声声声声。
                中文与 English、0123456789、m/s、Hz、Ω 混排；
                标点：，。；：！？（）【】《》“”‘’——……
                ## 希腊字母、括号与公式
                α β γ δ θ λ μ π ρ σ φ ω Γ Δ Θ Λ Ξ Π Σ Φ Ψ Ω
                数学符号：± × ÷ ≤ ≥ ≠ ≈ → ∞ ∂ ∑ ∏ ∫。
                (圆括号) [方括号] {花括号}；上标 $x_1^2+y_1^2=r^2$，
                下标 $v_{\\max}=A\\omega$，负号 $-\\omega^2 x$ 保持可辨识。
                $$T=2\\pi\\sqrt{\\frac{m}{k}},\\quad \\int_0^T F(t)\\,\\mathrm{d}t=[p(T)-p(0)]$$
                """.strip(), Paper.RULED, true, "", List.of());
    }

    static Draft matrixStress() {
        return new Draft("合成压力样本", "第一行正常\n$$\\begin{bmatrix}a&b\\\\c&d\\end{bmatrix}$$\n第三行正常",
                Paper.RULED, true, "", List.of());
    }

    static Draft casesStress() {
        return new Draft("合成压力样本", "第一行正常\n$$\\begin{cases}x,&x>0\\\\-x,&x<0\\end{cases}$$\n第三行正常",
                Paper.RULED, true, "", List.of());
    }

    static Draft unsupportedCommand() {
        return new Draft("合成压力样本", "第一行正常\n第二行含 $\\unknown{x}$。\n第三行正常",
                Paper.RULED, true, "", List.of());
    }

    static Draft missingGlyph() {
        return new Draft("合成缺字样本", "第一行正常\n第二行含 🧿 标记\n第三行正常",
                Paper.RULED, true, "", List.of());
    }

    static Draft modifiedLastParagraph(Draft source) {
        String extra = """

                ## 十一   末段改写对照
                这一段在原文末尾追加，用来检查未重排前文是否保持稳定。
                末段改写只增加新的合成词句，不改变前面的段落标识。
                如果页码总数发生变化，前文正文仍应在相同位置输出。
                每一行都是固定合成内容，没有真实姓名或真实题目。
                第一行附加说明只用于延长末段。
                第二行附加说明只用于延长末段。
                第三行附加说明只用于延长末段。
                第四行附加说明只用于延长末段。
                第五行附加说明只用于延长末段。
                第六行附加说明只用于延长末段。
                第七行附加说明只用于延长末段。
                第八行附加说明只用于延长末段。
                第九行附加说明只用于延长末段。
                第十行附加说明只用于延长末段。
                第十一行附加说明只用于延长末段。
                第十二行附加说明只用于延长末段。
                第十三行附加说明只用于延长末段。
                第十四行附加说明只用于延长末段。
                第十五行只作最后的页数核对。
                """;
        return new Draft(source.title(), source.body() + extra, source.paper(), source.handwriting(),
                source.questions(), source.answers(), source.requirements(), source.reviewed(),
                source.quizFingerprint());
    }
}
