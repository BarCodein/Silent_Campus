import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Offline boundary probe for the personal QQ/WeChat research.
 *
 * <p>This class never opens a file, network connection, clipboard, process,
 * system notification, client window or chat database. All values below are
 * synthetic fixtures. The preview shape is supplied by a fixture, not guessed
 * from production text; absent fields stay absent and are not filled in.
 */
public final class PersonalImCheck {
    private PersonalImCheck() {
    }

    enum Platform { QQ, WEIXIN }

    enum Route {
        WINDOWS_NOTIFICATION(false),
        BOT_DIRECT(true),
        BOT_GROUP_AT(true),
        BOT_GROUP_ALL(true),
        BOT_GROUP_UNVERIFIED(true);

        final boolean bot;

        Route(boolean bot) {
            this.bot = bot;
        }

        boolean isGroup() {
            return this == BOT_GROUP_AT || this == BOT_GROUP_ALL || this == BOT_GROUP_UNVERIFIED;
        }
    }

    enum ChatKind {
        PERSONAL_DIRECT(true, false),
        PERSONAL_GROUP(true, false),
        BOT_DIRECT(false, true),
        BOT_GROUP(false, true),
        UNKNOWN(false, false);

        final boolean personal;
        final boolean bot;

        ChatKind(boolean personal, boolean bot) {
            this.personal = personal;
            this.bot = bot;
        }
    }

    enum Permission { ALLOWED, DENIED, UNSPECIFIED }

    enum Delivery { DELIVERED, NOT_DELIVERED }

    // A fixture-provided hint. Unknown means the adapter did not establish a shape.
    enum NoticeShape { TEXT, SUMMARY, MERGED, MISSING, UNKNOWN }

    enum Outcome {
        IGNORED_OTHER_APP,
        COVERAGE_GAP,
        UNSUPPORTED_SCOPE,
        SUMMARY_OR_MERGED,
        MISSING_BODY,
        ID_MISSING,
        PREVIEW,
        BOT_MESSAGE,
        BOT_GROUP_MESSAGE,
        DUPLICATE,
        UPDATED,
        ID_REUSED
    }

    record Source(Platform platform, Route route, String app, String account) {
        Source {
            Objects.requireNonNull(platform);
            Objects.requireNonNull(route);
            Objects.requireNonNull(app);
            Objects.requireNonNull(account);
        }
    }

    record Chat(Optional<String> stableId, String displayName, ChatKind kind, boolean muted) {
        Chat {
            Objects.requireNonNull(stableId);
            Objects.requireNonNull(displayName);
            Objects.requireNonNull(kind);
        }
    }

    @FunctionalInterface
    interface PreviewReader {
        List<String> read();
    }

    record Envelope(
            Source source,
            Optional<Chat> chat,
            Optional<String> eventId,
            Optional<String> versionToken,
            Permission permission,
            Delivery delivery,
            NoticeShape shape,
            PreviewReader preview) {
        Envelope {
            Objects.requireNonNull(source);
            Objects.requireNonNull(chat);
            Objects.requireNonNull(eventId);
            Objects.requireNonNull(versionToken);
            Objects.requireNonNull(permission);
            Objects.requireNonNull(delivery);
            Objects.requireNonNull(shape);
            Objects.requireNonNull(preview);
        }
    }

    /**
     * messageCount and coverageComplete are deliberately never guessed from
     * the number of events, text elements or sample count.
     */
    record Decision(
            Outcome outcome,
            Optional<String> text,
            boolean identityVerified,
            boolean personalScopeVerified,
            boolean botScope,
            boolean requiresOriginal,
            boolean coverageComplete,
            OptionalInt messageCount) {
        Decision withScope(Optional<String> newText, boolean newIdentityVerified,
                           boolean newPersonalScopeVerified, boolean newBotScope) {
            return new Decision(outcome, newText, newIdentityVerified,
                    newPersonalScopeVerified, newBotScope, requiresOriginal,
                    coverageComplete, messageCount);
        }
    }

    record Snapshot(
            NoticeShape shape,
            String fingerprint,
            Optional<String> text,
            boolean identityVerified,
            boolean personalScopeVerified,
            boolean botScope,
            boolean requiresOriginal) {
    }

