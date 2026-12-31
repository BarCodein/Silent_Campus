package org.quietcampus.app;

import org.quietcampus.dingtalk.DwsEvents;
import org.quietcampus.dingtalk.HistoryReader;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** Runs only against the synthetic, transport-free watch loop extracted by Test-FieldPaths.ps1. */
public final class FieldFixture {
    static final class Tick extends Clock {
        private long step;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { throw new UnsupportedOperationException(); }
        @Override public Instant instant() {
            if (Replay.covered != null && Replay.covered.isAfter(Replay.START)) return Replay.END;
            return Replay.START.plusSeconds(step++);
        }
    }

    DwsEvents.State state(SourceKey key) {
        return DwsEvents.State.LISTENING;
    }

    public static void main(String[] args) throws Exception {
        var source = new SourceKey("dingtalk", "synthetic", "group");
        var ledger = new GroupCardObservation(source, Replay.START, Replay.END);
        HistoryReader synthetic = query -> {
            if (!query.source().equals(source) || query.fromInclusive().isBefore(Replay.START)
                    || query.untilExclusive().isAfter(Replay.END)) throw new AssertionError("Bounds");
            var message = new HistoryReader.Message(source, "sample", query.untilExclusive().minusSeconds(1),
                    Optional.empty(), HistoryReader.Type.INTERACTIVE_CARD,
                    "https://example.invalid/attendance/chatCheckin "
                    + "https://example.invalid/attendance/chatDistribution 已签到 2 未签到 3");
            return new HistoryReader.Batch(source, List.of(message), HistoryReader.Coverage.COMPLETE, Optional.empty());
        };
        System.out.println("SYNTHETIC_ONLY");
        Replay.wake.release(20);
        Replay.watch(new FieldFixture(), source, synthetic, ledger);
        System.out.printf("SYNTHETIC polls=%d errors=%d summaries=%d unique=%d%n",
                Replay.polls, Replay.failed, Replay.summary, ledger.count());
        if (Replay.failed != 0 || Replay.polls != 1 || Replay.summary != 1 || ledger.count() != 1
                || !Replay.covered.isAfter(Replay.START)) throw new AssertionError("No coverage");
        System.out.println("FIELD_FIXTURE_OK sharedPath=true synthetic=true summaries=1 external=0");
    }
}
