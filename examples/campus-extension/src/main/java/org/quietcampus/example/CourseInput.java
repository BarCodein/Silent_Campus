package org.quietcampus.example;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.SourceKey;

import java.util.Optional;

/** 仅读取一条合成课程通知。 */
public final class CourseInput implements PullInput {
    @Override
    public String id() { return "sample.inbox"; }

    @Override
    public int apiMajor() { return 1; }

    @Override
    public Origin origin() { return Origin.DEMO; }

    @Override
    public Page pull(SourceKey source, Optional<String> cursor) throws InputFailure {
        return SampleData.read(id(), source, cursor, false);
    }
}