    static String personalApp(Platform platform) {
        return platform == Platform.QQ ? "synthetic.qq" : "synthetic.weixin";
    }

    static String botApp(Platform platform) {
        return platform == Platform.QQ ? "synthetic.qqbot" : "synthetic.weixinbot";
    }

    static final class Ledger {
        record Key(
                Platform platform,
                Route route,
                String app,
                String account,
                String conversation,
                String eventId,
                String token) {
        }

        record Base(
                Platform platform,
                Route route,
                String app,
                String account,
                String conversation,
                String eventId) {
        }

        private final Platform platform;
        private final Map<Key, Snapshot> seen = new LinkedHashMap<>();
        private final Set<Base> bases = new HashSet<>();
        private int anonymousEvents;

        Ledger(Platform platform) {
            this.platform = Objects.requireNonNull(platform);
        }

        Decision accept(Envelope envelope) {
            Source source = envelope.source();
            if (source.platform() != platform) {
                throw new IllegalArgumentException("platform mismatch");
            }
            Chat chat = envelope.chat().orElseGet(
                    () -> new Chat(Optional.empty(), "", ChatKind.UNKNOWN, false));
            Route route = source.route();

            if (route == Route.WINDOWS_NOTIFICATION) {
                // Guard order matters: no preview reader is called before these checks.
                if (envelope.permission() != Permission.ALLOWED) {
                    return withoutBody(Outcome.COVERAGE_GAP, true);
                }
                if (!personalApp(platform).equals(source.app())) {
                    return withoutBody(Outcome.IGNORED_OTHER_APP, false);
                }
                if (envelope.delivery() != Delivery.DELIVERED) {
                    return withoutBody(Outcome.COVERAGE_GAP, true);
                }
            } else {
                Decision rejected = validateBotRoute(route, chat);
                if (rejected != null) {
                    return rejected;
                }
            }

            List<String> elements = envelope.preview().read();
            if (elements == null) {
                elements = List.of();
            }
            List<String> safeElements = List.copyOf(elements);
            String body = safeElements.size() < 2
                    ? ""
                    : String.join("\n", safeElements.subList(1, safeElements.size())).strip();

            boolean botScope = route.bot || chat.kind().bot;
            boolean personalScope = route == Route.WINDOWS_NOTIFICATION
                    && chat.kind().personal && !botScope;
            boolean identityVerified = chat.stableId().isPresent()
                    && !chat.stableId().get().isBlank();

            Outcome classification;
            if (envelope.shape() == NoticeShape.SUMMARY
                    || envelope.shape() == NoticeShape.MERGED) {
                classification = Outcome.SUMMARY_OR_MERGED;
            } else if (envelope.shape() == NoticeShape.MISSING || body.isBlank()) {
                classification = Outcome.MISSING_BODY;
            } else if (botScope) {
                classification = route.isGroup() || chat.kind() == ChatKind.BOT_GROUP
                        ? Outcome.BOT_GROUP_MESSAGE
                        : Outcome.BOT_MESSAGE;
            } else {
                classification = Outcome.PREVIEW;
            }

            Optional<String> text = switch (classification) {
                case PREVIEW, BOT_MESSAGE, BOT_GROUP_MESSAGE -> Optional.of(body);
                default -> Optional.empty();
            };

            boolean requiresOriginal;
            if (classification == Outcome.PREVIEW) {
                requiresOriginal = !(personalScope && identityVerified)
                        || envelope.shape() == NoticeShape.UNKNOWN;
            } else if (classification == Outcome.BOT_MESSAGE
                    || classification == Outcome.BOT_GROUP_MESSAGE) {
                requiresOriginal = !identityVerified
                        || envelope.shape() == NoticeShape.UNKNOWN
                        || route == Route.WINDOWS_NOTIFICATION;
            } else {
                requiresOriginal = true;
            }

            String eventId = envelope.eventId().orElse("").strip();
            String token = envelope.versionToken().orElse("").strip();
            if (eventId.isEmpty() || token.isEmpty()) {
                anonymousEvents++;
                // An absent event/version token is not synthesized from the display name or body.
                return withoutBody(Outcome.ID_MISSING, true)
                        .withScope(text, identityVerified, personalScope, botScope);
            }

            String conversationKey = chat.stableId().orElse("");
            Key key = new Key(platform, route, source.app(), source.account(),
                    conversationKey, eventId, token);
            Base base = new Base(platform, route, source.app(), source.account(),
                    conversationKey, eventId);
            String fingerprint = fingerprint(envelope.shape(), safeElements);
            Snapshot prior = seen.get(key);
            if (prior != null && prior.fingerprint().equals(fingerprint)) {
                return new Decision(Outcome.DUPLICATE, prior.text(),
                        prior.identityVerified(), prior.personalScopeVerified(),
                        prior.botScope(), false, false, OptionalInt.empty());
            }

            Outcome outcome = classification;
            boolean finalRequiresOriginal = requiresOriginal;
            if (prior != null) {
                outcome = Outcome.UPDATED;
                finalRequiresOriginal = true;
            } else if (bases.contains(base)) {
                outcome = Outcome.ID_REUSED;
                finalRequiresOriginal = true;
            }

            Snapshot snapshot = new Snapshot(envelope.shape(), fingerprint, text,
                    identityVerified, personalScope, botScope, finalRequiresOriginal);
            seen.put(key, snapshot);
            bases.add(base);
            return new Decision(outcome, text, identityVerified, personalScope,
                    botScope, finalRequiresOriginal, false, OptionalInt.empty());
        }

