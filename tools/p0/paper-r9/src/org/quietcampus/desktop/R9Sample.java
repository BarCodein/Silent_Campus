package org.quietcampus.desktop;

import org.quietcampus.desktop.WorkspaceStudy.Draft;
import org.quietcampus.desktop.WorkspaceStudy.Paper;

import java.util.List;

/** Synthetic-only round-nine material. The physics draft matches the round-eight baseline. */
final class R9Sample {
    private R9Sample() {
    }

    static Draft physics() {
        return new Draft("大学物理作业　·　弹簧振子的运动", """
                光滑水平面上，一端固定的轻弹簧连着小物块。
                已知 $m=0.50\\,\\mathrm{kg}$，劲度系数 $k=50\\,\\mathrm{N/m}$。
                将物块向右拉开 $10\\,\\mathrm{cm}$，由静止释放。
                ## 一、求振动方程和周期
                解：取平衡位置为原点，向右为正，释放时开始计时。
                由胡克定律和牛顿第二定律，得 $ma=-kx$。
                $$\\omega=\\sqrt{\\frac{k}{m}}=10\\,\\mathrm{rad/s},\\quad T=\\frac{2\\pi}{\\omega}=\\frac{\\pi}{5}\\,\\mathrm{s}$$
                初始位置为正向最大位移，所以初相位为零。
                $$x(t)=0.10\\cos(10t)\\,\\mathrm{m}$$
                ## 二、首次到达右侧 5 cm 处的时间、速度和动能
                代入 $x=0.05\\,\\mathrm{m}$，得 $\\cos(10t)=1/2$。
                取最小正根，$10t=\\pi/3$，故 $t=\\pi/30\\,\\mathrm{s}$。
                对位移求导，得 $v(t)=-1.0\\sin(10t)\\,\\mathrm{m/s}$。
                此时 $v=-\\frac{\\sqrt{3}}{2}\\,\\mathrm{m/s}$，负号表示向左。
                由机械能守恒，物块的动能为
                $$E_k=\\frac{1}{2}k(A^2-x^2)=0.1875\\,\\mathrm{J}$$
                再用 $E_k=mv^2/2$ 验算，两种方法结果一致。
                """.strip(), Paper.RULED, true, "", List.of());
    }

    static Draft physicsWithAppendedEnding() {
        var source = physics();
        String extra = """

                ## 末段稳定性对照
                这一段只在末尾追加，用于检查前面的字内笔画不受影响。
                追加内容不改变前面的合成物理稿件、公式或版次。
                """;
        return new Draft(source.title(), source.body() + extra, source.paper(), source.handwriting(),
                source.questions(), source.answers(), source.requirements(), source.reviewed(),
                source.quizFingerprint());
    }

    static String inkSheetLine() {
        return "振振振振振振　平平平平平平";
    }

    static String inkSheetSecondLine() {
        return "衡衡衡衡衡衡　度度度度度度";
    }

    static String bankText() {
        return "振动、振动、振动，平衡、平衡、平衡。\n"
                + "速度、速度、速度，位置、位置、位置。\n"
                + "缺字回退：龘";
    }

    static String[] phrases() {
        return new String[]{"平衡位置", "振动", "速度"};
    }

    static String physicsText() {
        var draft = physics();
        return draft.title() + "\n\n" + draft.body() + "\n";
    }
}
