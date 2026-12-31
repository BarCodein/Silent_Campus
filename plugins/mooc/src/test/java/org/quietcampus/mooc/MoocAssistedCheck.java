package org.quietcampus.mooc;

import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Route;
import org.quietcampus.api.CourseConnector.Match;
import org.quietcampus.api.CourseConnector.Selection;
import org.quietcampus.api.InputFailure;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.quietcampus.mooc.MoocConnector.require;

/**
 * Directory-only diagnostic for an explicitly handed-off, single-use context.
 * No browser launcher, login, navigation, binding or pull. The caller must have
 * obtained confirmation before handing over ownership of the context.
 */
final class MoocAssistedCheck {
    enum Check { OWNER, TAB, TARGETS, BOUNDARY, TITLE_COVER, TERM, COMPLETE }
    enum Result { STABLE_CANDIDATE, MISSING_TERM, CHANGED, REJECTED, CANCELLED, UNAVAILABLE }

    record Report(Map<Check, Integer> first, Map<Check, Integer> second, Result result) {
        Report {
            first = Map.copyOf(first);
            second = Map.copyOf(second);
        }

        private String counts(Map<Check, Integer> pass) {
            return Stream.of(Check.values()).map(check -> check + "=" +
                    (pass.containsKey(check) ? pass.get(check).toString() : "UNKNOWN"))
                    .collect(Collectors.joining(" "));
        }

        String summary() {
            return "MODE=ASSISTED\nPASS=1 " + counts(first) + "\nPASS=2 " + counts(second)
                    + "\nREREAD=" + (second.isEmpty() ? "UNKNOWN" : result) + " RESULT=" + result;
        }
    }

    private MoocAssistedCheck() {}

    static Report inspect(BrowserContext handedOff, Selection query) {
        return inspect(handedOff, query, page -> page.waitForTimeout(700));
    }

    // Deterministic fault injection for offline tests.
    static Report inspect(BrowserContext handedOff, Selection query, Consumer<Page> between) {
        var first = new EnumMap<Check, Integer>(Check.class);
        var second = new EnumMap<Check, Integer>(Check.class);
        Result result;
        try (handedOff) {
            require(query.section().equals("mooc") && query.courseHint().equals("近代物理"));
            checkCancellation();
            handedOff.setOffline(true);
            handedOff.route("**/*", Route::abort);
            handedOff.routeWebSocket("**/*", socket -> socket.close());
            handedOff.setDefaultTimeout(Math.min(4000, query.timeout().toMillis()));
            Page page = center(handedOff);
            // Page routes take precedence over context routes, even in offline mode.
            page.route("**/*", Route::abort);
            var previous = read(page, query, query.expectedAccount(), first);
            checkCancellation();
            between.accept(page);
            checkCancellation();
            require(center(handedOff) == page);
            var current = read(page, query, Optional.of(previous.owner), second);
            checkCancellation();
            result = !previous.equals(current) ? Result.CHANGED
                    : current.card.group().isBlank() ? Result.MISSING_TERM : Result.STABLE_CANDIDATE;
        } catch (InputFailure failure) {
            result = Result.REJECTED;
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            result = Result.CANCELLED;
        } catch (PlaywrightException | IllegalArgumentException failure) {
            result = Result.UNAVAILABLE;
        }
        return new Report(first, second, result);
    }

    private static void checkCancellation() throws InterruptedException {
        // The owned context must close before restoring interruption on the caller.
        if (Thread.interrupted()) throw new InterruptedException();
    }

    static boolean isCenter(Page page) {
        return page.url().startsWith("https://www.icourse163.org/home.htm?userId=")
                && MoocBrowser.homeAddress(page.url(), true);
    }

    static Page center(BrowserContext context) throws InputFailure {
        var centers = context.pages().stream().filter(MoocAssistedCheck::isCenter).toList();
        require(centers.size() == 1);
        return centers.getFirst();
    }

    record Evidence(String owner, MoocConnector.Card card) {
        @Override public String toString() { return "REDACTED"; }
    }

    private static Evidence read(Page page, Selection query, Optional<String> expected, Map<Check, Integer> counts)
            throws InputFailure, InterruptedException {
        require(Boolean.FALSE.equals(page.evaluate("navigator.onLine")));
        return directory(page, query, expected, counts);
    }

    static Evidence directory(Page page, Selection query, Optional<String> expected, Map<Check, Integer> counts)
            throws InputFailure, InterruptedException {
        require(query.section().equals("mooc") && query.courseHint().equals("近代物理"));
        MoocBrowser.verifyPublicCenter(page);
        counts.put(Check.OWNER, 0);
        String owner = MoocIdentity.read(page, true, expected, ignored -> {});
        counts.put(Check.OWNER, 1);
        counts.put(Check.TAB, 0);
        var tab = MoocBrowser.verifyPublicTab(page);
        counts.put(Check.TAB, 1);
        var target = MoocBrowser.links(page, query.courseHint());
        int size = target.count();
        counts.put(Check.TARGETS, size);
        require(size == 1);
        MoocBrowser.verifyPanelScope(target, tab);
        checkCancellation();
        var card = MoocPublicCard.read(target, query.clock(), stage -> {
            switch (stage) {
                case BOUNDARY -> counts.put(Check.BOUNDARY, 0);
                case TITLE_COVER -> {
                    counts.put(Check.BOUNDARY, 1);
                    counts.put(Check.TITLE_COVER, 0);
                }
                case TERM -> {
                    counts.put(Check.TITLE_COVER, 1);
                    counts.put(Check.TERM, 0);
                }
            }
        });
        require(card.name().contains(query.courseHint()) && card.status().contains("学期结束")
                && !card.status().contains("未开课") && !card.status().contains("已结束")
                && !card.status().contains("已结课"));
        if (!card.term().isBlank()) counts.put(Check.TERM, 1);
        counts.put(Check.COMPLETE, 0);
        MoocBrowser.complete(page);
        var observed = new MoocConnector.Card(card.name(), card.term(), false, card.address(), card.displayedEnd());
        if (!card.term().isBlank()) {
            var directory = MoocBrowser.cards(page, query);
            var candidate = directory.unique(query, false);
            require(owner.equals(directory.account()) && candidate.equals(observed));
            query.checked(new Match(owner, candidate.name(), candidate.group()));
        }
        MoocBrowser.verifyPublicCenter(page);
        MoocIdentity.read(page, true, Optional.of(owner), ignored -> {});
        MoocBrowser.verifyPublicTab(page);
        MoocBrowser.complete(page);
        counts.put(Check.COMPLETE, 1);
        return new Evidence(owner, observed);
    }
}
