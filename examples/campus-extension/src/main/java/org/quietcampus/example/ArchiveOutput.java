package org.quietcampus.example;

import org.quietcampus.api.ActionOutput;

import java.util.Set;

/** 只接受固定模拟动作，不能拉取消息。 */
public final class ArchiveOutput implements ActionOutput {
    @Override
    public String id() { return "sample.archive"; }

    @Override
    public int apiMajor() { return 1; }

    @Override
    public Origin origin() { return Origin.DEMO; }

    @Override
    public Set<String> supportedActions() { return Set.of(SampleData.ARCHIVE); }

    @Override
    public Outcome execute(Request request) {
        return SampleData.archive(id(), request);
    }
}
