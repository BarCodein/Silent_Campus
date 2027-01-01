package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.quietcampus.desktop.StudyHandwriting;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class StudyHandwritingAdapterTest {
    @TempDir Path dir;

    @Test void markdownUsesOnlyTheDraftHeadingAndBody() {
        String body = "中文正文\n\n$$x^2+y^2=z^2$$\n";
        assertEquals("# 手写标题\n\n" + body, StudyHandwritingAdapter.markdownFor(" 手写标题 ", body));
        assertThrows(IllegalArgumentException.class, () -> StudyHandwritingAdapter.markdownFor("", "正文"));
        assertThrows(IllegalArgumentException.class, () -> StudyHandwritingAdapter.markdownFor("标题", ""));
        assertThrows(IllegalArgumentException.class, () -> StudyHandwritingAdapter.markdownFor("Title", "正文"));
        assertThrows(IllegalArgumentException.class,
                () -> StudyHandwritingAdapter.markdownFor("标题", "![图](a.png)"));
    }

    @Test void unavailableConfigurationFailsWithoutStartingWork() throws Exception {
        Files.writeString(dir.resolve("script.py"), "# synthetic");
        StudyHandwritingAdapter adapter = new StudyHandwritingAdapter(dir.resolve("missing-python"),
                dir.resolve("script.py"), dir.resolve("cache"), dir.resolve("staging"), "unconfigured");
        assertFalse(adapter.available());
        StudyHandwriting.Job job = adapter.start("标题", "正文", dir, StudyHandwriting.Style.C,
                0, Duration.ofSeconds(2));
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> job.done().toCompletableFuture().get(5, TimeUnit.SECONDS));
        assertInstanceOf(java.io.IOException.class, failure.getCause());
        assertFalse(Files.exists(dir.resolve("cache")));
        assertFalse(Files.exists(dir.resolve("staging")));
    }
}