        private Decision validateBotRoute(Route route, Chat chat) {
            boolean compatible = switch (route) {
                case BOT_DIRECT -> chat.kind() == ChatKind.BOT_DIRECT;
                case BOT_GROUP_AT, BOT_GROUP_ALL -> chat.kind() == ChatKind.BOT_GROUP;
                case BOT_GROUP_UNVERIFIED, WINDOWS_NOTIFICATION -> false;
            };
            if (!compatible) {
                return withoutBody(Outcome.UNSUPPORTED_SCOPE, true);
            }
            if (platform == Platform.WEIXIN && route.isGroup()) {
                return withoutBody(Outcome.UNSUPPORTED_SCOPE, true);
            }
            return null;
        }

        int observedEvents() {
            return seen.size() + anonymousEvents;
        }

        List<String> storedBodies() {
            List<String> result = new ArrayList<>();
            for (Snapshot snapshot : seen.values()) {
                snapshot.text().ifPresent(result::add);
            }
            return List.copyOf(result);
        }

        private static Decision withoutBody(Outcome outcome, boolean requiresOriginal) {
            return new Decision(outcome, Optional.empty(), false, false, false,
                    requiresOriginal, false, OptionalInt.empty());
        }

        private static String fingerprint(NoticeShape shape, List<String> elements) {
            return shape.name() + "\u0000" + String.join("\u001f", elements);
        }
    }

    static Chat chat(String stableId, String displayName, ChatKind kind, boolean muted) {
        Optional<String> id = stableId == null || stableId.isBlank()
                ? Optional.empty()
                : Optional.of(stableId);
        return new Chat(id, displayName, kind, muted);
    }

    static PreviewReader text(String... elements) {
        return () -> List.of(elements);
    }

    static PreviewReader unreadable() {
        return () -> {
            throw new AssertionError("preview was read before the guard");
        };
    }

    static Envelope window(
            Platform platform,
            String app,
            Chat chat,
            String eventId,
            String token,
            Permission permission,
            Delivery delivery,
            NoticeShape shape,
            PreviewReader preview) {
        return new Envelope(new Source(platform, Route.WINDOWS_NOTIFICATION, app, "fixture-account-A"),
                Optional.ofNullable(chat), Optional.ofNullable(eventId),
                Optional.ofNullable(token), permission, delivery, shape, preview);
    }

    static Envelope personal(
            Platform platform,
            Chat chat,
            String eventId,
            String token,
            NoticeShape shape,
            PreviewReader preview) {
        return window(platform, personalApp(platform), chat, eventId, token,
                Permission.ALLOWED, Delivery.DELIVERED, shape, preview);
    }

    static Envelope bot(
            Platform platform,
            Route route,
            Chat chat,
            String eventId,
            String token,
            NoticeShape shape,
            PreviewReader preview) {
        return new Envelope(new Source(platform, route, botApp(platform), "fixture-account-A"),
                Optional.ofNullable(chat), Optional.ofNullable(eventId),
                Optional.ofNullable(token), Permission.ALLOWED, Delivery.DELIVERED, shape, preview);
    }

