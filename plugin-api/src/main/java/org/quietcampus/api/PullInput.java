package org.quietcampus.api;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.List;
import java.util.Optional;

/** 单页拉取。失败抛出异常，禁止把未登录、缺字段或超时映射为空页。 */
public interface PullInput extends CampusPlugin {
    Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException;

    /** nextCursor 是下次请求的恢复点，最后一页也可保留。无恢复点时下次从头读取。 */
    record Page(List<RawItem> items, Optional<String> nextCursor, boolean hasMore) {
        public Page {
            items = List.copyOf(items);
            if (nextCursor.map(String::isBlank).orElse(hasMore)) {
                throw new IllegalArgumentException("Missing or blank continuation cursor");
            }
        }

        @Override
        public String toString() {
            return "Page[size=" + items.size() + ", hasMore=" + hasMore + "]";
        }
    }
}
