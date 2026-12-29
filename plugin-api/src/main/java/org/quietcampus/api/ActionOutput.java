package org.quietcampus.api;

import org.quietcampus.domain.ItemKey;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** 独立输出能力。操作名由插件声明，执行前宿主必须单独授权并持久化幂等键。 */
public interface ActionOutput extends CampusPlugin {
    Set<String> supportedActions();

    Outcome execute(Request request) throws InterruptedException;

    enum Outcome { CONFIRMED, REJECTED, UNKNOWN }

    record Request(UUID operationId, ItemKey target, String action, Map<String, String> parameters) {
        public Request {
            Objects.requireNonNull(operationId);
            Objects.requireNonNull(target);
            if (action.isBlank()) {
                throw new IllegalArgumentException("Missing action");
            }
            parameters = Map.copyOf(parameters);
        }

        @Override
        public String toString() {
            return "Request[redacted]";
        }
    }
}
