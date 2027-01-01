package org.quietcampus.app;

import org.quietcampus.api.CourseConnector;
import org.quietcampus.api.InputFailure;
import org.quietcampus.api.PullInput;
import org.quietcampus.desktop.WorkspaceCourses;
import org.quietcampus.domain.SourceKey;
import org.quietcampus.storage.PrivateWorkspace;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.function.Function;

import static org.quietcampus.api.CourseConnector.*;
import static org.quietcampus.api.InputFailure.Reason.*;

/** Explicit shortlist for this workspace. No caller-supplied path, URL, credentials or plugin names. */
final class CourseConnectorHost implements AutoCloseable {
    static final Duration LIMIT = Duration.ofSeconds(75);
    static final Duration ARRIVAL_LIMIT = Duration.ofMinutes(5);

    @FunctionalInterface interface OwnerReader {
        Import read(Selection query, SourceKey source, Optional<String> cursor,
                    BiConsumer<String, Integer> diagnostic, Predicate<String> confirm)
                throws InputFailure, InterruptedException;
    }

    record Import(Match match, PullInput.Page page) {
        @Override public String toString() { return "Import[private]"; }
    }

    @FunctionalInterface interface ExerciseRunner {
        MoocDelegation.Decision run(PrivateWorkspace db, Context context, org.quietcampus.domain.RawItem item,
                MoocDelegation.Permit permit, java.util.function.BooleanSupplier active)
                throws InputFailure, InterruptedException;
    }

    // Each lookup owns its diagnostic sink. A late browser callback cannot label a later request.
    record PublicMooc(Function<BiConsumer<String, Integer>, CourseConnector> create,
                      BiFunction<BiConsumer<String, Integer>, Predicate<String>, CourseConnector> arrive,
                      OwnerReader reader, ExerciseRunner exercise)
            implements CourseConnector {
        PublicMooc(Function<BiConsumer<String, Integer>, CourseConnector> create,
                   BiFunction<BiConsumer<String, Integer>, Predicate<String>, CourseConnector> arrive,
                   OwnerReader reader) {
            this(create, arrive, reader, null);
        }
        PublicMooc(Function<BiConsumer<String, Integer>, CourseConnector> create,
                   BiFunction<BiConsumer<String, Integer>, Predicate<String>, CourseConnector> arrive) {
            this(create, arrive, null);
        }
        PublicMooc(Function<BiConsumer<String, Integer>, CourseConnector> create) { this(create, null); }
        @Override public String id() { return "mooc"; }
        @Override public Match match(Selection query) throws InputFailure, InterruptedException {
            return create.apply((key, n) -> {}).match(query);
        }
        @Override public Session open(Context context) throws InputFailure {
            return create.apply((key, n) -> {}).open(context);
        }
    }

    static final class DirectoryHint implements BiConsumer<String, Integer> {
        private volatile WorkspaceCourses.Problem problem;

        @Override public void accept(String signal, Integer count) {
            if (signal == null || count == null || count <= 0) return;
            switch (signal) {
                case "HOME_302" -> problem = WorkspaceCourses.Problem.HOME_REDIRECT;
                case "SHELL_VISIBLE", "DIRECTORY", "CANDIDATE" -> problem = null;
                case "IDENTITY_MISSING", "IDENTITY_AMBIGUOUS" -> problem = WorkspaceCourses.Problem.OWNER_UNVERIFIED;
                case "TERM_MISSING" -> problem = WorkspaceCourses.Problem.TERM_UNVERIFIED;
            }
        }

        WorkspaceCourses.Result<WorkspaceCourses.Candidate> explain(
                WorkspaceCourses.Result<WorkspaceCourses.Candidate> result) {
            var hint = problem;
            var reason = result.problem().orElse(null);
            return hint != null && (reason == WorkspaceCourses.Problem.UNAVAILABLE
                    || reason == WorkspaceCourses.Problem.MISMATCH) ? WorkspaceCourses.Result.failed(hint) : result;
        }
    }

