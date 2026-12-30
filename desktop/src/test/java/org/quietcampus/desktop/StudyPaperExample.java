package org.quietcampus.desktop;

import java.nio.file.Path;
import java.time.Clock;

/** Explicit synthetic export for visual inspection, outside normal test runs. */
public final class StudyPaperExample {
    private StudyPaperExample() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Specify a fresh output parent");
        var doc = StudyPaper.compose(StudyExamples.notebook(""));
        var result = StudyExport.png(doc, Path.of(args[0]).toAbsolutePath(), Clock.systemUTC());
        System.out.println("SAMPLE_OK pages=" + result.pages() + " folder=" + result.directory().getFileName());
    }
}
