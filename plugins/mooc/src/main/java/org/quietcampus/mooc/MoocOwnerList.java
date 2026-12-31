package org.quietcampus.mooc;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.SourceKey;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.mooc.MoocConnector.require;

/** Explicit owner navigation. No binding, persistent write or automatic fallback. */
public final class MoocOwnerList {
    private static final SourceKey PUBLIC = new SourceKey("mooc", "courses", "mooc");

    private MoocOwnerList() {}

    public record Result(CourseConnector.Match match, PullInput.Page page) {
        public Result {
            Objects.requireNonNull(match);
            Objects.requireNonNull(page);
        }

        @Override public String toString() { return "MoocOwnerList.Result[redacted]"; }
    }

    /** Confirmations run on the browser worker in order: HOME_READY,
     * DIRECTORY_READY and LIST_READY. Returning false cancels the entire read. */
    public static Result read(Selection selection, SourceKey source, Optional<String> cursor,
                              BiConsumer<String, Integer> diagnostics, Predicate<String> confirm)
            throws InputFailure, InterruptedException {
        require(confirm != null);
        return readInWindow(selection, source, cursor, diagnostics,
                () -> MoocBrowser.ownerList(null, (stage, ignored) -> confirm.test(stage)));
    }

    static Result readInWindow(Selection selection, SourceKey source, Optional<String> cursor,
                               BiConsumer<String, Integer> diagnostics, Supplier<MoocConnector.Pages> factory)
            throws InputFailure, InterruptedException {
        require(PUBLIC.equals(source) && selection != null && cursor != null && diagnostics != null
                && selection.section().equals("mooc"));
        boolean bound = selection.groupHint().isPresent();
        require(bound ? selection.expectedAccount().isPresent() && selection.courseHint().contains("近代物理")
                : selection.courseHint().equals("近代物理") && cursor.isEmpty());

        var connector = new MoocConnector(factory, diagnostics);
        return connector.inWindow(selection, pages -> {
            var directory = pages.directory(selection);
            var card = directory.unique(selection, bound, diagnostics);
            var match = selection.checked(new Match(directory.account(), card.name(), card.group()));
            var binding = new Binding(source, selection.section(), match.course(), match.group(), Set.of(Access.TASKS));
            var context = new Context(selection.profile(), match.accountLabel(), List.of(binding),
                    selection.clock(), selection.timeout());
            var snapshot = pages.tasks(binding, card);
            return new Result(match, snapshot.page(context, binding, cursor));
        });
    }
}