    static final class Probe {
        final String label;
        final List<Decision> decisions = new ArrayList<>();
        int passed;

        Probe(String label) {
            this.label = label;
        }

        Decision accept(Ledger ledger, Envelope envelope) {
            Decision decision = ledger.accept(envelope);
            decisions.add(decision);
            return decision;
        }

        void check(String name, Object expected, Object actual) {
            if (!Objects.equals(expected, actual)) {
                throw new AssertionError(label + "/" + name
                        + " expected=" + expected + " actual=" + actual);
            }
            passed++;
        }

        void checkAllNoCountsOrCompleteness() {
            for (Decision decision : decisions) {
                if (decision.messageCount().isPresent()) {
                    throw new AssertionError(label + "/message-count-inferred");
                }
            }
            passed++;
            for (Decision decision : decisions) {
                if (decision.coverageComplete()) {
                    throw new AssertionError(label + "/coverage-claimed");
                }
            }
            passed++;
        }
    }

    static int verify(Platform platform) {
        Probe t = new Probe(platform.name().toLowerCase(Locale.ROOT));
        String app = personalApp(platform);
        Chat direct = chat("dm-fixture-1", "合成老师A", ChatKind.PERSONAL_DIRECT, false);

        // Permission and source guards must not touch preview data.
        Ledger guard = new Ledger(platform);
        Decision denied = t.accept(guard, window(platform, app, direct, "os-denied", "t-denied",
                Permission.DENIED, Delivery.DELIVERED, NoticeShape.TEXT, unreadable()));
        t.check("permission-denied-outcome", Outcome.COVERAGE_GAP, denied.outcome());
        t.check("permission-denied-no-text", true, denied.text().isEmpty());
        t.check("permission-denied-no-events", 0, guard.observedEvents());

        Decision unspecified = t.accept(guard, window(platform, app, direct, "os-unspecified", "t-unspecified",
                Permission.UNSPECIFIED, Delivery.DELIVERED, NoticeShape.TEXT, unreadable()));
        t.check("permission-unspecified-outcome", Outcome.COVERAGE_GAP, unspecified.outcome());

        Decision wrongApp = t.accept(guard, window(platform, "synthetic.other", direct,
                "os-other-app", "t-other-app", Permission.ALLOWED, Delivery.DELIVERED,
                NoticeShape.TEXT, unreadable()));
        t.check("other-app-outcome", Outcome.IGNORED_OTHER_APP, wrongApp.outcome());
        t.check("other-app-no-text", true, wrongApp.text().isEmpty());
        t.check("other-app-no-events", 0, guard.observedEvents());

        Chat mutedGroup = chat("gp-muted-fixture", "静音课程群（合成）", ChatKind.PERSONAL_GROUP, true);
        Decision mutedAbsent = t.accept(guard, window(platform, app, mutedGroup,
                "os-muted-absent", "t-muted-absent", Permission.ALLOWED, Delivery.NOT_DELIVERED,
                NoticeShape.TEXT, unreadable()));
        t.check("muted-absent-outcome", Outcome.COVERAGE_GAP, mutedAbsent.outcome());
        t.check("muted-absent-no-events", 0, guard.observedEvents());

        // Private direct preview, duplicate delivery, in-place replacement and ID reuse.
        Ledger directLedger = new Ledger(platform);
        Decision first = t.accept(directLedger, personal(platform, direct, "os-dm-1", "t-dm-1",
                NoticeShape.TEXT, text("合成老师A", "周五交报告")));
        t.check("direct-preview-outcome", Outcome.PREVIEW, first.outcome());
        t.check("direct-preview-text", Optional.of("周五交报告"), first.text());
        t.check("direct-preview-identity", true, first.identityVerified());
        t.check("direct-preview-personal-scope", true, first.personalScopeVerified());
        t.check("direct-preview-not-bot", false, first.botScope());
        t.check("direct-preview-complete-enough", false, first.requiresOriginal());
        t.check("direct-preview-event-count", 1, directLedger.observedEvents());

        Decision duplicate = t.accept(directLedger, personal(platform, direct, "os-dm-1", "t-dm-1",
                NoticeShape.TEXT, text("合成老师A", "周五交报告")));
        t.check("duplicate-outcome", Outcome.DUPLICATE, duplicate.outcome());
        t.check("duplicate-does-not-count-twice", 1, directLedger.observedEvents());

        Decision updated = t.accept(directLedger, personal(platform, direct, "os-dm-1", "t-dm-1",
                NoticeShape.TEXT, text("合成老师A", "改为周六")));
        t.check("updated-outcome", Outcome.UPDATED, updated.outcome());
        t.check("updated-text", Optional.of("改为周六"), updated.text());
        t.check("updated-does-not-add-event", 1, directLedger.observedEvents());
        t.check("updated-requires-original", true, updated.requiresOriginal());
        t.check("previous-body-is-not-reconstructed", false,
                directLedger.storedBodies().contains("周五交报告"));

        Decision reused = t.accept(directLedger, personal(platform, direct, "os-dm-1", "t-dm-2",
                NoticeShape.TEXT, text("合成老师A", "另一条新通知")));
        t.check("id-reuse-outcome", Outcome.ID_REUSED, reused.outcome());
        t.check("id-reuse-is-new-event", 2, directLedger.observedEvents());
        t.check("id-reuse-text", Optional.of("另一条新通知"), reused.text());

        // Ordinary group, including a muted group that still delivered a preview.
        Ledger groupLedger = new Ledger(platform);
        Chat group = chat("gp-fixture-1", "课程群（合成）", ChatKind.PERSONAL_GROUP, false);
        Decision groupPreview = t.accept(groupLedger, personal(platform, group, "os-gp-1", "t-gp-1",
                NoticeShape.TEXT, text("课程群（合成）", "合成老师B：群内作业安排")));
        t.check("group-preview-outcome", Outcome.PREVIEW, groupPreview.outcome());
        t.check("group-preview-text", Optional.of("合成老师B：群内作业安排"), groupPreview.text());
        t.check("group-preview-personal-scope", true, groupPreview.personalScopeVerified());
        t.check("group-preview-identity", true, groupPreview.identityVerified());

        Decision mutedDelivered = t.accept(groupLedger, personal(platform, mutedGroup,
                "os-muted-delivered", "t-muted-delivered", NoticeShape.TEXT,
                text("静音课程群（合成）", "静音时仍出现的预览")));
        t.check("muted-delivered-outcome", Outcome.PREVIEW, mutedDelivered.outcome());
        t.check("muted-delivered-not-complete", false, mutedDelivered.coverageComplete());

        // Folded summaries and merged previews carry no derived message count.
        Ledger summaryLedger = new Ledger(platform);
        for (int i = 1; i <= 5; i++) {
            Decision summary = t.accept(summaryLedger, personal(platform, group,
                    "os-summary-" + i, "t-summary-" + i, NoticeShape.SUMMARY,
                    text("课程群（合成）", "你有 5 条新消息")));
            if (summary.outcome() != Outcome.SUMMARY_OR_MERGED || summary.text().isPresent()
                    || !summary.requiresOriginal()) {
                throw new AssertionError(t.label + "/summary-item-" + i);
            }
        }
        t.passed += 3;
        t.check("summary-event-count-is-not-message-count", 5, summaryLedger.observedEvents());

        Decision merged = t.accept(summaryLedger, personal(platform, group,
                "os-merged", "t-merged", NoticeShape.MERGED,
                text("课程群（合成）", "合并预览：图片 + 2 条消息")));
        t.check("merged-outcome", Outcome.SUMMARY_OR_MERGED, merged.outcome());
        t.check("merged-no-text", true, merged.text().isEmpty());
        t.check("merged-requires-original", true, merged.requiresOriginal());

        Decision titleOnly = t.accept(summaryLedger, personal(platform, group,
                "os-title-only", "t-title-only", NoticeShape.TEXT, text("只有标题")));
        t.check("title-only-missing-body", Outcome.MISSING_BODY, titleOnly.outcome());
        t.check("title-only-no-text", true, titleOnly.text().isEmpty());

        Decision missingShape = t.accept(summaryLedger, personal(platform, group,
                "os-missing-shape", "t-missing-shape", NoticeShape.MISSING,
                text("课程群（合成）", "形状声明缺失时不能当作正文")));
        t.check("missing-shape-outcome", Outcome.MISSING_BODY, missingShape.outcome());
        t.check("missing-shape-no-text", true, missingShape.text().isEmpty());

        Decision unknownShape = t.accept(summaryLedger, personal(platform, group,
                "os-unknown-shape", "t-unknown-shape", NoticeShape.UNKNOWN,
                text("课程群（合成）", "形状未知但可见的合成正文")));
        t.check("unknown-shape-preview", Outcome.PREVIEW, unknownShape.outcome());
        t.check("unknown-shape-requires-original", true, unknownShape.requiresOriginal());

        // Missing identifiers are not reconstructed from names or body text.
        Ledger missingLedger = new Ledger(platform);
        Chat noConversationId = chat("", "同名课程群（合成）", ChatKind.PERSONAL_GROUP, false);
        Decision noChatId = t.accept(missingLedger, personal(platform, noConversationId,
                "os-no-chat-id", "t-no-chat-id", NoticeShape.TEXT,
                text("同名课程群（合成）", "合成正文")));
        t.check("missing-chat-id-outcome", Outcome.PREVIEW, noChatId.outcome());
        t.check("missing-chat-id-not-verified", false, noChatId.identityVerified());
        t.check("missing-chat-id-needs-original", true, noChatId.requiresOriginal());

        Decision noEventId1 = t.accept(missingLedger, personal(platform, group,
                "", "t-anon", NoticeShape.TEXT, text("课程群（合成）", "同文合成正文")));
        Decision noEventId2 = t.accept(missingLedger, personal(platform, group,
                "", "t-anon", NoticeShape.TEXT, text("课程群（合成）", "同文合成正文")));
        t.check("missing-event-id-outcome", Outcome.ID_MISSING, noEventId1.outcome());
        t.check("missing-event-id-not-deduped-by-text", 3, missingLedger.observedEvents());
        t.check("missing-event-id-second-outcome", Outcome.ID_MISSING, noEventId2.outcome());

        // Identical display names with separate conversation IDs remain separate.
        Ledger namesLedger = new Ledger(platform);
        Chat nameA = chat("group-a", "同名课程群（合成）", ChatKind.PERSONAL_GROUP, false);
        Chat nameB = chat("group-b", "同名课程群（合成）", ChatKind.PERSONAL_GROUP, false);
        Decision namedA = t.accept(namesLedger, personal(platform, nameA,
                "os-name-a", "t-name-a", NoticeShape.TEXT, text("同名课程群（合成）", "同名消息")));
        Decision namedB = t.accept(namesLedger, personal(platform, nameB,
                "os-name-b", "t-name-b", NoticeShape.TEXT, text("同名课程群（合成）", "同名消息")));
        t.check("same-name-outcomes", Outcome.PREVIEW, namedA.outcome());
        t.check("same-name-second-outcome", Outcome.PREVIEW, namedB.outcome());
        t.check("same-name-separate-events", 2, namesLedger.observedEvents());
        t.check("same-name-identities", true,
                namedA.identityVerified() && namedB.identityVerified());

        // Official bot routes are explicit bot evidence, never personal evidence.
        Ledger botLedger = new Ledger(platform);
        Chat botDirect = chat("bot-dm-fixture", "合成机器人", ChatKind.BOT_DIRECT, false);
        Decision botDirectDecision = t.accept(botLedger, bot(platform, Route.BOT_DIRECT,
                botDirect, "bot-msg-1", "seq-1", NoticeShape.TEXT,
                text("合成机器人", "机器人回复")));
        t.check("bot-direct-outcome", Outcome.BOT_MESSAGE, botDirectDecision.outcome());
        t.check("bot-direct-is-bot", true, botDirectDecision.botScope());
        t.check("bot-direct-not-personal", false, botDirectDecision.personalScopeVerified());
        t.check("bot-direct-text", Optional.of("机器人回复"), botDirectDecision.text());

        Decision botDuplicate = t.accept(botLedger, bot(platform, Route.BOT_DIRECT,
                botDirect, "bot-msg-1", "seq-1", NoticeShape.TEXT,
                text("合成机器人", "机器人回复")));
        t.check("bot-duplicate-outcome", Outcome.DUPLICATE, botDuplicate.outcome());
        t.check("bot-duplicate-event-count", 1, botLedger.observedEvents());

        Chat shared = chat("shared-conversation", "同名会话（合成）", ChatKind.PERSONAL_DIRECT, false);
        Ledger routeLedger = new Ledger(platform);
        Decision personalSide = t.accept(routeLedger, personal(platform, shared,
                "shared-event", "shared-token", NoticeShape.TEXT, text("同名会话（合成）", "同样的合成正文")));
        Chat botSame = chat("shared-conversation", "同名会话（合成）", ChatKind.BOT_DIRECT, false);
        Decision botSide = t.accept(routeLedger, bot(platform, Route.BOT_DIRECT,
                botSame, "shared-event", "shared-token", NoticeShape.TEXT,
                text("同名会话（合成）", "同样的合成正文")));
        t.check("route-personal-outcome", Outcome.PREVIEW, personalSide.outcome());
        t.check("route-bot-outcome", Outcome.BOT_MESSAGE, botSide.outcome());
        t.check("route-isolation", 2, routeLedger.observedEvents());

        Chat botGroup = chat("bot-group-fixture", "合成机器人群", ChatKind.BOT_GROUP, false);
        Decision botGroupAll = t.accept(new Ledger(platform), bot(platform, Route.BOT_GROUP_ALL,
                botGroup, "bot-group-1", "seq-1", NoticeShape.TEXT,
                platform == Platform.QQ
                        ? text("合成机器人群", "普通群消息")
                        : unreadable()));
        if (platform == Platform.QQ) {
            t.check("qq-full-group-bot-outcome", Outcome.BOT_GROUP_MESSAGE, botGroupAll.outcome());
            t.check("qq-full-group-bot-scope", true, botGroupAll.botScope());
            Decision botGroupAt = t.accept(new Ledger(platform), bot(platform, Route.BOT_GROUP_AT,
                    botGroup, "bot-group-at-1", "seq-at-1", NoticeShape.TEXT,
                    text("合成机器人群", "@机器人消息")));
            t.check("qq-at-group-bot-outcome", Outcome.BOT_GROUP_MESSAGE, botGroupAt.outcome());
        } else {
            t.check("weixin-full-group-bot-unsupported", Outcome.UNSUPPORTED_SCOPE,
                    botGroupAll.outcome());
            Decision botGroupAt = t.accept(new Ledger(platform), bot(platform, Route.BOT_GROUP_AT,
                    botGroup, "bot-group-at-1", "seq-at-1", NoticeShape.TEXT, unreadable()));
            t.check("weixin-at-group-bot-unsupported", Outcome.UNSUPPORTED_SCOPE,
                    botGroupAt.outcome());
        }

        Decision unverifiedGroup = t.accept(new Ledger(platform), bot(platform,
                Route.BOT_GROUP_UNVERIFIED, botGroup, "bot-group-unverified", "seq-u",
                NoticeShape.TEXT, unreadable()));
        t.check("unverified-group-unsupported", Outcome.UNSUPPORTED_SCOPE,
                unverifiedGroup.outcome());

        Decision mismatch = t.accept(new Ledger(platform), bot(platform, Route.BOT_DIRECT,
                chat("bot-dm-mismatch", "合成机器人", ChatKind.PERSONAL_DIRECT, false),
                "bot-mismatch", "seq-m", NoticeShape.TEXT, unreadable()));
        t.check("bot-kind-mismatch-unsupported", Outcome.UNSUPPORTED_SCOPE, mismatch.outcome());

        t.checkAllNoCountsOrCompleteness();
        return t.passed;
    }

    public static void main(String[] args) {
        if (args == null || args.length != 1 || !"--synthetic".equals(args[0])) {
            System.err.println("usage=--synthetic");
            System.exit(2);
            return;
        }
        try {
            int qq = verify(Platform.QQ);
            int weixin = verify(Platform.WEIXIN);
            System.out.println("IM_SYNTHETIC_OK qq=" + qq + " weixin=" + weixin);
        } catch (Throwable failure) {
            System.err.println("IM_SYNTHETIC_FAIL " + failure.getClass().getSimpleName()
                    + " " + failure.getMessage());
            System.exit(1);
        }
    }
}
