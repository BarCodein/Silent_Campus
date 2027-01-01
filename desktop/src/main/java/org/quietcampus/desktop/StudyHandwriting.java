package org.quietcampus.desktop;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionStage;

/** Optional local handwriting export for the study workbench. Never a platform or model capability. */
public interface StudyHandwriting {
    enum Style { A, C, E }

    record Export(List<Path> pages, Path pdf, Path manifest) {
        public Export {
            pages = List.copyOf(Objects.requireNonNull(pages, "pages"));
            Objects.requireNonNull(pdf, "pdf");
            Objects.requireNonNull(manifest, "manifest");
        }

        @Override public String toString() { return "Export[pages=" + pages.size() + "]"; }
    }

    /** Cheap, read-only availability check. Must not start a renderer or write files. */
    boolean available();

    /** Starts one asynchronous export. The caller supplies only the draft title/body and a local directory. */
    Job start(String title, String body, Path folder, Style style, long seed, Duration timeout);

    interface Job {
        /** Completes after the worker releases its input, including on cancellation. */
        CompletionStage<Export> done();
        void cancel();
    }
}
