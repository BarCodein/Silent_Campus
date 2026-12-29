package org.quietcampus.api;

import java.util.Objects;

/** 可展示的类别，不传递原始响应、正文或令牌。 */
public final class InputFailure extends Exception {
    public enum Reason { LOGIN_REQUIRED, UNAVAILABLE, INVALID_DATA }

    private final Reason reason;

    public InputFailure(Reason reason) {
        super(Objects.requireNonNull(reason).name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
