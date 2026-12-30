package org.quietcampus.yuketang;

import org.quietcampus.api.CampusPlugin;
import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.domain.RawItem;
import org.quietcampus.domain.SourceKey;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Live read-only session. The browser is launched only by pull; open/close alone perform no I/O.
 * Logs are reread completely and the terminal cursor is bound to the exact binding.
 */
final class YuketangLiveSession implements CourseConnector.Session {
    private static final int MAX_LOG_BATCHES = 512;

    private record OpenNoticeResult(Optional<RawItem> item, boolean activeRisk) {
    }

    private final CourseConnector.Context context;
    private final YuketangBrowserFactory browserFactory;
    private final YuketangRetryWaiter waiter;
    private final YuketangDiagnostics diagnostics;
    private final EvidenceJournal evidence = new EvidenceJournal(20_000);
    private final Map<SourceKey, CourseConnector.Binding> bindings = new LinkedHashMap<>();
    private final Map<org.quietcampus.domain.ItemKey, RawItem> observed = new LinkedHashMap<>();
    private final Map<SourceKey, String> deployments = new LinkedHashMap<>();
    private final Clock clock;
    private final Object lock = new Object();
    private YuketangBrowserSession browser;
    private boolean closed;

    YuketangLiveSession(CourseConnector.Context context, YuketangBrowserFactory browserFactory,
                        YuketangRetryWaiter waiter) {
        this(context, browserFactory, waiter, YuketangDiagnostics.noop());
    }

    YuketangLiveSession(CourseConnector.Context context, YuketangBrowserFactory browserFactory,
                        YuketangRetryWaiter waiter, YuketangDiagnostics diagnostics) {
        this.context = Objects.requireNonNull(context);
        this.browserFactory = Objects.requireNonNull(browserFactory);
        this.waiter = Objects.requireNonNull(waiter);
        this.diagnostics = Objects.requireNonNull(diagnostics);
        this.clock = context.clock();
        for (CourseConnector.Binding binding : context.bindings()) {
            if (bindings.put(binding.source(), binding) != null) {
                throw new IllegalArgumentException("Duplicate live source binding");
            }
        }
    }

    @Override
    public String id() {
        return YuketangConnector.ID;
    }

    @Override
    public int apiMajor() {
        return CampusPlugin.API_MAJOR;
    }

    @Override
    public Origin origin() {
        return Origin.LIVE;
    }

    List<Evidence> evidence() {
        synchronized (lock) {
            return evidence.snapshot();
        }
    }

