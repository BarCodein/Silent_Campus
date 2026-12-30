package org.quietcampus.teaching;

import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.teaching.TeachingBatch.Entry;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;

abstract class TeachingInput implements PullInput {
    static final ZoneId BEIJING = ZoneId.of("Asia/Shanghai");
    static final int MAX_ROWS = 256;
    private final CourseBinding binding;
    private final TeachingReader reader;
    private final Clock clock;

    TeachingInput(String id, CourseBinding binding, TeachingReader reader, Clock clock) {
        this.binding = Objects.requireNonNull(binding);
        this.reader = Objects.requireNonNull(reader);
        this.clock = Objects.requireNonNull(clock);
        require(id.equals(binding.source().pluginId()));
    }

    @Override public final String id() { return binding.source().pluginId(); }
    @Override public final int apiMajor() { return API_MAJOR; }
    @Override public final Origin origin() { return Origin.LIVE; }

    abstract Entry parse(TeachingReader.Row row, Instant observed);

    @Override
    public final Page pull(SourceKey source, Optional<String> cursor) throws InputFailure, InterruptedException {
        checkInterrupted();
        try {
            require(binding.source().equals(source));
            var batch = new TeachingBatch(binding, cursor);
            TeachingReader.View view;
            try {
                view = reader.read(binding);
            } catch (RuntimeException failure) {
                checkInterrupted();
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            checkInterrupted();
            require(binding.equals(view.observed()) && !view.rows().isEmpty() && view.rows().size() <= MAX_ROWS);
            var now = clock.instant();
            for (var row : view.rows()) {
                checkInterrupted();
                batch.add(parse(row, now));
            }
            return batch.page(now);
        } catch (RuntimeException invalid) {
            checkInterrupted();
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    static void require(boolean condition) {
        if (!condition) throw new IllegalArgumentException("Unverified teaching data");
    }

    static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }
}
