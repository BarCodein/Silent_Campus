package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

import java.util.List;

/** Synthetic-only input for the round-eight handwriting experiments. */
final class R8Sample {
    private R8Sample() {
    }

    static Draft fontCompare() {
        return new Draft("手写字体对照 · 合成样张", """
                ## 高频重复字
                振振振振，平平平平，量量量量，声声声声。
                振动、平衡、重复、位移、速度、能量。
                ## 中文、英文与标点
                中文与 English、0123456789、m/s、Hz、Ω 混排；
                标点：，。；：！？（）【】《》“”‘’——……
                ## 公式保持原样
                行内公式 $x_1^2+y_1^2=r^2$ 与 $v_{\\max}=A\\omega$。
                $$T=2\\pi\\sqrt{\\frac{m}{k}},\\quad \\int_0^T F(t)\\,\\mathrm{d}t=[p(T)-p(0)]$$
                这份合成样张只用于字体对照，不来自任何真实作业。
                """.strip(), Paper.RULED, true, "", List.of());
    }

    /** One paragraph shared by the Java and upstream algorithm comparisons. */
    static Draft sharedBody() {
        return new Draft("",
                "振动、振动、振动，平衡、平衡、平衡。位移随时间变化，速度与加速度相互联系。"
                        + "The quick brown fox jumps over the lazy dog. 频率 2.00 Hz，周期 0.50 s，振幅 0.08 m。"
                        + "水笔起笔轻，收笔慢，横竖撇捺要连贯。",
                Paper.RULED, true, "", List.of());
    }

    static Draft sharedFormula() {
        return new Draft("", """
                位移随时间变化：
                $$x(t)=A\\cos(\\omega t+\\varphi)$$
                周期为：
                $$T=2\\pi\\sqrt{\\frac{m}{k}}$$
                求和与积分：
                $$\\sum_{i=1}^{n}i=\\frac{n(n+1)}{2},\\quad \\int_0^T F(t)\\,\\mathrm{d}t=[p(T)-p(0)]$$
                """.strip(), Paper.RULED, true, "", List.of());
    }
}