    @Override
    public PullInput.Page pull(SourceKey source, Optional<String> cursor)
            throws InputFailure, InterruptedException {
        Objects.requireNonNull(source);
        Objects.requireNonNull(cursor);
        synchronized (lock) {
            ensureOpen();
            checkInterrupted();
            CourseConnector.Binding binding = bindings.get(source);
            if (binding == null) {
                record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.REJECTED, 0);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            if (cursor.isPresent()) {
                try {
                    YuketangLiveCursor.require(cursor.get(), source, binding);
                } catch (InputFailure invalid) {
                    record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.REJECTED, 0);
                    throw invalid;
                }
            }
            checkInterrupted();
            diagnostics.enter(YuketangDiagnostics.Stage.PROFILE);
            Instant observedAt = clock.instant();
            try {
                YuketangBrowserSession current = ensureBrowser();
                OpenNoticeResult notice = new OpenNoticeResult(Optional.empty(), false);
                if (binding.access().contains(CourseConnector.Access.OPEN_NOTICE)) {
                    notice = readOpenNotice(current, source, binding, observedAt);
                }
                checkInterrupted();
                if (notice.activeRisk() && !current.hasIndependentLogEntry()) {
                    // Preserve a verified reminder without clicking the active card. The next
                    // poll uses the last completed log cursor, including after a restart.
                    var alert = notice.item().map(List::of).orElse(List.of());
                    validateObserved(alert);
                    commitObserved(alert);
                    record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.UNKNOWN, 0);
                    if (binding.access().contains(CourseConnector.Access.TASKS)) {
                        record(Evidence.Kind.CONNECTOR_TASKS, Evidence.Outcome.UNKNOWN, 0);
                    }
                    return new PullInput.Page(alert, cursor, false);
                }
                List<RawItem> logs = readClassroomLogs(current, source, binding, observedAt);
                checkInterrupted();
                List<RawItem> items = new ArrayList<>();
                notice.item().ifPresent(items::add);
                items.addAll(logs);
                validateObserved(items);
                commitObserved(items);
                Optional<String> nextCursor = Optional.of(YuketangLiveCursor.encode(source, binding));
                return new PullInput.Page(items, nextCursor, false);
            } catch (InputFailure failure) {
                resetBrowserQuietly();
                throw failure;
            } catch (InterruptedException failure) {
                resetBrowserQuietly();
                throw failure;
            } catch (RuntimeException failure) {
                resetBrowserQuietly();
                record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.FAILED, 0);
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            } finally {
                if (browser != null && browser.closeAfterPull()) resetBrowserQuietly();
            }
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            YuketangBrowserSession current = browser;
            browser = null;
            if (current != null) {
                try {
                    current.close();
                } catch (RuntimeException ignored) {
                    // Closing is idempotent and must not expose browser diagnostics.
                }
            }
            diagnostics.enter(YuketangDiagnostics.Stage.CLOSE);
        }
    }

    private OpenNoticeResult readOpenNotice(YuketangBrowserSession session, SourceKey source,
                                            CourseConnector.Binding binding, Instant observedAt)
            throws InputFailure, InterruptedException {
        YuketangDirectoryView view;
        diagnostics.enter(YuketangDiagnostics.Stage.DIRECTORY);
        try {
            view = YuketangPageReader.directory(session, waiter, binding.course());
        } catch (InputFailure failure) {
            if (failure.reason() == InputFailure.Reason.LOGIN_REQUIRED) {
                record(Evidence.Kind.CONNECTOR_DIRECTORY, Evidence.Outcome.FAILED, 0);
                record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.UNKNOWN, 0);
                throw failure;
            }
            record(Evidence.Kind.CONNECTOR_DIRECTORY,
                    failure.reason() == InputFailure.Reason.INVALID_DATA
                            ? Evidence.Outcome.REJECTED : Evidence.Outcome.FAILED, 0);
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.UNKNOWN, 0);
            return new OpenNoticeResult(Optional.empty(), false);
        }
        checkInterrupted();
        if (view.state() == YuketangPageState.LOGIN_REQUIRED) {
            record(Evidence.Kind.CONNECTOR_DIRECTORY, Evidence.Outcome.FAILED, 0);
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.UNKNOWN, 0);
            throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
        }
        if (view.state() != YuketangPageState.READY) {
            Evidence.Outcome outcome = switch (view.state()) {
                case UNPUBLISHED -> Evidence.Outcome.UNPUBLISHED;
                case INVALID -> Evidence.Outcome.REJECTED;
                default -> Evidence.Outcome.FAILED;
            };
            record(Evidence.Kind.CONNECTOR_DIRECTORY, outcome, 0);
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE,
                    view.state() == YuketangPageState.UNPUBLISHED
                            ? Evidence.Outcome.UNPUBLISHED : Evidence.Outcome.UNKNOWN, 0);
            return new OpenNoticeResult(Optional.empty(), false);
        }
        String account;
        String deployment;
        try {
            account = YuketangLiveParser.visibleText(view.accountLabel(), 256);
            deployment = YuketangLiveParser.visibleText(view.deployment(), 256);
        } catch (InputFailure invalid) {
            record(Evidence.Kind.CONNECTOR_DIRECTORY, Evidence.Outcome.REJECTED, 0);
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.UNKNOWN, 0);
            return new OpenNoticeResult(Optional.empty(), false);
        }
        if (!account.equals(context.accountLabel())) {
            record(Evidence.Kind.CONNECTOR_DIRECTORY, Evidence.Outcome.REJECTED, 0);
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.UNKNOWN, 0);
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
        rememberDeployment(source, deployment);
        List<YuketangLiveParser.NormalizedCard> cards;
        try {
            cards = YuketangLiveParser.normalizedCards(view);
        } catch (InputFailure invalid) {
            record(Evidence.Kind.CONNECTOR_DIRECTORY, Evidence.Outcome.REJECTED, 0);
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.UNKNOWN, 0);
            return new OpenNoticeResult(Optional.empty(), false);
        }
        List<YuketangLiveParser.NormalizedCard> matching = cards.stream()
                .filter(card -> card.title().equals(binding.course())
                        && card.classLabel().equals(binding.group()))
                .toList();
        boolean activeRisk = matching.stream().anyMatch(card -> !card.openNotice().isEmpty());
        record(Evidence.Kind.CONNECTOR_DIRECTORY, Evidence.Outcome.OK, cards.size());
        if (matching.size() != 1) {
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.UNKNOWN, 0);
            return new OpenNoticeResult(Optional.empty(), activeRisk);
        }
        YuketangLiveParser.NormalizedCard card = matching.getFirst();
        if (card.openNotice().isEmpty()) {
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.OK, 0);
            return new OpenNoticeResult(Optional.empty(), false);
        }
        if (card.noticeKey().isBlank()) {
            record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.UNKNOWN, 0);
            return new OpenNoticeResult(Optional.empty(), true);
        }
        RawItem item = YuketangLiveParser.announcementItem(source,
                new YuketangLiveParser.DirectoryText(account, deployment), binding, card, observedAt);
        record(Evidence.Kind.CONNECTOR_OPEN_NOTICE, Evidence.Outcome.OK, 1);
        return new OpenNoticeResult(Optional.of(item), true);
    }

    private List<RawItem> readClassroomLogs(YuketangBrowserSession session, SourceKey source,
                                            CourseConnector.Binding binding, Instant observedAt)
            throws InputFailure, InterruptedException {
        YuketangLogStream stream = null;
        try {
            diagnostics.enter(YuketangDiagnostics.Stage.DETAIL);
            stream = session.openClassroomLogs(binding, context.accountLabel());
            if (stream == null) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            checkInterrupted();
            YuketangLogHeaderView header = YuketangPageReader.header(stream, waiter);
            checkInterrupted();
            if (header.state() == YuketangPageState.LOGIN_REQUIRED) {
                throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
            }
            if (header.state() == YuketangPageState.UNAVAILABLE) {
                throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
            }
            if (header.state() == YuketangPageState.INVALID) {
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            YuketangLiveParser.HeaderText text = YuketangLiveParser.logHeader(header,
                    context.accountLabel(), binding);
            rememberDeployment(source, text.deployment());
            if (binding.access().contains(CourseConnector.Access.TASKS)) {
                switch (header.taskAvailability()) {
                    case UNPUBLISHED -> record(Evidence.Kind.CONNECTOR_TASKS,
                            Evidence.Outcome.UNPUBLISHED, 0);
                    case EMPTY_CONFIRMED -> record(Evidence.Kind.CONNECTOR_TASKS,
                            Evidence.Outcome.OK, 0);
                    case PRESENT, UNKNOWN -> record(Evidence.Kind.CONNECTOR_TASKS,
                            Evidence.Outcome.UNKNOWN, 0);
                }
            }
            if (header.state() == YuketangPageState.UNPUBLISHED) {
                record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.UNPUBLISHED, 0);
                return List.of();
            }
            diagnostics.enter(YuketangDiagnostics.Stage.RECORDS);
            LinkedHashMap<String, RawItem> unique = new LinkedHashMap<>();
            boolean ended = false;
            int batches = 0;
            while (!ended) {
                if (++batches > MAX_LOG_BATCHES) {
                    throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                }
                checkInterrupted();
                YuketangLogBatchView batch = YuketangPageReader.batch(stream, waiter);
                checkInterrupted();
                switch (batch.state()) {
                    case LOGIN_REQUIRED -> throw new InputFailure(InputFailure.Reason.LOGIN_REQUIRED);
                    case UNAVAILABLE -> throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                    case INVALID -> throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                    case PENDING -> throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
                    case UNPUBLISHED -> {
                        if (!batch.rows().isEmpty() || !unique.isEmpty()) {
                            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                        }
                        record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG,
                                Evidence.Outcome.UNPUBLISHED, 0);
                        return List.of();
                    }
                    case READY -> {
                        for (YuketangLogRowView row : batch.rows()) {
                            RawItem item = YuketangLiveParser.logItem(source, text, row, observedAt);
                            RawItem previous = unique.get(item.key().localId());
                            if (previous != null) {
                                if (!sameLogBusiness(previous, item)) {
                                    throw new InputFailure(InputFailure.Reason.INVALID_DATA);
                                }
                                continue;
                            }
                            unique.put(item.key().localId(), item);
                        }
                        if (batch.endMarkerSeen()) {
                            ended = true;
                        }
                    }
                }
            }
            List<RawItem> items = List.copyOf(unique.values());
            record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.OK, items.size());
            return items;
        } catch (InputFailure failure) {
            record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG,
                    failure.reason() == InputFailure.Reason.INVALID_DATA
                            ? Evidence.Outcome.REJECTED : Evidence.Outcome.FAILED, 0);
            throw failure;
        } finally {
            if (stream != null) {
                try {
                    stream.close();
                } catch (RuntimeException ignored) {
                    // Closing a bounded stream must not expose browser diagnostics.
                }
            }
        }
    }

    private YuketangBrowserSession ensureBrowser() throws InputFailure, InterruptedException {
        if (browser != null) {
            return browser;
        }
        checkInterrupted();
        diagnostics.enter(YuketangDiagnostics.Stage.LAUNCH);
        YuketangBrowserSession opened = browserFactory.open(context.profile(), context.timeout());
        if (opened == null) {
            throw new InputFailure(InputFailure.Reason.UNAVAILABLE);
        }
        browser = opened;
        return opened;
    }

    private void resetBrowserQuietly() {
        YuketangBrowserSession current = browser;
        browser = null;
        if (current != null) {
            try {
                current.close();
            } catch (RuntimeException ignored) {
                // Keep the classified failure only.
            }
        }
        diagnostics.enter(YuketangDiagnostics.Stage.CLOSE);
    }

    private void rememberDeployment(SourceKey source, String deployment) throws InputFailure {
        String previous = deployments.putIfAbsent(source, deployment);
        if (previous != null && !previous.equals(deployment)) {
            record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.REJECTED, 0);
            throw new InputFailure(InputFailure.Reason.INVALID_DATA);
        }
    }

    private static boolean sameLogBusiness(RawItem left, RawItem right) {
        return left.kind() == right.kind()
                && left.revision() == right.revision()
                && left.title().equals(right.title())
                && left.body().equals(right.body())
                && left.dueAt().equals(right.dueAt())
                && left.progress() == right.progress();
    }

    private void validateObserved(List<RawItem> items) throws InputFailure {
        for (RawItem item : items) {
            RawItem previous = observed.get(item.key());
            if (previous == null) {
                continue;
            }
            if (item.revision() < previous.revision()) {
                record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.REJECTED, 0);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
            if (item.revision() == previous.revision() && !sameLogBusiness(previous, item)) {
                record(Evidence.Kind.CONNECTOR_CLASSROOM_LOG, Evidence.Outcome.REJECTED, 0);
                throw new InputFailure(InputFailure.Reason.INVALID_DATA);
            }
        }
    }

    private void commitObserved(List<RawItem> items) {
        for (RawItem item : items) {
            RawItem previous = observed.get(item.key());
            if (previous == null || item.revision() >= previous.revision()) {
                observed.put(item.key(), item);
            }
        }
    }

    private void record(Evidence.Kind kind, Evidence.Outcome outcome, int count) {
        evidence.record(new Evidence(kind, clock.instant(), Optional.empty(), outcome, count));
    }

    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Yuketang session is closed");
        }
    }

    private static void checkInterrupted() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
    }
}
