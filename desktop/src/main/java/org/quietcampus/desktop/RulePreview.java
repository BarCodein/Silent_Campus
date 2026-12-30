package org.quietcampus.desktop;

/** 宿主用同一批消息只读比较当前规则和草稿，界面不接收样本内容。 */
public record RulePreview(int messages, int urgentBefore, int urgentAfter, int silentBefore, int silentAfter, int changed) {
    public RulePreview {
        if (messages < 0 || urgentBefore < 0 || urgentAfter < 0 || silentBefore < 0 || silentAfter < 0
                || urgentBefore > messages - silentBefore || urgentAfter > messages - silentAfter
                || changed < 0 || changed > messages) {
            throw new IllegalArgumentException("Invalid preview counts");
        }
    }

    public int briefingBefore() { return messages - urgentBefore - silentBefore; }
    public int briefingAfter() { return messages - urgentAfter - silentAfter; }
}
