package org.quietcampus.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.quietcampus.app.ImEvent.*;

class ScopeTests {
    static void run() {
        var listener = new SummaryGeneratingListener();
        var request = LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectClass(ScopeTests.class)).build();
        LauncherFactory.create().execute(request, listener);
        var result = listener.getSummary();
        if (result.getTestsFoundCount() == 0 || result.getTotalFailureCount() != 0 ||
                result.getTestsSucceededCount() != result.getTestsFoundCount()) {
            result.getFailures().forEach(f -> System.err.println(f.getTestIdentifier().getDisplayName()));
            throw new AssertionError("Scope tests failed");
        }
        System.out.println("SCOPE_CHECKS_OK tests=" + result.getTestsSucceededCount());
    }

    private final String header = "row\tplatform\tchannel\tsession\tseq\talert";
    private final String row = "1\tQQ\tUIA\t1\t1\t0";
    private final List<ImEvent> first = List.of(SignalPlan.synthetic().getFirst().event());

    @Test void matchesOnlyExactRows() {
        assertFalse(SignalPlan.pair(first, List.of(header, row)).getFirst().alert());
        for (String wrong : List.of(row.replace("QQ", "WEIXIN"), row.replace("UIA", "TOAST"),
                "2" + row.substring(1), row.replace("\t1\t1", "\t2\t1"), row.replace("\t1\t0", "\t3\t0"),
                row + "1", row + "\textra", " " + row)) {
            assertThrows(IllegalArgumentException.class, () -> SignalPlan.pair(first, List.of(header, wrong)));
        }
    }

    @Test void rejectsMissingOrExtraAssertions() {
        assertThrows(IllegalArgumentException.class, () -> SignalPlan.pair(first, List.of(header)));
        assertThrows(IllegalArgumentException.class, () -> SignalPlan.pair(first, List.of(header, row, row)));
        assertThrows(IllegalArgumentException.class, () -> SignalPlan.pair(first, List.of("\ufeff" + header, row)));
    }

    @Test void channelCannotChangeAcrossSessionsInOnePlan() {
        var second = new ImEvent(App.QQ, Channel.TOAST, 2, 1, Event.BASELINE, "", Kind.UNKNOWN, 0);
        assertThrows(IllegalArgumentException.class, () -> SignalPlan.pair(List.of(first.getFirst(), second),
                List.of(header, row, "2\tQQ\tTOAST\t2\t1\t0")));
    }

    @Test void twoLineContract(@TempDir Path dir) throws Exception {
        String input = """
                {"v":1,"platform":"QQ","channel":"UIA","session":1,"seq":1,"event":"BASELINE","id":"","kind":"UNKNOWN","delayMs":0}
                {"v":1,"platform":"QQ","channel":"UIA","session":1,"seq":2,"event":"ARRIVE","id":"e1","kind":"DIRECT","delayMs":15}
                """;
        Files.writeString(dir.resolve("events.jsonl"), input);
        Files.writeString(dir.resolve("expected.tsv"), header + "\n" + row + "\n2\tQQ\tUIA\t1\t2\t1\n");
        var plan = SignalPlan.load(dir);
        assertEquals(2, plan.size());
        assertTrue(plan.getLast().alert());
        Files.writeString(dir.resolve("events.jsonl"), input.replace("\"id\":\"e1\"", "\"body\":\"forbidden\""));
        assertThrows(IllegalArgumentException.class, () -> SignalPlan.load(dir));
    }

    @Test void everyEventCheckedInOrder() {
        var events = new ArrayList<ImEvent>();
        try (var gate = new ImGate(ImRun.scope(Channel.UIA), events::add)) {
            for (var step : SignalPlan.synthetic()) {
                int before = events.size();
                gate.receive(step.event());
                assertEquals(step.alert() ? before + 1 : before, events.size());
            }
        }
        assertEquals(4, events.size());
    }

    @Test void revokeBeforeDeliveryCancelsPending(@TempDir Path dir) {
        try (var host = new ImPreview(dir, Clock.systemUTC())) {
            var steps = SignalPlan.synthetic();
            host.receive(steps.get(0).event());
            host.receive(steps.get(1).event());
            host.snapshot();
            host.receive(new ImEvent(App.QQ, Channel.UIA, 1, 3, Event.REVOKE, "", Kind.UNKNOWN, 0));
            var output = new ImPreviewTest.Delivery();
            host.deliver(output);
            assertTrue(output.received.isEmpty());
        }
    }
}