    enum Slot {
        PUBLIC("mooc", "mooc", "中国大学 MOOC", "近代物理", null),
        CLASS("mooc", "spoc", "同步 SPOC", "近代物理", null),
        LESSON("yuketang", "classroom", "雨课堂", "大学物理AII-2026", "计算机专业");

        final String platform;
        final String section;
        final String label;
        final String course;
        final Optional<String> group;
        final SourceKey source;

        Slot(String platform, String section, String label, String course, String group) {
            this.platform = platform;
            this.section = section;
            this.label = label;
            this.course = course;
            this.group = Optional.ofNullable(group);
            this.source = new SourceKey(platform, "courses", section);
        }

        String metadata() { return "teaching.binding.v1." + section; }

        Binding binding(Match match) {
            return new Binding(source, section, match.course(), match.group(), this == LESSON
                    ? Set.of(Access.LOGS, Access.TASKS, Access.OPEN_NOTICE)
                    : Set.of(Access.TASKS, Access.PREVIEW));
        }

        Selection selection(Path profile, Optional<String> account, Clock clock) {
            return new Selection(profile, section, course, group, account, clock, LIMIT);
        }

        Match checked(Selection selection, Match match) throws InputFailure {
            if (this == LESSON && !course.equals(match.course())) throw new InputFailure(INVALID_DATA);
            return selection.checked(match);
        }

        String title(Match match) {
            String name = label + " · " + match.course();
            return name.length() <= 128 ? name : label;
        }
    }

    private record Pending(Slot slot, Match match, Instant until, Optional<CourseImport> list) {}
    record Approval(Map<SourceKey, String> labels, Optional<CourseImport> list) {}
    private final Map<String, LiveCoursePort> ports = new HashMap<>();
    private final Map<UUID, Pending> pending = new ConcurrentHashMap<>();
    private final Set<String> spent = ConcurrentHashMap.newKeySet();
    private final PrivateWorkspace db;
    private final Clock clock;
    private volatile boolean closed;
    private final boolean includeSpoc;

    /** Factories are explicitly supplied at assembly. Missing drivers keep saved sources visible. */
    CourseConnectorHost(PrivateWorkspace db, Clock clock, Path root, List<CourseConnector> factories) {
        this(db, clock, root, factories, true);
    }

    CourseConnectorHost(PrivateWorkspace db, Clock clock, Path root, List<CourseConnector> factories,
                        boolean includeSpoc) {
        this.includeSpoc = includeSpoc;
        this.db = db;
        this.clock = clock;
        if (!root.isAbsolute() || !root.normalize().equals(root)) throw new IllegalArgumentException("Course root");
        Map<String, CourseConnector> explicit = new HashMap<>();
        for (var factory : factories) {
            String id = factory.id();
            if (!Set.of("mooc", "yuketang").contains(id) || explicit.putIfAbsent(id, factory) != null) {
                throw new IllegalArgumentException("Unexpected course connector");
            }
        }
        for (String id : List.of("mooc", "yuketang")) {
            if (db.metadata("teaching.review.v1." + id).isPresent()) spent.add(id);
            var profile = root.resolve(id.equals("mooc") ? "MOOC-P0" : "Yuketang-P0").resolve("Chrome");
            var port = new LiveCoursePort(id, explicit.get(id), profile, clock, () -> reserveRead(id));
            ports.put(id, port);
            for (var slot : Slot.values()) {
                if (!includeSpoc && slot == Slot.CLASS) continue;
                if (slot.platform.equals(id)) {
                    db.metadata(slot.metadata()).ifPresent(raw -> {
                        try {
                            var match = decode(raw);
                            slot.checked(slot.selection(profile, port.account(), clock), match);
                            port.restore(slot, match);
                        } catch (IllegalArgumentException | InputFailure invalid) {
                            port.reject();
                        }
                    });
                }
            }
        }
    }

