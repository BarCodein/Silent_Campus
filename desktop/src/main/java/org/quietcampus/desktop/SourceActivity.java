package org.quietcampus.desktop;

import java.util.Objects;

/** 只对宿主已配置的来源有效。暂停后仍可能有一轮采集中，不表示来源已获新授权。 */
public record SourceActivity(boolean paused, boolean syncing, boolean canPause, Live live,
                             SourcePreferences preferences, boolean canConfigure, boolean canLabelContact,
                             java.util.Optional<GroupMode> groupMode) {
    public SourceActivity(boolean paused, boolean syncing, boolean canPause, Live live,
                          SourcePreferences preferences, boolean canConfigure, boolean canLabelContact) {
        this(paused, syncing, canPause, live, preferences, canConfigure, canLabelContact, java.util.Optional.empty());
    }
    public enum Live {
        OFF("未开启"), CONNECTING("连接中"), LISTENING("实时监听"), POLLING("轮询补拉"), LOGIN_REQUIRED("需登录");

        final String text;
        Live(String text) { this.text = text; }
    }

    public SourceActivity(boolean paused, boolean syncing, boolean canPause) {
        this(paused, syncing, canPause, Live.OFF, SourcePreferences.defaults(), false, false);
    }

    public SourceActivity(boolean paused, boolean syncing, boolean canPause, Live live,
                          SourcePreferences preferences, boolean canConfigure) {
        this(paused, syncing, canPause, live, preferences, canConfigure, true);
    }

    public SourceActivity {
        Objects.requireNonNull(live);
        Objects.requireNonNull(preferences);
        Objects.requireNonNull(groupMode);
        if (canLabelContact && groupMode.isPresent()) throw new IllegalArgumentException("Group cannot be a contact");
    }
}
