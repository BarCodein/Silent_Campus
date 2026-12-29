package org.quietcampus.api;

import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.util.function.Consumer;

/** 仅订阅指定来源。断流通知 onFailure，关闭句柄后停止投递并释放资源。 */
public interface PushInput extends CampusPlugin {
    Subscription subscribe(SourceKey source, Consumer<RawItem> onItem, Consumer<InputFailure> onFailure)
            throws InputFailure, InterruptedException;

    interface Subscription extends AutoCloseable {
        @Override
        void close();
    }
}
