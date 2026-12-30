package org.quietcampus.desktop;

import java.util.List;
import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

/** Locally authored examples. Never pull material from a private workspace. */
final class StudyExamples {
    private StudyExamples() {}

    static Draft notebook(String questions) {
        return new Draft("简谐振动   ·   课堂练习", """
                ## 一   由位移求周期
                一质点沿直线振动，位移随时间的变化规律为
                $$x(t)=A\\cos(\\omega t+\\varphi), \\quad A=0.08\\,\\mathrm{m}$$
                已知角频率 $\\omega=4\\pi\\,\\mathrm{rad/s}$，初相位 $\\varphi=0$。
                由一次完整振动对应的相位变化为 $2\\pi$，得到
                $$T=\\frac{2\\pi}{\\omega}=\\frac{2\\pi}{4\\pi}=0.5\\,\\mathrm{s}$$

                ## 二   速度与能量
                对位移求导，可得速度 $v(t)=-A\\omega\\sin(\\omega t)$。
                质点经过平衡位置时，速度的大小达到最大值。
                $$v_{max}=A\\omega=0.32\\pi\\,\\mathrm{m/s}$$
                若质点质量为 $m$，则总能量为
                $$E=\\frac{1}{2}mv_{max}^{2}=\\frac{1}{2}m\\omega^2 A^2$$

                ## 三   检验
                对弹簧振子，$T=2\\pi\\sqrt{\\frac{m}{k}}$。在劲度系数不变时，
                若质量变为原来的四倍，周期变为原来的两倍。
                """.strip(), Paper.RULED, true, questions, List.of());
    }
}