    /** One granted question per platform. Reserve before I/O, never persist the actual question. */
    private synchronized boolean reserveRead(String platform) {
        String key = "teaching.review.v1." + platform;
        var old = db.metadataBatch(Set.of(key));
        if (closed || !old.values().isEmpty()) return false;
        db.updateMetadata(old.version(), Map.of(key, "used"), Set.of());
        spent.add(platform);
        return true;
    }

    private static Match decode(String encoded) {
        var fields = encoded.split("\n", -1);
        if (fields.length != 3) throw new IllegalArgumentException("Invalid course metadata");
        return new Match(fields[0], fields[1], fields[2]);
    }

    static void checkProfile(Path profile) throws InputFailure {
        try {
            Path current = profile.getRoot();
            for (Path component : profile) {
                current = current.resolve(component);
                var attributes = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isSymbolicLink() || attributes.isOther() || Files.isSymbolicLink(current)) {
                    throw new InputFailure(INVALID_DATA);
                }
                if (!attributes.isDirectory()) throw new InputFailure(UNAVAILABLE);
            }
            if (!profile.toRealPath().equals(profile)) throw new InputFailure(INVALID_DATA);
        } catch (java.nio.file.NoSuchFileException missing) {
            throw new InputFailure(LOGIN_REQUIRED);
        } catch (IOException | SecurityException unavailable) {
            throw new InputFailure(UNAVAILABLE);
        }
    }

    List<LiveCoursePort> inputs() { return List.copyOf(ports.values()); }

    Set<SourceKey> scopes() {
        return includeSpoc ? Set.of(Slot.PUBLIC.source, Slot.CLASS.source, Slot.LESSON.source)
                : Set.of(Slot.PUBLIC.source, Slot.LESSON.source);
    }

    Map<SourceKey, String> labels() {
        var labels = new HashMap<SourceKey, String>();
        ports.values().forEach(port -> port.bindings().forEach((slot, match) ->
                labels.put(slot.source, slot.title(match))));
        return Map.copyOf(labels);
    }

    List<WorkspaceCourses.Option> options() {
        var result = new ArrayList<WorkspaceCourses.Option>();
        for (var slot : Slot.values()) {
            if (!includeSpoc && slot == Slot.CLASS) continue;
            var port = ports.get(slot.platform);
            result.add(new WorkspaceCourses.Option(slot.section, slot.label + " · " + slot.course, port.state(slot)));
        }
        return List.copyOf(result);
    }

    WorkspaceCourses.Candidate find(String section, UUID request) throws InputFailure, InterruptedException {
        return find(section, request, new DirectoryHint());
    }

    WorkspaceCourses.Candidate find(String section, UUID request, DirectoryHint hint)
            throws InputFailure, InterruptedException {
        return find(section, request, hint, null);
    }

    boolean supportsOwnerArrival() {
        var port = ports.get(Slot.PUBLIC.platform);
        return !closed && port != null && port.supportsOwnerArrival();
    }

    boolean supportsOwnerList() {
        return !closed && ports.get(Slot.PUBLIC.platform).supportsOwnerList();
    }

    WorkspaceCourses.Candidate readWithOwner(UUID request, DirectoryHint hint, Predicate<String> confirm)
            throws InputFailure, InterruptedException {
        var slot = Slot.PUBLIC;
        var port = ports.get(slot.platform);
        var previous = Optional.ofNullable(port.bindings().get(slot));
        var before = db.inbox().state(slot.source);
        var result = port.readWithOwner(previous, before.cursor(), hint, confirm);
        var list = new CourseImport(before, previous, result.page());
        list.validate(db.inbox());
        return remember(request, slot, result.match(), Optional.of(list));
    }

    WorkspaceCourses.Candidate find(String section, UUID request, DirectoryHint hint, Predicate<String> confirm)
            throws InputFailure, InterruptedException {
        var slot = java.util.Arrays.stream(Slot.values()).filter(s -> s.section.equals(section)).findFirst()
                .orElseThrow(() -> new InputFailure(INVALID_DATA));
        if (!includeSpoc && slot == Slot.CLASS) throw new InputFailure(INVALID_DATA);
        if (closed) throw new InterruptedException();
        var port = ports.get(slot.platform);
        var match = port.match(slot, hint, confirm);
        return remember(request, slot, match, Optional.empty());
    }

    private synchronized WorkspaceCourses.Candidate remember(UUID request, Slot slot, Match match,
                                                              Optional<CourseImport> list)
            throws InputFailure, InterruptedException {
        Instant now = clock.instant();
        pending.values().removeIf(old -> !now.isBefore(old.until()) || old.slot() == slot);
        if (pending.putIfAbsent(request, new Pending(slot, match, now.plusSeconds(120), list)) != null) {
            throw new InputFailure(INVALID_DATA);
        }
        if (closed || Thread.currentThread().isInterrupted()) {
            cancel(request);
            throw new InterruptedException();
        }
        return new WorkspaceCourses.Candidate(request, match.course(), match.group(), list.map(CourseImport::summary));
    }

    void cancel(UUID request) { pending.remove(request); }

    // The public MOOC connector appends an owner fingerprint to the visible nickname.
    // Strip it only for this manual comparison. Persist and reopen with the entire binding.
    private static String displayName(Pending choice) {
        String label = choice.match().accountLabel();
        return choice.slot() == Slot.PUBLIC ? label.replaceFirst(" · [0-9a-f]{32}$", "") : label;
    }

    /** Called on the workspace worker only after a second, explicit UI action. */
    Approval confirm(UUID ticket, String expectedAccount) throws InputFailure {
        var choice = pending.remove(ticket);
        if (closed || choice == null || !clock.instant().isBefore(choice.until())
                || expectedAccount == null || expectedAccount.isBlank()
                || !displayName(choice).equals(expectedAccount)) throw new InputFailure(INVALID_DATA);
        var match = choice.match();
        var slot = choice.slot();
        var port = ports.get(slot.platform);
        if (choice.list().isPresent()) {
            var list = choice.list().get();
            if (!supportsOwnerList() || !list.previous().equals(Optional.ofNullable(port.bindings().get(slot)))) {
                throw new InputFailure(INVALID_DATA);
            }
            list.validate(db.inbox());
            if (list.previous().isPresent()) return new Approval(Map.of(), choice.list());
        }
        port.bind(slot, match, () -> {
            var before = db.metadataBatch(Set.of(slot.metadata()));
            if (!before.values().isEmpty()) throw new IllegalStateException("Binding already exists");
            db.updateMetadata(before.version(), Map.of(slot.metadata(),
                    String.join("\n", match.accountLabel(), match.course(), match.group())),
                    slot == Slot.PUBLIC ? Set.of(SpocPairing.KEY) : Set.of());
        });
        return new Approval(Map.of(slot.source, slot.title(match)), choice.list());
    }

    boolean hasPublicExercise() {
        return !closed && ports.get(Slot.PUBLIC.platform).hasPublicExercise();
    }

    MoocDelegation.Decision exercise(org.quietcampus.domain.RawItem item, MoocDelegation.Permit permit,
                                     java.util.function.BooleanSupplier active)
            throws InputFailure, InterruptedException {
        return ports.get(Slot.PUBLIC.platform).exercise(db, item, permit, active);
    }

    boolean canPreview(SourceKey source) {
        var port = ports.get(source.pluginId());
        return !closed && port != null && port.canPreview(source);
    }

    boolean mayStartPreview(SourceKey source) {
        return canPreview(source) && !spent.contains(source.pluginId());
    }

    @Override public void close() {
        closed = true;
        pending.clear();
        ports.values().forEach(LiveCoursePort::close);
    }
}
