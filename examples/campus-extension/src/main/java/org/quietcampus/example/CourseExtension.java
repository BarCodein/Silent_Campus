package org.quietcampus.example;

import org.quietcampus.api.ActionOutput;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.SourceKey;

import java.util.Optional;
import java.util.Set;

/** 同时提供模拟课程输入、归档回执与内存回执的只读核实入口。 */
public final class CourseExtension implements PullInput, ActionOutput, AutoCloseable {
    @Override
    public String id() { return "sample.both"; }

    @Override
    public int apiMajor() { return 1; }

    @Override
    public Origin origin() { return Origin.DEMO; }

    @Override
    public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure {
        return SampleData.read(id(), source, cursor, true);
    }

    @Override
    public Set<String> supportedActions() { return Set.of(SampleData.ARCHIVE); }

    @Override
    public Outcome execute(Request request) {
        return SampleData.archive(id(), request);
    }

    @Override
    public void close() {
        SampleData.clear();
    }
}
