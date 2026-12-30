package org.quietcampus.desktop;

import org.quietcampus.core.SourceState;
import org.quietcampus.domain.SourceKey;

import java.time.Instant;
import java.util.Optional;

/** 数量只来自这一来源的完整快照，与当前筛选条件无关。 */
record SourceHealth(SourceKey key, Optional<SourceState> state, int count, SourceActivity activity) {
    static final SourceActivity READ_ONLY = new SourceActivity(false, false, false);

    SourceHealth(SourceKey key, Optional<SourceState> state, int count) {
        this(key, state, count, READ_ONLY);
    }

    static String name(SourceKey key) {
        if (key.pluginId().equals("dingtalk") && key.account().equals("school")) {
            if (key.scope().matches("direct-[0-9]+")) return "钉钉私聊 " + key.scope().substring(7);
            if (key.scope().matches("group-[0-9]+")) return "钉钉群聊 " + key.scope().substring(6);
        }
        if (key.equals(Agenda.DEMO)) {
            return "演示课程";
        }
        return key.scope() + " · " + key.account() + " · " + key.pluginId();
    }

    String name() {
        String label = activity.preferences().displayName();
        return label.isEmpty() ? name(key) : label;
    }

    String connection() {
        if (activity.paused()) {
            return "已暂停监听和补拉";
        }
        return "连接方式    ·    " + activity.live().text;
    }

    String conversation() {
        if (!key.pluginId().equals("dingtalk")) return "";
        if (activity.groupMode().isPresent()) return "群聊 · " + activity.groupMode().get();
        return activity.canLabelContact() ? "私聊 · 即时提醒" : "";
    }

    Optional<Instant> lastSuccess() {
        return state.flatMap(SourceState::lastSuccess);
    }

    boolean beyondRecovery(Instant now, SourceState prior) {
        if (!key.pluginId().equals("dingtalk")) return false;
        var floor = now.minusSeconds(86400);
        return lastSuccess().filter(last -> last.isBefore(floor)).isPresent()
                || prior != null && prior.lastSuccess().filter(last -> last.isBefore(floor)).isPresent();
    }

    boolean current() {
        return !activity.paused() && !activity.syncing()
                && state.isPresent() && state.get().status() == SourceState.Status.CURRENT;
    }

    int priority() {
        if (state.isEmpty() || activity.paused() || activity.syncing()) {
            return 1;
        }
        return switch (state.get().status()) {
            case LOGIN_REQUIRED, INVALID_DATA, UNAVAILABLE -> 0;
            case NEVER, MORE -> 1;
            case CURRENT -> 2;
        };
    }

    String status() {
        if (activity.paused()) {
            return activity.syncing() ? "已暂停，等待本轮结束" : "已暂停同步";
        }
        if (activity.syncing()) {
            return "同步中";
        }
        return lastStatus();
    }

    private String lastStatus() {
        if (state.isEmpty()) {
            return "同步状态未知";
        }
        return switch (state.get().status()) {
            case CURRENT -> count == 0 ? "已同步，暂无记录" : "本轮已同步";
            case MORE -> "仍有记录待读取";
            case NEVER -> "尚未同步";
            case LOGIN_REQUIRED -> "登录已失效";
            case UNAVAILABLE -> "同步失败";
            case INVALID_DATA -> "来源数据异常";
        };
    }

    String summary() {
        if (current()) {
            return status();
        }
        return status() + (count == 0 ? " · 暂无可用记录" : " · 显示已有的 " + count + " 条记录");
    }

    String guidance() {
        if (activity.paused() || activity.syncing()) {
            return (activity.paused() ? "暂停期间可能错过更新。" : "本轮结果尚未返回。")
                    + "上次状态为“" + lastStatus() + "”。";
        }
        if (state.isEmpty()) {
            return "未收到此来源的同步状态，请在原平台核对。";
        }
        return switch (state.get().status()) {
            case CURRENT -> count == 0
                    ? "本轮读取范围内没有消息。若预期有记录，请核对已授权的来源范围和时间。"
                    : "本轮已读完。更早的历史记录可能未覆盖。";
            case MORE -> "本轮尚未读完，后续页可能还有事项。";
            case NEVER -> "尚未初始化，无法判断是否有新事项。请核对本地来源配置并等待首次同步。";
            case LOGIN_REQUIRED -> "请在原平台重新登录，确认账号与来源一致后再同步。期间可能漏掉消息。";
            case UNAVAILABLE -> "请检查网络和来源可用性，稍后再同步。";
            case INVALID_DATA -> "读取结果不完整，请先在原平台核对。";
        };
    }
}
