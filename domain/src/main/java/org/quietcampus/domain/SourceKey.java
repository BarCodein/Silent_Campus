package org.quietcampus.domain;

import java.util.Objects;

/** 一个同步范围。账号与范围使用本机别名，不放登录材料。 */
public record SourceKey(String pluginId, String account, String scope) {
    public SourceKey {
        if (!pluginId.matches("[a-z][a-z0-9.-]{0,63}")) {
            throw new IllegalArgumentException("Invalid plugin id");
        }
        required(account);
        required(scope);
    }

    static void required(String value) {
        if (Objects.requireNonNull(value).isBlank()) {
            throw new IllegalArgumentException("Empty identifier or label");
        }
    }
}
