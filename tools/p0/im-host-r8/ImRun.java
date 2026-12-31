package org.quietcampus.app;

import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;
import static org.quietcampus.app.ImEvent.*;

final class ImRun {
    static Map<App, ImGate.Grant> scope(Channel channel) {
        var grant = new ImGate.Grant(channel, Set.of(Kind.DIRECT, Kind.GROUP));
        return Map.of(App.QQ, grant, App.WEIXIN, grant);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("lane-d")) {
            try {
                replay();
                return;
            } catch (Exception e) {
                System.err.println("IM_HOST_REJECTED invalid or unavailable fixture");
                System.exit(2);
            }
        }
        if (args.length != 0) throw new IllegalArgumentException("Unexpected mode");
        var listener = new SummaryGeneratingListener();
        var suite = LauncherDiscoveryRequestBuilder.request()
                .selectors(selectClass(ImGateTest.class), selectClass(ImPreviewTest.class)).build();
        LauncherFactory.create().execute(suite, listener);
        var result = listener.getSummary();
        if (result.getTestsSucceededCount() == 0 || result.getTestsFoundCount() != result.getTestsSucceededCount()
                || result.getTotalFailureCount() != 0) {
            for (var failure : result.getFailures()) {
                System.err.println(failure.getTestIdentifier().getDisplayName() + " "
                        + failure.getException().getClass().getSimpleName());
            }
            throw new AssertionError("Host tests failed");
        }
        System.out.println("IM_HOST_OK tests=" + result.getTestsSucceededCount() + " realAccess=NOT_TESTED");
    }

    private static void replay() throws Exception {
        var rows = ImEvent.batch(Path.of("target-round8/D/events.jsonl"));
        ImCrossCheck.check(rows);
        for (Channel channel : Channel.values()) {
            var inputs = rows.stream().filter(row -> row.channel() == channel).toList();
            if (inputs.isEmpty()) continue;
            var alerts = new ArrayList<ImEvent>();
            var counts = new EnumMap<ImGate.Result, Integer>(ImGate.Result.class);
            try (var gate = new ImGate(scope(channel), alerts::add)) {
                for (var row : inputs) counts.merge(gate.receive(row), 1, Integer::sum);
                for (App app : App.values()) {
                    long total = inputs.stream().filter(row -> row.platform() == app).count();
                    var sent = alerts.stream().filter(row -> row.platform() == app).toList();
                    System.out.printf("IM_REPLAY platform=%s channel=%s rows=%d alerts=%d reordered=%d%n",
                            app, channel, total, sent.size(), gate.reordered(app));
                }
                System.out.println("IM_OUTCOMES " + counts);
            }
        }
        System.out.println("IM_HOST_REPLAY_PARSED realAccess=NOT_TESTED");
    }
}
