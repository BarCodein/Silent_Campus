package org.quietcampus.desktop;

public enum GroupMode {
    IMPORTANT("白名单群 · 即时提醒"), NORMAL("普通群 · 只进简报"), MUTED("黑名单群 · 只进收件箱");

    private final String label;
    GroupMode(String label) { this.label = label; }
    @Override public String toString() { return label; }
}
