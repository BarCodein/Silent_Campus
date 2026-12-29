package org.quietcampus.domain;

import java.util.Objects;

/** localId 只需在本来源内稳定。平台没有稳定编号时由适配器维护本地映射。 */
public record ItemKey(SourceKey source, String localId) {
    public ItemKey {
        Objects.requireNonNull(source);
        SourceKey.required(localId);
    }
}
